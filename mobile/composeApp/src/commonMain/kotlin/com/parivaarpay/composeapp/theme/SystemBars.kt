package com.parivaarpay.composeapp.theme

import androidx.compose.runtime.Composable

/**
 * Matches the system status bar to the current screen surface: dark chrome for
 * navy brand headers, warm linen for every light screen.
 */
@Composable
expect fun ApplyStatusBarAppearance(darkChrome: Boolean)
