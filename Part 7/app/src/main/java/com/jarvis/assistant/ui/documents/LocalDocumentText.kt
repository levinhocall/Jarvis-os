package com.jarvis.assistant.ui.documents

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Strict, bounded UTF-8 import for user-selected plain-text drafts. */
internal object LocalDocumentText {
    private const val MAX_CHARS = 12_000
    private const val MAX_BYTES = MAX_CHARS * 4 + 3 // Allow a UTF-8 BOM.

    fun read(input: InputStream): String {
        val bytes = ByteArray(MAX_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count < 0) break
            if (count == 0) {
                val next = input.read()
                if (next < 0) break
                bytes[size++] = next.toByte()
            } else size += count
        }
        require(size <= MAX_BYTES) { "Document exceeds byte limit" }
        val decoded = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, 0, size))
            .toString()
            .removePrefix("\uFEFF")
        require(decoded.length <= MAX_CHARS && decoded.isNotBlank()) { "Invalid draft length" }
        require(decoded.none { it.isISOControl() && it !in "\t\r\n" }) { "Not plain text" }
        return decoded.replace("\r\n", "\n").replace('\r', '\n')
    }

    fun append(draft: String, text: String): String {
        val separator = if (draft.isEmpty() || draft.endsWith('\n')) "" else "\n"
        require(draft.length.toLong() + separator.length + text.length <= MAX_CHARS) { "Draft would overflow" }
        return draft + separator + text
    }
}
