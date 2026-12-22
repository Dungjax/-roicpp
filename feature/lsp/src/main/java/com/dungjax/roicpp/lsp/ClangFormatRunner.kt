package com.dungjax.roicpp.lsp

import com.dungjax.roicpp.core.common.IoDispatcher
import com.dungjax.roicpp.pty.NativePty
import com.dungjax.roicpp.toolchain.ToolchainPaths
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class FormatResult(
    val success: Boolean,
    val formattedCode: String? = null,
    val message: String = ""
)

@Singleton
class ClangFormatRunner @Inject constructor(
    private val toolchainPaths: ToolchainPaths,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    fun isInstalled(): Boolean {
        return toolchainPaths.clangFormatBinary.exists() && toolchainPaths.clangFormatBinary.canExecute()
    }

    suspend fun formatCode(
        projectRoot: File,
        sourceFile: File,
        code: String,
        fallbackStyle: String = "Google"
    ): FormatResult = withContext(ioDispatcher) {
        if (!isInstalled()) {
            return@withContext FormatResult(
                success = false,
                message = "clang-format is not installed. Install the 'clangd' or 'core-clang' package in Package Manager."
            )
        }

        toolchainPaths.ensureBaseDirectories()
        val stdinFile = File(toolchainPaths.tmpDir, "fmt-in-${System.nanoTime()}.cpp")
        val stdoutFile = File(toolchainPaths.tmpDir, "fmt-out-${System.nanoTime()}.cpp")
        val stderrFile = File(toolchainPaths.tmpDir, "fmt-err-${System.nanoTime()}.log")

        try {
            stdinFile.writeText(code)
            val args = buildFormatArgs(
                clangFormatBinary = toolchainPaths.clangFormatBinary,
                sourceFile = sourceFile,
                fallbackStyle = fallbackStyle
            )
            val metrics = NativePty.runMeasuredProcess(
                command = toolchainPaths.clangFormatBinary.absolutePath,
                workingDirectory = projectRoot,
                arguments = args,
                environment = toolchainPaths.buildEnvironment(),
                stdinFile = stdinFile,
                stdoutFile = stdoutFile,
                stderrFile = stderrFile,
                timeoutMs = 15_000L
            )

            if (metrics.exitCode == 0 && stdoutFile.exists()) {
                FormatResult(
                    success = true,
                    formattedCode = stdoutFile.readText(),
                    message = "Formatted ${sourceFile.name} (${metrics.wallTimeMs} ms)"
                )
            } else {
                val err = if (stderrFile.exists()) stderrFile.readText().trim() else "clang-format exited with ${metrics.exitCode}"
                FormatResult(success = false, message = err)
            }
        } finally {
            stdinFile.delete()
            stdoutFile.delete()
            stderrFile.delete()
        }
    }

    companion object {
        val SUPPORTED_STYLES = listOf("Google", "LLVM", "Chromium", "Mozilla", "WebKit", "Microsoft")

        fun buildFormatArgs(
            clangFormatBinary: File,
            sourceFile: File,
            fallbackStyle: String
        ): List<String> = listOf(
            clangFormatBinary.absolutePath,
            "--assume-filename=${sourceFile.absolutePath}",
            "--style=file",
            "--fallback-style=$fallbackStyle"
        )
    }
}
