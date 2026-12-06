package com.jarvis.assistant.ui.directives

import com.jarvis.assistant.data.model.VoiceConnection
import com.jarvis.assistant.data.model.VoicePresentationSnapshot
import com.jarvis.assistant.ui.orb.OrbPresentationMapper
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceStageAccentTest {
    private val live = VoicePresentationSnapshot(active = true, connection = VoiceConnection.LIVE, capturing = true)

    @Test fun realCapturePlaybackAndProcessingSelectDistinctAccents() {
        assertEquals(VoiceStageAccent.MICROPHONE, accent(live))
        assertEquals(VoiceStageAccent.MICROPHONE, accent(live.copy(confirmedSpeech = true)))
        assertEquals(VoiceStageAccent.ASSISTANT, accent(live.copy(playing = true)))
        assertEquals(VoiceStageAccent.WORKING, accent(live.copy(pendingResponse = true)))
    }

    @Test fun mutedInterruptedDisconnectedAndStartingDoNotSuggestListening() {
        assertEquals(VoiceStageAccent.OFF, accent(VoicePresentationSnapshot()))
        assertEquals(VoiceStageAccent.OFF, accent(live.copy(muted = true)))
        assertEquals(VoiceStageAccent.OFF, accent(live.copy(interrupted = true, playing = true)))
        assertEquals(VoiceStageAccent.OFF, accent(live.copy(connection = VoiceConnection.RECONNECTING)))
        assertEquals(VoiceStageAccent.OFF, accent(live, starting = true))
        assertEquals(VoiceStageAccent.PROBLEM, accent(live.copy(permissionReason = "blocked")))
    }

    private fun accent(facts: VoicePresentationSnapshot, starting: Boolean = false) =
        voiceStageAccent(OrbPresentationMapper.map(facts, 0).state, starting)
}
