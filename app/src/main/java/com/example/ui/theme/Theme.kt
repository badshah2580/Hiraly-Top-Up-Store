package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val HiralyColorScheme = darkColorScheme(
    primary = HiralyMagenta,
    onPrimary = Color.White,
    primaryContainer = HiralyObsidianCard,
    onPrimaryContainer = HiralyMagentaBright,
    secondary = HiralyViolet,
    onSecondary = Color.White,
    tertiary = HiralyMagentaBright,
    onTertiary = HiralyObsidian,
    background = HiralyObsidian,
    onBackground = HiralyTextPrimary,
    surface = HiralyObsidianSurface,
    onSurface = HiralyTextPrimary,
    surfaceVariant = HiralyObsidianCard,
    onSurfaceVariant = HiralyTextSecondary,
    outline = HiralyOutline,
    outlineVariant = HiralyObsidianCard,
    error = HiralyError,
)

private val HiralyShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun HiralyTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = HiralyColorScheme,
        typography = Typography,
        shapes = HiralyShapes,
        content = content,
    )
}
