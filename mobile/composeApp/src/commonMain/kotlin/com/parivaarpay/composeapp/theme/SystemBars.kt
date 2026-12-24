package com.parivaarpay.composeapp.theme

import androidx.compose.runtime.Composable

/**
 * Matches the system status bar to the screen surface: warm linen with dark icons.
 */
@Composable
expect fun ApplyStatusBarAppearance(darkChrome: Boolean)
