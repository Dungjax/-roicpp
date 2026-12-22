package com.dungjax.roicpp.debugger

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File

data class BreakpointSpec(
    val filePath: String,
    val line: Int, // 1-based
    val condition: String = "",
    val enabled: Boolean = true,
    val verified: Boolean = true
) {
    val isConditional: Boolean get() = condition.isNotBlank()
}

data class DebugStackFrame(
    val id: Int,
    val name: String,
    val filePath: String?,
    val line: Int, // 1-based
    val column: Int = 1
)

data class DebugScope(
    val name: String,
    val variablesReference: Int,
    val expensive: Boolean = false
)

data class DebugVariable(
    val name: String,
    val value: String,
    val type: String = "",
    val variablesReference: Int = 0
) {
    val hasChildren: Boolean get() = variablesReference > 0
}

data class WatchEntry(
    val expression: String,
    val result: String = "<not evaluated>",
    val type: String = "",
    val isError: Boolean = false
)

data class DebugConsoleLine(
    val category: String, // "stdout", "stderr", "console", "system"
    val text: String
)

sealed interface DebugIoMode {
    data object InteractivePty : DebugIoMode
    data class TestCaseInput(val testId: String, val inputFile: File) : DebugIoMode
}

enum class DebugLifecycle {
    IDLE,
    NOT_INSTALLED,
    STARTING,
    RUNNING,
    PAUSED,
    TERMINATED,
    ERROR
}

data class DebugSessionState(
    val lifecycle: DebugLifecycle = DebugLifecycle.IDLE,
    val stopReason: String? = null,
    val activeThreadId: Int? = null,
    val activeFrameId: Int? = null,
    val activeFilePath: String? = null,
    val activeLine: Int? = null, // 1-based
    val stackFrames: List<DebugStackFrame> = emptyList(),
    val scopes: List<DebugScope> = emptyList(),
    val variablesByRef: Map<Int, List<DebugVariable>> = emptyMap(),
    val expandedVariableRefs: Set<Int> = emptySet(),
    val watchEntries: List<WatchEntry> = emptyList(),
    val consoleLines: List<DebugConsoleLine> = emptyList(),
    val errorMessage: String? = null
)

object DapProtocol {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseJsonObject(raw: String): JsonObject? {
        return runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    fun buildInitializeArgs(): JsonObject = buildJsonObject {
        put("clientID", "roicpp")
        put("clientName", "RoiCpp Android IDE")
        put("adapterID", "lldb-dap")
        put("linesStartAt1", true)
        put("columnsStartAt1", true)
        put("pathFormat", "path")
        put("supportsRunInTerminalRequest", true)
        put("supportsVariableType", true)
    }

    fun buildLaunchArgs(
        program: File,
        workingDir: File,
        programArgs: List<String>,
        env: Map<String, String>,
        ioMode: DebugIoMode
    ): JsonObject = buildJsonObject {
        put("program", program.absolutePath)
        put("cwd", workingDir.absolutePath)
        putJsonArray("args") {
            programArgs.forEach { add(it) }
        }
        putJsonArray("env") {
            env.forEach { (k, v) -> add("$k=$v") }
        }
        put("stopOnEntry", false)
        when (ioMode) {
            DebugIoMode.InteractivePty -> {
                put("console", "integratedTerminal")
            }

            is DebugIoMode.TestCaseInput -> {
                // Redirect stdin from the selected .roicpp/tests/<target>/<id>.in file
                putJsonArray("stdio") {
                    add(ioMode.inputFile.absolutePath)
                    add(JsonNull)
                    add(JsonNull)
                }
            }
        }
    }

    fun buildSetBreakpointsArgs(
        filePath: String,
        breakpoints: List<BreakpointSpec>
    ): JsonObject = buildJsonObject {
        putJsonObject("source") {
            put("path", filePath)
            put("name", File(filePath).name)
        }
        putJsonArray("breakpoints") {
            breakpoints.filter { it.enabled }.forEach { bp ->
                addJsonObject {
                    put("line", bp.line)
                    if (bp.condition.isNotBlank()) {
                        put("condition", bp.condition.trim())
                    }
                }
            }
        }
    }

