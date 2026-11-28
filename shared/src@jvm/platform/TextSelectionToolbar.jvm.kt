package com.mrboomdev.scrollix.platform

import androidx.compose.runtime.Composable

/** Desktop keeps its native selection menu, so nothing is wrapped. */
@Composable
actual fun PlatformTextSelectionToolbar(content: @Composable () -> Unit) {
    content()
}
