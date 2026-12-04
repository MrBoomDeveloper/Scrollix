package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.datasource.LoremIpsum
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.ui.components.ScrollixLogo
import com.mrboomdev.scrollix.ui.icons.campaign_icon
import com.mrboomdev.scrollix.ui.icons.more_vertical_icon
import com.mrboomdev.scrollix.ui.theme.ScrollixTheme
import kotlinx.coroutines.launch

@Composable
internal fun ExploreScreen() {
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
			) {
				LazyColumn {
					items(99) {
						FeedPost(
							modifier = Modifier
								.padding(8.dp)
								.clickable {

								},

							authorAvatar = remember {
								Avatar(
									initials = "MR",
									colorSeed = 0
								)
							},

							authorName = "MrBoomDev",
							text = LoremIpsum().values.max(),
							likesCount = 0,
							dislikesCount = 0,
							commentsCount = 0,
							onLike = {},
							onDislike = {},
							onBookmark = {}
						)
					}
				}
//				Box(
//					modifier = Modifier
//						.fillMaxSize()
//						.padding(horizontal = 16.dp),
//					contentAlignment = Alignment.Center
//				) {
//					EmptyState(
//						icon = explore_icon,
//						title = "Explore is coming soon",
//						message = "Public channels, posts and chat discovery will appear here."
//					)
//				}
			}
		}
	}
}

@Composable
@Preview(showBackground = true)
private fun ExploreScreenPreview() {
	ScrollixTheme { 
		ExploreScreen()
	}
}