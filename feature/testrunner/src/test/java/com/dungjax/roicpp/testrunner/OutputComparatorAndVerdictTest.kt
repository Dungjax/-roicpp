package com.dungjax.roicpp.testrunner

import com.dungjax.roicpp.pty.MeasuredProcessResult
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OutputComparatorAndVerdictTest {

    @Test
    fun tokenModeIgnoresWhitespaceAndCrlfDifferences() {
        val expected = "1 2 3\n4 5\n"
        val actual = "  1   2\t3\r\n\r\n4 5   "

        assertThat(OutputComparator.matches(expected, actual, CompareMode.TOKEN)).isTrue()
        assertThat(OutputComparator.matches(expected, "1 2 4 5", CompareMode.TOKEN)).isFalse()
    }

    @Test
    fun exactModeNormalizesCrlfOnly() {
        assertThat(OutputComparator.matches("hello\nworld", "hello\r\nworld", CompareMode.EXACT)).isTrue()
        assertThat(OutputComparator.matches("hello\nworld", "hello\nworld ", CompareMode.EXACT)).isFalse()
    }

    @Test
    fun buildDiffIdentifiesSameExpectedAndActualLines() {
        val diff = OutputComparator.buildDiff("a\nb\nc", "a\nB\nc")
        assertThat(diff).containsExactly(
            OutputDiffLine(1, OutputDiffKind.SAME, "a"),
            OutputDiffLine(2, OutputDiffKind.EXPECTED, "b"),
            OutputDiffLine(2, OutputDiffKind.ACTUAL, "B"),
            OutputDiffLine(3, OutputDiffKind.SAME, "c")
        ).inOrder()
    }

    @Test
    fun classifiesAllJudgeVerdictsAccurately() {
        val cfg = JudgeConfig(timeLimitMs = 2000L, memoryLimitMb = 128, compareMode = CompareMode.TOKEN)

        val acMetrics = MeasuredProcessResult(0, 0, wallTimeMs = 15, cpuTimeMs = 10, peakRssKb = 4096, timedOut = false)
        assertThat(OutputComparator.classifyVerdict(acMetrics, cfg, "42\n", "42 ").first).isEqualTo(JudgeVerdict.AC)
        assertThat(OutputComparator.classifyVerdict(acMetrics, cfg, "42\n", "43\n").first).isEqualTo(JudgeVerdict.WA)

        val tleMetrics = MeasuredProcessResult(-1, 9, wallTimeMs = 2005, cpuTimeMs = 1990, peakRssKb = 2048, timedOut = true)
        assertThat(OutputComparator.classifyVerdict(tleMetrics, cfg, "1", "1").first).isEqualTo(JudgeVerdict.TLE)

        val mleMetrics = MeasuredProcessResult(0, 0, wallTimeMs = 80, cpuTimeMs = 70, peakRssKb = 200 * 1024L, timedOut = false)
        val (mleVerdict, mleMsg) = OutputComparator.classifyVerdict(mleMetrics, cfg, "1", "1")
        assertThat(mleVerdict).isEqualTo(JudgeVerdict.MLE)
        assertThat(mleMsg).contains("exceeded limit")

        val segvMetrics = MeasuredProcessResult(-1, 11, wallTimeMs = 5, cpuTimeMs = 2, peakRssKb = 1024, timedOut = false)
        val (reVerdict, reMsg) = OutputComparator.classifyVerdict(segvMetrics, cfg, "1", "")
        assertThat(reVerdict).isEqualTo(JudgeVerdict.RE)
        assertThat(reMsg).contains("SIGSEGV")

        val nonZeroMetrics = MeasuredProcessResult(1, 0, wallTimeMs = 5, cpuTimeMs = 2, peakRssKb = 1024, timedOut = false)
        assertThat(OutputComparator.classifyVerdict(nonZeroMetrics, cfg, "1", "1").first).isEqualTo(JudgeVerdict.RE)

        val phantomKill = MeasuredProcessResult(-1, 9, wallTimeMs = 100, cpuTimeMs = 50, peakRssKb = 1024, timedOut = false)
        val (pkVerdict, pkMsg) = OutputComparator.classifyVerdict(phantomKill, cfg, "1", "")
        assertThat(pkVerdict).isEqualTo(JudgeVerdict.RE)
        assertThat(pkMsg).contains("SIGKILL")
    }
}
