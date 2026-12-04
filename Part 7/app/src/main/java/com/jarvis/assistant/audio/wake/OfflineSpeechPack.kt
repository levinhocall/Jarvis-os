package com.jarvis.assistant.audio.wake

/** Fixed official HTTPS artifacts only; neither user text nor a planner can set a download URL. */
internal enum class OfflineSpeechPack(
    val installDirectory: String,
    val archiveName: String,
    val installMarker: String,
    val sha256: String? = null,
) {
    ENGLISH("vosk-downloaded", "vosk-model-small-en-us-0.15.zip", "official-small-en-us-0.15"),
    // SHA-256 measured from the complete official archive. No model bytes bundled.
    HINDI(
        "vosk-hindi", "vosk-model-small-hi-0.22.zip", "official-small-hi-0.22",
        "7c50a10866889f0ac21d912c20537a055a597ed09fc1d3e5bcd798f9f0017e48",
    );

    val url: String get() = "https://alphacephei.com/vosk/models/$archiveName"

    companion object {
        // In-flight jobs from older versions did not have the model_pack field.
        fun fromInput(value: String?): OfflineSpeechPack? =
            if (value == null) ENGLISH else entries.firstOrNull { it.name == value }
    }
}
