package com.mrboomdev.scrollix.features.dialog

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon
import com.mrboomdev.scrollix.ui.icons.arrow_downward_icon

@Composable
internal fun BoxScope.MessageListOverlays(
    isLoadingMore: Boolean,
    showNewMessages: Boolean,
    showUnreadJump: Boolean,
    /** Unread rows still below the viewport; shown on the jump chip. */
    unreadCount: Int,
    isAtBottom: Boolean,
    /** False while the list is still covered by its skeleton. */
    isListReady: Boolean,
    bottomInset: Dp,
    onScrollToUnread: () -> Unit,
    onScrollToLatest: () -> Unit
) {
    AnimatedVisibility(
        visible = isLoadingMore,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(8.dp)
                    .size(24.dp)
            )
        }
    }

    // Floating jump back to the newest message while the list is scrolled up.
    // A list that is still landing on its restored row, or is hidden behind
    // the skeleton, has no meaningful "scrolled up" state yet: showing the
    // button there flashed it for a frame in a chat opened at the bottom.
    AnimatedVisibility(
        visible = showNewMessages || (isListReady && !isAtBottom),
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 8.dp, bottom = bottomInset + 8.dp),
        enter = slideIn(tween(100)) { IntOffset(0, it.height) },
        exit = slideOut(tween(100)) { IntOffset(0, it.height) },
    ) {
        if (showNewMessages) {
			ElevatedButton(onClick = onScrollToLatest) {
				Text("New messages")
				
				Icon(
					modifier = Modifier
						.offset(x = ButtonDefaults.IconSpacing)
						.size(ButtonDefaults.IconSize),
					imageVector = arrow_downward_icon,
					contentDescription = null
				)
			}
        } else {
            FloatingActionButton(
                onClick = onScrollToLatest,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(
                    modifier = Modifier.rotate(-90f),
                    imageVector = arrow_back_icon,
                    contentDescription = "Scroll to the latest message"
                )
            }
        }
    }

    // Jumps back to the first unread message while it is above the viewport.
    // The chip is centered so it never competes with the latest-message button
    // at the trailing edge, and it disappears for good once used on this
    // screen instead of following every scroll.
    AnimatedVisibility(
        visible = showUnreadJump,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = bottomInset + 12.dp)
    ) {
        Button(onClick = onScrollToUnread) {
            Text(
                if (unreadCount > 0) {
                    "Unread messages ($unreadCount)"
                } else {
                    "Unread messages"
                }
            )
        }
    }
}

/**
 * Covers the chat while the true beginning is being found. The provider probes
 * anchors before it can return the first page, so there is no deadline to
 * show: tapping anywhere asks whether to keep waiting or to stop.
 */
@Composable
/** Blocks the chat while a pinned/replied jump fetches and lands on a row. */
internal fun MessageJumpOverlay() {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp
                    )

                    Text(
                        text = "Opening message…",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@Composable
internal fun FirstMessageJumpOverlay(onCancel: () -> Unit) {
    var confirmCancel by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { confirmCancel = true },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { confirmCancel = true },
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp
                    )

                    Text(
                        text = "Finding the first message…",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }

    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text("Stop looking for the beginning?") },
            text = {
                Text(
                    "The first message is still being found. You can keep " +
                        "waiting or stay where you are now."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmCancel = false
                        onCancel()
                    }
                ) {
                    Text("Stop waiting")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancel = false }) {
                    Text("Keep waiting")
                }
            }
        )
    }
}

internal sealed interface ScrollRequest {
    data class Message(val messageId: Long) : ScrollRequest
    data object Latest : ScrollRequest
    data object First : ScrollRequest
}
