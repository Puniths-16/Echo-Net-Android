package com.echonet.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val EchoNetColorScheme = darkColorScheme(
    primary = Accent,
    onPrimary = PrimaryForeground,
    secondary = Signal,
    onSecondary = PrimaryForeground,
    tertiary = Warning,
    onTertiary = PrimaryForeground,
    background = Background,
    onBackground = Foreground,
    surface = Card,
    onSurface = Foreground,
    surfaceVariant = CardElevated,
    onSurfaceVariant = MutedForeground,
    error = Crisis,
    onError = PrimaryForeground,
    outline = Border,
    outlineVariant = Border
)

@Composable
fun EchoNetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EchoNetColorScheme,
        typography = EchoNetTypography,
        content = content
    )
}
