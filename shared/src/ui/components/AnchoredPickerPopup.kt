package com.mrboomdev.scrollix.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/**
 * A floating panel pinned above [anchor], which is a button's window bounds.
 * Desktop opens pickers this way: the pointer hovers the button and the panel
 * appears over the screen instead of growing the layout.
 */
@Composable
internal fun AnchoredPickerPopup(
    anchor: Rect?,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    if (anchor == null) return

    Popup(
        popupPositionProvider = remember(anchor) { AboveAnchorPositionProvider(anchor) },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false)
    ) {
        content()
    }
}

/** Puts the panel's bottom edge on the anchor's top edge, inside the window. */
private class AboveAnchorPositionProvider(
    private val anchor: Rect
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val x = anchor.left
            .toInt()
            .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))

        val y = (anchor.top.toInt() - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}
