package com.jarvis.assistant.ui.directives

import com.jarvis.assistant.ui.orb.PlasmaVisualState

internal enum class VoiceStageAccent { OFF, MICROPHONE, ASSISTANT, WORKING, PROBLEM }

/** Static decoration changes only on real session state transitions, not on audio frames. */
internal fun voiceStageAccent(state: PlasmaVisualState, starting: Boolean): VoiceStageAccent {
    if (starting) return VoiceStageAccent.OFF
    return when (state) {
        PlasmaVisualState.LISTENING, PlasmaVisualState.USER_SPEAKING -> VoiceStageAccent.MICROPHONE
        PlasmaVisualState.AI_SPEAKING -> VoiceStageAccent.ASSISTANT
        PlasmaVisualState.PROCESSING -> VoiceStageAccent.WORKING
        PlasmaVisualState.ERROR -> VoiceStageAccent.PROBLEM
        PlasmaVisualState.IDLE, PlasmaVisualState.INTERRUPTED,
        PlasmaVisualState.DISCONNECTED -> VoiceStageAccent.OFF
    }
}
