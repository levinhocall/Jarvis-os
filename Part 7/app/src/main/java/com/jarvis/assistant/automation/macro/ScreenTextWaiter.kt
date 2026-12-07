package com.jarvis.assistant.automation.macro

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

data class WaitScreen(
    val packageName: String,
    val labels: List<String>,
    val readable: Boolean,
    val window: WaitWindow? = null,
    val complete: Boolean = false,
)

data class WaitWindow(val connectionToken: Long, val revision: Long)

/** An unreadable/wrong-app screen cannot confirm absence; null ends the observation. */
object ScreenTextWaiter {
    suspend fun await(packageName: String, text: String, present: Boolean, timeoutMs: Long,
        sample: suspend () -> WaitScreen?): Boolean {
        require(packageName.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")))
        require(text.isNotBlank() && text.length <= 160 && timeoutMs in 200..10_000)
        return withTimeoutOrNull(timeoutMs) {
            var previousWindow: WaitWindow? = null
            var originalConnection: Long? = null
            var confirmed = false
            while (!confirmed) {
                val screen = sample() ?: return@withTimeoutOrNull false
                val observedConnection = screen.window?.connectionToken?.takeIf { it > 0L }
                if (observedConnection != null) {
                    if (originalConnection != null && originalConnection != observedConnection) {
                        return@withTimeoutOrNull false
                    }
                    originalConnection = observedConnection
                }
                val found = screen.labels.any { it.contains(text, ignoreCase = true) }
                val verified = screen.readable && screen.labels.isNotEmpty() &&
                    screen.packageName == packageName && found == present &&
                    (present || screen.complete)
                val window = screen.window?.takeIf { verified && it.connectionToken > 0L }
                confirmed = window != null && window == previousWindow
                previousWindow = window
                if (!confirmed) delay(200)
            }
            true
        } ?: false
    }
}
