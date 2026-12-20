package com.parivaarpay.composeapp.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Tabular numerals keep rupee amounts aligned on every screen.
private const val TABULAR = "tnum"

/** Shared brand typography for both themes (docs/UI_DESIGN_SPEC.md §2). */
object ParivaarType {
    // ----- Maa Theme: large-type, high-contrast, voice-first -----
    val MaaAmountHero = TextStyle(
        fontSize = 52.sp,
        fontWeight = FontWeight.ExtraBold,
        lineHeight = 60.sp,
        fontFeatureSettings = TABULAR,
    )
    val MaaDisplayTitle = TextStyle(
        fontSize = 28.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 36.sp,
    )
    val MaaButtonLarge = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 28.sp,
    )
    val MaaBodyLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 28.sp,
    )
    val MaaLabelMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 22.sp,
    )

    // ----- Family Theme: crisp, modern fintech -----
    val FamilyAmountLarge = TextStyle(
        fontSize = 36.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 44.sp,
        fontFeatureSettings = TABULAR,
    )
    val AmountCard = TextStyle(
        fontSize = 32.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 38.sp,
        fontFeatureSettings = TABULAR,
    )
    val FamilyHeadline = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 28.sp,
    )
    val FamilyTitleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 22.sp,
    )
    val FamilyBodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp,
    )
    val FamilyCaption = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 16.sp,
    )
    val SectionLabel = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 16.sp,
        letterSpacing = 0.8.sp,
    )
    val VpaMono = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 18.sp,
        fontFamily = FontFamily.Monospace,
    )
}

/** MaterialTypography for Family mode (crisp fintech). */
val FamilyTypography = Typography(
    displayLarge = ParivaarType.FamilyAmountLarge,
    displayMedium = ParivaarType.FamilyAmountLarge,
    displaySmall = ParivaarType.AmountCard,
    headlineLarge = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp),
    headlineMedium = ParivaarType.FamilyHeadline,
    headlineSmall = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
    titleMedium = ParivaarType.FamilyTitleMedium,
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 24.sp),
    bodyMedium = ParivaarType.FamilyBodyMedium,
    bodySmall = ParivaarType.FamilyCaption,
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp),
    labelSmall = ParivaarType.FamilyCaption,
)

/** MaterialTypography for Maa mode (large-type, high-contrast). */
val MaaTypography = Typography(
    displayLarge = ParivaarType.MaaAmountHero,
    displayMedium = TextStyle(
        fontSize = 40.sp,
        fontWeight = FontWeight.ExtraBold,
        lineHeight = 48.sp,
        fontFeatureSettings = TABULAR,
    ),
    displaySmall = ParivaarType.MaaDisplayTitle,
    headlineLarge = ParivaarType.MaaDisplayTitle,
    headlineMedium = ParivaarType.MaaDisplayTitle,
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
    titleMedium = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleSmall = ParivaarType.MaaLabelMedium,
    bodyLarge = ParivaarType.MaaBodyLarge,
    bodyMedium = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Normal, lineHeight = 26.sp),
    bodySmall = ParivaarType.MaaLabelMedium,
    labelLarge = ParivaarType.MaaButtonLarge,
    labelMedium = ParivaarType.MaaLabelMedium,
    labelSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 18.sp),
)