    fun parseThreads(body: JsonObject?): List<Pair<Int, String>> {
        val threads = body?.get("threads") as? JsonArray ?: return emptyList()
        return threads.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "Thread $id"
            id to name
        }
    }

    fun parseStackFrames(body: JsonObject?): List<DebugStackFrame> {
        val frames = body?.get("stackFrames") as? JsonArray ?: return emptyList()
        return frames.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "<frame>"
            val sourceObj = obj["source"] as? JsonObject
            val path = sourceObj?.get("path")?.jsonPrimitive?.contentOrNull
            val line = obj["line"]?.jsonPrimitive?.intOrNull ?: 1
            val col = obj["column"]?.jsonPrimitive?.intOrNull ?: 1
            DebugStackFrame(id = id, name = name, filePath = path, line = line, column = col)
        }
    }

    fun parseScopes(body: JsonObject?): List<DebugScope> {
        val scopes = body?.get("scopes") as? JsonArray ?: return emptyList()
        return scopes.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "Locals"
            val ref = obj["variablesReference"]?.jsonPrimitive?.intOrNull ?: 0
            val expensive = obj["expensive"]?.jsonPrimitive?.booleanOrNull ?: false
            DebugScope(name = name, variablesReference = ref, expensive = expensive)
        }
    }

    fun parseVariables(body: JsonObject?): List<DebugVariable> {
        val vars = body?.get("variables") as? JsonArray ?: return emptyList()
        return vars.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val value = obj["value"]?.jsonPrimitive?.contentOrNull ?: ""
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: ""
            val ref = obj["variablesReference"]?.jsonPrimitive?.intOrNull ?: 0
            DebugVariable(name = name, value = value, type = type, variablesReference = ref)
        }
    }

    fun parseVerifiedBreakpoints(body: JsonObject?): List<Pair<Int, Boolean>> {
        val bps = body?.get("breakpoints") as? JsonArray ?: return emptyList()
        return bps.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val line = obj["line"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val verified = obj["verified"]?.jsonPrimitive?.booleanOrNull ?: false
            line to verified
        }
    }

    fun parseEvaluate(body: JsonObject?, fallbackError: String? = null): Pair<String, String> {
        if (body == null) {
            return (fallbackError ?: "<error>") to ""
        }
        val result = body["result"]?.jsonPrimitive?.contentOrNull ?: "<no result>"
        val type = body["type"]?.jsonPrimitive?.contentOrNull ?: ""
        return result to type
    }

    fun parseRunInTerminalCommand(args: JsonObject?): Triple<List<String>, String?, Map<String, String>>? {
        val rawArgs = args?.get("args") as? JsonArray ?: return null
        val cmdList = rawArgs.mapNotNull { it.jsonPrimitive.contentOrNull }
        if (cmdList.isEmpty()) return null
        val cwd = args["cwd"]?.jsonPrimitive?.contentOrNull
        val envMap = (args["env"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
            val str = (v as JsonElement).jsonPrimitive.contentOrNull
            if (str != null) k to str else null
        }?.toMap().orEmpty()
        return Triple(cmdList, cwd, envMap)
    }

    fun buildResponse(
        seq: Int,
        requestSeq: Int,
        command: String,
        success: Boolean,
        body: JsonObject = buildJsonObject {},
        message: String? = null
    ): String = buildJsonObject {
        put("seq", seq)
        put("type", "response")
        put("request_seq", requestSeq)
        put("success", success)
        put("command", command)
        if (!message.isNullOrBlank()) put("message", message)
        put("body", body)
    }.toString()

    fun buildRequest(
        seq: Int,
        command: String,
        arguments: JsonObject? = null
    ): String = buildJsonObject {
        put("seq", seq)
        put("type", "request")
        put("command", command)
        if (arguments != null) put("arguments", arguments)
    }.toString()
}
