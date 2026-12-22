package com.dungjax.roicpp.terminal

import com.dungjax.roicpp.core.common.IoDispatcher
import com.dungjax.roicpp.pty.NativePty
import com.dungjax.roicpp.pty.PtyProcess
import com.dungjax.roicpp.toolchain.ToolchainPaths
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class TerminalTabKind(val title: String) {
    RUN("Run"),
    SHELL("Shell")
}

data class TerminalSessionState(
    val kind: TerminalTabKind,
    val output: String = "",
    val isRunning: Boolean = false,
    val lastExitCode: Int? = null
)

@Singleton
class TerminalSessionManager @Inject constructor(
    private val toolchainPaths: ToolchainPaths,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val buffers = mapOf(
        TerminalTabKind.RUN to TerminalAnsiBuffer(),
        TerminalTabKind.SHELL to TerminalAnsiBuffer()
    )
    private val processes = mutableMapOf<TerminalTabKind, PtyProcess>()
    private val readerJobs = mutableMapOf<TerminalTabKind, Job>()

    private val _sessions = MutableStateFlow(
        mapOf(
            TerminalTabKind.RUN to TerminalSessionState(TerminalTabKind.RUN),
            TerminalTabKind.SHELL to TerminalSessionState(TerminalTabKind.SHELL)
        )
    )
    val sessions: StateFlow<Map<TerminalTabKind, TerminalSessionState>> = _sessions.asStateFlow()

    fun runBinary(
        binary: File,
        workingDir: File,
        args: List<String> = emptyList(),
        extraEnv: Map<String, String> = emptyMap()
    ) {
        val argv = listOf(binary.absolutePath) + args
        startSession(
            kind = TerminalTabKind.RUN,
            command = binary.absolutePath,
            workingDir = workingDir,
            argv = argv,
            extraEnv = extraEnv,
            banner = "[Run] ${binary.name} ${args.joinToString(" ")}\n"
        )
    }

    fun startCustomCommandInRunTab(
        commandArgs: List<String>,
        workingDir: File,
        extraEnv: Map<String, String> = emptyMap()
    ) {
        val cmd = commandArgs.firstOrNull() ?: return
        startSession(
            kind = TerminalTabKind.RUN,
            command = cmd,
            workingDir = workingDir,
            argv = commandArgs,
            extraEnv = extraEnv,
            banner = "[Debug PTY] ${commandArgs.joinToString(" ")}\n"
        )
    }

    fun appendExternalOutput(kind: TerminalTabKind, chunk: String) {
        val buffer = buffers[kind] ?: return
        buffer.append(chunk)
        updateSession(kind) { it.copy(output = buffer.snapshotText()) }
    }

    fun startInteractiveShell(workingDir: File) {
        if (processes[TerminalTabKind.SHELL] != null &&
            _sessions.value[TerminalTabKind.SHELL]?.isRunning == true
        ) {
            return
        }
        val shell = toolchainPaths.resolveShellBinary()
        startSession(
            kind = TerminalTabKind.SHELL,
            command = shell.absolutePath,
            workingDir = workingDir,
            argv = listOf(shell.absolutePath, "-i"),
            extraEnv = emptyMap(),
            banner = "[RoiCpp Shell] ${shell.absolutePath} (cwd: ${workingDir.name})\n"
        )
    }

    fun sendInput(kind: TerminalTabKind, text: String) {
        val process = processes[kind] ?: return
        scope.launch {
            runCatching {
                process.outputStream.write(text.toByteArray(Charsets.UTF_8))
                process.outputStream.flush()
            }
        }
    }

    fun sendInterrupt(kind: TerminalTabKind) {
        val process = processes[kind] ?: return
        runCatching {
            process.outputStream.write(byteArrayOf(3)) // ETX / Ctrl+C
            process.outputStream.flush()
            process.sendInterrupt()
        }
    }

    fun killSession(kind: TerminalTabKind) {
        processes[kind]?.let { proc ->
            runCatching { proc.kill() }
            runCatching { proc.close() }
        }
        processes.remove(kind)
        readerJobs.remove(kind)?.cancel()
        updateSession(kind) { it.copy(isRunning = false) }
    }

    fun clearOutput(kind: TerminalTabKind) {
        buffers[kind]?.clear()
        updateSession(kind) { it.copy(output = "") }
    }

    private fun startSession(
        kind: TerminalTabKind,
        command: String,
        workingDir: File,
        argv: List<String>,
        extraEnv: Map<String, String>,
        banner: String
    ) {
        killSession(kind)
        toolchainPaths.ensureBaseDirectories()

        val buffer = buffers.getValue(kind)
        buffer.clear()
        buffer.append(banner)
        updateSession(kind) {
            it.copy(output = buffer.snapshotText(), isRunning = true, lastExitCode = null)
        }

        val job = scope.launch {
            val env = toolchainPaths.buildEnvironment(extraEnv)
            val proc = try {
                NativePty.startPtyProcess(
                    command = command,
                    workingDirectory = workingDir,
                    arguments = argv,
                    environment = env,
                    rows = 30,
                    cols = 90
                )
            } catch (t: Throwable) {
                buffer.append("\n[Error] Failed to launch process: ${t.message}\n")
                updateSession(kind) {
                    it.copy(output = buffer.snapshotText(), isRunning = false, lastExitCode = -1)
                }
                return@launch
            }

            processes[kind] = proc

            val readBuffer = ByteArray(4096)
            try {
                while (isActive) {
                    val count = proc.inputStream.read(readBuffer)
                    if (count <= 0) break
                    val chunk = String(readBuffer, 0, count, Charsets.UTF_8)
                    buffer.append(chunk)
                    updateSession(kind) { it.copy(output = buffer.snapshotText()) }
                }
            } catch (_: Throwable) {
                // Stream closed when PTY exits
            }

            val exitCode = runCatching { proc.waitFor() }.getOrDefault(-1)
            runCatching { proc.close() }
            if (processes[kind] === proc) {
                processes.remove(kind)
            }

            val suffix = if (exitCode == -9) {
                "\n[Process killed by SIGKILL (signal 9) — check Android 12+ Child Process Restrictions]\n"
            } else {
                "\n[Process exited with code $exitCode]\n"
            }
            buffer.append(suffix)
            updateSession(kind) {
                it.copy(
                    output = buffer.snapshotText(),
                    isRunning = false,
                    lastExitCode = exitCode
                )
            }
        }
        readerJobs[kind] = job
    }

    private fun updateSession(
        kind: TerminalTabKind,
        transform: (TerminalSessionState) -> TerminalSessionState
    ) {
        _sessions.update { current ->
            val prev = current[kind] ?: TerminalSessionState(kind)
            current + (kind to transform(prev))
        }
    }
}
