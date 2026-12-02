package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = SignalCoral,
    onPrimary = Color.White,
    primaryContainer = SignalCoralDark,
    onPrimaryContainer = SignalCoralLight,
    secondary = ElectricCyan,
    onSecondary = Color(0xFF002126),
    secondaryContainer = ElectricCyanDark,
    onSecondaryContainer = ElectricCyanLight,
    tertiary = AmberMeter,
    onTertiary = Color(0xFF261900),
    tertiaryContainer = AmberMeterDark,
    onTertiaryContainer = Color(0xFFFFE09B),
    background = StudioObsidian,
    onBackground = StudioTextPrimary,
    surface = StudioPanel,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioPadRecess,
    onSurfaceVariant = StudioTextSecondary,
    surfaceContainerLowest = StudioObsidian,
    surfaceContainerLow = StudioPanel,
    surfaceContainer = StudioPanelElevated,
    surfaceContainerHigh = StudioPadRecess,
    outline = StudioBorder,
    outlineVariant = Color(0xFF282D40),
    error = StudioAlertRed,
    onError = Color.White,
)

private val LightColorScheme = lightColorScheme(
    primary = LightSignalCoral,
    onPrimary = Color.White,
    primaryContainer = LightCoralContainer,
    onPrimaryContainer = Color(0xFF3E0E00),
    secondary = LightCyan,
    onSecondary = Color.White,
    secondaryContainer = LightCyanContainer,
    onSecondaryContainer = Color(0xFF002026),
    tertiary = LightAmber,
    onTertiary = Color.White,
    tertiaryContainer = LightAmberContainer,
    onTertiaryContainer = Color(0xFF291800),
    background = AluminumBg,
    onBackground = AluminumTextPrimary,
    surface = AluminumSurface,
    onSurface = AluminumTextPrimary,
    surfaceVariant = AluminumSurfaceVariant,
    onSurfaceVariant = AluminumTextSecondary,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = AluminumSurface,
    surfaceContainer = Color(0xFFEFEDE7),
    surfaceContainerHigh = AluminumSurfaceVariant,
    outline = AluminumBorder,
    outlineVariant = Color(0xFFDCD9D0),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
)

val SoundVaultShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SoundVaultTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = SoundVaultShapes,
        content = content,
    )
}
