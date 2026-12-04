package com.jarvis.assistant.ui.orb

/** Quality is a ceiling, not a promise about display refresh rate or GPU throughput. */
internal enum class OrbGraphicsQuality(val particleLimit: Int, val usesGpu: Boolean, val surfaceDetail: Float) {
    LOW(64, false, 0f),
    BALANCED(320, true, 0f),
    HIGH(768, true, 1f),
    ULTRA(1536, true, 2f)
}

/**
 * Stable policy for a single visible viewport. Feed intervals only for adjacent, actively
 * scheduled frames and call onSurfacePaused before hiding or changing the target cadence.
 */
internal class OrbGraphicsBudget(initial: OrbGraphicsQuality) {
    private var requested = initial
    private var hardwareLimit = OrbGraphicsQuality.ULTRA
    private var measured = initial
    private var missCount = 0
    private var healthyCount = 0

    val effective: OrbGraphicsQuality
        get() = levels[minOf(requested.ordinal, hardwareLimit.ordinal, measured.ordinal)]

    fun setLimits(user: OrbGraphicsQuality, device: OrbGraphicsQuality) {
        if (user == requested && device == hardwareLimit) return
        requested = user
        hardwareLimit = device
        measured = levels[minOf(measured.ordinal, user.ordinal, device.ordinal)]
        onSurfacePaused()
    }

    fun onSurfacePaused() {
        missCount = 0
        healthyCount = 0
    }

    fun onActiveFrame(intervalNanos: Long, targetNanos: Long) {
        if (targetNanos <= 0 || intervalNanos <= 0) return
        val ratio = intervalNanos.toDouble() / targetNanos
        // Detach, start-up, debugger and timer discontinuities are not frame samples.
        if (ratio > 6) {
            onSurfacePaused()
            return
        }
        if (ratio > 1.20) {
            healthyCount = 0
            if (++missCount >= 12) {
                measured = levels[(effective.ordinal - 1).coerceAtLeast(0)]
                onSurfacePaused()
            }
        } else {
            missCount = (missCount - 1).coerceAtLeast(0)
            if (++healthyCount >= 180) {
                val ceiling = minOf(requested.ordinal, hardwareLimit.ordinal)
                measured = levels[minOf(effective.ordinal + 1, ceiling)]
                onSurfacePaused()
            }
        }
    }

    private companion object {
        val levels = OrbGraphicsQuality.entries
    }
}
