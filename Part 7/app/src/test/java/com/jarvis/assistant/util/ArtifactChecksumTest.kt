package com.jarvis.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtifactChecksumTest {
    @Test fun computesKnownSha256AndByteCount() {
        val result = ArtifactChecksum.measure("abc".byteInputStream())
        assertEquals(3L, result.bytes)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", result.sha256)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizeInsteadOfHashingOnlyAPrefix() {
        ArtifactChecksum.measure(ByteArray(9).inputStream(), limit = 8)
    }
}
