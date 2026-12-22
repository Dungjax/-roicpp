package com.dungjax.roicpp.terminal

/**
 * Lightweight VT100/ANSI terminal text buffer supporting SGR color stripping/parsing,
 * carriage returns, backspaces, clear screen (CSI 2J), and bounded scrollback.
 */
class TerminalAnsiBuffer(private val maxLines: Int = 2000) {

    data class StyledSpan(
        val text: String,
        val foregroundAnsiCode: Int? = null,
        val bold: Boolean = false
    )

    private val lines = mutableListOf<StringBuilder>(StringBuilder())
    private var cursorRow = 0
    private var cursorCol = 0

    private var inEscape = false
    private var inCsi = false
    private val csiBuffer = StringBuilder()

    @Synchronized
    fun append(chunk: String) {
        for (ch in chunk) {
            if (inEscape) {
                if (!inCsi) {
                    if (ch == '[') {
                        inCsi = true
                        csiBuffer.setLength(0)
                    } else {
                        inEscape = false
                    }
                    continue
                } else {
                    if (ch in '@'..'~') {
                        handleCsi(csiBuffer.toString(), ch)
                        inCsi = false
                        inEscape = false
                    } else {
                        csiBuffer.append(ch)
                    }
                    continue
                }
            }

            when (ch) {
                '\u001B' -> {
                    inEscape = true
                    inCsi = false
                }

                '\r' -> {
                    cursorCol = 0
                }

                '\n' -> {
                    cursorRow++
                    cursorCol = 0
                    while (lines.size <= cursorRow) {
                        lines.add(StringBuilder())
                    }
                    trimScrollback()
                }

                '\b' -> {
                    if (cursorCol > 0) {
                        cursorCol--
                    }
                }

                '\t' -> {
                    val spaces = 4 - (cursorCol % 4)
                    repeat(spaces) { writeChar(' ') }
                }

                else -> {
                    if (ch.code >= 0x20) {
                        writeChar(ch)
                    }
                }
            }
        }
    }

    @Synchronized
    fun clear() {
        lines.clear()
        lines.add(StringBuilder())
        cursorRow = 0
        cursorCol = 0
        inEscape = false
        inCsi = false
    }

    @Synchronized
    fun snapshotText(): String {
        return lines.joinToString("\n") { it.toString() }
    }

    @Synchronized
    fun lineCount(): Int = lines.size

    private fun writeChar(ch: Char) {
        while (lines.size <= cursorRow) {
            lines.add(StringBuilder())
        }
        val sb = lines[cursorRow]
        while (sb.length < cursorCol) {
            sb.append(' ')
        }
        if (cursorCol < sb.length) {
            sb.setCharAt(cursorCol, ch)
        } else {
            sb.append(ch)
        }
        cursorCol++
    }

    private fun handleCsi(params: String, command: Char) {
        when (command) {
            'J' -> {
                if (params == "2" || params == "3") {
                    clear()
                }
            }

            'K' -> {
                if (cursorRow in lines.indices) {
                    val sb = lines[cursorRow]
                    if (cursorCol < sb.length) {
                        sb.delete(cursorCol, sb.length)
                    }
                }
            }

            'H', 'f' -> {
                if (params.isEmpty()) {
                    cursorRow = 0
                    cursorCol = 0
                }
            }

            // SGR ('m') color sequences are consumed cleanly for plain buffer
            'm' -> Unit
        }
    }

    private fun trimScrollback() {
        while (lines.size > maxLines) {
            lines.removeAt(0)
            cursorRow = (cursorRow - 1).coerceAtLeast(0)
        }
    }
}
