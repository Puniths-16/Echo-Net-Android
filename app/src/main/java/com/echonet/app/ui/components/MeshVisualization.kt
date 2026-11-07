package com.echonet.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echonet.app.data.model.MeshNode
import com.echonet.app.data.model.NodeRole
import com.echonet.app.ui.theme.Accent
import com.echonet.app.ui.theme.Crisis
import com.echonet.app.ui.theme.Foreground
import com.echonet.app.ui.theme.MeshLine
import com.echonet.app.ui.theme.MutedForeground
import com.echonet.app.ui.theme.NodeRelay
import com.echonet.app.ui.theme.Signal

private data class NodePosition(
    val x: Float,
    val y: Float,
    val label: String,
    val role: NodeRole,
    val isGateway: Boolean = false
)

@Composable
fun MeshVisualization(
    nodes: List<MeshNode>,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "mesh_pulse")

    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500),
            repeatMode = RepeatMode.Restart
        ),
        label = "mesh_pulse_scale"
    )

    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500),
            repeatMode = RepeatMode.Restart
        ),
        label = "mesh_pulse_alpha"
    )

    val peerSlots = listOf(
        Pair(0.72f, 0.3f),
        Pair(0.25f, 0.25f),
        Pair(0.15f, 0.62f),
        Pair(0.8f, 0.75f),
        Pair(0.55f, 0.82f)
    )

    val nodePositions = buildList {
        add(NodePosition(0.5f, 0.5f, "You", NodeRole.ENDPOINT))
        nodes.take(peerSlots.size).forEachIndexed { index, peer ->
            val slot = peerSlots[index]
            add(NodePosition(slot.first, slot.second, peer.name, peer.role, peer.isGateway))
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val selfPos = Offset(
                    0.5f * size.width,
                    0.5f * size.height
                )

                // Draw dashed lines from self to each node
                val dashPathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(10f, 10f), 0f
                )

                for (i in 1 until nodePositions.size) {
                    val np = nodePositions[i]
                    val pos = Offset(np.x * size.width, np.y * size.height)
                    drawLine(
                        color = MeshLine,
                        start = selfPos,
                        end = pos,
                        strokeWidth = 1.5f,
                        pathEffect = dashPathEffect
                    )
                }

                // Draw pulse rings on each node
                for (i in nodePositions.indices) {
                    val np = nodePositions[i]
                    val pos = Offset(np.x * size.width, np.y * size.height)
                    val nodeColor = getNodeColor(np)
                    val baseRadius = if (i == 0) 24.dp.toPx() else 16.dp.toPx()

                    // Pulse ring
                    drawCircle(
                        color = nodeColor.copy(alpha = pulseAlpha * 0.3f),
                        radius = baseRadius * pulseScale,
                        center = pos,
                        style = Stroke(width = 1.5f)
                    )
                }

                // Draw node circles on top
                for (i in nodePositions.indices) {
                    val np = nodePositions[i]
                    val pos = Offset(np.x * size.width, np.y * size.height)
                    val nodeColor = getNodeColor(np)
                    val radius = if (i == 0) 12.dp.toPx() else 8.dp.toPx()

                    // Outer glow
                    drawCircle(
                        color = nodeColor.copy(alpha = 0.25f),
                        radius = radius * 1.4f,
                        center = pos
                    )

                    // Node circle
                    drawCircle(
                        color = nodeColor,
                        radius = radius,
                        center = pos
                    )

                    // Inner highlight
                    drawCircle(
                        color = Color.White.copy(alpha = 0.3f),
                        radius = radius * 0.4f,
                        center = Offset(pos.x - radius * 0.2f, pos.y - radius * 0.2f)
                    )
                }

                // Draw labels
                // (Note: Canvas doesn't support text directly, we use drawContext for labels)
            }

            // Overlay labels using Compose
            for (i in nodePositions.indices) {
                val np = nodePositions[i]
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                ) {
                    Text(
                        text = np.label,
                        color = Foreground.copy(alpha = 0.8f),
                        fontSize = 9.sp,
                        fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(
                                start = (np.x * 300).dp.coerceAtMost(280.dp),
                                top = ((np.y * 300) + 18).dp.coerceAtMost(290.dp)
                            )
                    )
                }
            }
        }

        // Legend
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendItem(color = Accent, label = "Relay")
            Spacer(modifier = Modifier.width(16.dp))
            LegendItem(color = Signal, label = "Gateway")
            Spacer(modifier = Modifier.width(16.dp))
            LegendItem(color = Crisis, label = "You")
        }
    }
}

@Composable
private fun LegendItem(
    color: Color,
    label: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(modifier = Modifier.size(8.dp)) {
            drawCircle(color = color)
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = MutedForeground,
            fontSize = 10.sp
        )
    }
}

private fun getNodeColor(nodePos: NodePosition): Color {
    return when {
        nodePos.label == "You" -> Accent
        nodePos.isGateway -> Signal
        nodePos.role == NodeRole.RELAY -> Accent
        nodePos.role == NodeRole.GATEWAY -> Signal
        else -> Accent
    }
}
