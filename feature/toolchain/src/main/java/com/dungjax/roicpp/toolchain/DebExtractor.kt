package com.dungjax.roicpp.toolchain

import com.github.luben.zstd.ZstdInputStream
import org.apache.commons.compress.archivers.ar.ArArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.GZIPInputStream

/**
 * Extracts real Termux ARM64 .deb archives directly on-device into RoiCpp's PREFIX:
 *  - Parses ar container via Commons Compress ArArchiveInputStream
 *  - Streams data.tar.(xz|zst|gz|tar) stripping ./data/data/com.termux/files/usr/
 *  - Converts absolute Termux symlinks into relative symlinks
 *  - Rewrites /data/data/com.termux/files/usr in text scripts, .pc, and .cmake files
 *  - Normalizes executable permissions for bin/ and libexec/
 */
object DebExtractor {

    const val TERMUX_PREFIX = "/data/data/com.termux/files/usr"
    private const val TERMUX_PREFIX_REL = "data/data/com.termux/files/usr/"

    private val textExtensions = setOf(
        "pc", "cmake", "cfg", "conf", "sh", "bash", "py", "pl", "h", "hpp", "la", "in", "txt", "json"
    )

    fun extract(
        debFile: File,
        destinationPrefixDir: File,
        onProgress: (ExtractionProgress) -> Unit = {}
    ): Int {
        destinationPrefixDir.mkdirs()
        val canonicalDest = destinationPrefixDir.canonicalFile
        val destPathWithSep = canonicalDest.path + File.separator
        val targetPrefix = canonicalDest.absolutePath.trimEnd('/')

        BufferedInputStream(FileInputStream(debFile), 64 * 1024).use { rawIn ->
            ArArchiveInputStream(rawIn).use { arIn ->
                var arEntry = arIn.nextEntry
                while (arEntry != null) {
                    val entryName = arEntry.name.trim()
                    if (entryName.startsWith("data.tar")) {
                        val decompressed = openDataTarStream(entryName, arIn)
                        return extractDataTar(
                            stream = decompressed,
                            canonicalDest = canonicalDest,
                            destPathWithSep = destPathWithSep,
                            targetPrefix = targetPrefix,
                            onProgress = onProgress
                        )
                    }
                    arEntry = arIn.nextEntry
                }
            }
        }
        throw IOException("Invalid .deb archive '${debFile.name}': missing data.tar.* member.")
    }

    private fun openDataTarStream(memberName: String, arIn: InputStream): InputStream {
        val lower = memberName.lowercase()
        return when {
            lower.endsWith(".xz") -> XZInputStream(arIn)
            lower.endsWith(".zst") -> ZstdInputStream(arIn)
            lower.endsWith(".gz") -> GZIPInputStream(arIn)
            lower.endsWith(".tar") -> arIn
            else -> throw IOException("Unsupported .deb payload compression: $memberName")
        }
    }

