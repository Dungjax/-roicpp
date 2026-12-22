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
        val buffered = BufferedInputStream(FileInputStream(file), 64 * 1024)
        buffered.mark(512)
        val header = ByteArray(264)
        var totalRead = 0
        while (totalRead < header.size) {
            val n = buffered.read(header, totalRead, header.size - totalRead)
            if (n <= 0) break
            totalRead += n
        }
        buffered.reset()

        val format = detectArchiveFormat(header, totalRead, file.name)
        return when (format) {
            ArchiveFormat.ZSTD -> ZstdInputStream(buffered)
            ArchiveFormat.XZ -> XZInputStream(buffered)
            ArchiveFormat.GZIP -> GZIPInputStream(buffered)
            ArchiveFormat.TAR -> buffered
            ArchiveFormat.UNKNOWN -> throw IllegalArgumentException(
                "Unsupported archive format: ${file.name} (expected .tar.zst, .tar.xz, .tar.gz, or .tar)"
            )
        }
    }

    internal enum class ArchiveFormat { ZSTD, XZ, GZIP, TAR, UNKNOWN }

    internal fun detectArchiveFormat(header: ByteArray, length: Int, fileName: String): ArchiveFormat {
        // Zstandard frame magic: 0x28 0xB5 0x2F 0xFD
        if (length >= 4 &&
            header[0] == 0x28.toByte() &&
            header[1] == 0xB5.toByte() &&
            header[2] == 0x2F.toByte() &&
            header[3] == 0xFD.toByte()
        ) {
            return ArchiveFormat.ZSTD
        }
        // XZ magic: 0xFD '7' 'z' 'X' 'Z' 0x00
        if (length >= 6 &&
            header[0] == 0xFD.toByte() &&
            header[1] == 0x37.toByte() &&
            header[2] == 0x7A.toByte() &&
            header[3] == 0x58.toByte() &&
            header[4] == 0x5A.toByte() &&
            header[5] == 0x00.toByte()
        ) {
            return ArchiveFormat.XZ
        }
        // GZIP magic: 0x1F 0x8B
        if (length >= 2 &&
            header[0] == 0x1F.toByte() &&
            header[1] == 0x8B.toByte()
        ) {
            return ArchiveFormat.GZIP
        }
        // POSIX/GNU tar "ustar" magic at offset 257
        if (length >= 262 &&
            header[257] == 'u'.code.toByte() &&
            header[258] == 's'.code.toByte() &&
            header[259] == 't'.code.toByte() &&
            header[260] == 'a'.code.toByte() &&
            header[261] == 'r'.code.toByte()
        ) {
            return ArchiveFormat.TAR
        }

        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".tar.zst") || lower.endsWith(".tzst") || lower.endsWith(".zst") -> ArchiveFormat.ZSTD
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") || lower.endsWith(".xz") -> ArchiveFormat.XZ
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") || lower.endsWith(".gz") -> ArchiveFormat.GZIP
            lower.endsWith(".tar") -> ArchiveFormat.TAR
            else -> ArchiveFormat.UNKNOWN
        }
    }
}
