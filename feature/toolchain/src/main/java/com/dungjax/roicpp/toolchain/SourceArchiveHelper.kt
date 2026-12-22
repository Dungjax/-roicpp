package com.dungjax.roicpp.toolchain

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

enum class ImportedArchiveKind {
    CORE_TOOLCHAIN,
    PREBUILT_LIBRARY,
    SOURCE_LIBRARY
}

data class ImportedArchiveResult(
    val kind: ImportedArchiveKind,
    val libraryName: String,
    val installDir: File,
    val filesCount: Int,
    val cmakeSnippet: String? = null,
    val suggestedBuildCommand: String? = null
)

/**
 * Normalizes GitHub / direct archive URLs and classifies extracted archives into:
 *  - CORE_TOOLCHAIN -> extracted into $PREFIX
 *  - PREBUILT_LIBRARY -> extracted into $PREFIX/local
 *  - SOURCE_LIBRARY (e.g. SDL3-3.x.x.tar.gz from GitHub) -> extracted into $PREFIX/local/src/<name>
 *    with a ready-to-run CMake build/install command so raw source never pollutes $PREFIX.
 */
object SourceArchiveHelper {

    fun normalizeDownloadUrl(input: String): Pair<String, String> {
        val raw = input.trim()
        val ghRegex = Regex("""^https?://github\.com/([^/]+)/([^/#?]+?)(?:\.git)?(?:/tree/([^/#?]+))?/?$""")
        val ghMatch = ghRegex.matchEntire(raw)
        if (ghMatch != null) {
            val owner = ghMatch.groupValues[1]
            val repo = ghMatch.groupValues[2]
            val branch = ghMatch.groupValues[3]
            val archiveUrl = if (branch.isNotBlank()) {
                "https://github.com/$owner/$repo/archive/refs/heads/$branch.tar.gz"
            } else {
                "https://github.com/$owner/$repo/archive/HEAD.tar.gz"
            }
            return archiveUrl to "$repo.tar.gz"
        }

        val fileName = raw.substringBefore('?').substringBefore('#').substringAfterLast('/')
            .ifBlank { "library.tar.gz" }
        return raw to fileName
    }

    fun deriveLibraryName(displayName: String, topDirName: String?): String {
        val candidate = (topDirName?.takeIf { it.isNotBlank() } ?: displayName)
            .removeSuffix(".tar.zst")
            .removeSuffix(".tar.xz")
            .removeSuffix(".tar.gz")
            .removeSuffix(".tgz")
            .removeSuffix(".txz")
            .removeSuffix(".tzst")
            .removeSuffix(".tar")
            .removeSuffix(".zip")
            .trim()
            .replace(Regex("[^a-zA-Z0-9._-]"), "-")
        return candidate.ifBlank { "custom-lib" }
    }

    fun classifyExtractedRoot(stagingDir: File): Pair<ImportedArchiveKind, File> {
        val children = stagingDir.listFiles().orEmpty().filter { !it.name.startsWith(".") }
        val root = if (children.size == 1 && children[0].isDirectory) children[0] else stagingDir

        val hasCoreBin = listOf("bin/clang", "bin/clang++", "bin/cmake", "bin/git", "bin/lldb-dap")
            .any { File(root, it).exists() }
        if (hasCoreBin) {
            return ImportedArchiveKind.CORE_TOOLCHAIN to root
        }

        val hasSourceMarker = File(root, "CMakeLists.txt").isFile ||
            File(root, "meson.build").isFile ||
            File(root, "configure").isFile ||
            File(root, "configure.ac").isFile
        if (hasSourceMarker) {
            return ImportedArchiveKind.SOURCE_LIBRARY to root
        }

        val hasPrebuiltLayout = File(root, "include").isDirectory &&
            (File(root, "lib").isDirectory || File(root, "bin").isDirectory || File(root, "share").isDirectory)
        if (hasPrebuiltLayout) {
            return ImportedArchiveKind.PREBUILT_LIBRARY to root
        }

        return ImportedArchiveKind.SOURCE_LIBRARY to root
    }

    fun extractZip(zipFile: File, destDir: File): Int {
        destDir.mkdirs()
        val canonicalDest = destDir.canonicalFile
        val destSep = canonicalDest.path + File.separator
        var count = 0

        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val target = File(canonicalDest, entry.name)
                val canonicalTarget = target.canonicalFile
                if (canonicalTarget.path != canonicalDest.path && !canonicalTarget.path.startsWith(destSep)) {
                    throw SecurityPathTraversalException("Blocked zip path traversal: ${entry.name}")
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { out ->
                        zis.copyTo(out)
                    }
                    count++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return count
    }

    fun isZipFile(file: File): Boolean {
        if (file.length() < 4) return false
        val magic = ByteArray(4)
        val read = FileInputStream(file).use { it.read(magic) }
        return read == 4 &&
            magic[0] == 0x50.toByte() &&
            magic[1] == 0x4B.toByte() &&
            (magic[2] == 0x03.toByte() || magic[2] == 0x05.toByte())
    }
}
