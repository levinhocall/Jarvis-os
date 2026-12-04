package com.jarvis.assistant.vision

/** All calls are serialized by the MediaProjection manager's monitor. */
internal class ScreenCaptureSessions {
    private var nextId = 0L
    var current: Long? = null
        private set

    fun begin(): Long = (++nextId).also { current = it }

    fun matches(id: Long): Boolean = current == id

    fun end() {
        current = null
    }
}
