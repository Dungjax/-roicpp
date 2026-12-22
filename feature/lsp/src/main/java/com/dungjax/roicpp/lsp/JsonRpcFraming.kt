package com.dungjax.roicpp.lsp

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/**
 * Standard LSP / DAP JSON-RPC 2.0 header framing (`Content-Length: <bytes>\r\n\r\n<utf8-json>`).
 * Handles multi-byte UTF-8 payloads accurately by counting raw byte lengths rather than char lengths.
 */
object JsonRpcFraming {

    private const val CONTENT_LENGTH_HEADER = "content-length"

    fun encode(jsonPayload: String): ByteArray {
        val bodyBytes = jsonPayload.toByteArray(Charsets.UTF_8)
        val header = "Content-Length: ${bodyBytes.size}\r\n\r\n".toByteArray(Charsets.US_ASCII)
        val out = ByteArray(header.size + bodyBytes.size)
        System.arraycopy(header, 0, out, 0, header.size)
        System.arraycopy(bodyBytes, 0, out, header.size, bodyBytes.size)
        return out
    }

    fun writeMessage(output: OutputStream, jsonPayload: String) {
        val framed = encode(jsonPayload)
        synchronized(output) {
            output.write(framed)
            output.flush()
        }
    }

    /**
     * Reads the next framed JSON message from [input], returning `null` on clean EOF.
     * Note: callers reading multiple messages should pass a persistent BufferedInputStream.
     */
    fun readMessage(input: InputStream): String? {
        var contentLength = -1

        while (true) {
            val line = readAsciiHeaderLine(input) ?: return null
            if (line.isEmpty()) {
                if (contentLength >= 0) break
                continue
            }
            val colonIdx = line.indexOf(':')
            if (colonIdx > 0) {
                val key = line.substring(0, colonIdx).trim().lowercase()
                val value = line.substring(colonIdx + 1).trim()
                if (key == CONTENT_LENGTH_HEADER) {
                    contentLength = value.toIntOrNull()
                        ?: throw IllegalArgumentException("Invalid Content-Length header: $value")
                }
            }
        }

        if (contentLength <= 0) return ""
        val body = ByteArray(contentLength)
        var offset = 0
        while (offset < contentLength) {
            val read = input.read(body, offset, contentLength - offset)
            if (read < 0) {
                throw EOFException("Unexpected EOF while reading JSON-RPC body ($offset/$contentLength bytes)")
            }
            offset += read
        }
        return String(body, Charsets.UTF_8)
    }

    private fun readAsciiHeaderLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream(64)
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (buffer.size() == 0) null else buffer.toString(Charsets.US_ASCII.name()).trimEnd('\r')
            }
            if (b == '\n'.code) {
                val raw = buffer.toByteArray()
                val len = if (prev == '\r'.code && raw.isNotEmpty()) raw.size - 1 else raw.size
                return String(raw, 0, len, Charsets.US_ASCII)
            }
            buffer.write(b)
            prev = b
        }
    }
}
