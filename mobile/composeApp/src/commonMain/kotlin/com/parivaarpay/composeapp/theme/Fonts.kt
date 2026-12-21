@file:OptIn(ExperimentalResourceApi::class)

package com.parivaarpay.composeapp.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.parivaarpay.composeapp.generated.resources.Res
import com.parivaarpay.composeapp.generated.resources.manrope
import com.parivaarpay.composeapp.generated.resources.noto_sans_devanagari
import com.parivaarpay.composeapp.generated.resources.noto_sans_kannada
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.Font

// Weight-mapped font families keep every text role crisp without shipping a
// dozen separate files. Manrope covers Latin/digits; the Noto families cover
// the Hindi and Kannada scripts with the same weight scale.
@Composable
private fun manropeFamily(): FontFamily = FontFamily(
    Font(Res.font.manrope, FontWeight.Normal),
    Font(Res.font.manrope, FontWeight.Medium),
    Font(Res.font.manrope, FontWeight.SemiBold),
    Font(Res.font.manrope, FontWeight.Bold),
    Font(Res.font.manrope, FontWeight.ExtraBold),
)

@Composable
private fun devanagariFamily(): FontFamily = FontFamily(
    Font(Res.font.noto_sans_devanagari, FontWeight.Normal),
    Font(Res.font.noto_sans_devanagari, FontWeight.Medium),
    Font(Res.font.noto_sans_devanagari, FontWeight.SemiBold),
    Font(Res.font.noto_sans_devanagari, FontWeight.Bold),
    Font(Res.font.noto_sans_devanagari, FontWeight.ExtraBold),
)

@Composable
private fun kannadaFamily(): FontFamily = FontFamily(
    Font(Res.font.noto_sans_kannada, FontWeight.Normal),
    Font(Res.font.noto_sans_kannada, FontWeight.Medium),
    Font(Res.font.noto_sans_kannada, FontWeight.SemiBold),
    Font(Res.font.noto_sans_kannada, FontWeight.Bold),
    Font(Res.font.noto_sans_kannada, FontWeight.ExtraBold),
)

@Composable
fun brandFontFamily(): FontFamily = when (rememberAppLanguage()) {
    "hi" -> devanagariFamily()
    "kn" -> kannadaFamily()
    else -> manropeFamily()
}
