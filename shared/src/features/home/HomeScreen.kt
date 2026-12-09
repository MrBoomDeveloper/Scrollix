package com.mrboomdev.scrollix.features.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.MergedChatGroup
import com.mrboomdev.scrollix.data.storage.mergedChatKey
import com.mrboomdev.scrollix.ui.AdaptiveLayoutSize
import com.mrboomdev.scrollix.ui.components.AppMenuItem
import com.mrboomdev.scrollix.ui.components.AppOverflowMenu
import com.mrboomdev.scrollix.ui.components.ScrollixLogo
import com.mrboomdev.scrollix.ui.components.appMenuItems
import com.mrboomdev.scrollix.ui.components.dialog.ConfirmDeleteDialog
import com.mrboomdev.scrollix.ui.currentAdaptiveLayoutInfo
import com.mrboomdev.scrollix.ui.icons.*
import kotlinx.collections.immutable.toImmutableList

internal const val TAB_ALL = 0
internal const val TAB_DIRECT = 1
internal const val TAB_GROUPS = 2
internal const val TAB_CHANNELS = 3
internal const val TAB_BOTS = 4

@OptIn(ExperimentalFlexBoxApi::class)
@Composable
internal fun HomeScreen(
    onOpenAccountsScreen: () -> Unit,
    onOpenSettingsScreen: () -> Unit,
    onOpenDraftsScreen: () -> Unit,
    onScanQr: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    onCreateChat: (() -> Unit)? = null,
    onOpenDialog: (AccountDialogEntry) -> Unit,
    selectedDialogAccountId: String? = null,
    selectedDialogProviderDialogId: String? = null,
    viewModel: HomeScreenViewModel = viewModel { HomeScreenViewModel() }
) {
    val layoutInfo = currentAdaptiveLayoutInfo()
    val settings by AppSettingsStore.state.collectAsState()
    val isAllShown = settings.showAllChatsTab
    val isSingleRowFilters = settings.singleRowFilters
    val isMergeDuplicateDialogs = settings.mergeDuplicateDialogs
    var mergeBase by remember { mutableStateOf<AccountDialogEntry?>(null) }
    var separateBase by remember { mutableStateOf<AccountDialogEntry?>(null) }
    val isReorderingPinned = viewModel.isReorderingPinned

    // Chip geometry backs "scroll the selected tab into view".
    val tabRowScroll = rememberScrollState()
    var tabRowWidth by remember { mutableIntStateOf(0) }
    var tabRowOrigin by remember { mutableStateOf(Offset.Zero) }
    val chipBounds = remember { mutableStateMapOf<String, Rect>() }

    val selectedTab = viewModel.selectedTab
    val accountState by ApiManager.accountState.collectAsState()
    val sessionStates by ApiManager.sessionStates.collectAsState()
    val loadingDialogs by ApiManager.dialogsLoading.collectAsState()
    val entries by ApiManager.dialogs.collectAsState()

    // Every chip gets a swipeable page, so the list can be switched by
    // dragging it horizontally as well as by tapping a chip.
    val folderPages = remember(isAllShown) { homePages(isAllShown) }

    val selectedFolderPage = remember(folderPages, selectedTab) {
        folderPageFor(selectedTab, isAllShown)
    }

    // The initial page comes from the tab the view model already chose. The
    // pager therefore starts in place; the old code started at `All` and
    // animated to the configured tab, which looked like the chat list jumping
    // on every cold start.
    val initialFolderPage = remember { folderPageFor(viewModel.selectedTab, isAllShown) }

    val folderPagerState = rememberPagerState(initialPage = initialFolderPage) {
        folderPages.size
    }

    var pagerWasSynced by remember { mutableStateOf(false) }

    LaunchedEffect(selectedFolderPage, folderPages.size) {
        if (folderPagerState.currentPage == selectedFolderPage) {
            pagerWasSynced = true
            return@LaunchedEffect
        }

        // The first programmatic move is a correction, not a user gesture:
        // snap. Later moves come from a chip tap and may animate.
        if (pagerWasSynced) {
            folderPagerState.animateScrollToPage(selectedFolderPage)
        } else {
            folderPagerState.scrollToPage(selectedFolderPage)
        }

        pagerWasSynced = true
    }

    LaunchedEffect(folderPagerState.settledPage, folderPages) {
        // A finger or a programmatic animation owns the page while it moves;
        // writing the selected tab then started a second animation from the
        // old position. Only a settled page may become the selected tab.
        if (folderPagerState.isScrollInProgress) return@LaunchedEffect

        when (val page = folderPages.getOrNull(folderPagerState.settledPage)) {
            null -> Unit

            HomePage.All -> if (selectedTab != TAB_ALL) {
                viewModel.selectAll()
            }

            is HomePage.Tab -> if (selectedTab != page.index) {
                viewModel.selectTab(page.index)
            }
        }
    }

    val selectedChipKey = "tab:$selectedTab"

    // A swipe can land on a tab whose chip sits past the right edge of the
    // row. Bring the chip of the visible page on screen.
    LaunchedEffect(selectedChipKey, isSingleRowFilters, tabRowWidth, chipBounds.size) {
        if (!isSingleRowFilters) return@LaunchedEffect

        val bounds = chipBounds[selectedChipKey] ?: return@LaunchedEffect
        val viewport = tabRowWidth
        if (viewport <= 0) return@LaunchedEffect

        val start = bounds.left.toInt()
        val end = bounds.right.toInt()
        val current = tabRowScroll.value

        when {
            start < current -> tabRowScroll.animateScrollTo(start)
            end > current + viewport -> tabRowScroll.animateScrollTo(end - viewport)
        }
    }

    val unreadCounts = remember(entries) { homeUnreadCounts(entries) }

    val isConnecting = accountState.accounts.any { account ->
        val state = sessionStates[account.id]
        state == null || state is AuthState.Initializing
    }
    // Stay in the loading state until a dialog list actually exists. A failed
    // connection used to flip the spinner off and show "no chats", which
    // looked like an empty account while TDLib was still reconnecting.
    val isDialogsLoading = isConnecting ||
        loadingDialogs.isNotEmpty() ||
        (entries.isEmpty() && accountState.accounts.isNotEmpty())

    Column(Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier.zIndex(1f),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp, 8.dp, 8.dp, 0.dp)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                            )
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScrollixLogo()

                    Spacer(Modifier.weight(1f))

                    // While the pins are being reordered the bar offers the
                    // way out instead of the app menu; nothing else should
                    // navigate away mid-drag.
                    if (isReorderingPinned) {
                        TextButton(onClick = { viewModel.commitPinnedOrder() }) {
                            Text("Done")
                        }
                    } else Box {
                        var expand by remember { mutableStateOf(false) }

                        IconButton(
                            onClick = {
                                expand = !expand
                            }
                        ) {
                            Icon(
                                tint = MaterialTheme.colorScheme.secondary,
                                imageVector = more_vertical_icon,
                                contentDescription = "More options"
                            )
                        }

                        AppOverflowMenu(
                            expanded = expand,
                            onDismissRequest = { expand = false },
                            items = appMenuItems(
                                onOpenDrafts = onOpenDraftsScreen,
                                onOpenSettings = onOpenSettingsScreen,
                                onScanQr = onScanQr,
                                onOpenNotifications = onOpenNotifications,
                                extra = if (onCreateChat == null) {
                                    emptyList()
                                } else {
                                    listOf(
                                        AppMenuItem(
                                            title = "New group or channel",
                                            icon = add_icon,
                                            onClick = onCreateChat
                                        )
                                    )
                                }
                            )
                        )
                    }
                }

                CompositionLocalProvider(
                    LocalMinimumInteractiveComponentSize provides Dp.Unspecified
                ) {
                    FlexBox(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { size -> tabRowWidth = size.width }
                            .then(if(isSingleRowFilters) {
                                Modifier.horizontalScroll(tabRowScroll)
                            } else Modifier)
                            // Placed after the scroll modifier this reports the
                            // content node, whose origin moves with the scroll
                            // offset, so chip position minus it is stable.
                            .onGloballyPositioned { coordinates ->
                                tabRowOrigin = coordinates.positionInWindow()
                            }
                            .padding(horizontal = 8.dp)
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    if(layoutInfo.size >= AdaptiveLayoutSize.EXPANDED) {
                                        WindowInsetsSides.Top
                                    } else WindowInsetsSides.Horizontal
                                )
                            ),

                        config = {
                            gap(4.dp)

                            if(!isSingleRowFilters) {
                                wrap(FlexWrap.Wrap)
                            }
                        }
                    ) {
                        val chipModifier = Modifier.flex {
                            grow(1f)
                        }

                        val pageByKey = folderPages.associateBy { page ->
                            page.orderKey()
                        }

                        folderPages.map { page -> page.orderKey() }.forEach { flowKey ->
                            val page = pageByKey[flowKey] ?: return@forEach

                            val chipKey = page.orderKey()

                            val chipModifierForPage = chipModifier
                                .onGloballyPositioned { coordinates ->
                                    val position = coordinates.positionInWindow()
                                    val left = position.x - tabRowOrigin.x
                                    val top = position.y - tabRowOrigin.y

                                    chipBounds[chipKey] = Rect(
                                        left = left,
                                        top = top,
                                        right = left + coordinates.size.width,
                                        bottom = top + coordinates.size.height
                                    )
                                }

                            when (page) {
                                HomePage.All -> HomeTab(
                                    modifier = chipModifierForPage,
                                    selected = selectedTab == TAB_ALL,
                                    label = "All",
                                    icon = home_icon,
                                    unreadCount = unreadCounts.all,
                                    onClick = { viewModel.selectAll() }
                                )

                                is HomePage.Tab -> HomeTab(
                                    modifier = chipModifierForPage,
                                    selected = selectedTab == page.index,
                                    label = page.chipTitle(),
                                    icon = when (page.index) {
                                        TAB_DIRECT -> account_circle_icon
                                        TAB_GROUPS -> group_icon
                                        TAB_CHANNELS -> brand_awareness_icon
                                        else -> smart_toy_icon
                                    },
                                    unreadCount = unreadCounts.tabs[page.index] ?: 0,
                                    onClick = { viewModel.selectTab(page.index) }
                                )
                            }
                        }
                    }
                }

                if (isDialogsLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    )
                }

                Spacer(Modifier.height(4.dp))
            }
        }

        // Sits between the filter chips and the list so it stays visible
        // while scrolling the chats of a disconnected account.
        ConnectionBanner()

        HorizontalPager(
            state = folderPagerState,
            // A horizontal swipe must not move the list while the rows are
            // being dragged vertically.
            userScrollEnabled = !isReorderingPinned,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { pageIndex ->
            val page = folderPages.getOrNull(pageIndex)
            val pageEntries = remember(entries, page) {
                entriesForPage(page, entries)
            }

            DialogList(
                // Reordering the pins works on every folder at once, so the
                // current tab's filter must not hide a pinned chat.
                entries = if (isReorderingPinned) {
                    entries.toImmutableList()
                } else pageEntries,
                mergeDuplicates = isMergeDuplicateDialogs,
                isDialogsLoading = isDialogsLoading,
                hasAccounts = accountState.accounts.isNotEmpty(),
                selectedDialogAccountId = selectedDialogAccountId,
                selectedDialogProviderDialogId = selectedDialogProviderDialogId,
                onOpenAccountsScreen = onOpenAccountsScreen,
                onOpenDialog = onOpenDialog,
                onReorderPinned = { viewModel.beginPinnedOrder(settings.pinnedChats) },
                customMergedChats = settings.customMergedChats,
                separatedMergedChats = settings.separatedMergedChats,
                pinnedChats = if (isReorderingPinned) {
                    viewModel.pinnedOrderDraft ?: settings.pinnedChats
                } else {
                    settings.pinnedChats
                },
                isReorderingPinned = isReorderingPinned,
                onMovePinned = viewModel::movePinnedRow,
                onTogglePinned = { row ->
                    val keys = row.map { entry -> entry.mergedKey() }

                    AppSettingsStore.update { current ->
                        val pinned = current.pinnedChats
                        val isPinned = keys.all { key -> key in pinned }

                        current.copy(
                            pinnedChats = if (isPinned) {
                                pinned.filterNot { key -> key in keys }
                            } else {
                                // Pinning a merge pins every copy in it; the
                                // earliest key decides the row's order.
                                keys + pinned.filterNot { key -> key in keys }
                            }
                        )
                    }
                },
                onMergeChat = { entry -> mergeBase = entry },
                onSeparateChat = { entry -> separateBase = entry },
                scrollToTopSignal = com.mrboomdev.scrollix.ui.navigation.TabReselect.home,
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    mergeBase?.let { base ->
        val page = folderPages.getOrNull(folderPagerState.currentPage)
        val candidates = remember(entries, page) {
            entriesForPage(page, entries)
        }

        MergeChatsDialog(
            entries = candidates,
            base = base,
            onDismiss = { mergeBase = null },
            onConfirm = { picked ->
                mergeBase = null

                val baseKey = mergedChatKey(base.account.id, base.dialog.providerDialogId)
                val members = (listOf(baseKey) + picked.map { entry ->
                    mergedChatKey(entry.account.id, entry.dialog.providerDialogId)
                }).distinct()

                AppSettingsStore.update { current ->
                    // Every group the picked chats already belonged to is
                    // folded into the new one. Keeping only the base group
                    // dropped a third chat that lived in another group and
                    // made it impossible to get back.
                    val affected = current.customMergedChats.filter { group ->
                        group.members.any { it in members }
                    }
                    val inherited = affected.flatMap { group -> group.members }

                    val mergedMembers = (inherited + members).distinct()
                    val wasPinned = mergedMembers.any { key ->
                        key in current.pinnedChats
                    }

                    current.copy(
                        customMergedChats = current.customMergedChats
                            .filterNot { group -> group in affected }
                            .plus(MergedChatGroup(members = mergedMembers)),
                        separatedMergedChats = current.separatedMergedChats - members.toSet(),
                        // A merge that contains a pinned chat stays pinned as
                        // a whole, so adding a new copy does not unpin it.
                        pinnedChats = if (wasPinned) {
                            mergedMembers + current.pinnedChats.filterNot { key ->
                                key in mergedMembers
                            }
                        } else {
                            current.pinnedChats
                        }
                    )
                }
            }
        )
    }

    separateBase?.let { entry ->
        val key = mergedChatKey(entry.account.id, entry.dialog.providerDialogId)

        ConfirmDeleteDialog(
            title = "Remove ${entry.dialog.title} from the merge?",
            message = "The chat will always be shown as a separate conversation in the list.",
            confirmLabel = "Remove",
            onConfirm = {
                separateBase = null

                AppSettingsStore.update { current ->
                    current.copy(
                        customMergedChats = current.customMergedChats
                            .mapNotNull { group ->
                                if (key !in group.members) return@mapNotNull group

                                val remaining = group.members - key
                                remaining.takeIf { it.size >= 2 }?.let { members ->
                                    MergedChatGroup(members = members)
                                }
                            },
                        separatedMergedChats = current.separatedMergedChats + key
                    )
                }
            },
            onDismiss = { separateBase = null }
        )
    }

}