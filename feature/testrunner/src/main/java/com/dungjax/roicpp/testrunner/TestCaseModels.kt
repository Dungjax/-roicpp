package com.dungjax.roicpp.testrunner

import kotlinx.serialization.Serializable
import java.io.File

@Serializable
enum class CompareMode(val displayName: String, val description: String) {
    TOKEN("Token-based", "Ignores extra whitespace, trailing spaces, and blank lines"),
    EXACT("Exact match", "Matches exact characters (normalizing CRLF to LF)")
}

@Serializable
data class JudgeConfig(
    val timeLimitMs: Long = 2_000L,
    val memoryLimitMb: Int = 256,
    val compareMode: CompareMode = CompareMode.TOKEN
)

data class TestCaseItem(
    val id: String,
    val name: String,
    val input: String,
    val expectedOutput: String,
    val inputFile: File,
    val expectedFile: File
)

enum class JudgeVerdict(val badge: String, val fullLabel: String) {
    PENDING("--", "Not run"),
    RUNNING("...", "Running"),
    AC("AC", "Accepted"),
    WA("WA", "Wrong Answer"),
    TLE("TLE", "Time Limit Exceeded"),
    MLE("MLE", "Memory Limit Exceeded"),
    RE("RE", "Runtime Error"),
    CE("CE", "Compilation Error")
}

enum class OutputDiffKind {
    SAME,
    EXPECTED,
    ACTUAL
}

data class OutputDiffLine(
    val lineNumber: Int,
    val kind: OutputDiffKind,
    val text: String
)

data class TestCaseResult(
    val testId: String,
    val testName: String,
    val verdict: JudgeVerdict,
    val wallTimeMs: Long = 0L,
    val cpuTimeMs: Long = 0L,
    val peakRssKb: Long = 0L,
    val exitCode: Int = 0,
    val termSignal: Int = 0,
    val actualOutput: String = "",
    val stderrOutput: String = "",
    val diffLines: List<OutputDiffLine> = emptyList(),
    val message: String = ""
) {
    val peakMemoryMb: Double
        get() = peakRssKb / 1024.0
}

data class JudgeSuiteSummary(
    val total: Int = 0,
    val passed: Int = 0,
    val maxWallTimeMs: Long = 0L,
    val maxCpuTimeMs: Long = 0L,
    val peakRssKb: Long = 0L,
    val compileErrorLog: String? = null
)
