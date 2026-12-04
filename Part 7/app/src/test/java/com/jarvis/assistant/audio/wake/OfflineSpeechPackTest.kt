package com.jarvis.assistant.audio.wake

import org.junit.Assert.*
import org.junit.Test

class OfflineSpeechPackTest {
    @Test fun hindiKeepsEnglishWakeInstallationIndependent() {
        assertEquals(OfflineSpeechPack.ENGLISH, OfflineSpeechPack.fromInput(null))
        val hindi = OfflineSpeechPack.fromInput("HINDI")!!
        assertNotEquals(OfflineSpeechPack.ENGLISH.installDirectory, hindi.installDirectory)
        assertTrue(hindi.url.startsWith("https://alphacephei.com/vosk/models/"))
        assertTrue(hindi.sha256.orEmpty().matches(Regex("[0-9a-f]{64}")))
        assertNull(OfflineSpeechPack.fromInput("https://example.com/model.zip"))
    }
}
