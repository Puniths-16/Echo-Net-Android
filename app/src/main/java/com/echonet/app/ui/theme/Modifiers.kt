package com.echonet.app.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Unified Frosted Specular Glass modifier used across the entire ECHO-NET application.
 * Combines translucent dark-slate gradient fill with a top specular sheen and
 * luminous gradient hairline border so glass panels catch ambient depth cleanly at 60fps.
 */
fun Modifier.glassmorphism(
    shape: Shape = RoundedCornerShape(20.dp),
    backgroundColor: Color = CardGlass,
    borderColor: Color = GlassRimTop
): Modifier = composed {
    this
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    backgroundColor.copy(alpha = (backgroundColor.alpha + 0.10f).coerceAtMost(0.92f)),
                    backgroundColor.copy(alpha = (backgroundColor.alpha - 0.12f).coerceAtLeast(0.38f))
                )
            )
        )
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(GlassHighlightTop, Color.Transparent, GlassHighlightBottom)
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    borderColor,
                    borderColor.copy(alpha = borderColor.alpha * 0.45f),
                    GlassRimBottom
                )
            ),
            shape = shape
        )
}

/**
 * Accent-tinted frosted glass surface for mode banners, Rescue badges, and alerts.
 */
fun Modifier.tintedGlass(
    accentColor: Color,
    shape: Shape = RoundedCornerShape(20.dp),
    cornerRadius: Dp = 20.dp
): Modifier = composed {
    val resolvedShape = shape
    this
        .clip(resolvedShape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.22f),
                    CardGlass.copy(alpha = 0.72f)
                )
            )
        )
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(Color.White.copy(alpha = 0.08f), Color.Transparent)
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.55f),
                    accentColor.copy(alpha = 0.16f)
                )
            ),
            shape = resolvedShape
        )
}

/**
 * Cinematic press feedback with smooth tactile compression.
 */
fun Modifier.pressFeedback(
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = tween(durationMillis = 160),
        label = "press_scale"
    )

    this
        .scale(scale)
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
}

/**
 * Subtle metallic frosted shimmer for active scanning states.
 */
fun Modifier.shimmer(): Modifier = composed {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val transition = rememberInfiniteTransition(label = "shimmer")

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
                    Color.White.copy(alpha = 0.12f),
                    CardGlass
                ),
                start = Offset(startOffsetX, 0f),
                end = Offset(startOffsetX + width, height)
            )
        )
}
