package com.parivaarpay.composeapp.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** True while rendering the parent's (Maa) visual world. */
val LocalMaaMode = staticCompositionLocalOf { false }

private val LightColors = lightColorScheme(
    primary = BrandEmerald700,
    onPrimary = Color.White,
    primaryContainer = BrandEmerald50,
    onPrimaryContainer = BrandEmerald900,
    secondary = BrandEmerald600,
    onSecondary = Color.White,
    secondaryContainer = BrandEmerald100,
    onSecondaryContainer = BrandEmerald900,
    tertiary = InfoBlueText,
    onTertiary = Color.White,
    tertiaryContainer = InfoBlueBg,
    onTertiaryContainer = InfoBlueText,
    error = RiskRedText,
    onError = Color.White,
    errorContainer = RiskRedBg,
    onErrorContainer = Color(0xFF7F1D1D),
    background = SurfaceCanvas,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceSubtle,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    outlineVariant = BorderSubtle,
    scrim = Color(0x66000000),
)

/**
 * Family-mode theme (crisp fintech). Also the default for onboarding.
 * Maa mode uses [MaaTheme] for its large-type accessibility scale.
 */
@Composable
fun ParivaarPayTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMaaMode provides false) {
        MaterialTheme(
            colorScheme = LightColors,
            typography = FamilyTypography,
            content = content,
        )
    }
}

/** Large-type, high-contrast theme for the parent's Maa mode (PRODUCT §8.2). */
@Composable
fun MaaTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMaaMode provides true) {
        MaterialTheme(
            colorScheme = LightColors,
            typography = MaaTypography,
            content = content,
        )
    }
}
