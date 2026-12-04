package com.jarvis.assistant.audio

/** Collects all finalized segments of a single bounded 16 kHz mono PCM16 utterance. */
internal object VoskSegmentCollector {
    private const val BLOCK_BYTES = 4_096
    private const val SILENCE_BYTES = 12_800
    private const val MAX_TEXT_CHARS = 8_192

    fun decode(
        pcm: ByteArray,
        accept: (ByteArray, Int) -> Boolean,
        segment: () -> String,
        finish: () -> String,
    ): String {
        val bytes = pcm.size - (pcm.size % 2)
        if (bytes == 0) return ""
        val text = StringBuilder()
        fun append(value: String) {
            val cleaned = value.trim()
            if (cleaned.isBlank() || text.length >= MAX_TEXT_CHARS) return
            if (text.isNotEmpty()) text.append(' ')
            text.append(cleaned.take(MAX_TEXT_CHARS - text.length))
        }
        val block = ByteArray(BLOCK_BYTES)
        var offset = 0
        while (offset < bytes) {
            val length = minOf(block.size, bytes - offset)
            pcm.copyInto(block, endIndex = offset + length, startIndex = offset)
            if (accept(block, length)) append(segment())
            offset += length
        }
        val silence = ByteArray(SILENCE_BYTES)
        if (accept(silence, silence.size)) append(segment())
        append(finish())
        return text.toString().trim()
    }
}
