package com.jarvis.assistant.ui.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** Presentation identities only. Selecting an identity neither creates nor starts an agent. */
enum class DotAccent(val tint: Color) {
    Developer(Color(0xFF579DFF)), Research(Color(0xFFAF9DF8)),
    Automation(Color(0xFF44C79A)), Creative(Color(0xFF48BCBD)),
    Security(Color(0xFFE5AC64)), Personal(Color(0xFFE68BAA)),
    DevOps(Color(0xFF8895FB))
}

@Immutable
data class DotIdentityUi(
    val displayName: String,
    val statusLabel: String,
    val tint: Color
)

/** The caller supplies a real status label or leaves it blank; color identifies the Dot, not its status. */
@Composable
fun DotIdentityRow(identity: DotIdentityUi, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(JarvisDesign.contentGap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(JarvisDesign.contentGap)
    ) {
        Canvas(Modifier.size(40.dp)) {
            val radius = size.minDimension * .43f
            drawCircle(identity.tint.copy(alpha = .14f), radius = size.minDimension * .5f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = .90f), identity.tint, identity.tint.copy(alpha = .38f)),
                    center = Offset(center.x - radius * .31f, center.y - radius * .38f),
                    radius = radius * 1.52f
                ),
                radius = radius
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(identity.displayName, style = MaterialTheme.typography.titleMedium)
            if (identity.statusLabel.isNotBlank()) {
                Text(identity.statusLabel, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Reusable synthetic-free display for a real repository, workflow, patch or artifact. */
@Immutable
data class WorkspaceItemUi(
    val title: String,
    val detail: String,
    val revision: String? = null,
    val statusLabel: String? = null
)

@Composable
fun WorkspaceItemCard(item: WorkspaceItemUi, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(JarvisDesign.controlRadius),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(JarvisDesign.contentGap),
            verticalArrangement = Arrangement.spacedBy(JarvisDesign.compactGap)
        ) {
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            Text(item.detail, style = MaterialTheme.typography.bodyMedium)
            item.statusLabel?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item.revision?.takeIf { it.isNotBlank() }?.let {
                Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
