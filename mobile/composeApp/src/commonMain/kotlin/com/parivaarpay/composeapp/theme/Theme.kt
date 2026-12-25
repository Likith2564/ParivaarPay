package com.parivaarpay.composeapp.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

/** True while rendering the parent's (Maa) visual world. */
val LocalMaaMode = staticCompositionLocalOf { false }

/** True when the system asks apps to remove animations. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Active script-aware brand family (Manrope / Noto Devanagari / Noto Kannada). */
val LocalBrandFont = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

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

private fun Typography.withFamily(family: FontFamily): Typography = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

/** Applies the active brand font to a shared typography style. */
@Composable
@ReadOnlyComposable
fun brandStyle(base: TextStyle): TextStyle = base.copy(fontFamily = LocalBrandFont.current)

/**
 * Family-mode theme (crisp fintech). Also the default for onboarding.
 * Maa mode uses [MaaTheme] for its large-type accessibility scale.
 */
@Composable
fun ParivaarPayTheme(content: @Composable () -> Unit) {
    val family = brandFontFamily()
    CompositionLocalProvider(LocalMaaMode provides false, LocalBrandFont provides family) {
        MaterialTheme(
            colorScheme = LightColors,
            typography = FamilyTypography.withFamily(family),
            content = content,
        )
    }
}

/** Large-type, high-contrast theme for the parent's Maa mode (PRODUCT §8.2). */
@Composable
fun MaaTheme(content: @Composable () -> Unit) {
    val family = brandFontFamily()
    CompositionLocalProvider(LocalMaaMode provides true, LocalBrandFont provides family) {
        MaterialTheme(
            colorScheme = LightColors,
            typography = MaaTypography.withFamily(family),
            content = content,
        )
    }
}
