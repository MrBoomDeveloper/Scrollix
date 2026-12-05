package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.FeedComment
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.storage.formatTime
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.components.EmptyState
import com.mrboomdev.scrollix.ui.components.LoadingContent
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon
import com.mrboomdev.scrollix.ui.icons.chat_bubble_icon

/** How far one reply level indents a comment. */
private val CommentIndent = 14.dp

/**
 * A post's discussion. The screen is read-only: there is no composer and no
 * vote action, matching a feed client that only reads.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedCommentsScreen(
    accountId: String,
    postId: String,
    onBack: () -> Unit,
    viewModel: FeedCommentsViewModel = viewModel(key = "$accountId:$postId") {
        FeedCommentsViewModel(accountId, postId)
    }
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Comments") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = arrow_back_icon,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { contentPadding ->
        val thread = viewModel.thread

        when {
            thread == null && viewModel.isLoading -> Box(
                modifier = Modifier
                    .padding(contentPadding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                LoadingContent(
                    modifier = Modifier.fillMaxWidth(),
                    text = "Loading comments…"
                )
            }

            thread == null -> Box(
                modifier = Modifier
                    .padding(contentPadding)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(
                    icon = chat_bubble_icon,
                    title = "Comments unavailable",
                    message = viewModel.error ?: "Could not load the discussion.",
                    actionLabel = "Try again",
                    onAction = viewModel::load
                )
            }

            else -> LazyColumn(
                modifier = Modifier
                    .padding(contentPadding)
                    .fillMaxSize()
            ) {
                item(key = "post") {
                    PostHeader(thread.post)
                }

                item(key = "divider") {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    )
                }

                if (thread.comments.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.secondary,
                            text = "No comments yet."
                        )
                    }
                }

                items(
                    items = thread.comments,
                    key = FeedComment::id
                ) { comment ->
                    CommentRow(comment)
                }
            }
        }
    }
}

@Composable
private fun PostHeader(post: FeedItem) {
    FeedPost(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),

        authorAvatar = post.authorAvatar ?: Avatar.fromName(post.authorName),
        authorName = post.authorName,
        subtitle = listOfNotNull(
            post.communityName,
            formatTime(post.createdAt).takeIf { post.createdAt > 0 }
        ).joinToString(" · ").takeIf { line -> line.isNotBlank() },
        text = buildString {
            append(post.title)

            if (post.body.isNotBlank()) {
                append("\n\n")
                append(post.body)
            }
        },
        imageUrl = post.imageUrl,
        likesCount = post.likesCount,
        dislikesCount = null,
        votesCount = null,
        commentsCount = post.commentsCount,
        onLike = null,
        onDislike = null,
        onComments = null,
        onBookmark = null,
        onShare = null
    )
}

@Composable
private fun CommentRow(comment: FeedComment) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 16.dp + CommentIndent * comment.depth,
                end = 16.dp,
                top = 10.dp,
                bottom = 10.dp
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AvatarImage(
            modifier = Modifier.size(28.dp),
            avatar = comment.authorAvatar ?: Avatar.fromName(comment.authorName)
        )

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Bold,
                    text = comment.authorName
                )

                if (comment.isOp) {
                    Spacer(Modifier.width(6.dp))

                    Text(
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        text = "OP"
                    )
                }

                comment.score?.let { score ->
                    Spacer(Modifier.width(6.dp))

                    Text(
                        color = MaterialTheme.colorScheme.secondary,
                        text = score.toString()
                    )
                }

                if (comment.createdAt > 0) {
                    Spacer(Modifier.width(6.dp))

                    Text(
                        color = MaterialTheme.colorScheme.secondary,
                        text = formatTime(comment.createdAt)
                    )
                }
            }

            Text(
                color = if (comment.isDeleted) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                text = comment.body.ifBlank { "[deleted]" }
            )
        }
    }
}
