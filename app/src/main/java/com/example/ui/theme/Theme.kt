package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val JarvisDarkColorScheme = darkColorScheme(
    primary = CyanGlow,
    onPrimary = ObsidianBlack,
    primaryContainer = DeepBlue,
    onPrimaryContainer = CyanMuted,
    secondary = ElectricBlue,
    onSecondary = TextPrimary,
    secondaryContainer = SurfaceNavy,
    onSecondaryContainer = CyanMuted,
    tertiary = VioletAura,
    onTertiary = TextPrimary,
    tertiaryContainer = ColorTokens.SapphireContainer,
    onTertiaryContainer = VioletSoft,
    background = ObsidianBlack,
    onBackground = TextPrimary,
    surface = DeepNavy,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceNavy,
    onSurfaceVariant = TextSecondary,
    outline = BorderCyan,
    outlineVariant = BorderSubtle,
    error = AlertCrimson,
    onError = TextPrimary
)

private object ColorTokens {
    val SapphireContainer = Color(0xFF102552)
}

val JarvisShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun JarvisTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = JarvisDarkColorScheme,
        typography = JarvisTypography,
        shapes = JarvisShapes,
        content = content
    )
}
