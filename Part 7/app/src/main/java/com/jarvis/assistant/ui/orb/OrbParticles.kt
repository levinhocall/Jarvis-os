package com.jarvis.assistant.ui.orb

import android.graphics.Canvas
import android.graphics.Paint

/**
 * Project a fixed 3D constellation in three depth layers. The paint and coordinate
 * buffers are reused; each depth layer takes at most one batched Canvas draw.
 */
internal class OrbParticles {
    private val constellation = OrbParticleField()
    private val points = Array(OrbParticleField.DEPTH_LAYERS) {
        FloatArray(OrbParticleField.MAX_PARTICLES * 2)
    }
    private val used = IntArray(OrbParticleField.DEPTH_LAYERS)

    fun draw(
        canvas: Canvas,
        paint: Paint,
        cx: Float,
        cy: Float,
        radius: Float,
        motion: OrbMotion,
        count: Int,
        reduced: Boolean,
    ) {
        // The established renderer supplies the atmospheric extent (0.46 of the
        // viewport); its surface radius is 0.325 of the viewport.
        val sphere = radius * (0.325f / 0.46f)
        if (sphere <= 0f || count <= 0) return
        constellation.project(
            points, used, cx, cy, sphere, count,
            time = if (reduced) 0f else motion.time,
            amplitude = if (reduced) 0f else motion.rms,
            bass = if (reduced) 0f else motion.bass,
            mids = if (reduced) 0f else motion.mid,
            treble = if (reduced) 0f else motion.treble,
            inward = if (reduced) 0f else motion.mix[OrbState.THINKING.ordinal],
        )
        val oldAlpha = paint.alpha
        val oldWidth = paint.strokeWidth
        val oldCap = paint.strokeCap
        paint.strokeCap = Paint.Cap.ROUND
        val brightness = if (reduced) 0.70f else
            (0.62f + motion.energy * 0.27f + motion.treble * 0.11f).coerceIn(0.55f, 1f)
        for (layer in points.indices) {
            if (used[layer] == 0) continue
            paint.alpha = (LAYER_ALPHA[layer] * brightness).toInt()
            paint.strokeWidth = (sphere * LAYER_WIDTH[layer]).coerceAtLeast(MIN_WIDTH)
            canvas.drawPoints(points[layer], 0, used[layer], paint)
        }
        paint.alpha = oldAlpha
        paint.strokeWidth = oldWidth
        paint.strokeCap = oldCap
    }

    companion object {
        private val LAYER_ALPHA = intArrayOf(40, 96, 176)
        private val LAYER_WIDTH = floatArrayOf(0.009f, 0.013f, 0.019f)
        private const val MIN_WIDTH = 0.6f
    }
}
