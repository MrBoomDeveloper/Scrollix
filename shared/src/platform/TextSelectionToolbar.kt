package com.mrboomdev.scrollix.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Extra action a message bubble adds to the app's selection toolbar. The
 * controller is provided by the platform toolbar, so the bubble can register
 * its Quote action without owning the floating menu.
 */
class SelectionQuoteAction {
    var quote by mutableStateOf<(() -> Unit)?>(null)
}

/**
 * Null where the platform selection menu cannot take extra actions; the bubble
 * then draws its own Quote action above the selected text.
 */
val LocalSelectionQuoteAction = compositionLocalOf<SelectionQuoteAction?> { null }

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
