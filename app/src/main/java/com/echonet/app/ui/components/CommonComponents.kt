package com.echonet.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echonet.app.ui.theme.AmbientCrisisGlow
import com.echonet.app.ui.theme.AmbientPeacetimeGlow
import com.echonet.app.ui.theme.AmbientRescueGlow
import com.echonet.app.ui.theme.Background
import com.echonet.app.ui.theme.BackgroundBottom
import com.echonet.app.ui.theme.CardGlass
import com.echonet.app.ui.theme.Foreground
import com.echonet.app.ui.theme.GlassRimTop
import com.echonet.app.ui.theme.MutedForeground
import com.echonet.app.ui.theme.Signal
import com.echonet.app.ui.theme.glassmorphism
import com.echonet.app.ui.theme.tintedGlass

/**
 * Full-screen atmospheric obsidian glass backdrop with subtle radial ambient glow orbs
 * so frosted translucent glass cards visibly catch light and depth across the entire app.
 */
@Composable
fun GlassyBackdrop(
    isCrisis: Boolean = false,
    isRescueVerified: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val primaryGlow by animateColorAsState(
        targetValue = when {
            isCrisis -> AmbientCrisisGlow
            isRescueVerified -> AmbientRescueGlow
            else -> AmbientPeacetimeGlow
        },
        animationSpec = tween(700),
        label = "primary_ambient_glow"
    )
    val secondaryGlow by animateColorAsState(
        targetValue = when {
            isCrisis -> Color(0xFF28120B)
            isRescueVerified -> Signal.copy(alpha = 0.22f)
            else -> Color(0xFF0E1D33)
        },
        animationSpec = tween(700),
        label = "secondary_ambient_glow"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Background, Color(0xFF060A14), BackgroundBottom)
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.maxDimension <= 0f) return@Canvas
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryGlow.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(size.width * 0.15f, size.height * 0.10f),
                    radius = size.maxDimension * 0.55f
                ),
                center = Offset(size.width * 0.15f, size.height * 0.10f),
                radius = size.maxDimension * 0.55f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondaryGlow.copy(alpha = 0.45f), Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.72f),
                    radius = size.maxDimension * 0.50f
                ),
                center = Offset(size.width * 0.88f, size.height * 0.72f),
                radius = size.maxDimension * 0.50f
            )
        }
        content()
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = Foreground,
            style = MaterialTheme.typography.titleMedium
        )
        action?.invoke()
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier
) {
    EchoNetCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(Color.White.copy(alpha = 0.06f), CircleShape)
                    .border(1.dp, GlassRimTop.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MutedForeground,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = message,
                color = MutedForeground,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun Badge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
            .border(
                width = 1.dp,
                color = color.copy(alpha = 0.45f),
                shape = RoundedCornerShape(20.dp)
            )
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun GlassyPill(
    text: String,
    accentColor: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .tintedGlass(accentColor = accentColor, shape = RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = text,
            color = Foreground,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun EchoNetCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    accentTint: Color? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable () -> Unit
) {
    val glassModifier = if (accentTint != null) {
        Modifier.tintedGlass(accentColor = accentTint, shape = shape)
    } else {
        Modifier.glassmorphism(shape = shape, backgroundColor = CardGlass, borderColor = GlassRimTop)
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(glassModifier)
            .padding(contentPadding)
    ) {
        content()
    }
}
