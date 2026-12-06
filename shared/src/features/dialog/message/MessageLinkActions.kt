package com.mrboomdev.scrollix.features.dialog.message

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The link under [position], or null when the point misses every link.
 *
 * A text can carry several links and ordinary words around them, so a press is
 * resolved against the layout instead of the whole message: holding the bubble
 * next to a link must still open the message actions.
 */
internal fun linkUrlAt(
    text: AnnotatedString,
    layout: TextLayoutResult,
    position: Offset
): String? {
    if (text.text.isEmpty()) return null

    // The character under the pointer decides: a press one glyph past the
    // link must not be taken for the link itself.
    val offset = layout.getOffsetForPosition(position)
        .coerceIn(0, text.text.length - 1)

    return text.getLinkAnnotations(offset, offset + 1)
        .filter { range -> offset in range.start until range.end }
        .firstNotNullOfOrNull { range ->
        when (val link = range.item) {
            is LinkAnnotation.Url -> link.url

            // A Telegram link is handled in-app, but it is still a link the
            // reader may want to open elsewhere or copy.
            is LinkAnnotation.Clickable -> link.tag
                .takeIf { tag -> tag.startsWith(DeepLinkTagPrefix) }
                ?.removePrefix(DeepLinkTagPrefix)

            else -> null
        }
    }
}

private const val DeepLinkTagPrefix = "deep-link:"

/**
 * Offers a link that was long-pressed with a mouse or a finger.
 *
 * Only a press that lands on the link itself is taken: anything else is left
 * untouched so the bubble keeps its own long press. A desktop secondary click
 * counts as a press right away, while a finger has to wait out the long press
 * timeout, which is the same timeout the rest of the app uses.
 */
@Composable
internal fun linkPressModifier(
    text: () -> AnnotatedString,
    layout: () -> TextLayoutResult?,
    onLink: (String) -> Unit
): Modifier {
    val viewConfiguration = LocalViewConfiguration.current
    val currentText by rememberUpdatedState(text)
    val currentLayout by rememberUpdatedState(layout)
    val currentOnLink by rememberUpdatedState(onLink)

    return Modifier.pointerInput(viewConfiguration) {
        awaitEachGesture {
            val event = awaitPointerEvent()
            val down = event.changes.firstOrNull { change -> change.changedToDownIgnoreConsumed() }
                ?: return@awaitEachGesture

            val currentLayoutResult = currentLayout() ?: return@awaitEachGesture
            val url = linkUrlAt(currentText(), currentLayoutResult, down.position)
                ?: return@awaitEachGesture
            val secondary = event.buttons.isSecondaryPressed

            if (!secondary) {
                // Holding the finger still opens the actions; lifting it
                // earlier is an ordinary tap the link already handles.
                val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    var change = down

                    while (change.pressed) {
                        change = awaitPointerEvent().changes
                            .firstOrNull { it.id == down.id } ?: break
                    }

                    true
                }

                if (released == true) return@awaitEachGesture
            }

            down.consume()
            currentOnLink(url)

            // The rest of this gesture belongs to the dialog now, so the
            // bubble must not also treat it as a long press.
            do {
                val next = awaitPointerEvent()
                next.changes.forEach { change -> change.consume() }
            } while (next.changes.any { change -> change.pressed })
        }
    }
}

/** Asks what to do with [url]; nothing is shown when it is null. */
@Composable
internal fun LinkActionDialog(
    url: String?,
    onDismiss: () -> Unit
) {
    val link = url ?: return
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        onDismissRequest = onDismiss,
        title = { Text("Link") },
        text = {
            Text(
                text = link,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    runCatching { uriHandler.openUri(link) }
                }
            ) {
                Text("Open")
            }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(link))
                        onDismiss()
                    }
                ) {
                    Text("Copy")
                }

                TextButton(onClick = onDismiss) {
                    Text("Close")
                }
            }
        }
    )
}
