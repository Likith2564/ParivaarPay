package com.parivaarpay.composeapp.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val BrandBlue = Color(0xFF1F5FBF)
val BrandBlueDark = Color(0xFF163F82)
val BrandGreen = Color(0xFF1B8A4B)
val BrandGreenSoft = Color(0xFFE3F4EA)
val BrandRed = Color(0xFFB3261E)
val BrandRedSoft = Color(0xFFFCE8E6)
val BrandYellow = Color(0xFF8A5A00)
val BrandYellowSoft = Color(0xFFFFF4D6)
val BrandSurface = Color(0xFFF7F8FC)
val BrandCard = Color(0xFFFFFFFF)
val BrandText = Color(0xFF1A1C1E)
val BrandMuted = Color(0xFF5C6370)

private val ParivaarColors = lightColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7FA),
    onPrimaryContainer = BrandBlueDark,
    secondary = BrandGreen,
    onSecondary = Color.White,
    secondaryContainer = BrandGreenSoft,
    onSecondaryContainer = Color(0xFF0C3D22),
    error = BrandRed,
    onError = Color.White,
    errorContainer = BrandRedSoft,
    onErrorContainer = Color(0xFF5F1410),
    background = BrandSurface,
    onBackground = BrandText,
    surface = BrandCard,
    onSurface = BrandText,
    surfaceVariant = Color(0xFFEEF0F5),
    onSurfaceVariant = BrandMuted,
    outline = Color(0xFFB9BEC8),
)

private val ParivaarTypography = Typography(
    headlineLarge = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
)

/** Large-type, high-contrast theme for the parent's Maa mode (PRODUCT §8.2). */
private val MaaTypography = Typography(
    displayLarge = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold, lineHeight = 50.sp),
    displayMedium = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Bold, lineHeight = 42.sp),
    headlineLarge = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
    titleLarge = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp),
    titleMedium = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
    bodyLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp),
    bodyMedium = TextStyle(fontSize = 19.sp, lineHeight = 26.sp),
    labelLarge = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
    labelMedium = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun ParivaarPayTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ParivaarColors, typography = ParivaarTypography, content = content)
}

@Composable
fun MaaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ParivaarColors.copy(
            primary = BrandBlueDark,
            primaryContainer = Color(0xFFE6EEFB),
        ),
        typography = MaaTypography,
        content = content,
    )
}
