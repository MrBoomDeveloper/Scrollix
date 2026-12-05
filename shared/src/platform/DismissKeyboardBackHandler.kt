package com.mrboomdev.scrollix.platform

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/**
 * Back closes the on-screen keyboard before it closes the screen: the first
 * gesture only dismisses the IME, the next one reaches the route below, as on
 * Telegram.
 *
 * The handler is only registered while the keyboard is visible, so it never
 * takes a gesture the screen could use. Compose it after the navigation host:
 * the last registered handler receives the gesture first.
 */
@Composable
fun DismissKeyboardBackHandler() {
    val density = LocalDensity.current
    val keyboardVisible = WindowInsets.ime.getBottom(density) > 0

    if (!keyboardVisible) return

    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    PlatformBackHandler {
        // Both are needed: hiding the controller alone leaves the field
        // focused, and Android shows the keyboard again on the next tap.
        keyboard?.hide()
        focusManager.clearFocus()
    }
}
