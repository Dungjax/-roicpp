package com.dungjax.roicpp.toolchain

import java.io.File

/**
 * Verifies that extracted toolchain archives actually contain usable executable binaries
 * rather than empty/placeholder directories before recording them as installed, and ensures
 * Clang driver config files point --sysroot at the parent of PREFIX (files/) so Clang
 * resolves <sysroot>/usr/include/c++/v1 and <sysroot>/usr/lib correctly.
 */
object ToolchainPackageVerifier {

    private val requiredExecutablesByPackage: Map<String, List<String>> = mapOf(
        "core-clang" to listOf("bin/clang", "bin/clang++", "bin/make"),
        "cmake-ninja" to listOf("bin/cmake", "bin/ninja"),
        "git" to listOf("bin/git"),
        "clangd" to listOf("bin/clangd"),
        "lldb-dap" to listOf("bin/lldb-dap")
    )

    private val clangConfigNames: List<String> = listOf(
        "clang.cfg",
        "clang++.cfg",
        "clang-21.cfg",
        "cc.cfg",
        "c++.cfg",
        "gcc.cfg",
        "g++.cfg",
        "cpp.cfg"
    )

    fun requiredExecutablesFor(packageId: String): List<String> =
        requiredExecutablesByPackage[packageId].orEmpty()

    fun missingExecutables(packageId: String, prefixDir: File): List<String> {
        val required = requiredExecutablesFor(packageId)
        if (required.isEmpty()) return emptyList()
        return required.filter { relPath ->
            val file = File(prefixDir, relPath)
            !file.exists() || !file.canExecute()
        }
    }

    /**
     * Ensures Clang driver .cfg files exist and use --sysroot=<parent of prefixDir>
     * (e.g. /data/data/com.dungjax.roicpp/files instead of .../files/usr).
     * Automatically repairs existing toolchain-v1.0.1 installations in place.
     */
    fun ensureClangConfigs(prefixDir: File): Int {
        val binDir = File(prefixDir, "bin")
        val clangpp = File(binDir, "clang++")
        val clang = File(binDir, "clang")
        if (!clangpp.exists() && !clang.exists()) return 0

        val sysrootDir = prefixDir.parentFile ?: return 0
        val expected = buildString {
            appendLine("--sysroot=${sysrootDir.absolutePath}")
            appendLine("-B${binDir.absolutePath}")
        }

        var updated = 0
        for (name in clangConfigNames) {
            val cfg = File(binDir, name)
            val current = runCatching { if (cfg.isFile) cfg.readText() else null }.getOrNull()
            if (current != expected) {
                runCatching {
                    cfg.writeText(expected)
                    cfg.setReadable(true, false)
                    updated++
                }
            }
        }
        return updated
    }
}
