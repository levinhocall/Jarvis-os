package com.jarvis.assistant.audio.wake

import com.jarvis.assistant.audio.AudioCaptureFailure

/** Standby-level retry budget shared by both wake engines. Called only by the service main dispatcher. */
internal class WakeCaptureRecovery {
    sealed interface Decision {
        data object PermissionBlocked : Decision
        data object Exhausted : Decision
        data class Retry(val attempt: Int, val delayMs: Long) : Decision
    }

    private var attempts = 0

    fun reset() { attempts = 0 }

    fun afterFailure(hasPermission: Boolean, failure: AudioCaptureFailure?, securityError: Boolean): Decision {
        // The recorder's security failure can precede a permission query reflecting the change.
        if (!hasPermission || securityError || failure == AudioCaptureFailure.PERMISSION_REVOKED) {
            return Decision.PermissionBlocked
        }
        if (attempts == 3) return Decision.Exhausted
        val attempt = ++attempts
        return Decision.Retry(attempt, 1_000L shl (attempt - 1))
    }
}
