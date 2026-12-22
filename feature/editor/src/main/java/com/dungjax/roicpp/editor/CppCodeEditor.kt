package com.dungjax.roicpp.editor

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import java.io.File

data class EditorJumpRequest(
    val filePath: String,
    val line: Int,
    val column: Int,
    val nonce: Long = System.nanoTime()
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
    jumpRequest: EditorJumpRequest?,
    controller: CppEditorController,
    onContentChanged: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val activePathHolder = remember { arrayOf("") }
    val suppressEvents = remember { booleanArrayOf(false) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            CodeEditor(ctx).apply {
                typefaceText = Typeface.MONOSPACE
                typefaceLineNumber = Typeface.MONOSPACE
                isLineNumberEnabled = true
                setPinLineNumber(true)
                setEditorLanguage(CppLanguage())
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
