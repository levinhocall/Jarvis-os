package com.jarvis.assistant.ui.documents

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.CharacterCodingException

class LocalDocumentTextTest {
    @Test
    fun decodesUtf8AndNormalizesWithoutOverwritingDraft() {
        val text = LocalDocumentText.read("\uFEFFनमस्ते\r\nhello".byteInputStream())
        assertEquals("previous\nनमस्ते\nhello", LocalDocumentText.append("previous", text))
        assertEquals(text, LocalDocumentText.append("", text))
    }

    @Test(expected = CharacterCodingException::class)
    fun rejectsMalformedUtf8() {
        LocalDocumentText.read(byteArrayOf(0xC3.toByte(), 0x28).inputStream())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsExcessiveInput() {
        LocalDocumentText.read(ByteArray(48_004) { 65 }.inputStream())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOverflowInsteadOfTruncatingDraft() {
        LocalDocumentText.append("a".repeat(12_000), "b")
    }
}
