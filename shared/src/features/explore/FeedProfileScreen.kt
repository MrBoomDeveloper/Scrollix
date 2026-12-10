package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.FeedSort
import com.mrboomdev.scrollix.data.model.FeedTarget
import com.mrboomdev.scrollix.ui.components.EmptyState
import com.mrboomdev.scrollix.ui.components.LoadingContent
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon
import com.mrboomdev.scrollix.ui.icons.explore_icon

/**
 * All posts of one community or one user.
 *
 * The ordering row is the profile's own control: it reloads the feed from the
 * first page in the picked order instead of filtering the page already shown,
 * because Reddit's ranking and pagination differ per sort.
 */
@Composable
internal fun FeedProfileScreen(
    accountId: String,
    target: FeedTarget,
    targetId: String,
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    onOpenComments: (accountId: String, postId: String) -> Unit,
    onOpenCommunity: (accountId: String, community: String) -> Unit,
    onOpenUser: (accountId: String, username: String) -> Unit
) {
    val viewModel: FeedProfileViewModel = viewModel(
        key = "feed-profile:$accountId:${target.name}:$targetId"
    ) {
        FeedProfileViewModel(accountId, target, targetId)
    }

    val state = viewModel.state
    val sorts = viewModel.supportedSorts

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = arrow_back_icon,
                            contentDescription = "Back"
                        )
                    }
                },

                title = {
                    Column {
                        Text(
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            text = title
                        )

                        subtitle?.takeIf { it.isNotBlank() }?.let { line ->
                            Text(
                                color = MaterialTheme.colorScheme.secondary,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                text = line
                            )
                        }
                    }
                }
            )
        }
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .padding(contentPadding)
                .fillMaxSize()
        ) {
            if (sorts.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FeedSort.entries
                        .filter { sort -> sort in sorts }
                        .forEach { sort ->
                            FilterChip(
                                selected = viewModel.sort == sort,
                                onClick = { viewModel.selectSort(sort) },
                                label = { Text(sort.label) }
                            )
                        }
                }
            }

            if (state.items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isLoading) {
                        LoadingContent(
                            modifier = Modifier.fillMaxWidth(),
                            text = "Loading posts…"
                        )
                    } else {
                        EmptyState(
                            icon = explore_icon,
                            title = if (state.error != null) {
                                "Profile unavailable"
                            } else {
                                "No posts yet"
                            },
                            message = state.error ?: "Nothing was posted here yet.",
                            actionLabel = if (state.error != null) "Try again" else null,
                            onAction = if (state.error != null) viewModel::reload else null
                        )
                    }
                }

                return@Column
            }

            LazyColumn(state = viewModel.listState) {
                items(
                    items = state.items,
                    key = FeedItem::key
                ) { item ->
                    FeedCard(
                        item = item,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        loadVideo = { media -> viewModel.loadVideoBytes(media) },
                        onOpen = {
                            FeedCommentsViewModel.rememberPreview(item)
                            onOpenComments(item.accountId, item.id)
                        },
                        onOpenCommunity = { community ->
                            onOpenCommunity(item.accountId, community)
                        },
                        onOpenUser = { handle -> onOpenUser(item.accountId, handle) },
                        onVote = { direction -> viewModel.vote(item, direction) },
                        onBookmark = { viewModel.toggleSaved(item) },
                        onShare = { viewModel.share(item) }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    )
                }

                if (!state.endReached) {
                    item(key = "profile-loader") {
                        LaunchedEffect(state.items.size) {
                            viewModel.loadMore()
                        }

                        LoadingContent(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            text = "Loading more…"
                        )
                    }
                }
            }
        }
    }
}
