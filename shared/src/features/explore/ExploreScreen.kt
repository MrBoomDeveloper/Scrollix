package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.FeedKind
import com.mrboomdev.scrollix.data.storage.formatTime
import com.mrboomdev.scrollix.ui.components.EmptyState
import com.mrboomdev.scrollix.ui.components.LoadingContent
import com.mrboomdev.scrollix.ui.components.ScrollixLogo
import com.mrboomdev.scrollix.ui.icons.campaign_icon
import com.mrboomdev.scrollix.ui.icons.explore_icon
import com.mrboomdev.scrollix.ui.icons.more_vertical_icon
import com.mrboomdev.scrollix.ui.theme.ScrollixTheme
import kotlinx.coroutines.launch

@Composable
internal fun ExploreScreen(
    onOpenComments: (accountId: String, postId: String) -> Unit,
    onManageAccounts: () -> Unit = {},
    viewModel: ExploreScreenViewModel = viewModel { ExploreScreenViewModel() }
) {
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState { 2 }
    val topAppBarBehaviour = TopAppBarDefaults.enterAlwaysScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(topAppBarBehaviour.nestedScrollConnection),
        topBar = {
            TopAppBar(
                scrollBehavior = topAppBarBehaviour,

                title = {
                    ScrollixLogo()
                },

                actions = {
                    Box {
                        var showDropdown by remember { mutableStateOf(false) }

                        IconButton(
                            onClick = {
                                showDropdown = !showDropdown
                            }
                        ) {
                            Icon(
                                imageVector = more_vertical_icon,
                                contentDescription = null
                            )
                        }

                        DropdownMenu(
                            expanded = showDropdown,
                            onDismissRequest = { showDropdown = false },
                            shape = MaterialTheme.shapes.extraLarge
                        ) {
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = campaign_icon,
                                        contentDescription = null
                                    )
                                },

                                text = {
                                    Text("Manage subscriptions")
                                },

                                onClick = {
                                    showDropdown = false
                                    onManageAccounts()
                                }
                            )

                            DropdownMenuItem(
                                text = {
                                    Text("Refresh feed")
                                },

                                onClick = {
                                    showDropdown = false
                                    viewModel.refresh()
                                }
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
            PrimaryTabRow(
                selectedTabIndex = pagerState.currentPage
            ) {
                Tab(
                    selected = pagerState.currentPage == 0,
                    text = { Text("For you") },
                    onClick = {
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(0)
                        }
                    }
                )

                Tab(
                    selected = pagerState.currentPage == 1,
                    text = { Text("Following") },
                    onClick = {
                        coroutineScope.launch {
                            pagerState.animateScrollToPage(1)
                        }
                    }
                )
            }

            HorizontalPager(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = pagerState
            ) { page ->
                val kind = if (page == 0) FeedKind.ForYou else FeedKind.Following
                val state = if (page == 0) viewModel.forYou else viewModel.following

                ExploreFeed(
                    kind = kind,
                    state = state,
                    viewModel = viewModel,
                    onLoadMore = { viewModel.loadMore(kind) },
                    onOpenComments = onOpenComments
                )
            }
        }
    }
}

@Composable
private fun ExploreFeed(
    kind: FeedKind,
    state: ExploreFeedState,
    viewModel: ExploreScreenViewModel,
    onLoadMore: () -> Unit,
    onOpenComments: (accountId: String, postId: String) -> Unit
) {
    if (state.items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            if (state.isLoading) {
                LoadingContent(
                    modifier = Modifier.fillMaxWidth(),
                    text = "Loading your feed…"
                )
            } else {
                EmptyState(
                    icon = explore_icon,
                    title = if (state.error != null) "Feed unavailable" else "Nothing here yet",
                    message = state.error
                        ?: when (kind) {
                            FeedKind.ForYou ->
                                "Add a Reddit account to see posts picked for you."
                            FeedKind.Following ->
                                "Posts from the communities you follow will appear here."
                        },
                    actionLabel = if (state.error != null) "Try again" else null,
                    onAction = if (state.error != null) onLoadMore else null
                )
            }
        }

        return
    }

    LazyColumn {
        items(
            items = state.items,
            key = FeedItem::key
        ) { item ->
            FeedPost(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onOpenComments(item.accountId, item.id)
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),

                // A Reddit card leads with the community it was posted in;
                // the reader's name follows it, like on the site.
                authorAvatar = item.communityAvatar
                    ?: item.communityName?.let { name -> Avatar.fromName(name) }
                    ?: item.authorAvatar
                    ?: Avatar.fromName(item.authorName),
                authorName = item.communityName ?: item.authorName,
                subtitle = listOfNotNull(
                    item.authorName.takeIf { item.communityName != null },
                    formatTime(item.createdAt).takeIf { item.createdAt > 0 }
                ).joinToString(" · ").takeIf { line -> line.isNotBlank() },
                text = buildString {
                    append(item.title)

                    if (item.body.isNotBlank()) {
                        append("\n\n")
                        append(item.body)
                    }
                },
                imageUrl = item.imageUrl,
                likesCount = null,
                dislikesCount = null,
                votesCount = item.likesCount,
                commentsCount = item.commentsCount,
                isUpvoted = item.userVote > 0,
                isDownvoted = item.userVote < 0,
                isSaved = item.isSaved,
                onLike = { viewModel.vote(item, 1) },
                onDislike = { viewModel.vote(item, -1) },
                onComments = {
                    onOpenComments(item.accountId, item.id)
                },
                onBookmark = { viewModel.toggleSaved(item) },
                onShare = null
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            )
        }

        if (!state.endReached) {
            item(key = "feed-loader-${kind.name}") {
                LaunchedEffect(state.items.size) {
                    onLoadMore()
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

@Composable
@Preview(showBackground = true)
private fun ExploreScreenPreview() {
    ScrollixTheme {
        ExploreScreen(
            onOpenComments = { _, _ -> }
        )
    }
}
