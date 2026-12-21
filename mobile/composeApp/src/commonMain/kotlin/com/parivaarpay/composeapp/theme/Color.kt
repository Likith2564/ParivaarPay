package com.parivaarpay.composeapp.theme

import androidx.compose.ui.graphics.Color

// ---------------------------------------------------------------------------
// ParivaarPay design tokens (docs/UI_DESIGN_SPEC.md §1).
// Warm stone/linen neutrals + deep forest emerald primary. Avoid pure black
// and pure white-on-pure-white; cards sit on the linen canvas with hairline
// borders instead of heavy shadows.
// ---------------------------------------------------------------------------

// Brand emerald scale
val BrandEmerald900 = Color(0xFF064E3B)
val BrandEmerald700 = Color(0xFF047857)
val BrandEmerald600 = Color(0xFF059669)
val BrandEmerald100 = Color(0xFFD1FAE5)
val BrandEmerald50 = Color(0xFFECFDF5)

// Surfaces & neutrals
val SurfaceCanvas = Color(0xFFF8F7F4)
val SurfaceCard = Color(0xFFFFFFFF)
val SurfaceSubtle = Color(0xFFF1EFEA)
val TextPrimary = Color(0xFF1C1917)
val TextSecondary = Color(0xFF57534E)
val TextTertiary = Color(0xFF78716C)
val BorderSubtle = Color(0xFFE7E5E4)

// Brand accents sampled from the ParivaarPay logo suite.
val BrandNavy = Color(0xFF143252)
val BrandNavyDeep = Color(0xFF0E2440)
val BrandTeal = Color(0xFF1F9E8F)
val BrandOrange = Color(0xFFF28A2E)
val BrandCream = Color(0xFFFBF9F5)

// Risk & status palette pairs (tint / border / text)
val RiskGreenBg = Color(0xFFECFDF5)
val RiskGreenBorder = Color(0xFF6EE7B7)
val RiskGreenText = Color(0xFF047857)

val RiskYellowBg = Color(0xFFFEFCE8)
val RiskYellowBorder = Color(0xFFFDE047)
val RiskYellowText = Color(0xFFA16207)

val RiskRedBg = Color(0xFFFEF2F2)
val RiskRedBorder = Color(0xFFFCA5A5)
val RiskRedText = Color(0xFFB91C1C)

val InfoBlueBg = Color(0xFFEFF6FF)
val InfoBlueBorder = Color(0xFF93C5FD)
val InfoBlueText = Color(0xFF1D4ED8)

// Legacy aliases kept for any remaining references; all map onto the tokens.
val BrandBlue = BrandEmerald700
val BrandBlueDark = BrandEmerald900
val BrandSaffron = Color(0xFFD97706)
val BrandGreen = BrandEmerald700
val BrandGreenSoft = RiskGreenBg
val BrandRed = RiskRedText
val BrandRedSoft = RiskRedBg
val BrandYellow = RiskYellowText
val BrandYellowSoft = RiskYellowBg
val BrandSurface = SurfaceCanvas
val BrandCard = SurfaceCard
val BrandText = TextPrimary
val BrandMuted = TextSecondary
