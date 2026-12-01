package com.arslan.drivebox.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object DriveBoxColors {
    val Background = Color(0xFF090B10)
    val Surface = Color(0xFF121621)
    val SurfaceElevated = Color(0xFF1A2030)
    val CardBorder = Color(0xFF252E42)
    val Primary = Color(0xFF4F8CFF)
    val Secondary = Color(0xFF7C5CFF)
    val AccentGold = Color(0xFFF5B942)
    val Success = Color(0xFF2ECC71)
    val Danger = Color(0xFFFF5A6E)
    val TextPrimary = Color(0xFFF4F7FF)
    val TextSecondary = Color(0xFF9AA7C0)
    val TextMuted = Color(0xFF6B7892)
}

private val DriveBoxDarkColorScheme = darkColorScheme(
    primary = DriveBoxColors.Primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1A3366),
    onPrimaryContainer = Color(0xFFD8E5FF),
    secondary = DriveBoxColors.Secondary,
    onSecondary = Color.White,
    background = DriveBoxColors.Background,
    onBackground = DriveBoxColors.TextPrimary,
    surface = DriveBoxColors.Surface,
    onSurface = DriveBoxColors.TextPrimary,
    surfaceVariant = DriveBoxColors.SurfaceElevated,
    onSurfaceVariant = DriveBoxColors.TextSecondary,
    outline = DriveBoxColors.CardBorder,
    error = DriveBoxColors.Danger,
    onError = Color.White
)

@Composable
fun DriveBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DriveBoxDarkColorScheme,
        content = content
    )
}
