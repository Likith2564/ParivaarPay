package com.parivaarpay.composeapp.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

@Composable
actual fun rememberAppLanguage(): String {
    val configuration = LocalConfiguration.current
    val locale = configuration.locales[0]
    return locale.language.ifBlank { "en" }
}
