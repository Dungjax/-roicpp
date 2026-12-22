package com.dungjax.roicpp.toolchain

import java.io.File

/**
 * Verifies that extracted toolchain archives actually contain usable executable binaries
 * rather than empty/placeholder directories before recording them as installed.
 */
object ToolchainPackageVerifier {

    private val requiredExecutablesByPackage: Map<String, List<String>> = mapOf(
        "core-clang" to listOf("bin/clang", "bin/clang++", "bin/make"),
        "cmake-ninja" to listOf("bin/cmake", "bin/ninja"),
        "git" to listOf("bin/git"),
        "clangd" to listOf("bin/clangd"),
        "lldb-dap" to listOf("bin/lldb-dap")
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
}
