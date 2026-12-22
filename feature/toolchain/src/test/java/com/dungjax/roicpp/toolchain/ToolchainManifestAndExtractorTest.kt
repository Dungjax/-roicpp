package com.dungjax.roicpp.toolchain

import com.dungjax.roicpp.core.common.HashUtils
import com.github.luben.zstd.ZstdOutputStream
import com.google.common.truth.Truth.assertThat
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files

class ToolchainManifestAndExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsesAndEncodesToolchainManifest() {
        val raw = """
            {
              "schemaVersion": 1,
              "abi": "arm64-v8a",
              "prefix": "/data/data/com.dungjax.roicpp/files/usr",
              "packages": [
                {
                  "id": "core-clang",
                  "name": "Clang/LLVM Core",
                  "category": "CORE",
                  "required": true,
                  "version": "19.1.7",
                  "sizeBytes": 123456,
                  "sha256": "deadbeef",
                  "url": "https://example.com/core.tar.zst"
                }
              ]
            }
        """.trimIndent()

        val parsed = ToolchainManifestParser.parse(raw)
        assertThat(parsed.abi).isEqualTo("arm64-v8a")
        assertThat(parsed.prefix).isEqualTo("/data/data/com.dungjax.roicpp/files/usr")
        assertThat(parsed.packages).hasSize(1)
        assertThat(parsed.packages[0].id).isEqualTo("core-clang")
        assertThat(parsed.packages[0].required).isTrue()
    }

    @Test
    fun extractsZstdTarballPreservingSymlinksAndExecutableMode() {
        val archive = File(tempFolder.root, "core.tar.zst")
        val contentBytes = "#!/bin/sh\necho ok\n".toByteArray()

        FileOutputStream(archive).use { fos ->
            ZstdOutputStream(fos).use { zstd ->
                TarArchiveOutputStream(zstd).use { tar ->
                    val binEntry = TarArchiveEntry("bin/clang").apply {
                        size = contentBytes.size.toLong()
                        mode = 0b111_101_101 // 0755
                    }
                    tar.putArchiveEntry(binEntry)
                    tar.write(contentBytes)
                    tar.closeArchiveEntry()

                    val symEntry = TarArchiveEntry("bin/clang++", TarConstants.LF_SYMLINK).apply {
                        linkName = "clang"
                    }
                    tar.putArchiveEntry(symEntry)
                    tar.closeArchiveEntry()
                }
            }
        }

        val sha = HashUtils.sha256Hex(archive)
        assertThat(sha).hasLength(64)

        val dest = tempFolder.newFolder("usr")
        val count = TarballExtractor.extract(archive, dest)
        assertThat(count).isEqualTo(2)

        val clang = File(dest, "bin/clang")
        val clangpp = File(dest, "bin/clang++")
        assertThat(clang.exists()).isTrue()
        assertThat(clang.canExecute()).isTrue()
        assertThat(Files.isSymbolicLink(clangpp.toPath())).isTrue()
        assertThat(Files.readSymbolicLink(clangpp.toPath()).toString()).isEqualTo("clang")
    }

    @Test
    fun blocksPathTraversalArchiveEntry() {
        val archive = File(tempFolder.root, "malicious.tar")
        val payload = "evil".toByteArray()

        FileOutputStream(archive).use { fos ->
            TarArchiveOutputStream(fos).use { tar ->
                val entry = TarArchiveEntry("../escape.txt").apply {
                    size = payload.size.toLong()
                }
                tar.putArchiveEntry(entry)
                tar.write(payload)
                tar.closeArchiveEntry()
            }
        }

        val dest = tempFolder.newFolder("safe-usr")
        assertThrows(SecurityPathTraversalException::class.java) {
            TarballExtractor.extract(archive, dest)
        }
    }

    @Test
    fun verifierRejectsStubArchiveMissingRequiredBinaries() {
        val dest = tempFolder.newFolder("stub-usr")
        File(dest, "bin").mkdirs()
        File(dest, ".roicpp-pkg-core-clang.json").writeText("{}")

        val missing = ToolchainPackageVerifier.missingExecutables("core-clang", dest)
        assertThat(missing).containsExactly("bin/clang", "bin/clang++", "bin/make")
    }

    @Test
    fun verifierAcceptsInstalledExecutableBinaries() {
        val dest = tempFolder.newFolder("real-usr")
        val binDir = File(dest, "bin").apply { mkdirs() }
        for (name in listOf("clang", "clang++", "make")) {
            File(binDir, name).apply {
                writeText("#!/bin/sh\n")
                setExecutable(true, false)
            }
        }

        val missing = ToolchainPackageVerifier.missingExecutables("core-clang", dest)
        assertThat(missing).isEmpty()
    }

    @Test
    fun ensureClangConfigsRepairsSysrootEndingWithUsr() {
        val filesDir = tempFolder.newFolder("files")
        val prefixDir = File(filesDir, "usr")
        val binDir = File(prefixDir, "bin").apply { mkdirs() }
        File(binDir, "clang++").apply {
            writeText("#!/bin/sh\n")
            setExecutable(true, false)
        }
        val clangppCfg = File(binDir, "clang++.cfg").apply {
            writeText("--sysroot=${prefixDir.absolutePath}\n-B${binDir.absolutePath}\n")
        }

        val repaired = ToolchainPackageVerifier.ensureClangConfigs(prefixDir)
        assertThat(repaired).isGreaterThan(0)
        assertThat(clangppCfg.readText()).isEqualTo(
            "--sysroot=${filesDir.absolutePath}\n-B${binDir.absolutePath}\n"
        )
        assertThat(ToolchainPackageVerifier.ensureClangConfigs(prefixDir)).isEqualTo(0)
    }

    @Test
    fun extractsExtensionlessGzipAndZstdArchivesByMagicBytes() {
        val payload = "hello sdl3\n".toByteArray()

        // Simulate Android SAF MediaStore URI name without .tar.gz extension
        val gzArchive = File(tempFolder.root, "import-1797977758883-msf1000001937")
        FileOutputStream(gzArchive).use { fos ->
            java.util.zip.GZIPOutputStream(fos).use { gz ->
                TarArchiveOutputStream(gz).use { tar ->
                    val entry = TarArchiveEntry("include/SDL3/SDL.h").apply {
                        size = payload.size.toLong()
                    }
                    tar.putArchiveEntry(entry)
                    tar.write(payload)
                    tar.closeArchiveEntry()
                }
            }
        }
        val destGz = tempFolder.newFolder("gz-usr")
        val gzCount = TarballExtractor.extract(gzArchive, destGz)
        assertThat(gzCount).isEqualTo(1)
        assertThat(File(destGz, "include/SDL3/SDL.h").readText()).isEqualTo("hello sdl3\n")

        // Also test extensionless .tar.zst
        val zstArchive = File(tempFolder.root, "import-1797977758883-msf2000001937")
        FileOutputStream(zstArchive).use { fos ->
            ZstdOutputStream(fos).use { zstd ->
                TarArchiveOutputStream(zstd).use { tar ->
                    val entry = TarArchiveEntry("bin/tool").apply {
                        size = payload.size.toLong()
                        mode = 0b111_101_101
                    }
                    tar.putArchiveEntry(entry)
                    tar.write(payload)
                    tar.closeArchiveEntry()
                }
            }
        }
        val destZst = tempFolder.newFolder("zst-usr")
        val zstCount = TarballExtractor.extract(zstArchive, destZst)
        assertThat(zstCount).isEqualTo(1)
        assertThat(File(destZst, "bin/tool").canExecute()).isTrue()
    }
}
