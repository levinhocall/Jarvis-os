package com.jarvis.assistant.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class VoskSegmentCollectorTest {
    @Test
    fun preservesEndpointsBeforeAndDuringFlush() {
        val sizes = mutableListOf<Int>()
        val results = ArrayDeque(listOf("turn on", "the lights"))
        val text = VoskSegmentCollector.decode(ByteArray(4_099), accept = { buffer, bytes ->
            require(bytes <= buffer.size)
            sizes += bytes
            sizes.size != 2
        }, segment = { results.removeFirst() }, finish = { "please" })

        assertEquals(listOf(4_096, 2, 12_800), sizes)
        assertEquals("turn on the lights please", text)
    }

    @Test
    fun doesNotRunDecoderWithoutAnAudioSample() {
        assertEquals("", VoskSegmentCollector.decode(byteArrayOf(0), { _, _ -> error("no sample") }, { "" }, { "" }))
    }
}
