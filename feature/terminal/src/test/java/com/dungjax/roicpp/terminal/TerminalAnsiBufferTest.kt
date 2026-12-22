package com.dungjax.roicpp.terminal

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TerminalAnsiBufferTest {

    @Test
    fun stripsAnsiSgrColorsAndHandlesNewlines() {
        val buffer = TerminalAnsiBuffer()
        buffer.append("\u001B[32mHello\u001B[0m, RoiCpp!\nSecond line")

        assertThat(buffer.snapshotText()).isEqualTo("Hello, RoiCpp!\nSecond line")
        assertThat(buffer.lineCount()).isEqualTo(2)
    }

    @Test
    fun handlesCarriageReturnOverwriteAndBackspace() {
        val buffer = TerminalAnsiBuffer()
        buffer.append("Loading 10%\rLoading 99%")
        assertThat(buffer.snapshotText()).isEqualTo("Loading 99%")

        buffer.clear()
        buffer.append("abx\bc")
        assertThat(buffer.snapshotText()).isEqualTo("abc")
    }

    @Test
    fun handlesClearScreenAndBoundedScrollback() {
        val buffer = TerminalAnsiBuffer(maxLines = 3)
        buffer.append("line1\nline2\nline3\nline4\nline5")
        assertThat(buffer.lineCount()).isEqualTo(3)
        assertThat(buffer.snapshotText()).isEqualTo("line3\nline4\nline5")

        buffer.append("\u001B[2Jfresh")
        assertThat(buffer.snapshotText()).isEqualTo("fresh")
    }
}
