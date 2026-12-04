package com.jarvis.assistant.ui.orb

/** Priority of simultaneous verified facts; muting input does not mute assistant output. */
internal fun resolveRealtimeOrbState(presentation: PlasmaVisualState?, muted: Boolean, executing: Boolean): OrbState =
    when {
        presentation == PlasmaVisualState.ERROR -> OrbState.ERROR
        presentation == PlasmaVisualState.AI_SPEAKING -> OrbState.SPEAKING
        presentation == PlasmaVisualState.INTERRUPTED -> if (muted) OrbState.MUTED else OrbState.IDLE
        presentation == PlasmaVisualState.DISCONNECTED -> OrbState.OFFLINE
        executing || presentation == PlasmaVisualState.PROCESSING -> OrbState.THINKING
        muted -> OrbState.MUTED
        presentation == PlasmaVisualState.LISTENING || presentation == PlasmaVisualState.USER_SPEAKING -> OrbState.LISTENING
        else -> OrbState.IDLE
    }
