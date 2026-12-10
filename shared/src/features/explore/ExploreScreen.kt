package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.FeedKind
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
    onOpenCommunity: (accountId: String, community: String) -> Unit = { _, _ -> },
    onOpenUser: (accountId: String, username: String) -> Unit = { _, _ -> },
    onManageAccounts: () -> Unit = {},
    viewModel: ExploreScreenViewModel = viewModel { ExploreScreenViewModel() }
) {
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = if (viewModel.selectedKind == FeedKind.Following) 1 else 0
    ) { 2 }
    val topAppBarBehaviour = TopAppBarDefaults.enterAlwaysScrollBehavior()

    // The tab the picker rests on is the tab that loads: opening Explore must
    // not fetch the feed the reader never looked at.
    LaunchedEffect(pagerState.currentPage) {
        viewModel.select(if (pagerState.currentPage == 0) FeedKind.ForYou else FeedKind.Following)
    }

    val reselect = com.mrboomdev.scrollix.ui.navigation.TabReselect.explore
    LaunchedEffect(reselect) {
        val state = if (viewModel.selectedKind == FeedKind.ForYou) {
            viewModel.forYou
        } else {
            viewModel.following
        }

        if (reselect > 0 && state.items.isNotEmpty()) {
            viewModel.listState(viewModel.selectedKind).animateScrollToItem(0)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(topAppBarBehaviour.nestedScrollConnection),
        topBar = {
            TopAppBar(
                scrollBehavior = topAppBarBehaviour,

				colors = TopAppBarDefaults.topAppBarColors(
					scrolledContainerColor = MaterialTheme.colorScheme.surface
				),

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
                state = pagerState,
                beyondViewportPageCount = 0,
				userScrollEnabled = false
            ) { page ->
                val kind = if (page == 0) FeedKind.ForYou else FeedKind.Following
                val state = if (page == 0) viewModel.forYou else viewModel.following

                ExploreFeed(
                    kind = kind,
                    state = state,
                    viewModel = viewModel,
                    listState = viewModel.listState(kind),
                    onEnsureLoaded = { viewModel.ensureLoaded(kind) },
                    onLoadMore = { viewModel.loadMore(kind) },
                    onOpenComments = onOpenComments,
                    onOpenCommunity = onOpenCommunity,
                    onOpenUser = onOpenUser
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
    listState: LazyListState,
    onEnsureLoaded: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenComments: (accountId: String, postId: String) -> Unit,
    onOpenCommunity: (accountId: String, community: String) -> Unit,
    onOpenUser: (accountId: String, username: String) -> Unit
) {
    LaunchedEffect(kind) {
        onEnsureLoaded()
    }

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

    PullToRefreshBox(
        isRefreshing = state.isLoading,
        onRefresh = { viewModel.refresh(kind) },
        modifier = Modifier.fillMaxSize()
    ) {
    LazyColumn(state = listState) {
        items(
            items = state.items,
            key = FeedItem::key
        ) { item ->
            FeedCard(
                item = item,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                loadVideo = { media -> viewModel.loadVideoBytes(item, media) },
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