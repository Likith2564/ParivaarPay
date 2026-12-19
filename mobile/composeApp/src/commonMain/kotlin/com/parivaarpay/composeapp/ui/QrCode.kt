package com.parivaarpay.composeapp.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Renders [content] as a scannable QR code (ZXing on Android). */
@Composable
expect fun QrCode(content: String, modifier: Modifier = Modifier)
