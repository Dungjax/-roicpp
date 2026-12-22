package com.dungjax.roicpp.toolchain

import com.google.common.truth.Truth.assertThat
import org.apache.commons.compress.archivers.ar.ArArchiveEntry
import org.apache.commons.compress.archivers.ar.ArArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class PackageAndDebTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsesTermuxPackagesIndexAndResolvesDependencies() {
        val raw = """
            Package: fmt
            Version: 11.1.1
            Size: 123456
            SHA256: abcdef
            Filename: pool/main/f/fmt/fmt_11.1.1_aarch64.deb
            Depends: libc++ (>= 26), termux-tools
            Description: Modern C++ formatting library

            Package: libc++
            Version: 30
            Size: 330000
            SHA256: 123456
            Filename: pool/main/libc/libc++/libc++_30_aarch64.deb
            Description: C++ standard library
        """.trimIndent()

        val index = TermuxAptRepository.parsePackagesIndex(raw)
        assertThat(index).hasSize(2)
        assertThat(index["fmt"]?.depends).containsExactly("libc++", "termux-tools")

        val plan = TermuxAptRepository.resolveDependencies(listOf("fmt"), index)
        assertThat(plan.map { it.name }).containsExactly("libc++", "fmt").inOrder()

        val searchHits = TermuxAptRepository.search(index, "format")
        assertThat(searchHits.map { it.name }).containsExactly("fmt")
    }

    @Test
    fun extractsDebArchiveAndRelocatesSymlinksAndPrefix() {
        val dataTarBytes = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { gz ->
                TarArchiveOutputStream(gz).use { tar ->
                    val pcContent = "prefix=${DebExtractor.TERMUX_PREFIX}\nName: fmt\n".toByteArray()
                    val pcEntry = TarArchiveEntry("./data/data/com.termux/files/usr/lib/pkgconfig/fmt.pc").apply {
                        size = pcContent.size.toLong()
                        mode = 0b110_100_100
                    }
                    tar.putArchiveEntry(pcEntry)
                    tar.write(pcContent)
                    tar.closeArchiveEntry()

                    val symEntry = TarArchiveEntry(
                        "./data/data/com.termux/files/usr/lib/libfmt.so",
                        TarConstants.LF_SYMLINK
                    ).apply {
                        linkName = "${DebExtractor.TERMUX_PREFIX}/lib/libfmt.so.11"
                    }
                    tar.putArchiveEntry(symEntry)
                    tar.closeArchiveEntry()
                }
            }
        }.toByteArray()

        val debFile = File(tempFolder.root, "fmt_11.1.1_aarch64.deb")
        FileOutputStream(debFile).use { fos ->
            ArArchiveOutputStream(fos).use { ar ->
                val dataEntry = ArArchiveEntry("data.tar.gz", dataTarBytes.size.toLong())
                ar.putArchiveEntry(dataEntry)
                ar.write(dataTarBytes)
                ar.closeArchiveEntry()
            }
        }

        val destPrefix = tempFolder.newFolder("roicpp-usr")
        val count = DebExtractor.extract(debFile, destPrefix)
        assertThat(count).isEqualTo(2)

        val pcFile = File(destPrefix, "lib/pkgconfig/fmt.pc")
        assertThat(pcFile.readText()).contains("prefix=${destPrefix.canonicalPath}")
        assertThat(pcFile.readText()).doesNotContain("com.termux")

        val symPath = File(destPrefix, "lib/libfmt.so").toPath()
        assertThat(Files.isSymbolicLink(symPath)).isTrue()
        assertThat(Files.readSymbolicLink(symPath).toString()).isEqualTo("libfmt.so.11")
    }

    @Test
    fun normalizesGithubUrlsAndClassifiesSourceVsPrebuilt() {
        val (sdlUrl, sdlName) = SourceArchiveHelper.normalizeDownloadUrl("https://github.com/libsdl-org/SDL")
        assertThat(sdlUrl).isEqualTo("https://github.com/libsdl-org/SDL/archive/HEAD.tar.gz")
        assertThat(sdlName).isEqualTo("SDL.tar.gz")

        val (branchUrl, branchName) = SourceArchiveHelper.normalizeDownloadUrl("https://github.com/fmtlib/fmt/tree/11.x")
        assertThat(branchUrl).isEqualTo("https://github.com/fmtlib/fmt/archive/refs/heads/11.x.tar.gz")
        assertThat(branchName).isEqualTo("fmt.tar.gz")

        val srcStage = tempFolder.newFolder("src-stage")
        File(srcStage, "SDL3-3.2.0").apply {
            mkdirs()
            File(this, "CMakeLists.txt").writeText("project(SDL3)")
        }
        val (srcKind, srcRoot) = SourceArchiveHelper.classifyExtractedRoot(srcStage)
        assertThat(srcKind).isEqualTo(ImportedArchiveKind.SOURCE_LIBRARY)
        assertThat(srcRoot.name).isEqualTo("SDL3-3.2.0")

        val prebuiltStage = tempFolder.newFolder("prebuilt-stage")
        File(prebuiltStage, "include").mkdirs()
        File(prebuiltStage, "lib").mkdirs()
        val (preKind, _) = SourceArchiveHelper.classifyExtractedRoot(prebuiltStage)
        assertThat(preKind).isEqualTo(ImportedArchiveKind.PREBUILT_LIBRARY)
    }
}
