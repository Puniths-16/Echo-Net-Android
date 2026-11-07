package com.echonet.app.ui.components

import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.echonet.app.ui.theme.Accent

@Composable
fun PulseRing(
    modifier: Modifier = Modifier,
    color: Color = Accent,
    size: Dp = 48.dp,
    durationMs: Int = 1500
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        PulseCircle(
            infiniteTransition = infiniteTransition,
            color = color,
            size = size,
            durationMs = durationMs,
            delayMs = 0
        )
        PulseCircle(
            infiniteTransition = infiniteTransition,
            color = color,
            size = size,
            durationMs = durationMs,
            delayMs = 500
        )
    }
}

@Composable
private fun PulseCircle(
    infiniteTransition: InfiniteTransition,
    color: Color,
    size: Dp,
    durationMs: Int,
    delayMs: Int
) {
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs, delayMillis = delayMs),
            repeatMode = RepeatMode.Restart
        ),
        label = "scale_$delayMs"
    )

    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs, delayMillis = delayMs),
            repeatMode = RepeatMode.Restart
        ),
        label = "alpha_$delayMs"
    )

    Canvas(modifier = Modifier.size(size)) {
        val radius = (this.size.minDimension / 2f) * scale
        drawCircle(
            color = color.copy(alpha = alpha),
            radius = radius,
            style = Stroke(width = 2.dp.toPx())
        )
    }
}
