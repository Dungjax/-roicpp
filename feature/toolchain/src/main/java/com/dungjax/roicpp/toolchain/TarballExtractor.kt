package com.dungjax.roicpp.toolchain

import com.github.luben.zstd.ZstdInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.GZIPInputStream

data class ExtractionProgress(
    val entriesExtracted: Int,
    val currentEntry: String
)

class SecurityPathTraversalException(message: String) : SecurityException(message)

object TarballExtractor {

    fun extract(
        archiveFile: File,
        destinationDir: File,
        onProgress: (ExtractionProgress) -> Unit = {}
    ): Int {
        destinationDir.mkdirs()
        val canonicalDest = destinationDir.canonicalFile

        openDecompressedStream(archiveFile).use { decompressed ->
            TarArchiveInputStream(decompressed).use { tarIn ->
                var count = 0
                var entry: TarArchiveEntry? = tarIn.nextEntry
                while (entry != null) {
                    val normalizedName = entry.name.removePrefix("./").trimStart('/')
                    if (normalizedName.isEmpty() || normalizedName == ".") {
                        entry = tarIn.nextEntry
                        continue
                    }

                    val targetFile = File(canonicalDest, normalizedName)
                    val canonicalTarget = targetFile.canonicalFile
                    val destPathWithSep = canonicalDest.path + File.separator
                    if (canonicalTarget.path != canonicalDest.path &&
                        !canonicalTarget.path.startsWith(destPathWithSep)
                    ) {
                        throw SecurityPathTraversalException(
                            "Blocked path traversal archive entry: ${entry.name}"
                        )
                    }

                    when {
                        entry.isDirectory -> {
                            targetFile.mkdirs()
                        }

                        entry.isSymbolicLink -> {
                            targetFile.parentFile?.mkdirs()
                            val linkTarget = entry.linkName
                            validateSymlinkTarget(canonicalDest, targetFile.parentFile!!, linkTarget)
                            if (Files.exists(targetFile.toPath()) || Files.isSymbolicLink(targetFile.toPath())) {
                                Files.delete(targetFile.toPath())
                            }
                            Files.createSymbolicLink(targetFile.toPath(), Paths.get(linkTarget))
                        }

                        entry.isLink -> {
                            targetFile.parentFile?.mkdirs()
                            val linkFile = File(canonicalDest, entry.linkName.removePrefix("./"))
                            if (!linkFile.canonicalPath.startsWith(destPathWithSep)) {
                                throw SecurityPathTraversalException(
                                    "Blocked hardlink traversal entry: ${entry.linkName}"
                                )
                            }
                            if (Files.exists(targetFile.toPath())) {
                                Files.delete(targetFile.toPath())
                            }
                            Files.createLink(targetFile.toPath(), linkFile.toPath())
                        }

                        else -> {
                            targetFile.parentFile?.mkdirs()
                            if (Files.isSymbolicLink(targetFile.toPath())) {
                                Files.delete(targetFile.toPath())
                            }
                            FileOutputStream(targetFile).use { out ->
                                val buffer = ByteArray(32 * 1024)
                                var read = tarIn.read(buffer)
                                while (read >= 0) {
                                    if (read > 0) out.write(buffer, 0, read)
                                    read = tarIn.read(buffer)
                                }
                            }
                            applyPosixPermissions(targetFile, entry.mode, normalizedName)
                        }
                    }

                    count++
                    if (count % 25 == 0 || count == 1) {
                        onProgress(ExtractionProgress(count, normalizedName))
                    }
                    entry = tarIn.nextEntry
                }
                return count
            }
        }
    }

    private fun validateSymlinkTarget(canonicalDest: File, linkParent: File, linkTarget: String) {
        val resolved = if (linkTarget.startsWith("/")) {
            File(linkTarget).canonicalFile
        } else {
            File(linkParent, linkTarget).canonicalFile
        }
        val destPathWithSep = canonicalDest.path + File.separator
        if (resolved.path != canonicalDest.path && !resolved.path.startsWith(destPathWithSep)) {
            throw SecurityPathTraversalException(
                "Blocked symlink escaping destination root: $linkTarget"
            )
        }
    }

    private fun applyPosixPermissions(file: File, tarMode: Int, normalizedName: String) {
        val isExecutableBit = (tarMode and 0b001_001_001) != 0
        val inBinDir = normalizedName.startsWith("bin/") ||
            normalizedName.startsWith("local/bin/") ||
            normalizedName.startsWith("libexec/") ||
            normalizedName.startsWith("local/libexec/")
        if (isExecutableBit || inBinDir) {
            file.setExecutable(true, false)
        }
        file.setReadable(true, false)
    }

    private fun openDecompressedStream(file: File): InputStream {
        val lower = file.name.lowercase()
        val buffered = BufferedInputStream(FileInputStream(file), 64 * 1024)
        return when {
            lower.endsWith(".tar.zst") || lower.endsWith(".tzst") -> ZstdInputStream(buffered)
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> XZInputStream(buffered)
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> GZIPInputStream(buffered)
            lower.endsWith(".tar") -> buffered
            else -> throw IllegalArgumentException("Unsupported archive format: ${file.name}")
        }
    }
}
