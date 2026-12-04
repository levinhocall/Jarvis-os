package com.jarvis.assistant.ui.orb

import com.jarvis.assistant.background.VoicePresentationStore
import com.jarvis.assistant.data.model.*
import org.junit.Assert.*
import org.junit.Test

class PlasmaPresentationTest {
    private val live = VoicePresentationSnapshot(active = true, capturing = true, connection = VoiceConnection.LIVE)
    private fun state(f: VoicePresentationSnapshot) = OrbPresentationMapper.map(f, 1000).state

    @Test fun sessionSequenceAndConflictingSignals() {
        assertEquals(PlasmaVisualState.IDLE, state(VoicePresentationSnapshot()))
        assertEquals(PlasmaVisualState.LISTENING, state(live))
        assertEquals(PlasmaVisualState.USER_SPEAKING, state(live.copy(confirmedSpeech = true)))
        assertEquals(PlasmaVisualState.PROCESSING, state(live.copy(pendingResponse = true)))
        assertEquals(PlasmaVisualState.AI_SPEAKING, state(live.copy(playing = true, pendingResponse = true)))
        assertEquals(PlasmaVisualState.INTERRUPTED, state(live.copy(playing = true, interrupted = true)))
        assertEquals(PlasmaVisualState.ERROR, state(live.copy(errorReason = "capture failed")))
        assertEquals(PlasmaVisualState.DISCONNECTED, state(live.copy(connection = VoiceConnection.OFFLINE)))
    }

    @Test fun energyIsNotSpeechAndQueuedResponseIsNotPlayback() {
        assertEquals(PlasmaVisualState.LISTENING, state(live.copy(microphone = VoiceEnvelope(1f, 1000))))
        assertEquals(PlasmaVisualState.PROCESSING, state(live.copy(pendingResponse = true, output = VoiceEnvelope(1f, 1000))))
        assertEquals(PlasmaVisualState.IDLE, state(live.copy(muted = true, confirmedSpeech = true)))
        assertEquals(PlasmaVisualState.ERROR, state(live.copy(permissionReason = "Denied", confirmedSpeech = true)))
    }

    @Test fun staleAudioAndUnknownTtsTimingCannotAnimateSpeech() {
        val audible = live.copy(playing = true, playbackSource = PlaybackSource.GEMINI_PCM,
            timing = AudioTimingConfidence.PLAYBACK_HEAD,
            output = VoiceEnvelope(1f, 1000))
        assertEquals(1f, OrbPresentationMapper.map(audible, 1000).output, 0f)
        assertEquals(0f, OrbPresentationMapper.map(audible, 1400).output, 0f)
        assertEquals(0f, OrbPresentationMapper.map(audible.copy(timing = AudioTimingConfidence.STATE_ONLY), 1000).output, 0f)
        assertNotEquals(PlasmaVisualState.AI_SPEAKING, state(audible.copy(interruptionGeneration = 1)))
        assertEquals(0f, VoiceEnvelope(Float.NaN, 1000).fresh(1000, 0), 0f)
    }

    @Test fun conflationRetainsInterruptionAndOldSessionCannotOverwriteNew() {
        val store = VoicePresentationStore()
        val old = store.begin(false)
        val before = store.snapshots.value.interruptionGeneration
        store.interrupt(old)
        store.update(old) { it.copy(interrupted = false) }
        assertEquals(before + 1, store.snapshots.value.interruptionGeneration)
        store.stop(old)
        val current = store.begin(true)
        store.update(old) { it.copy(playing = true) }
        assertEquals(current, store.snapshots.value.sessionId)
        assertFalse(store.snapshots.value.playing)
    }

