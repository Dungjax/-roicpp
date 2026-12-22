package com.dungjax.roicpp.testrunner

import com.dungjax.roicpp.pty.MeasuredProcessResult

object OutputComparator {

    private val whitespaceRegex = Regex("""\s+""")

    fun normalizeLineEndings(text: String): String {
        return text.replace("\r\n", "\n").replace("\r", "\n")
    }

    fun tokenize(text: String): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        return trimmed.split(whitespaceRegex)
    }

    fun matches(expected: String, actual: String, mode: CompareMode): Boolean {
        return when (mode) {
            CompareMode.TOKEN -> tokenize(expected) == tokenize(actual)
            CompareMode.EXACT -> normalizeLineEndings(expected) == normalizeLineEndings(actual)
        }
    }

    /**
     * Generates a clean line-by-line diff suitable for displaying WA diagnostics.
     */
    fun buildDiff(expected: String, actual: String, maxLines: Int = 200): List<OutputDiffLine> {
        val expLines = normalizeLineEndings(expected).let {
            if (it.isEmpty()) emptyList() else it.split('\n')
        }
        val actLines = normalizeLineEndings(actual).let {
            if (it.isEmpty()) emptyList() else it.split('\n')
        }

        val count = maxOf(expLines.size, actLines.size).coerceAtMost(maxLines)
        val result = mutableListOf<OutputDiffLine>()
        for (i in 0 until count) {
            val e = expLines.getOrNull(i)
            val a = actLines.getOrNull(i)
            val lineNum = i + 1
            if (e == a && e != null) {
                result += OutputDiffLine(lineNum, OutputDiffKind.SAME, e)
            } else {
                if (e != null) result += OutputDiffLine(lineNum, OutputDiffKind.EXPECTED, e)
                if (a != null) result += OutputDiffLine(lineNum, OutputDiffKind.ACTUAL, a)
            }
        }
        return result
    }

    fun classifyVerdict(
        metrics: MeasuredProcessResult,
        config: JudgeConfig,
        expected: String,
        actual: String
    ): Pair<JudgeVerdict, String> {
        val memoryLimitKb = config.memoryLimitMb.coerceAtLeast(1).toLong() * 1024L
        return when {
            metrics.timedOut -> {
                JudgeVerdict.TLE to "Exceeded time limit (${config.timeLimitMs} ms)"
            }

            metrics.termSignal != 0 -> {
                val sigName = signalDescription(metrics.termSignal)
                if (metrics.isPhantomKilled) {
                    JudgeVerdict.RE to "Killed by SIGKILL (signal 9) — check Android 12+ Child Process Restrictions"
                } else {
                    JudgeVerdict.RE to "Terminated by $sigName (signal ${metrics.termSignal})"
                }
            }

            metrics.exitCode != 0 -> {
                JudgeVerdict.RE to "Exited with non-zero status ${metrics.exitCode}"
            }

            metrics.peakRssKb > memoryLimitKb -> {
                val usedMb = metrics.peakRssKb / 1024.0
                JudgeVerdict.MLE to "Peak RSS %.1f MB exceeded limit (%d MB)".format(
                    java.util.Locale.US,
                    usedMb,
                    config.memoryLimitMb
                )
            }

            matches(expected, actual, config.compareMode) -> {
                JudgeVerdict.AC to "Output matched (${config.compareMode.displayName})"
            }

            else -> {
                JudgeVerdict.WA to "Output mismatch (${config.compareMode.displayName})"
            }
        }
    }

    fun signalDescription(signal: Int): String = when (signal) {
        4 -> "SIGILL (Illegal instruction)"
        6 -> "SIGABRT (Aborted)"
        7 -> "SIGBUS (Bus error)"
        8 -> "SIGFPE (Floating-point exception / divide by zero)"
        9 -> "SIGKILL (Killed)"
        11 -> "SIGSEGV (Segmentation fault)"
        13 -> "SIGPIPE (Broken pipe)"
        15 -> "SIGTERM (Terminated)"
        24 -> "SIGXCPU (CPU limit exceeded)"
        else -> "Signal $signal"
    }
}
