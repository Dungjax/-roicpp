package com.dungjax.roicpp.debugger

import com.dungjax.roicpp.core.common.IoDispatcher
import com.dungjax.roicpp.lsp.JsonRpcFraming
import com.dungjax.roicpp.toolchain.ToolchainPaths
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.File
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

data class RunInTerminalLaunchRequest(
    val commandArgs: List<String>,
    val workingDir: File,
    val env: Map<String, String>
)

/**
 * Debug Adapter Protocol (DAP) client driving ARM64 `lldb-dap` over stdio.
 * Supports:
 * - Interactive PTY mode (`runInTerminal` reverse request + live stdout/stderr streaming)
 * - Test Case `.in` stdin redirection (`stdio: [inFile, null, null]`)
 * - Conditional breakpoints, stepping (continue/pause/over/into/out)
 * - Call stack, expandable variables tree, watch expressions, and debug console evaluate.
 */
@Singleton
class LldbDapClient @Inject constructor(
    private val toolchainPaths: ToolchainPaths,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val nextSeq = AtomicInteger(1)
    private val pendingResponses = ConcurrentHashMap<Int, CompletableDeferred<JsonObject?>>()

    private var dapProcess: Process? = null
    private var dapStdin: OutputStream? = null
    private var readerJob: Job? = null
    private var stderrJob: Job? = null

    private var onRunInTerminal: ((RunInTerminalLaunchRequest) -> Unit)? = null
    private var onOutputCallback: ((category: String, text: String) -> Unit)? = null
    private var onBreakpointVerified: ((filePath: String, line: Int, verified: Boolean) -> Unit)? = null

    private val _sessionState = MutableStateFlow(DebugSessionState())
    val sessionState: StateFlow<DebugSessionState> = _sessionState.asStateFlow()

    fun isLldbDapInstalled(): Boolean {
        return toolchainPaths.lldbDapBinary.exists() && toolchainPaths.lldbDapBinary.canExecute()
    }

    fun attachHostCallbacks(
        onRunInTerminal: (RunInTerminalLaunchRequest) -> Unit,
        onOutput: (category: String, text: String) -> Unit,
        onBreakpointVerified: (filePath: String, line: Int, verified: Boolean) -> Unit
    ) {
        this.onRunInTerminal = onRunInTerminal
        this.onOutputCallback = onOutput
        this.onBreakpointVerified = onBreakpointVerified
    }

    suspend fun startDebugSession(
        programBinary: File,
        workingDir: File,
        programArgs: List<String>,
        extraEnv: Map<String, String>,
        breakpoints: Map<String, List<BreakpointSpec>>,
        watchExpressions: List<String>,
        ioMode: DebugIoMode
    ): Boolean = withContext(ioDispatcher) {
        if (!isLldbDapInstalled()) {
            _sessionState.value = DebugSessionState(
                lifecycle = DebugLifecycle.NOT_INSTALLED,
                errorMessage = "lldb-dap is not installed. Install the 'lldb-dap' package in Package Manager.",
                watchEntries = watchExpressions.map { WatchEntry(it) }
            )
            return@withContext false
        }

        stopSessionInternal(resetToIdle = false)
        _sessionState.value = DebugSessionState(
            lifecycle = DebugLifecycle.STARTING,
            watchEntries = watchExpressions.map { WatchEntry(it) },
            consoleLines = listOf(
                DebugConsoleLine(
                    "system",
                    "Launching lldb-dap for ${programBinary.name} (${describeIoMode(ioMode)})..."
                )
            )
        )

        val env = toolchainPaths.buildEnvironment(extraEnv)
        val pb = ProcessBuilder(toolchainPaths.lldbDapBinary.absolutePath).apply {
            directory(workingDir)
            environment().putAll(env)
            redirectErrorStream(false)
        }

        val proc = try {
            pb.start()
        } catch (t: Throwable) {
            _sessionState.update {
                it.copy(
                    lifecycle = DebugLifecycle.ERROR,
                    errorMessage = "Failed to start lldb-dap: ${t.message}"
                )
            }
            return@withContext false
        }

        dapProcess = proc
        dapStdin = proc.outputStream
        startReaderLoop(proc)
        startStderrLoop(proc)

        val initResp = sendRequest("initialize", DapProtocol.buildInitializeArgs(), timeoutMs = 8_000L)
        if (initResp == null || initResp["success"]?.jsonPrimitive?.booleanOrNull == false) {
            stopSessionInternal(resetToIdle = false)
            _sessionState.update {
                it.copy(
                    lifecycle = DebugLifecycle.ERROR,
                    errorMessage = initResp?.get("message")?.jsonPrimitive?.contentOrNull
                        ?: "lldb-dap initialize timed out"
                )
            }
            return@withContext false
        }

        // Launch debuggee (lldb-dap responds after configurationDone on some versions, so fire launch with short wait)
        val launchArgs = DapProtocol.buildLaunchArgs(
            program = programBinary,
            workingDir = workingDir,
            programArgs = programArgs,
            env = env,
            ioMode = ioMode
        )
        val launchDeferred = enqueueRequest("launch", launchArgs)

        // Sync initial breakpoints for all files that have enabled breakpoints
        breakpoints.forEach { (filePath, bpList) ->
            if (bpList.isNotEmpty()) {
                syncBreakpoints(filePath, bpList)
            }
        }

        sendRequest("configurationDone", buildJsonObject {}, timeoutMs = 5_000L)
        val launchResp = withTimeoutOrNull(8_000L) { launchDeferred.await() }
        if (launchResp != null && launchResp["success"]?.jsonPrimitive?.booleanOrNull == false) {
            val msg = launchResp["message"]?.jsonPrimitive?.contentOrNull ?: "Launch failed"
            stopSessionInternal(resetToIdle = false)
            _sessionState.update {
                it.copy(lifecycle = DebugLifecycle.ERROR, errorMessage = msg)
            }
            return@withContext false
        }

        _sessionState.update {
            if (it.lifecycle == DebugLifecycle.STARTING) {
                it.copy(lifecycle = DebugLifecycle.RUNNING)
            } else it
        }
        true
    }

    suspend fun syncBreakpoints(filePath: String, breakpoints: List<BreakpointSpec>) {
        if (dapStdin == null) return
        val args = DapProtocol.buildSetBreakpointsArgs(filePath, breakpoints)
        val resp = sendRequest("setBreakpoints", args, timeoutMs = 4_000L)
        val body = resp?.get("body") as? JsonObject
        DapProtocol.parseVerifiedBreakpoints(body).forEach { (line, verified) ->
            onBreakpointVerified?.invoke(filePath, line, verified)
        }
    }

    fun continueExecution() {
        val threadId = _sessionState.value.activeThreadId ?: 1
        scope.launch {
            val resp = sendRequest("continue", buildJsonObject { put("threadId", threadId) })
            if (resp != null && resp["success"]?.jsonPrimitive?.booleanOrNull != false) {
                _sessionState.update {
                    it.copy(lifecycle = DebugLifecycle.RUNNING, stopReason = null, activeLine = null)
                }
            }
        }
    }

    fun pauseExecution() {
        val threadId = _sessionState.value.activeThreadId ?: 1
        scope.launch {
            sendRequest("pause", buildJsonObject { put("threadId", threadId) })
        }
    }

    fun stepOver() {
        val threadId = _sessionState.value.activeThreadId ?: 1
        scope.launch {
            sendRequest("next", buildJsonObject { put("threadId", threadId) })
        }
    }

    fun stepIn() {
        val threadId = _sessionState.value.activeThreadId ?: 1
        scope.launch {
            sendRequest("stepIn", buildJsonObject { put("threadId", threadId) })
        }
    }

    fun stepOut() {
        val threadId = _sessionState.value.activeThreadId ?: 1
        scope.launch {
            sendRequest("stepOut", buildJsonObject { put("threadId", threadId) })
        }
    }

    fun selectStackFrame(frame: DebugStackFrame) {
        scope.launch {
            _sessionState.update {
                it.copy(
                    activeFrameId = frame.id,
                    activeFilePath = frame.filePath,
                    activeLine = frame.line
                )
            }
            loadScopesAndVariables(frame.id)
            refreshWatchExpressions()
        }
    }

    fun toggleVariableExpanded(variable: DebugVariable) {
        if (!variable.hasChildren) return
        val ref = variable.variablesReference
        val alreadyExpanded = ref in _sessionState.value.expandedVariableRefs
        if (alreadyExpanded) {
            _sessionState.update { it.copy(expandedVariableRefs = it.expandedVariableRefs - ref) }
            return
        }
        scope.launch {
            _sessionState.update { it.copy(expandedVariableRefs = it.expandedVariableRefs + ref) }
            if (ref !in _sessionState.value.variablesByRef) {
                val resp = sendRequest("variables", buildJsonObject { put("variablesReference", ref) })
                val children = DapProtocol.parseVariables(resp?.get("body") as? JsonObject)
                _sessionState.update { it.copy(variablesByRef = it.variablesByRef + (ref to children)) }
            }
        }
    }

    fun addWatchExpression(expression: String) {
        val expr = expression.trim()
        if (expr.isEmpty()) return
        if (_sessionState.value.watchEntries.any { it.expression == expr }) return
        _sessionState.update { it.copy(watchEntries = it.watchEntries + WatchEntry(expr)) }
        if (_sessionState.value.lifecycle == DebugLifecycle.PAUSED) {
            scope.launch { refreshWatchExpressions() }
        }
    }

    fun removeWatchExpression(expression: String) {
        _sessionState.update {
            it.copy(watchEntries = it.watchEntries.filterNot { w -> w.expression == expression })
        }
    }

    fun evaluateInConsole(expression: String) {
        val expr = expression.trim()
        if (expr.isEmpty()) return
        appendConsole("console", "> $expr")
        scope.launch {
            val frameId = _sessionState.value.activeFrameId
            val args = buildJsonObject {
                put("expression", expr)
                put("context", "repl")
                if (frameId != null) put("frameId", frameId)
            }
            val resp = sendRequest("evaluate", args, timeoutMs = 4_000L)
            val ok = resp?.get("success")?.jsonPrimitive?.booleanOrNull != false
            val (result, type) = DapProtocol.parseEvaluate(
                body = resp?.get("body") as? JsonObject,
                fallbackError = resp?.get("message")?.jsonPrimitive?.contentOrNull
            )
            val line = if (ok && type.isNotBlank()) "$result ($type)" else result
            appendConsole(if (ok) "stdout" else "stderr", line)
        }
    }

    fun stopSession() {
        stopSessionInternal(resetToIdle = true)
    }

    private suspend fun refreshStoppedState(threadId: Int, reason: String?) {
        val framesResp = sendRequest(
            "stackTrace",
            buildJsonObject {
                put("threadId", threadId)
                put("startFrame", 0)
                put("levels", 30)
            }
        )
        val frames = DapProtocol.parseStackFrames(framesResp?.get("body") as? JsonObject)
        val topFrame = frames.firstOrNull()

        _sessionState.update {
            it.copy(
                lifecycle = DebugLifecycle.PAUSED,
                stopReason = reason,
                activeThreadId = threadId,
                activeFrameId = topFrame?.id,
                activeFilePath = topFrame?.filePath,
                activeLine = topFrame?.line,
                stackFrames = frames,
                scopes = emptyList(),
                variablesByRef = emptyMap(),
                expandedVariableRefs = emptySet()
            )
        }

        if (topFrame != null) {
            loadScopesAndVariables(topFrame.id)
        }
        refreshWatchExpressions()
    }

    private suspend fun loadScopesAndVariables(frameId: Int) {
        val scopesResp = sendRequest("scopes", buildJsonObject { put("frameId", frameId) })
        val scopes = DapProtocol.parseScopes(scopesResp?.get("body") as? JsonObject)
        val varsMap = mutableMapOf<Int, List<DebugVariable>>()
        for (scopeItem in scopes.filterNot { it.expensive }.take(3)) {
            val varsResp = sendRequest(
                "variables",
                buildJsonObject { put("variablesReference", scopeItem.variablesReference) }
            )
            varsMap[scopeItem.variablesReference] =
                DapProtocol.parseVariables(varsResp?.get("body") as? JsonObject)
        }
        _sessionState.update {
            it.copy(scopes = scopes, variablesByRef = varsMap)
        }
    }

    private suspend fun refreshWatchExpressions() {
        val currentWatches = _sessionState.value.watchEntries
        if (currentWatches.isEmpty()) return
        val frameId = _sessionState.value.activeFrameId
        val updated = currentWatches.map { watch ->
            val args = buildJsonObject {
                put("expression", watch.expression)
                put("context", "watch")
                if (frameId != null) put("frameId", frameId)
            }
            val resp = sendRequest("evaluate", args, timeoutMs = 3_000L)
            val ok = resp?.get("success")?.jsonPrimitive?.booleanOrNull != false
            val (resText, typeText) = DapProtocol.parseEvaluate(
                body = resp?.get("body") as? JsonObject,
                fallbackError = resp?.get("message")?.jsonPrimitive?.contentOrNull
            )
            WatchEntry(
                expression = watch.expression,
                result = resText,
                type = typeText,
                isError = !ok
            )
        }
        _sessionState.update { it.copy(watchEntries = updated) }
    }

    private fun enqueueRequest(command: String, arguments: JsonObject?): CompletableDeferred<JsonObject?> {
        val seq = nextSeq.getAndIncrement()
        val deferred = CompletableDeferred<JsonObject?>()
        val out = dapStdin
        if (out == null) {
            deferred.complete(null)
            return deferred
        }
        pendingResponses[seq] = deferred
        val payload = DapProtocol.buildRequest(seq, command, arguments)
        try {
            JsonRpcFraming.writeMessage(out, payload)
        } catch (_: Throwable) {
            pendingResponses.remove(seq)
            deferred.complete(null)
        }
        return deferred
    }

    private suspend fun sendRequest(
        command: String,
        arguments: JsonObject? = null,
        timeoutMs: Long = 5_000L
    ): JsonObject? {
        val deferred = enqueueRequest(command, arguments)
        val result = withTimeoutOrNull(timeoutMs) { deferred.await() }
        if (result == null) {
            pendingResponses.entries.removeIf { it.value === deferred }
        }
        return result
    }

    private fun handleReverseRequest(requestSeq: Int, command: String, args: JsonObject?) {
        val out = dapStdin ?: return
        if (command == "runInTerminal") {
            val parsed = DapProtocol.parseRunInTerminalCommand(args)
            if (parsed != null) {
                val (cmdArgs, cwdPath, envMap) = parsed
                val workingDir = cwdPath?.let { File(it) } ?: toolchainPaths.projectsDir
                onRunInTerminal?.invoke(
                    RunInTerminalLaunchRequest(cmdArgs, workingDir, envMap)
                )
                appendConsole("system", "Attached program I/O to integrated PTY Terminal (Run tab).")
                val response = DapProtocol.buildResponse(
                    seq = nextSeq.getAndIncrement(),
                    requestSeq = requestSeq,
                    command = command,
                    success = true,
                    body = buildJsonObject {}
                )
                runCatching { JsonRpcFraming.writeMessage(out, response) }
            } else {
                val response = DapProtocol.buildResponse(
                    seq = nextSeq.getAndIncrement(),
                    requestSeq = requestSeq,
                    command = command,
                    success = false,
                    message = "Invalid runInTerminal args"
                )
                runCatching { JsonRpcFraming.writeMessage(out, response) }
            }
        }
    }

    private fun startReaderLoop(proc: Process) {
        readerJob?.cancel()
        readerJob = scope.launch {
            val buffered = BufferedInputStream(proc.inputStream, 64 * 1024)
            try {
                while (isActive) {
                    val raw = JsonRpcFraming.readMessage(buffered) ?: break
                    if (raw.isBlank()) continue
                    val msg = DapProtocol.parseJsonObject(raw) ?: continue
                    val type = msg["type"]?.jsonPrimitive?.contentOrNull

                    when (type) {
                        "response" -> {
                            val reqSeq = msg["request_seq"]?.jsonPrimitive?.intOrNull ?: continue
                            pendingResponses.remove(reqSeq)?.complete(msg)
                        }

                        "request" -> {
                            val seq = msg["seq"]?.jsonPrimitive?.intOrNull ?: continue
                            val command = msg["command"]?.jsonPrimitive?.contentOrNull ?: continue
                            handleReverseRequest(seq, command, msg["arguments"] as? JsonObject)
                        }

                        "event" -> {
                            val eventName = msg["event"]?.jsonPrimitive?.contentOrNull ?: continue
                            val body = msg["body"] as? JsonObject
                            handleEvent(eventName, body)
                        }
                    }
                }
            } catch (_: Throwable) {
                // Stream closed
            } finally {
                pendingResponses.values.forEach { it.complete(null) }
                pendingResponses.clear()
                _sessionState.update {
                    if (it.lifecycle == DebugLifecycle.RUNNING || it.lifecycle == DebugLifecycle.PAUSED || it.lifecycle == DebugLifecycle.STARTING) {
                        it.copy(lifecycle = DebugLifecycle.TERMINATED, activeLine = null)
                    } else it
                }
            }
        }
    }

    private fun startStderrLoop(proc: Process) {
        stderrJob?.cancel()
        stderrJob = scope.launch {
            val reader = proc.errorStream.bufferedReader()
            runCatching {
                while (isActive) {
                    val line = reader.readLine() ?: break
                    if (line.isNotBlank()) appendConsole("stderr", line)
                }
            }
        }
    }

    private fun handleEvent(eventName: String, body: JsonObject?) {
        when (eventName) {
            "stopped" -> {
                val reason = body?.get("reason")?.jsonPrimitive?.contentOrNull ?: "stopped"
                val threadId = body?.get("threadId")?.jsonPrimitive?.intOrNull ?: 1
                appendConsole("system", "Paused ($reason) on thread $threadId")
                scope.launch { refreshStoppedState(threadId, reason) }
            }

            "continued" -> {
                _sessionState.update {
                    it.copy(lifecycle = DebugLifecycle.RUNNING, stopReason = null, activeLine = null)
                }
            }

            "output" -> {
                val category = body?.get("category")?.jsonPrimitive?.contentOrNull ?: "stdout"
                val output = body?.get("output")?.jsonPrimitive?.contentOrNull ?: return
                appendConsole(category, output.trimEnd('\n'))
                if (category == "stdout" || category == "stderr") {
                    onOutputCallback?.invoke(category, output)
                }
            }

            "exited" -> {
                val code = body?.get("exitCode")?.jsonPrimitive?.intOrNull ?: 0
                appendConsole("system", "Target exited with code $code")
            }

            "terminated" -> {
                appendConsole("system", "Debug session terminated.")
                _sessionState.update {
                    it.copy(lifecycle = DebugLifecycle.TERMINATED, activeLine = null, stopReason = null)
                }
            }
        }
    }

    private fun appendConsole(category: String, text: String) {
        _sessionState.update { state ->
            val updated = (state.consoleLines + DebugConsoleLine(category, text)).takeLast(400)
            state.copy(consoleLines = updated)
        }
    }

    private fun stopSessionInternal(resetToIdle: Boolean) {
        val proc = dapProcess
        val out = dapStdin
        if (proc != null && out != null) {
            runCatching {
                val req = DapProtocol.buildRequest(
                    seq = nextSeq.getAndIncrement(),
                    command = "disconnect",
                    arguments = buildJsonObject { put("terminateDebuggee", true) }
                )
                JsonRpcFraming.writeMessage(out, req)
            }
        }
        readerJob?.cancel()
        stderrJob?.cancel()
        readerJob = null
        stderrJob = null
        runCatching { proc?.destroy() }
        dapProcess = null
        dapStdin = null
        pendingResponses.values.forEach { it.complete(null) }
        pendingResponses.clear()
        if (resetToIdle) {
            _sessionState.update {
                DebugSessionState(
                    lifecycle = DebugLifecycle.IDLE,
                    watchEntries = it.watchEntries.map { w -> WatchEntry(w.expression) }
                )
            }
        }
    }

    private fun describeIoMode(mode: DebugIoMode): String = when (mode) {
        DebugIoMode.InteractivePty -> "Interactive PTY"
        is DebugIoMode.TestCaseInput -> "stdin: ${mode.inputFile.name}"
    }
}
