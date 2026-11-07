package com.echonet.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.echonet.app.ui.theme.Accent
import com.echonet.app.ui.theme.Border
import com.echonet.app.ui.theme.Crisis
import com.echonet.app.ui.theme.Warning

@Composable
fun SignalStrength(
    strength: Int,
    size: String = "md",
    modifier: Modifier = Modifier
) {
    val maxHeight = if (size == "sm") 12.dp else 16.dp
    val barWidth = if (size == "sm") 3.dp else 4.dp
    val spacing = if (size == "sm") 1.5.dp else 2.dp

    val activeColor = when {
        strength >= 70 -> Accent
        strength >= 40 -> Warning
        else -> Crisis
    }

    val inactiveColor = Border.copy(alpha = 0.4f)

    val activeBars = when {
        strength >= 80 -> 4
        strength >= 60 -> 3
        strength >= 35 -> 2
        strength > 0 -> 1
        else -> 0
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.Bottom
    ) {
        for (i in 0 until 4) {
            val barHeight = maxHeight * (0.25f + 0.25f * i)
            val isActive = i < activeBars
            SignalBar(
                height = barHeight,
                width = barWidth,
                color = if (isActive) activeColor else inactiveColor
            )
        }
    }
}

@Composable
private fun SignalBar(
    height: Dp,
    width: Dp,
    color: Color
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(1.dp))
            .background(color)
    )
}
