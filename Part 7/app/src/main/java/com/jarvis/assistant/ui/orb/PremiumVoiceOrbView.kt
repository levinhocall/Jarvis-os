package com.jarvis.assistant.ui.orb

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import com.jarvis.assistant.data.model.VoicePresentationSnapshot
import com.jarvis.assistant.util.VisualMotionSettings
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Passive render surface. No microphone, session, or background work is owned here. */
class PremiumVoiceOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val sphere = Paint(Paint.ANTI_ALIAS_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val detail = Paint(Paint.ANTI_ALIAS_FLAG)
    private val crest = Path()
    private var realtime: RealtimeOrbSurface? = null
    private var facts: VoicePresentationSnapshot? = null
    private var executing = false
    private var brightenIdle = false
    private var startedAt = 0L
    private var fromColor = STANDBY
    private var drawnColor = STANDBY
    private var targetColor = STANDBY
    private var fromTilt = -27f
    private var drawnTilt = -27f
    private var targetTilt = -27f
    private var centerX = 0f
    private var centerY = 0f
    private var radius = 0f
    private var shaderColor = Color.TRANSPARENT

    init {
        // A host may make this view a control, but its changing colors are decorative.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun enableRealtimeVoiceSurface() {
        if (realtime == null) realtime = RealtimeOrbSurface(context)
        invalidate()
    }

    fun reloadRealtimeAppearance() {
        realtime?.refreshNow()
        invalidate()
    }

    fun submit(facts: VoicePresentationSnapshot) {
        this.facts = facts
        if (realtime != null) invalidate() else updateVisualState()
    }

    fun setExecuting(executing: Boolean) {
        if (this.executing == executing) return
        this.executing = executing
        if (realtime != null) invalidate() else updateVisualState()
    }

    /** Home can use the reference's blue rest accent; dedicated voice uses gray standby. */
    fun setHomeAccent(enabled: Boolean) {
        brightenIdle = enabled
        updateVisualState()
    }

    private fun updateVisualState() {
        val visualState = facts?.let {
            OrbPresentationMapper.map(it, SystemClock.elapsedRealtime()).state
        } ?: PlasmaVisualState.IDLE
        val next = when {
            visualState == PlasmaVisualState.ERROR -> 0xFFF66A77.toInt()
            executing -> 0xFF4CD6A3.toInt()
            visualState == PlasmaVisualState.LISTENING ||
                visualState == PlasmaVisualState.USER_SPEAKING -> 0xFF45C8E8.toInt()
            visualState == PlasmaVisualState.PROCESSING -> 0xFF9C80F3.toInt()
            visualState == PlasmaVisualState.AI_SPEAKING -> 0xFF589DFF.toInt()
            visualState == PlasmaVisualState.DISCONNECTED -> 0xFF7889A1.toInt()
            brightenIdle -> 0xFF579DFF.toInt()
            else -> STANDBY
        }
        val nextTilt = when {
            visualState == PlasmaVisualState.ERROR -> -12f
            executing -> -49f
            visualState == PlasmaVisualState.LISTENING ||
                visualState == PlasmaVisualState.USER_SPEAKING -> -43f
            visualState == PlasmaVisualState.PROCESSING -> -65f
            visualState == PlasmaVisualState.AI_SPEAKING -> -20f
            else -> -27f
        }
        if (next == targetColor && nextTilt == targetTilt) return
        fromColor = drawnColor
        fromTilt = drawnTilt
        targetColor = next
        targetTilt = nextTilt
        startedAt = if (isShown && windowVisibility == VISIBLE &&
            !VisualMotionSettings.isReduced(context)) SystemClock.uptimeMillis() else 0L
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        centerX = w * .5f
        centerY = h * .49f
        radius = min(w, h) * .29f
        shaderColor = Color.TRANSPARENT
        crest.rewind()
        val r = radius
        crest.moveTo(-r * .87f, r * .23f)
        crest.cubicTo(-r * .3f, r * .9f, r * .03f, -r * .72f, r * .79f, -r * .48f)
        crest.cubicTo(r * .44f, -r * .38f, r * .19f, r * .91f, -r * .87f, r * .23f)
        crest.close()
    }

    override fun onDetachedFromWindow() {
        realtime?.release()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) realtime?.pause() else if (realtime != null) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val surface = realtime
        if (surface != null) {
            val next = surface.draw(canvas, width.toFloat(), height.toFloat(), facts, executing,
                display?.refreshRate ?: 60f, isShown && windowVisibility == VISIBLE)
            if (next == 0L) postInvalidateOnAnimation()
            else if (next != null) postInvalidateDelayed(next)
            return
        }
        if (radius <= 0f) return
        val progress = if (startedAt == 0L || !isShown || windowVisibility != VISIBLE ||
            VisualMotionSettings.isReduced(context)) 1f
            else ((SystemClock.uptimeMillis() - startedAt) / 180f).coerceIn(0f, 1f)
        val eased = 1f - (1f - progress) * (1f - progress)
        drawnColor = ColorUtils.blendARGB(fromColor, targetColor, eased)
        drawnTilt = fromTilt + (targetTilt - fromTilt) * eased
        if (shaderColor != drawnColor) buildShading(drawnColor)
        canvas.save()
        canvas.translate(centerX, centerY)
        val r = radius
        canvas.drawCircle(0f, 0f, r * 1.72f, halo)
        detail.style = Paint.Style.FILL
        detail.color = ColorUtils.setAlphaComponent(drawnColor, 86)
        for (i in 0 until 36) {
            val angle = i * (Math.PI / 18)
            canvas.drawCircle((cos(angle) * r * 1.25).toFloat(),
                (sin(angle) * r * 1.25).toFloat(), r * .012f, detail)
        }

        canvas.drawCircle(0f, 0f, r, sphere)
        detail.color = ColorUtils.setAlphaComponent(drawnColor, 73)
        canvas.drawPath(crest, detail)
        detail.style = Paint.Style.STROKE
        detail.strokeWidth = (r * .012f).coerceAtLeast(1f)
        detail.color = ColorUtils.setAlphaComponent(drawnColor, 145)
        canvas.drawCircle(0f, 0f, r, detail)
        canvas.save()
        canvas.rotate(drawnTilt)
        canvas.drawArc(-r * 1.17f, -r * .41f, r * 1.17f, r * .41f, 8f, 171f, false, detail)
        detail.color = ColorUtils.setAlphaComponent(drawnColor, 57)
        canvas.drawArc(-r * 1.17f, -r * .41f, r * 1.17f, r * .41f, 187f, 173f, false, detail)
        canvas.restore()
        canvas.restore()
        if (progress < 1f) postInvalidateOnAnimation()
    }

    private fun buildShading(@ColorInt color: Int) {
        shaderColor = color
        val r = radius
        sphere.shader = RadialGradient(
            -.28f * r, -.34f * r, 1.42f * r,
            intArrayOf(
                ColorUtils.blendARGB(color, Color.WHITE, .80f),
                ColorUtils.blendARGB(color, Color.WHITE, .19f),
                ColorUtils.blendARGB(color, 0xFF0B1120.toInt(), .53f),
                0xFF0B1120.toInt()
            ),
            floatArrayOf(0f, .21f, .60f, 1f), Shader.TileMode.CLAMP
        )
        halo.shader = RadialGradient(
            0f, 0f, r * 1.72f,
            intArrayOf(Color.TRANSPARENT, ColorUtils.setAlphaComponent(color, 40), Color.TRANSPARENT),
            floatArrayOf(0f, .56f, 1f), Shader.TileMode.CLAMP
        )
    }

    private companion object {
        val STANDBY = 0xFF8D9CB5.toInt()
    }
}
