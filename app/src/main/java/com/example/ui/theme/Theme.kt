package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val SathiDarkColorScheme = darkColorScheme(
    primary = MintGreen,
    onPrimary = NavyBackground,
    primaryContainer = MintGreenContainer,
    onPrimaryContainer = MintGreenBright,
    secondary = TextSecondaryDark,
    onSecondary = NavyBackground,
    secondaryContainer = NavyElevated,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = MintGreenBright,
    onTertiary = NavyBackground,
    background = NavyBackground,
    onBackground = TextPrimaryDark,
    surface = NavySurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = NavySurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    outline = NavyOutline,
    error = ErrorCrimson,
    onError = Color.White
)

private val SathiLightColorScheme = lightColorScheme(
    primary = NavyBackground,
    onPrimary = TextPrimaryDark,
    primaryContainer = Color(0xFFD5F9EA),
    onPrimaryContainer = NavyBackground,
    secondary = MintGreenDark,
    onSecondary = Color.White,
    secondaryContainer = LightSurfaceVariant,
    onSecondaryContainer = TextPrimaryLight,
    tertiary = MintGreenDark,
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = LightOutline,
    error = ErrorCrimson,
    onError = Color.White
)

val SathiShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun SathiChatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SathiDarkColorScheme else SathiLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = SathiTypography,
        shapes = SathiShapes,
        content = content
    )
}
