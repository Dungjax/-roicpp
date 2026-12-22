package com.dungjax.roicpp.editor

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticDetail
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticsContainer
import io.github.rosemoe.sora.widget.CodeEditor
import java.io.File

data class EditorJumpRequest(
    val filePath: String,
    val line: Int,
    val column: Int,
    val nonce: Long = System.nanoTime()
)

data class EditorDiagnosticMarker(
    val startLine0: Int,
    val startCol0: Int,
    val endLine0: Int,
    val endCol0: Int,
    val isError: Boolean,
    val message: String
)

data class EditorCursorPosition(
    val line0Based: Int,
    val col0Based: Int
)

class CppEditorController {
    internal var editorRef: CodeEditor? = null

    fun insertText(text: String) {
        editorRef?.insertText(text, text.length)
    }

    fun undo() {
        editorRef?.undo()
    }

    fun redo() {
        editorRef?.redo()
    }

    fun replaceFullText(newText: String) {
        val editor = editorRef ?: return
        val line = editor.cursor.leftLine
        val col = editor.cursor.leftColumn
        editor.setText(newText)
        val safeLine = line.coerceIn(0, (editor.text.lineCount - 1).coerceAtLeast(0))
        val safeCol = col.coerceIn(0, editor.text.getColumnCount(safeLine).coerceAtLeast(0))
        editor.setSelection(safeLine, safeCol)
    }

    fun currentCursor(): EditorCursorPosition {
        val editor = editorRef ?: return EditorCursorPosition(0, 0)
        return EditorCursorPosition(
            line0Based = editor.cursor.leftLine,
            col0Based = editor.cursor.leftColumn
        )
    }

    fun jumpTo(line1Based: Int, column1Based: Int) {
        val editor = editorRef ?: return
        val maxLine = (editor.text.lineCount - 1).coerceAtLeast(0)
        val targetLine = (line1Based - 1).coerceIn(0, maxLine)
        val maxCol = editor.text.getColumnCount(targetLine).coerceAtLeast(0)
        val targetCol = (column1Based - 1).coerceIn(0, maxCol)
        editor.setSelection(targetLine, targetCol, true)
    }

    fun currentText(): String = editorRef?.text?.toString() ?: ""
}

@Composable
fun CppCodeEditor(
    file: File,
    content: String,
    theme: CppEditorTheme,
    fontSizeSp: Float,
    wordWrap: Boolean,
    diagnostics: List<EditorDiagnosticMarker>,
    jumpRequest: EditorJumpRequest?,
    controller: CppEditorController,
    lspCompletionProvider: ((file: File, line0: Int, col0: Int) -> List<EditorCompletionCandidate>)? = null,
    onContentChanged: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val activePathHolder = remember { arrayOf("") }
    val activeFileRef = remember { arrayOf(file) }
    val suppressEvents = remember { booleanArrayOf(false) }
    activeFileRef[0] = file

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            CodeEditor(ctx).apply {
                typefaceText = Typeface.MONOSPACE
                typefaceLineNumber = Typeface.MONOSPACE
                isLineNumberEnabled = true
                setPinLineNumber(true)
                setEditorLanguage(
                    CppLanguage { line0, col0 ->
                        lspCompletionProvider?.invoke(activeFileRef[0], line0, col0).orEmpty()
                    }
                )
                colorScheme = CppColorSchemeFactory.create(theme)
                setTextSize(fontSizeSp)
                isWordwrap = wordWrap
                suppressEvents[0] = true
                setText(content)
                suppressEvents[0] = false
                activePathHolder[0] = file.absolutePath

                subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
                    if (!suppressEvents[0]) {
                        onContentChanged(text.toString())
                    }
                }
                controller.editorRef = this
            }
        },
        update = { editor ->
            controller.editorRef = editor
            editor.colorScheme = CppColorSchemeFactory.create(theme)
            editor.setTextSize(fontSizeSp)
            editor.isWordwrap = wordWrap

            if (activePathHolder[0] != file.absolutePath) {
                suppressEvents[0] = true
                editor.setText(content)
                suppressEvents[0] = false
                activePathHolder[0] = file.absolutePath
            }

            applyDiagnosticsToEditor(editor, diagnostics)
        }
    )

    LaunchedEffect(jumpRequest?.nonce) {
        if (jumpRequest != null && jumpRequest.filePath == file.absolutePath) {
            controller.jumpTo(jumpRequest.line, jumpRequest.column)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.editorRef?.release()
            controller.editorRef = null
        }
    }
}

private fun applyDiagnosticsToEditor(
    editor: CodeEditor,
    markers: List<EditorDiagnosticMarker>
) {
    val container = DiagnosticsContainer()
    val content = editor.text
    val lineCount = content.lineCount
    if (lineCount > 0 && markers.isNotEmpty()) {
        val indexer = content.indexer
        markers.forEachIndexed { idx, marker ->
            val sLine = marker.startLine0.coerceIn(0, lineCount - 1)
            val sCol = marker.startCol0.coerceIn(0, content.getColumnCount(sLine).coerceAtLeast(0))
            val eLine = marker.endLine0.coerceIn(sLine, lineCount - 1)
            val eCol = marker.endCol0.coerceIn(0, content.getColumnCount(eLine).coerceAtLeast(0))

            val startIndex = indexer.getCharIndex(sLine, sCol)
            val rawEndIndex = indexer.getCharIndex(eLine, eCol)
            val endIndex = if (rawEndIndex > startIndex) {
                rawEndIndex
            } else {
                (startIndex + 1).coerceAtMost(content.length)
            }
            if (endIndex > startIndex) {
                val severity = if (marker.isError) {
                    DiagnosticRegion.SEVERITY_ERROR
                } else {
                    DiagnosticRegion.SEVERITY_WARNING
                }
                container.addDiagnostic(
                    DiagnosticRegion(
                        startIndex,
                        endIndex,
                        severity,
                        idx.toLong(),
                        DiagnosticDetail(marker.message)
                    )
                )
            }
        }
    }
    editor.diagnostics = container
}
