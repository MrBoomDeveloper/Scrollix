package com.mrboomdev.scrollix.features.dialog

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

@Composable
internal fun BoxScope.MessageListOverlays(
    isLoadingMore: Boolean,
    showNewMessages: Boolean,
    showUnreadJump: Boolean,
    isAtBottom: Boolean,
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
    AnimatedVisibility(
        visible = showNewMessages || !isAtBottom,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 8.dp, bottom = bottomInset + 8.dp),
        enter = slideIn(tween(100)) { IntOffset(0, it.height) },
        exit = slideOut(tween(100)) { IntOffset(0, it.height) },
    ) {
        if (showNewMessages) {
            Button(onClick = onScrollToLatest) {
                Text("New messages")
            }
        } else {
            SmallFloatingActionButton(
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
            Text("Unread messages")
        }
    }
}


internal sealed interface ScrollRequest {
    data class Message(val messageId: Long) : ScrollRequest
    data object Latest : ScrollRequest
    data object First : ScrollRequest
}
