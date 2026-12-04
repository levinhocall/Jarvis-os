package com.jarvis.assistant.ui.orb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbParticleFieldTest {
    private val field = OrbParticleField()

    private class Frame {
        val points = Array(OrbParticleField.DEPTH_LAYERS) {
            FloatArray(2 * OrbParticleField.MAX_PARTICLES)
        }
        val used = IntArray(OrbParticleField.DEPTH_LAYERS)
    }

    private fun frame(
        count: Int,
        time: Float = 1f,
        amplitude: Float = 0f,
        bass: Float = 0f,
        inward: Float = 0f,
    ) = Frame().also {
        field.project(it.points, it.used, 0f, 0f, 100f, count, time, amplitude, bass, 0f, 0f, inward)
    }

    @Test
    fun projectsThreeDepthLayersAndClampsCapacity() {
        val output = frame(Int.MAX_VALUE, amplitude = 1f, bass = 1f)
        assertEquals(2 * OrbParticleField.MAX_PARTICLES, output.used.sum())
        for (layer in output.points.indices) {
            assertTrue(output.used[layer] > 0)
            assertTrue(output.points[layer].take(output.used[layer]).all { it.isFinite() && it in -180f..180f })
        }
        assertEquals(0, frame(-5).used.sum())
    }

    @Test
    fun increasingQualityKeepsExistingProjectedParticles() {
        val low = frame(60)
        val high = frame(240)
        for (layer in low.points.indices) {
            assertArrayEquals(
                low.points[layer].copyOf(low.used[layer]),
                high.points[layer].copyOf(low.used[layer]),
                0f,
            )
        }
    }

    @Test
    fun staticProjectionIsDeterministicAndDoesNotReactToInvalidAudio() {
        val first = frame(90, time = 0f)
        val second = frame(90, time = 0f, amplitude = Float.NaN, bass = Float.POSITIVE_INFINITY)
        for (layer in first.points.indices) {
            assertArrayEquals(first.points[layer], second.points[layer], 0f)
        }
    }

    @Test
    fun actualBandEnergyExpandsWhileThinkingContracts() {
        fun meanDistanceSquared(frame: Frame): Double {
            var sum = 0.0
            for (layer in frame.points.indices) {
                for (i in 0 until frame.used[layer]) {
                    val value = frame.points[layer][i]
                    sum += value * value
                }
            }
            return sum * 2 / frame.used.sum()
        }
        val baseline = meanDistanceSquared(frame(80))
        assertTrue(meanDistanceSquared(frame(80, bass = 1f)) > baseline)
        assertTrue(meanDistanceSquared(frame(80, inward = 1f)) < baseline)
    }
}
