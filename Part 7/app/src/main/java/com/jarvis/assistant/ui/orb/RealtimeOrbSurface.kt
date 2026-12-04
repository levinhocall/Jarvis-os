package com.jarvis.assistant.ui.orb

import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.jarvis.assistant.data.model.VoicePresentationSnapshot
import com.jarvis.assistant.util.VisualMotionSettings

/** The full-screen visual surface only; never opens audio or starts a voice session. */
internal class RealtimeOrbSurface(private val context: Context) {
    private val renderer = OrbRenderer().apply { cinematic = true; reflection = false }
    private val motion = OrbMotion().apply { holdVerifiedState = true }
    private val budget = OrbGraphicsBudget(OrbGraphicsQuality.BALANCED)
    private val power = context.getSystemService(PowerManager::class.java)
    private val activityManager = context.getSystemService(ActivityManager::class.java)
    private val isLowRam = activityManager?.isLowRamDevice == true
    private val memoryInfo = ActivityManager.MemoryInfo()
    private var underMemoryPressure = false
    private var lastQuality: OrbGraphicsQuality? = null
    private var previousNanos = 0L
    private var previousDelay = 0L
    private var refreshAfterMs = 0L
    private var requested = OrbGraphicsQuality.BALANCED
    private var density = 1f
    private var response = 1f
    private var speed = 1f
    private var config = RealtimeOrbPreferences.read()
    private var customPalette = OrbPalette.Cyan
    private var graphicsMotion = 1f
    private var light = false
    private var lastPalette = OrbPalette.Graphite
    private var targetPalette = lastPalette
    private var paletteSteps: Array<OrbPalette>? = null
    private var paletteStartedMs = 0L

    fun refreshNow() { refreshAfterMs = 0L }

    fun pause() {
        previousNanos = 0L
        previousDelay = 0L
        budget.onSurfacePaused()
        motion.clearAudio()
    }

    fun release() {
        pause()
        renderer.release()
    }

    /**
     * @return milliseconds to the next requested frame, or null for a still frame.
     * An interval of zero asks the host to use its next display animation frame.
     */
    fun draw(
        c: Canvas, w: Float, h: Float, facts: VoicePresentationSnapshot?,
        executing: Boolean, displayRefresh: Float, visible: Boolean
    ): Long? {
        val nowMs = SystemClock.elapsedRealtime()
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val previous = previousNanos
        previousNanos = nowNanos
        if (nowMs >= refreshAfterMs) refreshSettings(nowMs, displayRefresh)
        val reduced = !visible || VisualMotionSettings.isReduced(context) || graphicsMotion <= .01f
        val data = facts?.let { OrbPresentationMapper.map(it, nowMs) }
        val state = resolveRealtimeOrbState(data?.state, facts?.muted == true, executing)
        val signal = when (state) {
            OrbState.LISTENING -> if (data != null && data.mic > 0f)
                OrbAudioLevels(data.mic * response, data.micBands.bass * response,
                    data.micBands.mid * response, data.micBands.high * response) else OrbAudioLevels.Zero
            // An actual PCM playback envelope has amplitude, not measured frequency bands.
            OrbState.SPEAKING -> if (data != null && data.output > 0f)
                OrbAudioLevels(rms = data.output * response) else OrbAudioLevels.Zero
            else -> OrbAudioLevels.Zero
        }
        if (signal == OrbAudioLevels.Zero && (facts?.interrupted == true || facts?.active != true ||
                state == OrbState.MUTED || state == OrbState.ERROR)) motion.clearAudio()
        val observed = if (previous == 0L) 0L else nowNanos - previous
        if (!reduced && previousDelay < 64L && observed > 0L) {
            val hz = if (displayRefresh.isFinite()) displayRefresh.coerceIn(30f, 144f) else 60f
            val refreshNanos = (1_000_000_000.0 / hz).toLong()
            val expectedNanos = refreshNanos + previousDelay * 1_000_000L
            budget.onActiveFrame(observed, expectedNanos)
        }
        val quality = budget.effective
        if (lastQuality?.usesGpu == true && !quality.usesGpu) renderer.release()
        lastQuality = quality
        renderer.allowGpu = quality.usesGpu
        renderer.surfaceDetail = if (reduced || config.preset == RealtimeOrbPreset.MINIMAL) 0f
            else quality.surfaceDetail
        renderer.particleLimit = ((if (reduced) minOf(quality.particleLimit, 85) else quality.particleLimit) * density).toInt()
        motion.step(if (observed <= 0) .016f else observed / 1_000_000_000f, state, signal, reduced, speed)
        renderer.draw(c, w, h, motion, transitionPalette(palette(state, executing), nowMs, reduced), reduced)
        val next = when {
            reduced -> null
            state == OrbState.IDLE || state == OrbState.MUTED || state == OrbState.OFFLINE -> 96L
            quality == OrbGraphicsQuality.LOW -> 32L
            else -> 0L
        }
        previousDelay = next ?: 96L
        return next
    }

