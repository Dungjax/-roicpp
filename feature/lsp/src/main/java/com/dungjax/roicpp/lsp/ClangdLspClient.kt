package com.dungjax.roicpp.lsp

import com.dungjax.roicpp.core.common.IoDispatcher
import com.dungjax.roicpp.toolchain.ToolchainPaths
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedInputStream
import java.io.File
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

sealed interface LspServerState {
    data object Disabled : LspServerState
    data object NotInstalled : LspServerState
    data object Stopped : LspServerState
    data object Starting : LspServerState
    data object Ready : LspServerState
    data object Suspended : LspServerState
    data class Error(val message: String) : LspServerState
}

/**
 * Manages a single workspace-scoped `clangd` process using RoiCpp's Smart Mobile Profile
 * (`--pch-storage=disk`, `--malloc-trim`, `--limit-results=50`, `-j=2`) with automatic
 * idle suspension after 2 minutes in background to protect RAM on mobile devices.
 */
@Singleton
class ClangdLspClient @Inject constructor(
    private val toolchainPaths: ToolchainPaths,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val nextRequestId = AtomicInteger(1)
    private val pendingRequests = ConcurrentHashMap<Int, CompletableDeferred<JsonElement?>>()
    private val documentVersions = ConcurrentHashMap<String, Int>()
    private val openedDocuments = ConcurrentHashMap<String, String>() // path -> latest content

    private var process: Process? = null
    private var stdinStream: OutputStream? = null
    private var readerJob: Job? = null
    private var suspendTimerJob: Job? = null

    private var activeWorkspaceRoot: File? = null
    private var activeCompileCommandsDir: File? = null
    @Volatile
    private var enabled: Boolean = true

    private val _serverState = MutableStateFlow<LspServerState>(LspServerState.Stopped)
    val serverState: StateFlow<LspServerState> = _serverState.asStateFlow()

    private val _diagnosticsByFile = MutableStateFlow<Map<String, List<LspDiagnostic>>>(emptyMap())
    val diagnosticsByFile: StateFlow<Map<String, List<LspDiagnostic>>> = _diagnosticsByFile.asStateFlow()

    fun isClangdInstalled(): Boolean {
        return toolchainPaths.clangdBinary.exists() && toolchainPaths.clangdBinary.canExecute()
    }

    fun setEnabled(isEnabled: Boolean) {
        enabled = isEnabled
        if (!isEnabled) {
            stopInternal(LspServerState.Disabled)
        } else {
            val root = activeWorkspaceRoot
            val buildDir = activeCompileCommandsDir
            if (root != null && buildDir != null) {
                scope.launch { startForWorkspace(root, buildDir) }
            }
        }
    }

    suspend fun startForWorkspace(
        projectRoot: File,
        compileCommandsDir: File
    ): Boolean = withContext(ioDispatcher) {
        activeWorkspaceRoot = projectRoot
        activeCompileCommandsDir = compileCommandsDir
        suspendTimerJob?.cancel()

        if (!enabled) {
            _serverState.value = LspServerState.Disabled
            return@withContext false
        }
        if (!isClangdInstalled()) {
            _serverState.value = LspServerState.NotInstalled
            return@withContext false
        }

        stopInternal(LspServerState.Starting)
        toolchainPaths.ensureBaseDirectories()

        val cmd = buildMobileProfileCommand(toolchainPaths.clangdBinary, compileCommandsDir)
        val pb = ProcessBuilder(cmd).apply {
            directory(projectRoot)
            environment().putAll(toolchainPaths.buildEnvironment())
            redirectErrorStream(false)
        }

        val proc = try {
            pb.start()
        } catch (t: Throwable) {
            _serverState.value = LspServerState.Error("Failed to start clangd: ${t.message}")
            return@withContext false
        }

        process = proc
        stdinStream = proc.outputStream
        startReaderLoop(proc)

        val rootUri = LspUriUtils.fileToUri(projectRoot)
        val initParams = buildJsonObject {
            put("processId", android.os.Process.myPid())
            put("rootUri", rootUri)
            put("rootPath", projectRoot.absolutePath)
            putJsonObject("capabilities") {
                putJsonObject("textDocument") {
                    putJsonObject("synchronization") {
                        put("didSave", true)
                    }
                    putJsonObject("completion") {
                        putJsonObject("completionItem") {
                            put("snippetSupport", false)
                        }
                    }
                    putJsonObject("hover") {}
                    putJsonObject("definition") {}
                    putJsonObject("publishDiagnostics") {}
                }
            }
        }

        val initResponse = sendRequest("initialize", initParams, timeoutMs = 8_000L)
        if (initResponse == null) {
            stopInternal(LspServerState.Error("clangd initialize timed out"))
            return@withContext false
        }

        sendNotification("initialized", buildJsonObject {})
        _serverState.value = LspServerState.Ready

        // Replay previously opened documents after restart/resume
        openedDocuments.forEach { (path, content) ->
            val file = File(path)
            if (file.exists()) {
                didOpenInternal(file, content)
            }
        }
        true
    }

    fun onAppBackgrounded(idleDelayMs: Long = DEFAULT_BACKGROUND_SUSPEND_MS) {
        if (_serverState.value != LspServerState.Ready) return
        suspendTimerJob?.cancel()
        suspendTimerJob = scope.launch {
            delay(idleDelayMs)
            if (_serverState.value == LspServerState.Ready) {
                stopInternal(LspServerState.Suspended)
            }
        }
    }

    fun onAppForegrounded() {
        suspendTimerJob?.cancel()
        if (enabled && _serverState.value == LspServerState.Suspended) {
            val root = activeWorkspaceRoot ?: return
            val buildDir = activeCompileCommandsDir ?: return
            scope.launch { startForWorkspace(root, buildDir) }
        }
    }

    fun didOpen(file: File, content: String) {
        if (!isCppOrHeaderFile(file)) return
        openedDocuments[file.absolutePath] = content
        if (_serverState.value != LspServerState.Ready) return
        scope.launch { didOpenInternal(file, content) }
    }

    fun didChange(file: File, newContent: String) {
        if (!isCppOrHeaderFile(file)) return
        openedDocuments[file.absolutePath] = newContent
        if (_serverState.value != LspServerState.Ready) return
        scope.launch {
            val uri = LspUriUtils.fileToUri(file)
            val version = documentVersions.compute(uri) { _, prev -> (prev ?: 1) + 1 } ?: 2
            val params = buildJsonObject {
                putJsonObject("textDocument") {
                    put("uri", uri)
                    put("version", version)
                }
                put(
                    "contentChanges",
                    kotlinx.serialization.json.buildJsonArray {
                        add(buildJsonObject { put("text", newContent) })
                    }
                )
            }
            sendNotification("textDocument/didChange", params)
        }
    }

    fun didSave(file: File) {
        if (!isCppOrHeaderFile(file) || _serverState.value != LspServerState.Ready) return
        scope.launch {
            val params = buildJsonObject {
                putJsonObject("textDocument") {
                    put("uri", LspUriUtils.fileToUri(file))
                }
            }
            sendNotification("textDocument/didSave", params)
        }
    }

    fun didClose(file: File) {
        openedDocuments.remove(file.absolutePath)
        val uri = LspUriUtils.fileToUri(file)
        documentVersions.remove(uri)
        _diagnosticsByFile.update { it - file.absolutePath }
        if (_serverState.value != LspServerState.Ready) return
        scope.launch {
            val params = buildJsonObject {
                putJsonObject("textDocument") { put("uri", uri) }
            }
            sendNotification("textDocument/didClose", params)
        }
    }

    suspend fun requestCompletion(
        file: File,
        line0Based: Int,
        char0Based: Int
    ): List<LspCompletionItem> {
        if (!isCppOrHeaderFile(file) || _serverState.value != LspServerState.Ready) return emptyList()
        val params = textDocumentPositionParams(file, line0Based, char0Based)
        val result = sendRequest("textDocument/completion", params, timeoutMs = 2_500L)
        return LspMessageParser.parseCompletionResult(result)
    }

    suspend fun requestHover(
        file: File,
        line0Based: Int,
        char0Based: Int
    ): LspHoverResult? {
        if (!isCppOrHeaderFile(file) || _serverState.value != LspServerState.Ready) return null
        val params = textDocumentPositionParams(file, line0Based, char0Based)
        val result = sendRequest("textDocument/hover", params, timeoutMs = 2_500L)
        return LspMessageParser.parseHoverResult(result)
    }

    suspend fun requestDefinition(
        file: File,
        line0Based: Int,
        char0Based: Int
    ): LspLocation? {
        if (!isCppOrHeaderFile(file) || _serverState.value != LspServerState.Ready) return null
        val params = textDocumentPositionParams(file, line0Based, char0Based)
        val result = sendRequest("textDocument/definition", params, timeoutMs = 3_000L)
        return LspMessageParser.parseDefinitionResult(result)
    }

    fun stop() {
        stopInternal(LspServerState.Stopped)
    }

    private fun didOpenInternal(file: File, content: String) {
        val uri = LspUriUtils.fileToUri(file)
        documentVersions[uri] = 1
        val params = buildJsonObject {
            putJsonObject("textDocument") {
                put("uri", uri)
                put("languageId", if (file.extension.equals("c", ignoreCase = true)) "c" else "cpp")
                put("version", 1)
                put("text", content)
            }
        }
        sendNotification("textDocument/didOpen", params)
    }

    private fun textDocumentPositionParams(file: File, line0Based: Int, char0Based: Int): JsonObject {
        return buildJsonObject {
            putJsonObject("textDocument") {
                put("uri", LspUriUtils.fileToUri(file))
            }
            putJsonObject("position") {
                put("line", line0Based.coerceAtLeast(0))
                put("character", char0Based.coerceAtLeast(0))
            }
        }
    }

    private suspend fun sendRequest(
        method: String,
        params: JsonObject,
        timeoutMs: Long
    ): JsonElement? {
        val out = stdinStream ?: return null
        val id = nextRequestId.getAndIncrement()
        val deferred = CompletableDeferred<JsonElement?>()
        pendingRequests[id] = deferred

        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }.toString()

        try {
            JsonRpcFraming.writeMessage(out, payload)
        } catch (_: Throwable) {
            pendingRequests.remove(id)
            return null
        }

        val response = withTimeoutOrNull(timeoutMs) { deferred.await() }
        pendingRequests.remove(id)
        return response
    }

    private fun sendNotification(method: String, params: JsonObject) {
        val out = stdinStream ?: return
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", method)
            put("params", params)
        }.toString()
        runCatching { JsonRpcFraming.writeMessage(out, payload) }
    }

    private fun startReaderLoop(proc: Process) {
        readerJob?.cancel()
        readerJob = scope.launch {
            val buffered = BufferedInputStream(proc.inputStream, 64 * 1024)
            try {
                while (isActive) {
                    val raw = JsonRpcFraming.readMessage(buffered) ?: break
                    if (raw.isBlank()) continue
                    val msg = LspMessageParser.parseJsonObject(raw) ?: continue
                    val id = msg["id"]?.jsonPrimitive?.intOrNull
                    val method = msg["method"]?.jsonPrimitive?.contentOrNull

                    if (id != null && method == null) {
                        val deferred = pendingRequests.remove(id)
                        deferred?.complete(msg["result"])
                    } else if (method == "textDocument/publishDiagnostics") {
                        val params = msg["params"] as? JsonObject ?: continue
                        val (filePath, diags) = LspMessageParser.parsePublishDiagnostics(params)
                        if (filePath.isNotBlank()) {
                            _diagnosticsByFile.update { it + (filePath to diags) }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Process terminated or pipe closed
            } finally {
                pendingRequests.values.forEach { it.complete(null) }
                pendingRequests.clear()
            }
        }
    }

    private fun stopInternal(nextState: LspServerState) {
        suspendTimerJob?.cancel()
        val proc = process
        val out = stdinStream
        if (proc != null && out != null) {
            runCatching {
                val shutdown = buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("id", nextRequestId.getAndIncrement())
                    put("method", "shutdown")
                }.toString()
                JsonRpcFraming.writeMessage(out, shutdown)
                sendNotification("exit", buildJsonObject {})
            }
        }
        readerJob?.cancel()
        readerJob = null
        runCatching { proc?.destroy() }
        process = null
        stdinStream = null
        pendingRequests.values.forEach { it.complete(null) }
        pendingRequests.clear()
        documentVersions.clear()
        _diagnosticsByFile.value = emptyMap()
        _serverState.value = nextState
    }

    companion object {
        const val DEFAULT_BACKGROUND_SUSPEND_MS = 120_000L

        fun buildMobileProfileCommand(
            clangdBinary: File,
            compileCommandsDir: File
        ): List<String> = listOf(
            clangdBinary.absolutePath,
            "--compile-commands-dir=${compileCommandsDir.absolutePath}",
            "--background-index",
            "--limit-results=50",
            "--limit-references=100",
            "--pch-storage=disk",
            "--malloc-trim",
            "-j=2",
            "--header-insertion=iwyu",
            "--log=error"
        )

        fun isCppOrHeaderFile(file: File): Boolean {
            return file.extension.lowercase() in setOf("c", "cc", "cpp", "cxx", "h", "hh", "hpp", "hxx")
        }
    }
}
