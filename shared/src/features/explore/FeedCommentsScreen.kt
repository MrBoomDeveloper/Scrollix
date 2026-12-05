package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
 *
 * A comment's avatar and name open the writer's profile, and the community of
 * the post above them opens its own page, so the discussion is not a dead end.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedCommentsScreen(
    accountId: String,
    postId: String,
    onBack: () -> Unit,
    onOpenCommunity: (accountId: String, community: String) -> Unit = { _, _ -> },
    onOpenUser: (accountId: String, username: String) -> Unit = { _, _ -> },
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
                    PostHeader(
                        post = thread.post,
                        onOpenCommunity = onOpenCommunity,
                        onOpenUser = onOpenUser
                    )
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
                    CommentRow(
                        comment = comment,
                        accountId = accountId,
                        onOpenUser = onOpenUser
                    )
                }

                // A long thread arrives truncated; the hidden branches are
                // reachable only through this row, so it must never be
                // silently dropped.
                if (thread.pendingCommentIds.isNotEmpty()) {
                    item(key = "more-comments") {
                        MoreCommentsRow(
                            count = thread.pendingCommentIds.size,
                            isLoading = viewModel.isLoadingMore,
                            onLoad = viewModel::loadMore
                        )
                    }
                }
            }
        }
    }
}

/** The branches a provider truncated behind its "more" marker. */
@Composable
private fun MoreCommentsRow(
    count: Int,
    isLoading: Boolean,
    onLoad: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(
            enabled = !isLoading,
            onClick = onLoad
        ) {
            Text(
                text = if (count == 1) {
                    "Load 1 more comment"
                } else {
                    "Load $count more comments"
                }
            )
        }

        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp
            )
        }
    }
}

/**
 * The post the discussion belongs to, mapped the same way a feed card is: the
 * community leads and the writer's handle follows it, so every name opens the
 * page it describes.
 */
@Composable
private fun PostHeader(
    post: FeedItem,
    onOpenCommunity: (String, String) -> Unit,
    onOpenUser: (String, String) -> Unit
) {
    FeedPost(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),

        authorAvatar = post.communityAvatar
            ?: post.communityName?.let { name -> Avatar.fromName(name) }
            ?: post.authorAvatar
            ?: Avatar.fromName(post.authorName),
        authorName = post.communityName ?: post.authorName,
        authorLine = post.authorName.takeIf { post.communityName != null },
        subtitle = formatTime(post.createdAt).takeIf { post.createdAt > 0 },
        text = buildString {
            append(post.title)

            if (post.body.isNotBlank()) {
                append("\n\n")
                append(post.body)
            }
        },
        media = post.media,
        onOpenMedia = { index ->
            FeedMediaViewer.show(
                media = post.media,
                index = index,
                caption = post.title
            )
        },
        likesCount = null,
        dislikesCount = null,
        votesCount = post.likesCount,
        commentsCount = post.commentsCount,
        onOpenCommunity = post.communityId?.let { community ->
            { onOpenCommunity(post.accountId, community) }
        },
        onOpenAuthor = post.authorHandle?.let { handle ->
            { onOpenUser(post.accountId, handle) }
        },
        onLike = null,
        onDislike = null,
        onComments = null,
        onBookmark = null,
        onShare = null
    )
}

@Composable
private fun CommentRow(
    comment: FeedComment,
    accountId: String,
    onOpenUser: (accountId: String, username: String) -> Unit
) {
    val handle = comment.authorName
        .removePrefix("u/")
        .takeIf { name -> !comment.isDeleted && name.isNotBlank() && name != "[deleted]" }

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
            modifier = Modifier
                .size(28.dp)
                .then(
                    if (handle != null) {
                        Modifier.clickable(
                            onClickLabel = "Open profile",
                            onClick = { onOpenUser(accountId, handle) }
                        )
                    } else {
                        Modifier
                    }
                ),
            avatar = comment.authorAvatar ?: Avatar.fromName(comment.authorName)
        )

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .then(
                            if (handle != null) {
                                Modifier.clickable(
                                    onClickLabel = "Open profile",
                                    onClick = { onOpenUser(accountId, handle) }
                                )
                            } else {
                                Modifier
                            }
                        ),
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
