package com.dungjax.roicpp.build

import java.io.File

enum class DiagnosticSeverity {
    ERROR,
    WARNING,
    NOTE
}

data class CompilerDiagnostic(
    val filePath: String,
    val line: Int,
    val column: Int,
    val severity: DiagnosticSeverity,
    val message: String
)

object DiagnosticParser {
    // Matches standard Clang/GCC diagnostics:
    // path/to/main.cpp:12:5: error: expected ';' after expression
    // path/to/main.cpp:12:5: fatal error: 'foo.h' file not found
    // path/to/main.cpp:12: warning: unused variable 'x'
    private val clangDiagnosticRegex = Regex(
        """^(.+?):(\d+):(?:(\d+):)?\s+(fatal error|error|warning|note):\s+(.+)$"""
    )

    // Matches LLD linker errors:
    // ld.lld: error: undefined symbol: foo()
    private val lldErrorRegex = Regex(
        """^(?:ld\.lld|ld|clang\+\+|clang):\s+(error|warning):\s+(.+)$"""
    )

    fun parse(rawOutput: String, projectRoot: File? = null): List<CompilerDiagnostic> {
        val diagnostics = mutableListOf<CompilerDiagnostic>()
        rawOutput.lineSequence().forEach { rawLine ->
            val line = stripAnsi(rawLine).trim()
            if (line.isEmpty()) return@forEach

            val clangMatch = clangDiagnosticRegex.matchEntire(line)
            if (clangMatch != null) {
                val rawPath = clangMatch.groupValues[1]
                val lineNum = clangMatch.groupValues[2].toIntOrNull() ?: 1
                val colNum = clangMatch.groupValues[3].toIntOrNull() ?: 1
                val sevText = clangMatch.groupValues[4]
                val message = clangMatch.groupValues[5].trim()

                val resolvedPath = resolvePath(rawPath, projectRoot)
                val severity = when (sevText) {
                    "fatal error", "error" -> DiagnosticSeverity.ERROR
                    "warning" -> DiagnosticSeverity.WARNING
                    else -> DiagnosticSeverity.NOTE
                }
                diagnostics += CompilerDiagnostic(
                    filePath = resolvedPath,
                    line = lineNum,
                    column = colNum,
                    severity = severity,
                    message = message
                )
                return@forEach
            }

            val lldMatch = lldErrorRegex.matchEntire(line)
            if (lldMatch != null) {
                val severity = if (lldMatch.groupValues[1] == "warning") {
                    DiagnosticSeverity.WARNING
                } else {
                    DiagnosticSeverity.ERROR
                }
                diagnostics += CompilerDiagnostic(
                    filePath = projectRoot?.absolutePath ?: "",
                    line = 1,
                    column = 1,
                    severity = severity,
                    message = lldMatch.groupValues[2].trim()
                )
            }
        }
        return diagnostics
    }

    private fun resolvePath(rawPath: String, projectRoot: File?): String {
        val f = File(rawPath)
        return if (f.isAbsolute || projectRoot == null) {
            f.path
        } else {
            File(projectRoot, rawPath).canonicalPath
        }
    }

    private fun stripAnsi(input: String): String {
        return input.replace(Regex("""\u001B\[[0-9;]*[A-Za-z]"""), "")
    }
}
