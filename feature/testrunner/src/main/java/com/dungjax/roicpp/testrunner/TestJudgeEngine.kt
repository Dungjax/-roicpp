package com.dungjax.roicpp.testrunner

import com.dungjax.roicpp.build.BuildEngine
import com.dungjax.roicpp.core.common.IoDispatcher
import com.dungjax.roicpp.pty.NativePty
import com.dungjax.roicpp.toolchain.ToolchainPaths
import com.dungjax.roicpp.workspace.ProjectConfigStore
import com.dungjax.roicpp.workspace.RoiCppProjectConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class JudgeRunOutcome(
    val results: Map<String, TestCaseResult>,
    val summary: JudgeSuiteSummary
)

@Singleton
class TestJudgeEngine @Inject constructor(
    private val buildEngine: BuildEngine,
    private val toolchainPaths: ToolchainPaths,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    /**
     * Compiles the project once, then executes each [TestCaseItem] with file-redirected
     * stdin/stdout/stderr via `NativePty.runMeasuredProcess` (measuring wall time, CPU time,
     * and peak RSS memory using `wait4(2)`).
     *
     * Note: On Android ARM64, `RLIMIT_AS` limits virtual address reservations (including
     * Bionic/libc++ shared mappings and allocator arenas) and causes false startup crashes.
     * Therefore we pass `memoryLimitKb = 0L` to `setrlimit` and enforce MLE accurately via
     * `ru_maxrss` peak resident memory in [OutputComparator.classifyVerdict].
     */
    suspend fun runSuite(
        projectRoot: File,
        activeSourceFile: File?,
        config: RoiCppProjectConfig = ProjectConfigStore.load(projectRoot),
        cases: List<TestCaseItem>,
        judgeConfig: JudgeConfig,
        onProgress: (testId: String, result: TestCaseResult) -> Unit = { _, _ -> }
    ): JudgeRunOutcome = withContext(ioDispatcher) {
        if (cases.isEmpty()) {
            return@withContext JudgeRunOutcome(emptyMap(), JudgeSuiteSummary())
        }

        val buildResult = buildEngine.build(
            projectRoot = projectRoot,
            activeSourceFile = activeSourceFile,
            config = config
        )

        val binary = buildResult.outputBinary
        if (!buildResult.success || binary == null || !binary.exists()) {
            val ceMap = linkedMapOf<String, TestCaseResult>()
            cases.forEach { tc ->
                val ce = TestCaseResult(
                    testId = tc.id,
                    testName = tc.name,
                    verdict = JudgeVerdict.CE,
                    stderrOutput = buildResult.buildLog,
                    message = "Compilation failed"
                )
                ceMap[tc.id] = ce
                onProgress(tc.id, ce)
            }
            return@withContext JudgeRunOutcome(
                results = ceMap,
                summary = JudgeSuiteSummary(
                    total = cases.size,
                    passed = 0,
                    compileErrorLog = buildResult.buildLog
                )
            )
        }

        toolchainPaths.ensureBaseDirectories()
        val env = toolchainPaths.buildEnvironment(config.env)
        val results = linkedMapOf<String, TestCaseResult>()
        var passedCount = 0
        var maxWall = 0L
        var maxCpu = 0L
        var maxRss = 0L

        for (tc in cases) {
            onProgress(
                tc.id,
                TestCaseResult(testId = tc.id, testName = tc.name, verdict = JudgeVerdict.RUNNING)
            )

            val stdoutFile = File(toolchainPaths.tmpDir, "judge-out-${tc.id}-${System.nanoTime()}.txt")
            val stderrFile = File(toolchainPaths.tmpDir, "judge-err-${tc.id}-${System.nanoTime()}.txt")

            val result = try {
                val metrics = NativePty.runMeasuredProcess(
                    command = binary.absolutePath,
                    workingDirectory = projectRoot,
                    arguments = listOf(binary.absolutePath) + config.runArgs,
                    environment = env,
                    stdinFile = tc.inputFile,
                    stdoutFile = stdoutFile,
                    stderrFile = stderrFile,
                    timeoutMs = judgeConfig.timeLimitMs.coerceAtLeast(100L),
                    memoryLimitKb = 0L // Enforce MLE via peak RSS (ru_maxrss) rather than RLIMIT_AS
                )

                val actualRaw = if (stdoutFile.exists()) stdoutFile.readText() else ""
                val stderrRaw = if (stderrFile.exists()) stderrFile.readText() else ""

                val (verdict, message) = OutputComparator.classifyVerdict(
                    metrics = metrics,
                    config = judgeConfig,
                    expected = tc.expectedOutput,
                    actual = actualRaw
                )

                val diffLines = if (verdict == JudgeVerdict.WA) {
                    OutputComparator.buildDiff(tc.expectedOutput, actualRaw)
                } else {
                    emptyList()
                }

                TestCaseResult(
                    testId = tc.id,
                    testName = tc.name,
                    verdict = verdict,
                    wallTimeMs = metrics.wallTimeMs,
                    cpuTimeMs = metrics.cpuTimeMs,
                    peakRssKb = metrics.peakRssKb,
                    exitCode = metrics.exitCode,
                    termSignal = metrics.termSignal,
                    actualOutput = truncatePreview(actualRaw),
                    stderrOutput = truncatePreview(stderrRaw),
                    diffLines = diffLines,
                    message = message
                )
            } catch (t: Throwable) {
                TestCaseResult(
                    testId = tc.id,
                    testName = tc.name,
                    verdict = JudgeVerdict.RE,
                    message = "Failed to execute binary: ${t.message}"
                )
            } finally {
                stdoutFile.delete()
                stderrFile.delete()
            }

            results[tc.id] = result
            if (result.verdict == JudgeVerdict.AC) passedCount++
            maxWall = maxOf(maxWall, result.wallTimeMs)
            maxCpu = maxOf(maxCpu, result.cpuTimeMs)
            maxRss = maxOf(maxRss, result.peakRssKb)
            onProgress(tc.id, result)
        }

        JudgeRunOutcome(
            results = results,
            summary = JudgeSuiteSummary(
                total = cases.size,
                passed = passedCount,
                maxWallTimeMs = maxWall,
                maxCpuTimeMs = maxCpu,
                peakRssKb = maxRss
            )
        )
    }

    private fun truncatePreview(text: String, maxChars: Int = 64 * 1024): String {
        return if (text.length <= maxChars) text
        else text.take(maxChars) + "\n... [truncated ${text.length - maxChars} chars]"
    }
}
