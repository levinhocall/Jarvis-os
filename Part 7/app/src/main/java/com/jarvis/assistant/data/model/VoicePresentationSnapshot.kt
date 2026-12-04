package com.jarvis.assistant.data.model

/** Display facts owned by the existing conversation service. No capture or session ownership. */
data class VoicePresentationSnapshot(
    val sessionId: Long = 0,
    val active: Boolean = false,
    val connection: VoiceConnection = VoiceConnection.CLOSED,
    val capturing: Boolean = false,
    val muted: Boolean = false,
    val confirmedSpeech: Boolean = false,
    val pendingResponse: Boolean = false,
    val playing: Boolean = false,
    val playbackSource: PlaybackSource = PlaybackSource.NONE,
    val timing: AudioTimingConfidence = AudioTimingConfidence.UNAVAILABLE,
    val microphone: VoiceEnvelope = VoiceEnvelope(),
    val output: VoiceEnvelope = VoiceEnvelope(),
    val interruptionGeneration: Long = 0,
    val interrupted: Boolean = false,
    val focus: VoiceAudioFocus = VoiceAudioFocus.UNKNOWN,
    val permissionReason: String? = null,
    val errorReason: String? = null,
    // Derived from the same processed frame and shares the microphone's freshness stamp.
    val microphoneBands: VoiceBands = VoiceBands.ZERO,
    val microphoneCaptureGeneration: Long = 0
) {
    val canVisualizeMicrophone: Boolean
        get() = active && capturing && !muted && !interrupted &&
            permissionReason == null && errorReason == null && focus != VoiceAudioFocus.LOST
}

enum class VoiceConnection { CLOSED, CONNECTING, LIVE, RECONNECTING, OFFLINE }
enum class PlaybackSource { NONE, GEMINI_PCM, ANDROID_TTS, EXTERNAL_TTS }
enum class AudioTimingConfidence { UNAVAILABLE, STATE_ONLY, PLAYBACK_HEAD, HARDWARE_TIMESTAMP }
enum class VoiceAudioFocus { UNKNOWN, GRANTED, DUCKED, LOST }

data class VoiceEnvelope(val level: Float = 0f, val sampledAtMs: Long = 0, val generation: Long = 0) {
    fun fresh(nowMs: Long, expectedGeneration: Long): Float =
        normalized(level) * freshness(nowMs, expectedGeneration)

    internal fun freshness(nowMs: Long, expectedGeneration: Long): Float {
        if (generation != expectedGeneration || sampledAtMs < 0 || nowMs < sampledAtMs) return 0f
        val age = nowMs - sampledAtMs
        return (300 - age).coerceIn(0, 200) / 200f
    }
}

/** Display-only energy proxies; not speech recognition, pitch or raw PCM. */
data class VoiceBands(val bass: Float, val mid: Float, val high: Float) {
    internal fun faded(scale: Float): VoiceBands {
        if (scale <= 0f || this == ZERO) return ZERO
        return VoiceBands(normalized(bass) * scale, normalized(mid) * scale, normalized(high) * scale)
    }

    companion object {
        val ZERO = VoiceBands(0f, 0f, 0f)
    }
}

private fun normalized(level: Float): Float = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
