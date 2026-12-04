package com.jarvis.assistant.ui.orb

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.jarvis.assistant.util.VisualMotionSettings
import kotlin.math.sin

/** Decorative only: the host presents the actual state in accessible text. */
enum class MiniOrbState {
    Idle, Active, Listening, Thinking, Researching, Coding, Executing, Waiting,
    Paused, Completed, Error, Offline
}

/**
 * No background loop, platform shader, or microphone is created. A visible host can reuse one
 * bounded clock across its cells via phase; no clock gives a stable still, suitable for lists.
 */
@Composable
fun MiniOrb(
    tint: Color,
    diameter: Dp,
    modifier: Modifier = Modifier,
    state: MiniOrbState = MiniOrbState.Idle,
    phase: (() -> Float)? = null
) {
    val context = LocalContext.current
    Box(modifier.size(diameter).drawWithCache {
        val axis = size.minDimension
        val r = axis * .41f
        val center = Offset(size.width / 2f, size.height / 2f)
        val color = when (state) {
            MiniOrbState.Error -> lerp(tint, Color(0xFFEA776D), .65f)
            MiniOrbState.Waiting -> lerp(tint, Color(0xFFD9AB68), .55f)
            MiniOrbState.Offline, MiniOrbState.Paused -> lerp(tint, Color(0xFF969EAD), .52f)
            else -> tint
        }
        val body = Brush.radialGradient(
            colors = listOf(lerp(color, Color.White, .83f), color, lerp(color, Color(0xFF132338), .64f)),
            center = center + Offset(-r * .35f, -r * .39f),
            radius = r * 1.5f
        )
        val points = arrayOf(Offset(.55f, -.18f), Offset(.22f, .51f), Offset(-.34f, .22f),
            Offset(-.66f, -.15f), Offset(.14f, -.68f), Offset(.47f, -.45f),
            Offset(-.26f, -.36f), Offset(.54f, .42f))
        onDrawBehind {
            val value = if (phase != null && !VisualMotionSettings.isReduced(context)) phase() else 0f
            val motion = if (value.isFinite()) sin((value % 1f) * 6.2831855f) else 0f
            val amount = when (state) {
                MiniOrbState.Offline, MiniOrbState.Paused, MiniOrbState.Error -> 0f
                MiniOrbState.Idle, MiniOrbState.Waiting -> .025f
                else -> .055f
            }
            scale(1f + motion * amount, pivot = center) {
                drawCircle(color.copy(alpha = .13f), r * 1.2f, center)
                drawCircle(body, r, center)
                for (i in points.indices) {
                    val p = points[i]
                    drawCircle(Color.White.copy(alpha = .23f + (i % 3) * .15f),
                        axis * (.012f + (i % 3) * .003f),
                        center + Offset(p.x * r + motion * r * .05f * (i % 3 - 1), p.y * r))
                }
            }
        }
    })
}
