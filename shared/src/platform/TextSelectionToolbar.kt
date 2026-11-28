package com.mrboomdev.scrollix.platform

import androidx.compose.runtime.Composable

/**
 * Installs the app's own text selection toolbar above selected text.
 *
 * Android is the only target that overrides the system floating toolbar: the
 * platform one hides Cut, Copy, Paste and Select all behind a small overflow
 * and follows the OEM theme. Other platforms keep their native behaviour, so
 * the actual is a pass-through there.
 */
@Composable
expect fun PlatformTextSelectionToolbar(content: @Composable () -> Unit)