    @Test fun micBandsUseTheSameFreshnessAsTheMeasuredLevel() {
        val measured = live.copy(
            microphone = VoiceEnvelope(0.8f, 1000),
            microphoneBands = VoiceBands(1.6f, 0.5f, Float.NaN)
        )
        val halfFaded = OrbPresentationMapper.map(measured, 1200)
        assertEquals(0.4f, halfFaded.mic, 0.001f)
        assertEquals(VoiceBands(0.5f, 0.25f, 0f), halfFaded.micBands)
        assertEquals(VoiceBands.ZERO, OrbPresentationMapper.map(measured, 1300).micBands)
        assertEquals(VoiceBands.ZERO, OrbPresentationMapper.map(measured, 999).micBands)
        for (gated in listOf(
            measured.copy(active = false), measured.copy(capturing = false),
            measured.copy(muted = true), measured.copy(interrupted = true),
            measured.copy(focus = VoiceAudioFocus.LOST), measured.copy(permissionReason = "Denied"),
            measured.copy(errorReason = "Unavailable"), measured.copy(interruptionGeneration = 1)
        )) {
            val mapped = OrbPresentationMapper.map(gated, 1000)
            assertEquals(VoiceBands.ZERO, mapped.micBands)
            assertEquals(0f, mapped.mic, 0f)
        }
    }

    @Test fun speakingTtsDoesNotShowMicOrInventOutputSamples() {
        for (source in listOf(PlaybackSource.ANDROID_TTS, PlaybackSource.EXTERNAL_TTS)) {
            val measured = live.copy(
                playing = true, playbackSource = source, timing = AudioTimingConfidence.PLAYBACK_HEAD,
                microphone = VoiceEnvelope(0.8f, 1000),
                microphoneBands = VoiceBands(0.2f, 0.4f, 0.6f),
                output = VoiceEnvelope(1f, 1000)
            )
            val mapped = OrbPresentationMapper.map(measured, 1000)
            assertEquals(PlasmaVisualState.AI_SPEAKING, mapped.state)
            assertEquals(VoiceBands.ZERO, mapped.micBands)
            assertEquals(0f, mapped.mic, 0f)
            assertEquals(0f, mapped.output, 0f)
        }
    }

    @Test fun gateChangesAndInterruptionsRejectLateFrames() {
        val store = VoicePresentationStore()
        val session = store.begin(false)
        store.update(session) { it.copy(capturing = true, connection = VoiceConnection.LIVE) }
        val initial = store.snapshots.value
        val sample = VoiceBands(0.1f, 0.4f, 0.7f)
        store.publishMicrophone(initial, 100, 0.8f, sample)
        assertEquals(sample, store.snapshots.value.microphoneBands)
        store.publishMicrophone(initial, 99, 0.2f, VoiceBands.ZERO)
        assertEquals(sample, store.snapshots.value.microphoneBands)

        store.update(session) { it.copy(muted = true) }
        store.update(session) { it.copy(muted = false) }
        store.publishMicrophone(initial, 101, 0.8f, sample)
        assertEquals(VoiceBands.ZERO, store.snapshots.value.microphoneBands)

        val unmuted = store.snapshots.value
        store.interrupt(session)
        store.update(session) { it.copy(interrupted = false) }
        store.publishMicrophone(unmuted, 102, 0.8f, sample)
        assertEquals(VoiceBands.ZERO, store.snapshots.value.microphoneBands)
        val next = store.snapshots.value
        store.publishMicrophone(next, 103, 0.8f, sample)
        assertEquals(sample, store.snapshots.value.microphoneBands)

        store.stop(session)
        store.begin(false)
        store.publishMicrophone(next, 104, 0.8f, sample)
        assertEquals(VoiceBands.ZERO, store.snapshots.value.microphoneBands)
    }

    @Test fun disconnectDuringAudiblePlaybackRetainsPlaybackWithConnectionReason() {
        assertEquals(PlasmaVisualState.AI_SPEAKING, state(live.copy(playing = true, connection = VoiceConnection.OFFLINE)))
        assertEquals(PlasmaVisualState.USER_SPEAKING, state(live.copy(confirmedSpeech = true, connection = VoiceConnection.OFFLINE)))
    }
}
