package com.dungjax.roicpp.build

import com.dungjax.roicpp.core.common.IoDispatcher
import com.dungjax.roicpp.pty.NativePty
import com.dungjax.roicpp.toolchain.ToolchainPackageVerifier
import com.dungjax.roicpp.toolchain.ToolchainPaths
import com.dungjax.roicpp.workspace.BuildSystemKind
import com.dungjax.roicpp.workspace.CppBuildType
import com.dungjax.roicpp.workspace.ProjectConfigStore
import com.dungjax.roicpp.workspace.RoiCppProjectConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class BuildResult(
    val success: Boolean,
    val outputBinary: File?,
    val buildLog: String,
    val diagnostics: List<CompilerDiagnostic>,
    val durationMs: Long,
    val phantomProcessKilled: Boolean = false
)

@Singleton
class BuildEngine @Inject constructor(
    private val toolchainPaths: ToolchainPaths,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    suspend fun build(
        projectRoot: File,
        activeSourceFile: File?,
        config: RoiCppProjectConfig = ProjectConfigStore.load(projectRoot)
    ): BuildResult = withContext(ioDispatcher) {
        toolchainPaths.ensureBaseDirectories()
        ToolchainPackageVerifier.ensureClangConfigs(toolchainPaths.prefixDir)

        if (!toolchainPaths.clangppBinary.exists() || !toolchainPaths.clangppBinary.canExecute()) {
            return@withContext BuildResult(
                success = false,
                outputBinary = null,
                buildLog = buildString {
                    appendLine("[RoiCpp Build] Offline Clang/LLVM toolchain is not installed yet.")
                    appendLine("Expected compiler at: ${toolchainPaths.clangppBinary.absolutePath}")
                    appendLine("Open Toolchain Manager (top toolbar) to download the ARM64 core package or import a local .tar.zst/.tar.xz archive.")
                },
                diagnostics = emptyList(),
                durationMs = 0L
            )
        }

        val buildDir = ProjectConfigStore.resolveBuildDir(
            projectRoot = projectRoot,
            config = config,
            internalProjectsRoot = toolchainPaths.projectsDir,
            buildsCacheDir = toolchainPaths.buildsCacheDir
        )

        val effectiveSystem = ProjectConfigStore.detectEffectiveBuildSystem(projectRoot, config)
        when (effectiveSystem) {
            BuildSystemKind.CMAKE -> buildWithCmake(projectRoot, buildDir, config)
            BuildSystemKind.MAKEFILE -> buildWithMakefile(projectRoot, buildDir, config)
            BuildSystemKind.SINGLE_FILE, BuildSystemKind.AUTO ->
                buildSingleFile(projectRoot, buildDir, activeSourceFile, config)
        }
    }

    private fun buildSingleFile(
        projectRoot: File,
        buildDir: File,
        activeSourceFile: File?,
        config: RoiCppProjectConfig
    ): BuildResult {
        val source = activeSourceFile?.takeIf { it.exists() && isCppSource(it) }
            ?: File(projectRoot, "main.cpp").takeIf { it.exists() }
            ?: projectRoot.walkTopDown().firstOrNull { it.isFile && isCppSource(it) }
            ?: return BuildResult(
                success = false,
                outputBinary = null,
                buildLog = "[RoiCpp Build] No C/C++ source file found in ${projectRoot.name}.",
                diagnostics = emptyList(),
                durationMs = 0L
            )

        val outputBin = File(buildDir, config.activeTarget.ifBlank { "app" })
        val optFlag = if (config.buildType == CppBuildType.Release) "-O2" else "-O0"
        val debugFlags = if (config.buildType == CppBuildType.Debug) listOf("-g") else emptyList()

        val args = buildList {
            add(toolchainPaths.clangppBinary.absolutePath)
            add("-std=${config.cppStandard}")
            add(optFlag)
            addAll(debugFlags)
            addAll(config.compilerFlags)
            add(source.absolutePath)
            add("-Wl,-rpath,${toolchainPaths.libDir.absolutePath}")
            add("-o")
            add(outputBin.absolutePath)
        }

        writeSingleFileCompileCommands(buildDir, projectRoot, source, args)

        return runBuildCommand(
            command = toolchainPaths.clangppBinary.absolutePath,
            args = args,
            workingDir = projectRoot,
            buildDir = buildDir,
            expectedBinary = outputBin,
            extraEnv = config.env
        )
    }

    private fun buildWithCmake(
        projectRoot: File,
        buildDir: File,
        config: RoiCppProjectConfig
    ): BuildResult {
        if (!toolchainPaths.cmakeBinary.exists() || !toolchainPaths.ninjaBinary.exists()) {
            return BuildResult(
                success = false,
                outputBinary = null,
                buildLog = "[RoiCpp Build] CMakeLists.txt detected, but cmake/ninja package is not installed. Install 'cmake-ninja' in Toolchain Manager.",
                diagnostics = emptyList(),
                durationMs = 0L
            )
        }

        val configureArgs = buildList {
            add(toolchainPaths.cmakeBinary.absolutePath)
            add("-S"); add(projectRoot.absolutePath)
            add("-B"); add(buildDir.absolutePath)
            add("-G"); add("Ninja")
            add("-DCMAKE_C_COMPILER=${toolchainPaths.clangBinary.absolutePath}")
            add("-DCMAKE_CXX_COMPILER=${toolchainPaths.clangppBinary.absolutePath}")
            add("-DCMAKE_MAKE_PROGRAM=${toolchainPaths.ninjaBinary.absolutePath}")
            add("-DCMAKE_BUILD_TYPE=${config.buildType.name}")
            add("-DCMAKE_EXPORT_COMPILE_COMMANDS=ON")
            add("-DCMAKE_PREFIX_PATH=${toolchainPaths.localDir.absolutePath}")
            add("-DCMAKE_EXE_LINKER_FLAGS=-Wl,-rpath,${toolchainPaths.libDir.absolutePath}")
            add("-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-rpath,${toolchainPaths.libDir.absolutePath}")
            addAll(config.cmakeArgs)
        }

        val configResult = runBuildCommand(
            command = toolchainPaths.cmakeBinary.absolutePath,
            args = configureArgs,
            workingDir = projectRoot,
            buildDir = buildDir,
            expectedBinary = null,
            extraEnv = config.env
        )
        if (!configResult.success) return configResult

        val jobs = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val ninjaArgs = listOf(
            toolchainPaths.ninjaBinary.absolutePath,
            "-C", buildDir.absolutePath,
            "-j", jobs.toString()
        )
        val expectedBin = File(buildDir, config.activeTarget.ifBlank { "app" })
        val ninjaResult = runBuildCommand(
            command = toolchainPaths.ninjaBinary.absolutePath,
            args = ninjaArgs,
            workingDir = projectRoot,
            buildDir = buildDir,
            expectedBinary = expectedBin,
            extraEnv = config.env
        )

        return ninjaResult.copy(
            buildLog = configResult.buildLog + "\n" + ninjaResult.buildLog,
            durationMs = configResult.durationMs + ninjaResult.durationMs
        )
    }

    private fun buildWithMakefile(
        projectRoot: File,
        buildDir: File,
        config: RoiCppProjectConfig
    ): BuildResult {
        if (!toolchainPaths.makeBinary.exists()) {
            return BuildResult(
                success = false,
                outputBinary = null,
                buildLog = "[RoiCpp Build] Makefile detected, but 'make' is not installed in toolchain.",
                diagnostics = emptyList(),
                durationMs = 0L
            )
        }
        val jobs = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val makeArgs = listOf(
            toolchainPaths.makeBinary.absolutePath,
            "-j", jobs.toString()
        )
        val expectedBin = File(projectRoot, config.activeTarget.ifBlank { "app" })
        return runBuildCommand(
            command = toolchainPaths.makeBinary.absolutePath,
            args = makeArgs,
            workingDir = projectRoot,
            buildDir = buildDir,
            expectedBinary = expectedBin,
            extraEnv = config.env
        )
    }

    private fun runBuildCommand(
        command: String,
        args: List<String>,
        workingDir: File,
        buildDir: File,
        expectedBinary: File?,
        extraEnv: Map<String, String>
    ): BuildResult {
        val stdoutFile = File(toolchainPaths.tmpDir, "build-stdout-${System.nanoTime()}.log")
        val stderrFile = File(toolchainPaths.tmpDir, "build-stderr-${System.nanoTime()}.log")
        val env = toolchainPaths.buildEnvironment(extraEnv)

        return try {
            val metrics = NativePty.runMeasuredProcess(
                command = command,
                workingDirectory = workingDir,
                arguments = args,
                environment = env,
                stdoutFile = stdoutFile,
                stderrFile = stderrFile,
                timeoutMs = 120_000L
            )
            val stdout = if (stdoutFile.exists()) stdoutFile.readText() else ""
            val stderr = if (stderrFile.exists()) stderrFile.readText() else ""
            val combined = buildString {
                appendLine("$ ${args.joinToString(" ")}")
                if (stdout.isNotBlank()) appendLine(stdout.trimEnd())
                if (stderr.isNotBlank()) appendLine(stderr.trimEnd())
                if (metrics.isPhantomKilled) {
                    appendLine()
                    appendLine("[WARNING] Process terminated with SIGKILL (signal 9). On Android 12+, disable 'Child process restrictions' in Developer Options.")
                }
                appendLine("[Finished in ${metrics.wallTimeMs} ms | exit=${metrics.exitCode}]")
            }
            val diagnostics = DiagnosticParser.parse(stderr + "\n" + stdout, workingDir)
            val succeeded = metrics.exitCode == 0 && !metrics.timedOut && metrics.termSignal == 0
            if (succeeded && expectedBinary != null && expectedBinary.exists()) {
                expectedBinary.setExecutable(true, false)
            }
            BuildResult(
                success = succeeded,
                outputBinary = expectedBinary?.takeIf { succeeded && it.exists() },
                buildLog = combined,
                diagnostics = diagnostics,
                durationMs = metrics.wallTimeMs,
                phantomProcessKilled = metrics.isPhantomKilled
            )
        } finally {
            stdoutFile.delete()
            stderrFile.delete()
        }
    }

    private fun writeSingleFileCompileCommands(
        buildDir: File,
        projectRoot: File,
        sourceFile: File,
        args: List<String>
    ) {
        val escapedArgs = args.joinToString(", ") { "\"${it.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }
        val json = """
            [
              {
                "directory": "${projectRoot.absolutePath.replace("\\", "\\\\")}",
                "arguments": [$escapedArgs],
                "file": "${sourceFile.absolutePath.replace("\\", "\\\\")}"
              }
            ]
        """.trimIndent()
        runCatching { File(buildDir, "compile_commands.json").writeText(json) }
    }

    private fun isCppSource(file: File): Boolean {
        val ext = file.extension.lowercase()
        return ext in setOf("cpp", "cc", "cxx", "c")
    }
}
