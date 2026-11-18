package com.echonet.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val EchoNetColorScheme = darkColorScheme(
    primary = Accent,
    onPrimary = BackgroundBottom,
    secondary = Signal,
    onSecondary = PrimaryForeground,
    tertiary = Warning,
    onTertiary = BackgroundBottom,
    background = Background,
    onBackground = Foreground,
    surface = CardGlass,
    onSurface = Foreground,
    surfaceVariant = CardElevated,
    onSurfaceVariant = MutedForeground,
    error = Crisis,
    onError = PrimaryForeground,
    outline = Border,
    outlineVariant = GlassRimBottom
)

val EchoNetShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun EchoNetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EchoNetColorScheme,
        typography = EchoNetTypography,
        shapes = EchoNetShapes,
        content = content
    )
}