    private fun refreshSettings(nowMs: Long, refreshRate: Float) {
        config = RealtimeOrbPreferences.read()
        density = config.density
        response = config.responsiveness
        graphicsMotion = config.motionIntensity
        speed = config.motionSpeed * (.20f + .80f * graphicsMotion)
        renderer.sizeScale = config.size
        renderer.glowScale = config.glow
        val custom = Color(config.customColor)
        customPalette = OrbPalette(lerp(custom, Color.White, .72f), custom,
            lerp(custom, Color(0xFF80BBF1), .40f), Color(0xFFFF705F))
        requested = when (config.quality) {
            RealtimeOrbQuality.LOW -> OrbGraphicsQuality.LOW
            RealtimeOrbQuality.BALANCED -> OrbGraphicsQuality.BALANCED
            RealtimeOrbQuality.HIGH -> OrbGraphicsQuality.HIGH
            RealtimeOrbQuality.ULTRA -> OrbGraphicsQuality.ULTRA
            RealtimeOrbQuality.AUTO -> if (refreshRate >= 90f && !isLowRam) OrbGraphicsQuality.HIGH
                else OrbGraphicsQuality.BALANCED
        }
        val thermal = if (Build.VERSION.SDK_INT >= 29) power?.currentThermalStatus ?: 0 else 0
        activityManager?.let { manager ->
            manager.getMemoryInfo(memoryInfo)
            underMemoryPressure = memoryInfo.lowMemory
        }
        val cap = when {
            underMemoryPressure || isLowRam || Build.VERSION.SDK_INT < 33 || power?.isPowerSaveMode == true || thermal >= 3 -> OrbGraphicsQuality.LOW
            thermal >= 2 -> OrbGraphicsQuality.BALANCED
            else -> OrbGraphicsQuality.ULTRA
        }
        budget.setLimits(requested, cap)
        light = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_NO
        refreshAfterMs = nowMs + 1_000L
    }

    private fun transitionPalette(next: OrbPalette, nowMs: Long, reduced: Boolean): OrbPalette {
        if (reduced) {
            targetPalette = next
            lastPalette = next
            paletteSteps = null
            return next
        }
        if (targetPalette != next) {
            targetPalette = next
            paletteStartedMs = nowMs
            val start = lastPalette
            paletteSteps = Array(9) { step ->
                val progress = step / 8f
                val eased = 1f - (1f - progress) * (1f - progress)
                OrbPalette(lerp(start.core, next.core, eased), lerp(start.rim, next.rim, eased),
                    lerp(start.accent, next.accent, eased), lerp(start.warn, next.warn, eased))
            }
        }
        paletteSteps?.let { steps ->
            val step = ((nowMs - paletteStartedMs) / 24L).toInt().coerceIn(0, steps.lastIndex)
            lastPalette = steps[step]
            if (step == steps.lastIndex) paletteSteps = null
        }
        return lastPalette
    }

    private fun palette(state: OrbState, executing: Boolean): OrbPalette {
        if (state == OrbState.ERROR) return OrbPalette.Cyan
        if (executing && state == OrbState.THINKING) return OrbPalette.Emerald
        if (state == OrbState.THINKING) return OrbPalette.Violet
        if (state == OrbState.MUTED || state == OrbState.OFFLINE) {
            return if (light) OrbPalette.SoftDaylight else OrbPalette.Graphite
        }
        return when (config.preset) {
            RealtimeOrbPreset.OBSIDIAN -> if (state != OrbState.IDLE) OrbPalette.Arc
                else if (light) OrbPalette.SoftDaylight else OrbPalette.Graphite
            RealtimeOrbPreset.QUANTUM -> OrbPalette.Cyan
            RealtimeOrbPreset.ETHEREAL -> OrbPalette.Ethereal
            RealtimeOrbPreset.AURORA -> OrbPalette.Emerald
            RealtimeOrbPreset.ARC -> OrbPalette.Arc
            RealtimeOrbPreset.MINIMAL -> OrbPalette.Minimal
            RealtimeOrbPreset.CUSTOM -> customPalette
        }
    }
}
