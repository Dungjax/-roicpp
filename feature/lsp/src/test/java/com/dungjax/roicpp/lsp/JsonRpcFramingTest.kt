package com.dungjax.roicpp.lsp

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class JsonRpcFramingTest {

    @Test
    fun roundTripsMultipleMessagesIncludingMultibyteUtf8() {
        val msg1 = """{"jsonrpc":"2.0","id":1,"method":"initialize"}"""
        val msg2 = """{"jsonrpc":"2.0","method":"textDocument/didOpen","params":{"text":"// Xin chào C++20 🚀"}}"""

        val buffer = ByteArrayOutputStream()
        JsonRpcFraming.writeMessage(buffer, msg1)
        JsonRpcFraming.writeMessage(buffer, msg2)

        val input = ByteArrayInputStream(buffer.toByteArray())
        assertThat(JsonRpcFraming.readMessage(input)).isEqualTo(msg1)
        assertThat(JsonRpcFraming.readMessage(input)).isEqualTo(msg2)
        assertThat(JsonRpcFraming.readMessage(input)).isNull()
    }

    @Test
    fun encodesExactUtf8ByteLengthInContentLengthHeader() {
        val payload = """{"msg":"Tiếng Việt"}"""
        val encoded = JsonRpcFraming.encode(payload).toString(Charsets.UTF_8)
        val expectedByteLen = payload.toByteArray(Charsets.UTF_8).size

        assertThat(encoded).startsWith("Content-Length: $expectedByteLen\r\n\r\n")
        assertThat(expectedByteLen).isGreaterThan(payload.length)
    }
}
