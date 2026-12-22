package com.dungjax.roicpp.toolchain

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ToolchainPaths @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val filesDir: File get() = context.filesDir
    val cacheDir: File get() = context.cacheDir

    val prefixDir: File get() = File(filesDir, "usr")
    val binDir: File get() = File(prefixDir, "bin")
    val libDir: File get() = File(prefixDir, "lib")
    val localDir: File get() = File(prefixDir, "local")
    val localSrcDir: File get() = File(localDir, "src")
    val includeDir: File get() = File(prefixDir, "include")
    val sysrootDir: File get() = File(prefixDir, "sysroot")

    val homeDir: File get() = File(filesDir, "home")
    val projectsDir: File get() = File(filesDir, "projects")
    val buildsCacheDir: File get() = File(cacheDir, "builds")
    val tmpDir: File get() = File(cacheDir, "tmp")

    val clangBinary: File get() = File(binDir, "clang")
    val clangppBinary: File get() = File(binDir, "clang++")
    val cmakeBinary: File get() = File(binDir, "cmake")
    val ninjaBinary: File get() = File(binDir, "ninja")
    val makeBinary: File get() = File(binDir, "make")
    val gitBinary: File get() = File(binDir, "git")
    val clangdBinary: File get() = File(binDir, "clangd")
    val lldbDapBinary: File get() = File(binDir, "lldb-dap")
    val clangFormatBinary: File get() = File(binDir, "clang-format")

    fun resolveShellBinary(): File {
        val candidates = listOf(
            File(binDir, "bash"),
            File(binDir, "sh"),
            File("/system/bin/sh")
        )
        return candidates.firstOrNull { it.exists() && it.canExecute() }
            ?: File("/system/bin/sh")
    }

    fun ensureBaseDirectories() {
        listOf(
            prefixDir,
            binDir,
            libDir,
            localDir,
            localSrcDir,
            homeDir,
            projectsDir,
            buildsCacheDir,
            tmpDir
        ).forEach { it.mkdirs() }
        ensureGfxHeader()
    }

    /**
     * Installs the zero-dependency header-only <roicpp/gfx.hpp> SDK under $PREFIX/include/roicpp/
     * so C++ programs can render 2D graphics and receive touch input inside GraphicsRunnerActivity.
     */
    fun ensureGfxHeader() {
        val headerFile = File(includeDir, "roicpp/gfx.hpp")
        runCatching {
            val content = RoiCppGfxSdk.HEADER_CPP17
            if (!headerFile.isFile || headerFile.readText() != content) {
                headerFile.parentFile?.mkdirs()
                headerFile.writeText(content)
                headerFile.setReadable(true, false)
            }
        }
    }

    fun buildEnvironment(extraEnv: Map<String, String> = emptyMap()): Map<String, String> {
        val localBin = File(localDir, "bin").absolutePath
        val localLib = File(localDir, "lib").absolutePath
        val pkgConfig = listOf(
            File(localDir, "lib/pkgconfig").absolutePath,
            File(libDir, "pkgconfig").absolutePath
        ).joinToString(":")

        val base = linkedMapOf(
            "PREFIX" to prefixDir.absolutePath,
            "HOME" to homeDir.absolutePath,
            "TMPDIR" to tmpDir.absolutePath,
            "PATH" to "${binDir.absolutePath}:$localBin:/system/bin:/system/xbin",
            "LD_LIBRARY_PATH" to "${libDir.absolutePath}:$localLib",
            "CMAKE_PREFIX_PATH" to localDir.absolutePath,
            "PKG_CONFIG_PATH" to pkgConfig,
            "TERM" to "xterm-256color",
            "COLORTERM" to "truecolor",
            "LANG" to "en_US.UTF-8",
            "ROICPP_PREFIX" to prefixDir.absolutePath
        )
        val gitExecPath = File(prefixDir, "libexec/git-core")
        if (gitExecPath.isDirectory) {
            base["GIT_EXEC_PATH"] = gitExecPath.absolutePath
        }
        val gitTemplateDir = File(prefixDir, "share/git-core/templates")
        if (gitTemplateDir.isDirectory) {
            base["GIT_TEMPLATE_DIR"] = gitTemplateDir.absolutePath
        }
        val caCert = File(prefixDir, "etc/tls/cert.pem")
        if (caCert.isFile) {
            base["SSL_CERT_FILE"] = caCert.absolutePath
            base["GIT_SSL_CAINFO"] = caCert.absolutePath
        }
        base.putAll(extraEnv)
        return base
    }
}
