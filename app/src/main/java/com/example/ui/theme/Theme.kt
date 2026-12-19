package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val BhaiDarkColorScheme = darkColorScheme(
    primary = AuroraMint,
    onPrimary = OnMintDark,
    primaryContainer = DeepMintContainer,
    onPrimaryContainer = SoftMint,
    secondary = SolarAmber,
    onSecondary = OnMintDark,
    secondaryContainer = DeepAmberContainer,
    onSecondaryContainer = SoftAmber,
    tertiary = QuantumViolet,
    onTertiary = ObsidianVoid,
    tertiaryContainer = DeepVioletContainer,
    onTertiaryContainer = SoftViolet,
    error = CoralError,
    onError = ObsidianVoid,
    errorContainer = DeepErrorContainer,
    onErrorContainer = CoralError,
    background = ObsidianVoid,
    onBackground = TextPrimaryDark,
    surface = MidnightSlate,
    onSurface = TextPrimaryDark,
    surfaceVariant = GraphiteSurface,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = MidnightSlate,
    surfaceContainer = GraphiteSurface,
    surfaceContainerHigh = ElevatedSlate,
    surfaceContainerHighest = ElevatedSlate,
    outline = SlateBorder,
    outlineVariant = SlateBorder.copy(alpha = 0.55f),
)

private val BhaiLightColorScheme = lightColorScheme(
    primary = DeepEmeraldPrimary,
    onPrimary = PureSurface,
    primaryContainer = LightMintContainer,
    onPrimaryContainer = OnMintDark,
    secondary = LightAmberSecondary,
    onSecondary = PureSurface,
    secondaryContainer = LightAmberContainer,
    onSecondaryContainer = TextPrimaryLight,
    tertiary = LightVioletTertiary,
    onTertiary = PureSurface,
    tertiaryContainer = LightVioletContainer,
    onTertiaryContainer = LightVioletTertiary,
    error = LightError,
    onError = PureSurface,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightError,
    background = CloudCanvas,
    onBackground = TextPrimaryLight,
    surface = PureSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = SoftMistSurface,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = PureSurface,
    surfaceContainerLow = CloudCanvas,
    surfaceContainer = SoftMistSurface,
    surfaceContainerHigh = SoftMistSurface,
    surfaceContainerHighest = LightBorder,
    outline = LightBorder,
    outlineVariant = LightBorder.copy(alpha = 0.65f),
)

val BhaiShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun BhaiAgentTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) BhaiDarkColorScheme else BhaiLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = BhaiTypography,
        shapes = BhaiShapes,
        content = content,
    )
}
