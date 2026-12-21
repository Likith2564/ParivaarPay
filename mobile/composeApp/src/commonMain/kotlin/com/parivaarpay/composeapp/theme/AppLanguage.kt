package com.parivaarpay.composeapp.theme

import androidx.compose.runtime.Composable

/**
 * Script-aware font selection. Latin UI uses Manrope; Hindi and Kannada use
 * the matching Noto Sans families so translated text keeps the same weight,
 * rhythm and optical size as English.
 */
@Composable
expect fun rememberAppLanguage(): String
