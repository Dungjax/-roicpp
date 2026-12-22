package com.dungjax.roicpp.lsp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URI

data class LspPosition(
    val line: Int,      // 0-based
    val character: Int  // 0-based
)

data class LspRange(
    val start: LspPosition,
    val end: LspPosition
)

enum class LspDiagnosticSeverity {
    ERROR,
    WARNING,
    INFORMATION,
    HINT
}

data class LspDiagnostic(
    val filePath: String,
    val range: LspRange,
    val severity: LspDiagnosticSeverity,
    val message: String,
    val source: String = "clangd"
)

data class LspCompletionItem(
    val label: String,
    val detail: String = "",
    val insertText: String = label,
    val kind: Int = 1
)

data class LspHoverResult(
    val contents: String,
    val range: LspRange? = null
)

data class LspLocation(
    val filePath: String,
    val line: Int,      // 1-based for IDE jump convenience
    val column: Int     // 1-based for IDE jump convenience
)

object LspUriUtils {
    fun fileToUri(file: File): String {
        return file.canonicalFile.toURI().toString()
    }

    fun uriToFilePath(uriString: String): String {
        return runCatching {
            File(URI(uriString)).absolutePath
        }.getOrElse {
            uriString.removePrefix("file://")
        }
    }
}

object LspMessageParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseJsonObject(raw: String): JsonObject? {
        return runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    fun parsePublishDiagnostics(params: JsonObject): Pair<String, List<LspDiagnostic>> {
        val uri = params["uri"]?.jsonPrimitive?.contentOrNull ?: return "" to emptyList()
        val filePath = LspUriUtils.uriToFilePath(uri)
        val diagArray = params["diagnostics"]?.jsonArray ?: return filePath to emptyList()

        val items = diagArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val range = parseRange(obj["range"] as? JsonObject) ?: return@mapNotNull null
            val severityCode = obj["severity"]?.jsonPrimitive?.intOrNull ?: 1
            val severity = when (severityCode) {
                1 -> LspDiagnosticSeverity.ERROR
                2 -> LspDiagnosticSeverity.WARNING
                3 -> LspDiagnosticSeverity.INFORMATION
                else -> LspDiagnosticSeverity.HINT
            }
            val message = obj["message"]?.jsonPrimitive?.contentOrNull ?: ""
            val source = obj["source"]?.jsonPrimitive?.contentOrNull ?: "clangd"
            LspDiagnostic(
                filePath = filePath,
                range = range,
                severity = severity,
                message = message,
                source = source
            )
        }
        return filePath to items
    }

    fun parseCompletionResult(result: JsonElement?): List<LspCompletionItem> {
        if (result == null) return emptyList()
        val itemsArray: JsonArray = when (result) {
            is JsonArray -> result
            is JsonObject -> result["items"] as? JsonArray ?: return emptyList()
            else -> return emptyList()
        }

        return itemsArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val label = obj["label"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val detail = obj["detail"]?.jsonPrimitive?.contentOrNull ?: ""
            val insertText = obj["insertText"]?.jsonPrimitive?.contentOrNull
                ?: (obj["textEdit"] as? JsonObject)?.get("newText")?.jsonPrimitive?.contentOrNull
                ?: label
            val kind = obj["kind"]?.jsonPrimitive?.intOrNull ?: 1
            LspCompletionItem(
                label = label,
                detail = detail,
                insertText = insertText,
                kind = kind
            )
        }
    }

    fun parseHoverResult(result: JsonElement?): LspHoverResult? {
        val obj = result as? JsonObject ?: return null
        val contentsElem = obj["contents"] ?: return null
        val text = extractHoverMarkdown(contentsElem).trim()
        if (text.isEmpty()) return null
        return LspHoverResult(
            contents = text,
            range = parseRange(obj["range"] as? JsonObject)
        )
    }

    fun parseDefinitionResult(result: JsonElement?): LspLocation? {
        val locationObj: JsonObject = when (result) {
            is JsonArray -> result.firstOrNull() as? JsonObject ?: return null
            is JsonObject -> result
            else -> return null
        }

        // Supports both Location ({uri, range}) and LocationLink ({targetUri, targetSelectionRange})
        val uri = locationObj["uri"]?.jsonPrimitive?.contentOrNull
            ?: locationObj["targetUri"]?.jsonPrimitive?.contentOrNull
            ?: return null
        val rangeObj = (locationObj["range"] as? JsonObject)
            ?: (locationObj["targetSelectionRange"] as? JsonObject)
            ?: (locationObj["targetRange"] as? JsonObject)
            ?: return null
        val range = parseRange(rangeObj) ?: return null

        return LspLocation(
            filePath = LspUriUtils.uriToFilePath(uri),
            line = range.start.line + 1,
            column = range.start.character + 1
        )
    }

    private fun parseRange(obj: JsonObject?): LspRange? {
        if (obj == null) return null
        val startObj = obj["start"] as? JsonObject ?: return null
        val endObj = obj["end"] as? JsonObject ?: return null
        val sLine = startObj["line"]?.jsonPrimitive?.intOrNull ?: return null
        val sChar = startObj["character"]?.jsonPrimitive?.intOrNull ?: 0
        val eLine = endObj["line"]?.jsonPrimitive?.intOrNull ?: sLine
        val eChar = endObj["character"]?.jsonPrimitive?.intOrNull ?: sChar
        return LspRange(
            start = LspPosition(sLine, sChar),
            end = LspPosition(eLine, eChar)
        )
    }

    private fun extractHoverMarkdown(elem: JsonElement): String {
        return when (elem) {
            is JsonPrimitive -> elem.contentOrNull ?: ""
            is JsonObject -> elem["value"]?.jsonPrimitive?.contentOrNull ?: ""
            is JsonArray -> elem.joinToString("\n\n") { extractHoverMarkdown(it) }
            else -> ""
        }
    }
}
