package com.echonet.app.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.*

/**
 * A performance-safe glassmorphism modifier.
 * Avoids heavy blur on low-end devices by relying primarily on 
 * translucency + borders for depth, making it battery and GPU efficient.
 */
fun Modifier.glassmorphism(
    shape: Shape = RoundedCornerShape(24.dp),
    backgroundColor: Color = CardGlass,
    borderColor: Color = Border.copy(alpha = 0.5f)
): Modifier = composed {
    this
        .clip(shape)
        .background(backgroundColor)
        .border(1.dp, borderColor, shape)
}

/**
 * Cinematic press feedback.
 * Scales the component down smoothly when pressed without a ripple.
 */
fun Modifier.pressFeedback(
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "press_scale"
    )

    this
        .scale(scale)
        .clickable(
            interactionSource = interactionSource,
            indication = null, // Disable default ripple for premium feel
            onClick = onClick
        )
}

/**
 * Advanced visual polish: Skeleton Shimmer Loader
 * Animates a soft metallic highlight across the component to indicate loading state.
 */
fun Modifier.shimmer(): Modifier = composed {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val transition = rememberInfiniteTransition(label = "shimmer")
    
    // Safely handle layout dimensions for the sweep
    val width = if (size.width > 0) size.width.toFloat() else 1000f
    val height = if (size.height > 0) size.height.toFloat() else 1000f
    
    val startOffsetX by transition.animateFloat(
        initialValue = -width,
        targetValue = width * 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing)
        ),
        label = "shimmer_x"
    )

    this
        .onGloballyPositioned { coordinates -> size = coordinates.size }
        .background(
            brush = Brush.linearGradient(
                colors = listOf(
                    CardGlass,
                    Border.copy(alpha = 0.4f),
                    CardGlass
                ),
                start = Offset(startOffsetX, 0f),
                end = Offset(startOffsetX + width, height)
            )
        )
}
