package com.dungjax.roicpp.editor

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.SideIconClickEvent
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticDetail
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticsContainer
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.color.ConstColor
import io.github.rosemoe.sora.lang.styling.line.LineBackground
import io.github.rosemoe.sora.lang.styling.line.LineSideIcon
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

data class EditorBreakpointMarker(
    val line1Based: Int,
    val isConditional: Boolean = false,
    val enabled: Boolean = true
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
    breakpoints: List<EditorBreakpointMarker> = emptyList(),
    debugActiveLine1Based: Int? = null,
    jumpRequest: EditorJumpRequest?,
    controller: CppEditorController,
    lspCompletionProvider: ((file: File, line0: Int, col0: Int) -> List<EditorCompletionCandidate>)? = null,
    onToggleBreakpoint: ((file: File, line1Based: Int) -> Unit)? = null,
    onContentChanged: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val activePathHolder = remember { arrayOf("") }
    val activeFileRef = remember { arrayOf(file) }
    val suppressEvents = remember { booleanArrayOf(false) }
    val onToggleBpRef = remember { arrayOf(onToggleBreakpoint) }
    activeFileRef[0] = file
    onToggleBpRef[0] = onToggleBreakpoint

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
                subscribeEvent(SideIconClickEvent::class.java) { event, _ ->
                    val clickedLine1 = event.clickedIcon.line + 1
                    onToggleBpRef[0]?.invoke(activeFileRef[0], clickedLine1)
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
            applyDebugDecorations(editor, breakpoints, debugActiveLine1Based)
        }
    )

    LaunchedEffect(jumpRequest?.nonce) {
        if (jumpRequest != null && jumpRequest.filePath == file.absolutePath) {
            controller.jumpTo(jumpRequest.line, jumpRequest.column)
        }
    }

    LaunchedEffect(debugActiveLine1Based, file.absolutePath) {
        if (debugActiveLine1Based != null) {
            controller.jumpTo(debugActiveLine1Based, 1)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.editorRef?.release()
            controller.editorRef = null
        }
    }
}

private fun applyDebugDecorations(
    editor: CodeEditor,
    breakpoints: List<EditorBreakpointMarker>,
    debugActiveLine1Based: Int?
) {
    val lineCount = editor.text.lineCount
    if (lineCount <= 0) return

    val styles = editor.styles ?: Styles()
    styles.eraseAllLineStyles()

    val normalBpDrawable = BreakpointDotDrawable(0xFFE06C75.toInt())
    val conditionalBpDrawable = BreakpointDotDrawable(0xFFE5C07B.toInt())
    val disabledBpDrawable = BreakpointDotDrawable(0xFF636D83.toInt())
    val arrowDrawable = DebugArrowDrawable(0xFFE5C07B.toInt())

    for (bp in breakpoints) {
        val line0 = (bp.line1Based - 1)
        if (line0 in 0 until lineCount) {
            val icon = when {
                !bp.enabled -> disabledBpDrawable
                bp.isConditional -> conditionalBpDrawable
                else -> normalBpDrawable
            }
            styles.addLineStyle(LineSideIcon(line0, icon))
        }
    }

    if (debugActiveLine1Based != null) {
        val line0 = (debugActiveLine1Based - 1)
        if (line0 in 0 until lineCount) {
            styles.addLineStyle(LineBackground(line0, ConstColor(0x40E5C07B)))
            styles.addLineStyle(LineSideIcon(line0, arrowDrawable))
        }
    }

    styles.finishBuilding()
    editor.setStyles(styles)
    editor.invalidate()
}

private class BreakpointDotDrawable(private val colorInt: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorInt
        style = Paint.Style.FILL
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val radius = (minOf(b.width(), b.height()) * 0.34f).coerceAtLeast(3f)
        canvas.drawCircle(cx, cy, radius, paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

private class DebugArrowDrawable(private val colorInt: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorInt
        style = Paint.Style.FILL
    }
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val left = b.left + w * 0.2f
        val right = b.left + w * 0.85f
        val top = b.top + h * 0.2f
        val bottom = b.top + h * 0.8f
        val midY = b.exactCenterY()

        path.reset()
        path.moveTo(left, top)
        path.lineTo(right, midY)
        path.lineTo(left, bottom)
        path.close()
        canvas.drawPath(path, paint)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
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
