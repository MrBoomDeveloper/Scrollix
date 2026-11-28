package com.mrboomdev.scrollix.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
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

    CompositionLocalProvider(LocalTextToolbar provides controller) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()

            val menu = controller.menu

            if (menu != null) {
                SelectionMenuPopup(
                    menu = menu,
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
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val gap = with(density) { 48.dp.toPx() }
    val anchorWidth = with(density) { 240.dp.toPx() }

    Popup(
        offset = IntOffset(
            // Center the menu over the selection, keeping it on screen.
            x = (menu.rect.center.x - anchorWidth / 2f).roundToInt().coerceAtLeast(0),
            y = (menu.rect.top - gap).roundToInt().coerceAtLeast(0)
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
                    onDone = onDismiss
                )
            }
        }
    }
}

@Composable
private fun SelectionActions(
    menu: SelectionMenu,
    onDone: () -> Unit
) {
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
