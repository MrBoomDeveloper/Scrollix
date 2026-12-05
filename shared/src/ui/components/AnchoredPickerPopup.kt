package com.mrboomdev.scrollix.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/**
 * A floating panel pinned above [anchor], which is a button's window bounds.
 * Desktop opens pickers this way: the pointer hovers the button and the panel
 * appears over the screen instead of growing the layout.
 *
 * The panel is a menu rather than a window: it scales up from its bottom edge
 * and fades while [visible] turns on, and does the opposite when it turns off,
 * so it never blinks in and out of the layout.
 */
@Composable
internal fun AnchoredPickerPopup(
    anchor: Rect?,
    onDismiss: () -> Unit,
    visible: Boolean = true,
    content: @Composable () -> Unit
) {
    if (anchor == null) return

    // The popup stays composed until the exit animation finishes; without this
    // state the composable would be dropped the moment `visible` flips and the
    // panel would disappear on the next frame.
    val transition = remember { MutableTransitionState(false) }
    transition.targetState = visible

    if (!transition.currentState && !transition.targetState) return

    Popup(
        popupPositionProvider = remember(anchor) { AboveAnchorPositionProvider(anchor) },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false)
    ) {
        AnimatedVisibility(
            visibleState = transition,
            enter = scaleIn(
                animationSpec = tween(140),
                initialScale = 0.9f,
                transformOrigin = TransformOrigin(0.5f, 1f)
            ) + fadeIn(tween(90)),
            exit = scaleOut(
                animationSpec = tween(110),
                targetScale = 0.95f,
                transformOrigin = TransformOrigin(0.5f, 1f)
            ) + fadeOut(tween(80))
        ) {
            content()
        }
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