    private fun extractDataTar(
        stream: InputStream,
        canonicalDest: File,
        destPathWithSep: String,
        targetPrefix: String,
        onProgress: (ExtractionProgress) -> Unit
    ): Int {
        TarArchiveInputStream(stream).use { tarIn ->
            var count = 0
            var entry = tarIn.nextEntry
            while (entry != null) {
                val rawName = entry.name.removePrefix("./").trimStart('/')
                if (!rawName.startsWith(TERMUX_PREFIX_REL)) {
                    entry = tarIn.nextEntry
                    continue
                }
                val relPath = rawName.removePrefix(TERMUX_PREFIX_REL).trimStart('/')
                if (relPath.isEmpty() || relPath == "." || shouldSkipEntry(relPath)) {
                    entry = tarIn.nextEntry
                    continue
                }

                val targetFile = File(canonicalDest, relPath)
                val canonicalTarget = targetFile.canonicalFile
                if (canonicalTarget.path != canonicalDest.path &&
                    !canonicalTarget.path.startsWith(destPathWithSep)
                ) {
                    throw SecurityPathTraversalException("Blocked path traversal in .deb: ${entry.name}")
                }

                when {
                    entry.isDirectory -> targetFile.mkdirs()

                    entry.isSymbolicLink -> {
                        targetFile.parentFile?.mkdirs()
                        val relocatedTarget = relocateSymlinkTarget(
                            rawTarget = entry.linkName,
                            canonicalDest = canonicalDest,
                            linkParent = targetFile.parentFile!!
                        )
                        if (relocatedTarget != null) {
                            if (Files.exists(targetFile.toPath()) || Files.isSymbolicLink(targetFile.toPath())) {
                                Files.delete(targetFile.toPath())
                            }
                            Files.createSymbolicLink(targetFile.toPath(), Paths.get(relocatedTarget))
                        }
                    }

                    entry.isLink -> {
                        targetFile.parentFile?.mkdirs()
                        val rawLink = entry.linkName.removePrefix("./").trimStart('/')
                        if (rawLink.startsWith(TERMUX_PREFIX_REL)) {
                            val relLink = rawLink.removePrefix(TERMUX_PREFIX_REL)
                            val linkFile = File(canonicalDest, relLink)
                            if (linkFile.canonicalPath.startsWith(destPathWithSep) && linkFile.exists()) {
                                if (Files.exists(targetFile.toPath())) Files.delete(targetFile.toPath())
                                Files.createLink(targetFile.toPath(), linkFile.toPath())
                            }
                        }
                    }

                    else -> {
                        targetFile.parentFile?.mkdirs()
                        if (Files.isSymbolicLink(targetFile.toPath())) {
                            Files.delete(targetFile.toPath())
                        }
                        FileOutputStream(targetFile).use { out ->
                            val buf = ByteArray(32 * 1024)
                            var read = tarIn.read(buf)
                            while (read >= 0) {
                                if (read > 0) out.write(buf, 0, read)
                                read = tarIn.read(buf)
                            }
                        }
                        maybeRewriteTextFile(targetFile, relPath, targetPrefix)
                        val isExecBit = (entry.mode and 0b001_001_001) != 0
                        val inExecDir = relPath.startsWith("bin/") || relPath.startsWith("libexec/")
                        if (isExecBit || inExecDir) {
                            targetFile.setExecutable(true, false)
                        }
                        targetFile.setReadable(true, false)
                    }
                }

                count++
                if (count % 30 == 0 || count == 1) {
                    onProgress(ExtractionProgress(count, relPath))
                }
                entry = tarIn.nextEntry
            }
            return count
        }
    }

    private fun shouldSkipEntry(relPath: String): Boolean =
        relPath.startsWith("share/man/") ||
            relPath.startsWith("share/doc/") ||
            relPath.startsWith("share/info/") ||
            relPath.startsWith("share/locale/")

    private fun relocateSymlinkTarget(
        rawTarget: String,
        canonicalDest: File,
        linkParent: File
    ): String? {
        if (rawTarget.startsWith("$TERMUX_PREFIX/") || rawTarget == TERMUX_PREFIX) {
            val sub = rawTarget.removePrefix(TERMUX_PREFIX).trimStart('/')
            val resolvedInDest = File(canonicalDest, sub).toPath().normalize()
            return linkParent.toPath().normalize().relativize(resolvedInDest).toString()
        }
        if (rawTarget.startsWith("/data/data/com.termux")) {
            return null
        }
        if (rawTarget.startsWith("/")) {
            val resolved = File(rawTarget).canonicalFile
            val destPathWithSep = canonicalDest.path + File.separator
            return if (resolved.path == canonicalDest.path || resolved.path.startsWith(destPathWithSep)) {
                linkParent.toPath().normalize().relativize(resolved.toPath()).toString()
            } else {
                null
            }
        }
        return rawTarget
    }

    private fun maybeRewriteTextFile(file: File, relPath: String, targetPrefix: String) {
        if (file.length() == 0L || file.length() > 1024 * 1024) return
        val ext = file.extension.lowercase()
        val shouldCheck = ext in textExtensions || relPath.startsWith("bin/") || relPath.startsWith("lib/")
        if (!shouldCheck) return

        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return
        // Skip binary/ELF files (contains NUL byte)
        val probeLen = minOf(bytes.size, 4096)
        for (i in 0 until probeLen) {
            if (bytes[i] == 0.toByte()) return
        }
        val text = String(bytes, Charsets.UTF_8)
        if (!text.contains(TERMUX_PREFIX)) return

        val updated = text
            .replace("#!$TERMUX_PREFIX/bin/bash", "#!/system/bin/sh")
            .replace(TERMUX_PREFIX, targetPrefix)
        if (updated != text) {
            runCatching { file.writeText(updated, Charsets.UTF_8) }
        }
    }
}
