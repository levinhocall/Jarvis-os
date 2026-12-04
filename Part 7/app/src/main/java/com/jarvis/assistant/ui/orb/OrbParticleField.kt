package com.jarvis.assistant.ui.orb

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Pure projection math; owns no Android, recorder, or session state. */
internal class OrbParticleField {
    private val seeds = FloatArray(MAX_PARTICLES * STRIDE)

    init {
        for (i in 0 until MAX_PARTICLES) {
            val offset = i * STRIDE
            // Low-discrepancy coordinates give every quality tier an evenly
            // populated sphere. More particles add detail, not a new pattern.
            val z = 2f * fraction((i + 0.5) * 0.754877666) - 1f
            val angle = TAU * fraction((i + 0.5) * 0.569840291)
            val plane = sqrt((1f - z * z).coerceAtLeast(0f))
            val radial = fraction((i + 0.5) * 0.438579021)
            val extent = if (i % 9 == 0) 1.13f + radial * 0.19f else 0.70f + radial * 0.30f
            seeds[offset] = cos(angle) * plane * extent
            seeds[offset + 1] = sin(angle) * plane * extent
            seeds[offset + 2] = z * extent
        }
    }

    /** [used] is a float count for Canvas.drawPoints, not the particle count. */
    fun project(
        output: Array<FloatArray>,
        used: IntArray,
        cx: Float,
        cy: Float,
        radius: Float,
        count: Int,
        time: Float,
        amplitude: Float,
        bass: Float,
        mids: Float,
        treble: Float,
        inward: Float,
    ) {
        used.fill(0)
        val yaw = time * 0.17f
        val pitch = 0.26f + sin(time * 0.21f) * 0.13f
        val cYaw = cos(yaw)
        val sYaw = sin(yaw)
        val cPitch = cos(pitch)
        val sPitch = sin(pitch)
        val amplitudeScale = 1f + finiteUnit(amplitude) * 0.045f - finiteUnit(inward) * 0.07f
        val bassScale = finiteUnit(bass) * 0.10f
        val current = sin(time * 0.67f) * (0.019f + finiteUnit(mids) * 0.036f)
        val shimmer = finiteUnit(treble) * 0.04f
        for (i in 0 until count.coerceIn(0, MAX_PARTICLES)) {
            val p = i * STRIDE
            val x = seeds[p]
            val y = seeds[p + 1]
            val z = seeds[p + 2]
            val rotatedX = x * cYaw + z * sYaw
            val yawZ = z * cYaw - x * sYaw
            val rotatedY = y * cPitch - yawZ * sPitch
            val depth = y * sPitch + yawZ * cPitch
            // Spread on measured bass, with a gentle depth-dependent shear.
            // Treble nudges only the sparse detached layer; no artificial peaks.
            val expansion = amplitudeScale + bassScale * (0.52f + depth * 0.28f) +
                if (i % 9 == 0) shimmer else 0f
            val perspective = 3.8f / (3.8f - depth)
            val viewScale = radius * perspective * expansion
            val layer = if (depth < -0.27f) 0 else if (depth < 0.44f) 1 else 2
            val at = used[layer]
            output[layer][at] = cx + (rotatedX + rotatedY * current) * viewScale
            output[layer][at + 1] = cy + (rotatedY - rotatedX * current) * viewScale
            used[layer] = at + 2
        }
    }

    private fun finiteUnit(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    private fun fraction(value: Double): Float = (value - value.toInt()).toFloat()

    companion object {
        const val MAX_PARTICLES = 1536
        const val DEPTH_LAYERS = 3
        private const val STRIDE = 3
        private const val TAU = 6.2831855f
    }
}
