package com.mrboomdev.scrollix

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Dp

@OptIn(ExperimentalComposeUiApi::class)
actual fun Modifier.onSecondaryClick(action: () -> Unit): Modifier {
    return onPointerEvent(PointerEventType.Press) { event ->
        if (event.buttons.isSecondaryPressed) {
            action()
        }
    }
}

actual fun Modifier.screenBlur(radius: Dp): Modifier {
    if (radius.value <= 0f) return this
    return blur(radius)
}
