package com.mrboomdev.scrollix.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

/**
 * The selection menu the app shows instead of the OEM floating toolbar, which
 * hides Cut and Select all behind an overflow and follows the vendor theme.
 *
 * The provider is installed above the whole app, so every text field and every
 * selectable message uses it. Colors are fixed dark values: the provider sits
 * outside the app's MaterialTheme but the app is always dark.
 */
@Composable
actual fun PlatformTextSelectionToolbar(content: @Composable () -> Unit) {
    val controller = remember { SelectionToolbarController() }
    val quoteAction = remember { SelectionQuoteAction() }

    CompositionLocalProvider(
        LocalTextToolbar provides controller,
        LocalSelectionQuoteAction provides quoteAction
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()

            val menu = controller.menu

            if (menu != null) {
                SelectionMenuPopup(
                    menu = menu,
                    quoteAction = quoteAction,
                    onDismiss = { controller.hide() }
                )
            }
        }
    }
}

/** Holds the pending menu; the popup is drawn by the provider above. */
private class SelectionToolbarController : TextToolbar {
    var menu by mutableStateOf<SelectionMenu?>(null)
        private set

    override val status: TextToolbarStatus
        get() = if (menu != null) TextToolbarStatus.Shown else TextToolbarStatus.Hidden

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        menu = SelectionMenu(
            rect = rect,
            onCopy = onCopyRequested,
            onPaste = onPasteRequested,
            onCut = onCutRequested,
            onSelectAll = onSelectAllRequested
        )
    }

    override fun hide() {
        menu = null
    }
}

private data class SelectionMenu(
    val rect: Rect,
    val onCopy: (() -> Unit)?,
    val onPaste: (() -> Unit)?,
    val onCut: (() -> Unit)?,
    val onSelectAll: (() -> Unit)?
)

@Composable
private fun SelectionMenuPopup(
    menu: SelectionMenu,
    quoteAction: SelectionQuoteAction,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.toPx() }

    // The keyboard covers the bottom of the window, and the menu must stay out
    // of it: a selection near the composer used to leave the menu behind the
    // keys, where its actions were unreachable.
    val imeBottom = WindowInsets.ime
        .getBottom(density)
        .takeIf { it > 0 }
        ?: 0

    val positionProvider = remember(menu.rect, gap, imeBottom) {
        SelectionMenuPosition(
            selection = menu.rect,
            gap = gap.roundToInt(),
            imeBottom = imeBottom
        )
    }

    Popup(
        popupPositionProvider = positionProvider,
        properties = PopupProperties(
            focusable = false,
            // The menu is placed by the selection, which can hang over the
            // edge of the window; clipping it there would cut its buttons.
            clippingEnabled = false
        ),
        onDismissRequest = onDismiss
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color(0xFF2A2A2A),
            shadowElevation = 8.dp
        ) {
            Row {
                SelectionActions(
                    menu = menu,
                    quoteAction = quoteAction,
                    onDone = onDismiss
                )
            }
        }
    }
}

/**
 * Places the menu right over the selection: above it when there is room,
 * below it otherwise, and never inside the keyboard or off screen.
 */
private class SelectionMenuPosition(
    private val selection: Rect,
    private val gap: Int,
    private val imeBottom: Int
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val visibleBottom = (windowSize.height - imeBottom).coerceAtLeast(0)

        val x = (selection.center.x - popupContentSize.width / 2f)
            .roundToInt()
            .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))

        val above = (selection.top - gap - popupContentSize.height).roundToInt()
        val below = (selection.bottom + gap).roundToInt()

        val y = if (above >= 0) above else below

        return IntOffset(
            x = x,
            y = y.coerceIn(
                minimumValue = 0,
                maximumValue = (visibleBottom - popupContentSize.height).coerceAtLeast(0)
            )
        )
    }
}

@Composable
private fun SelectionActions(
    menu: SelectionMenu,
    quoteAction: SelectionQuoteAction,
    onDone: () -> Unit
) {
    // A message bubble registers this while a passage is selected, so quoting
    // lives in the same toolbar as Copy instead of inside the bubble.
    quoteAction.quote?.let { action ->
        SelectionAction("Quote") {
            action()
            onDone()
        }
    }

    // Order matches the desktop context menu the app already shows: cut,
    // copy, paste, then the whole-text action.
    menu.onCut?.let { action ->
        SelectionAction("Cut") {
            action()
            onDone()
        }
    }

    menu.onCopy?.let { action ->
        SelectionAction("Copy") {
            action()
            onDone()
        }
    }

    menu.onPaste?.let { action ->
        SelectionAction("Paste") {
            action()
            onDone()
        }
    }

    menu.onSelectAll?.let { action ->
        SelectionAction("Select all") {
            action()
            onDone()
        }
    }
}

@Composable
private fun SelectionAction(label: String, onClick: () -> Unit) {
    TextButton(
        modifier = Modifier.padding(horizontal = 2.dp),
        onClick = onClick
    ) {
        Text(text = label, color = Color.White)
    }
}
