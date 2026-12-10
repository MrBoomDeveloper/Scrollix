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
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import com.mrboomdev.scrollix.data.storage.mergedChatKey
import com.mrboomdev.scrollix.data.workspaces.*
import com.mrboomdev.scrollix.features.home.workspaces.MoveToWorkspaceDialog
import com.mrboomdev.scrollix.features.home.workspaces.WorkspaceEditorDialog
import com.mrboomdev.scrollix.features.home.workspaces.WorkspaceHeader
import com.mrboomdev.scrollix.ui.AdaptiveLayoutSize
import com.mrboomdev.scrollix.ui.components.AppMenuItem
import com.mrboomdev.scrollix.ui.components.AppOverflowMenu
import com.mrboomdev.scrollix.ui.components.appMenuItems
import com.mrboomdev.scrollix.ui.components.dialog.ConfirmDeleteDialog
import com.mrboomdev.scrollix.ui.currentAdaptiveLayoutInfo
import com.mrboomdev.scrollix.ui.icons.*
import com.mrboomdev.scrollix.ui.notice.NoticeCenter
import kotlin.random.Random

internal const val TAB_ALL = 0
internal const val TAB_DIRECT = 1
internal const val TAB_GROUPS = 2
internal const val TAB_CHANNELS = 3
internal const val TAB_BOTS = 4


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
    var editorWorkspace by remember { mutableStateOf<Workspace?>(null) }
    var isEditorOpen by remember { mutableStateOf(false) }
    var workspaceToDelete by remember { mutableStateOf<Workspace?>(null) }
    var pendingAccountPlan by remember { mutableStateOf<AccountWorkspacePlan?>(null) }
    var moveEntries by remember { mutableStateOf<List<AccountDialogEntry>?>(null) }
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

    val activeWorkspace = settings.workspaceById(settings.activeWorkspaceId)
        ?: settings.workspaces.firstOrNull()
        ?: return

    val workspaceEntries = remember(
        entries,
        settings.workspaces,
        settings.dialogWorkspaces,
        settings.activeWorkspaceId
    ) {
        settings.entriesForWorkspace(entries, settings.activeWorkspaceId)
    }

    val workspaceUnread = remember(
        entries,
        settings.workspaces,
        settings.dialogWorkspaces
    ) {
        settings.workspaceUnreadCounts(entries)
    }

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

    val unreadCounts = remember(workspaceEntries) { homeUnreadCounts(workspaceEntries) }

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

    // A merge group only lives while at least two of its chats do. Once the
    // last copy disappears the group is dropped, so it cannot resurface later
    // with a stale member list.
    LaunchedEffect(entries, isDialogsLoading) {
        if (isDialogsLoading) return@LaunchedEffect

        val existing = entries
            .map { entry ->
                mergedChatKey(entry.account.id, entry.dialog.providerDialogId)
            }
            .toSet()

        AppSettingsStore.update { current ->
            val pruned = current.customMergedChats.prunedTo(existing)

            if (pruned == current.customMergedChats) {
                current
            } else {
                current.copy(customMergedChats = pruned)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier.zIndex(1f),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp, 8.dp, 0.dp)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                            )
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WorkspaceHeader(
                        modifier = Modifier.weight(1f),
                        workspace = activeWorkspace,
                        // The header badge counts the unread chats of the
                        // *other* workspaces: the active one is already on
                        // screen, so counting it again was misleading.
                        unreadTotal = (
                            workspaceUnread.total -
                                (workspaceUnread.byWorkspace[settings.activeWorkspaceId] ?: 0)
                        ).coerceAtLeast(0),
                        workspaces = settings.workspaces,
                        unreadByWorkspace = workspaceUnread.byWorkspace,
                        onSelect = { workspaceId ->
                            if (workspaceId != settings.activeWorkspaceId) {
                                AppSettingsStore.update { current ->
                                    current.copy(activeWorkspaceId = workspaceId)
                                }
                                viewModel.resetToDefaultTab(AppSettingsStore.state.value)
                            }
                        },
                        onCreate = {
                            editorWorkspace = null
                            isEditorOpen = true
                        },
                        onRename = { workspace ->
                            editorWorkspace = workspace
                            isEditorOpen = true
                        },
                        onToggleNotifications = { workspaceId ->
                            AppSettingsStore.update { current ->
                                current.toggleWorkspaceNotifications(workspaceId)
                            }
                        },
                        onDelete = { workspace -> workspaceToDelete = workspace }
                    )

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

                        folderPages.map { page -> page.orderKey() }.forEachIndexed { index, flowKey ->
                            val page = pageByKey[flowKey] ?: return@forEachIndexed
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
                                    modifier = chipModifierForPage.let {
										if(isSingleRowFilters) return@let it
										it.width(0.dp)
									},

                                    selected = selectedTab == TAB_ALL,
                                    label = "All",
                                    icon = home_icon,
                                    unreadCount = unreadCounts.all,
                                    onClick = { viewModel.selectAll() }
                                )

                                is HomePage.Tab -> HomeTab(
                                    modifier = chipModifierForPage.let {
										if(isSingleRowFilters) return@let it
										it.width(0.dp)
									},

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
            val pageEntries = remember(workspaceEntries, page) {
                entriesForPage(page, workspaceEntries)
            }

            val workspaceAccount = activeWorkspace.accountId?.let { accountId ->
                accountState.accounts.firstOrNull { account -> account.id == accountId }
            }

            DialogList(
                // Reordering stays inside the open folder: a pinned chat of
                // another folder must not be dragged past this one.
                entries = pageEntries,
                mergeDuplicates = isMergeDuplicateDialogs,
                isDialogsLoading = isDialogsLoading,
                hasAccounts = accountState.accounts.isNotEmpty(),
                selectedDialogAccountId = selectedDialogAccountId,
                selectedDialogProviderDialogId = selectedDialogProviderDialogId,
                onOpenAccountsScreen = onOpenAccountsScreen,
                onOpenDialog = onOpenDialog,
                onMoveToWorkspace = { rowEntries -> moveEntries = rowEntries },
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
                emptyTitle = when {
                    activeWorkspace.id == HomeWorkspaceId -> null
                    activeWorkspace.type == WorkspaceType.Account -> "No chats yet"
                    else -> "No chats in this workspace"
                },
                emptyMessage = when {
                    activeWorkspace.id == HomeWorkspaceId -> null
                    activeWorkspace.type == WorkspaceType.Account ->
                        "Chats from ${workspaceAccount?.displayName ?: "this account"} will appear here."
                    else -> "Move chats here from their menu, or switch to Home."
                },
                emptyActionLabel = if (
                    activeWorkspace.id != HomeWorkspaceId &&
                    activeWorkspace.type == WorkspaceType.Normal
                ) {
                    "Switch to Home"
                } else {
                    null
                },
                onEmptyAction = {
                    AppSettingsStore.update { current ->
                        current.copy(activeWorkspaceId = HomeWorkspaceId)
                    }
                    viewModel.resetToDefaultTab(AppSettingsStore.state.value)
                },
                resetScrollKey = activeWorkspace.id,
                scrollToTopSignal = com.mrboomdev.scrollix.ui.navigation.TabReselect.home,
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    mergeBase?.let { base ->
        val page = folderPages.getOrNull(folderPagerState.currentPage)
        val candidates = remember(workspaceEntries, page) {
            entriesForPage(page, workspaceEntries)
        }

        MergeChatsDialog(
            entries = candidates,
            groups = settings.customMergedChats,
            base = base,
            onDismiss = { mergeBase = null },
            onConfirm = { picked ->
                mergeBase = null

                val baseKey = mergedChatKey(base.account.id, base.dialog.providerDialogId)
                val members = (listOf(baseKey) + picked.map { entry ->
                    mergedChatKey(entry.account.id, entry.dialog.providerDialogId)
                }).distinct()

                AppSettingsStore.update { current ->
                    // Groups are stored by identity, so every group the picked
                    // chats already belonged to folds into one. Keeping only
                    // the base group made a third chat vanish from the row.
                    val groups = current.customMergedChats.mergeIntoGroup(
                        baseKey = baseKey,
                        keys = members
                    )

                    val mergedMembers = groups
                        .firstOrNull { group -> baseKey in group.members }
                        ?.members
                        .orEmpty()

                    val wasPinned = mergedMembers.any { key ->
                        key in current.pinnedChats
                    }

                    current.copy(
                        customMergedChats = groups,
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
                        customMergedChats = current.customMergedChats.removeFromGroup(key),
                        separatedMergedChats = current.separatedMergedChats + key
                    )
                }
            },
            onDismiss = { separateBase = null }
        )
    }

    if (isEditorOpen) {
        WorkspaceEditorDialog(
            settings = settings,
            initial = editorWorkspace,
            onDismiss = { isEditorOpen = false },
            onSave = { name, type, accountId, iconName ->
                val editing = editorWorkspace

                if (editing != null) {
                    AppSettingsStore.update { current ->
                        current.renameWorkspace(
                            workspaceId = editing.id,
                            name = name,
                            iconName = iconName
                        )
                    }
                } else if (type == WorkspaceType.Normal) {
                    AppSettingsStore.update { current ->
                        current.createNormalWorkspace(
                            id = newWorkspaceId(),
                            name = name,
                            iconName = iconName
                        )
                    }

                    NoticeCenter.info("Workspace created")
                } else {
                    val resolvedAccountId = accountId

                    if (resolvedAccountId == null) {
                        NoticeCenter.error("Choose an account for this workspace")
                    } else {
                        val existing = settings.accountWorkspaceFor(resolvedAccountId)

                        if (existing != null) {
                            NoticeCenter.error(
                                "${workspaceAccountName(resolvedAccountId)} already has " +
                                    "the workspace \"${existing.name}\""
                            )
                        } else {
                            val plan = settings.planAccountWorkspace(
                                id = newWorkspaceId(),
                                name = name,
                                iconName = iconName,
                                accountId = resolvedAccountId
                            )

                            if (plan.needsConfirmation) {
                                pendingAccountPlan = plan
                            } else {
                                AppSettingsStore.update { current ->
                                    current.applyAccountWorkspace(plan)
                                }

                                NoticeCenter.info("Workspace created")
                            }
                        }
                    }
                }
            }
        )
    }

    workspaceToDelete?.let { workspace ->
        ConfirmDeleteDialog(
            title = "Delete \"${workspace.name}\"?",
            message = "Its chats will move to Home.",
            onConfirm = {
                val wasActive = workspace.id == settings.activeWorkspaceId

                AppSettingsStore.update { current ->
                    current.deleteWorkspace(workspace.id)
                }
                workspaceToDelete = null

                if (wasActive) {
                    viewModel.resetToDefaultTab(AppSettingsStore.state.value)
                }
            },
            onDismiss = { workspaceToDelete = null }
        )
    }

    pendingAccountPlan?.let { plan ->
        AlertDialog(
            onDismissRequest = { pendingAccountPlan = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Create \"${plan.workspace.name}\"?") },
            text = {
                Text(
                    if (plan.assignedDialogCount == 1) {
                        "1 chat will move out of another workspace into " +
                            "\"${plan.workspace.name}\". It will only be shown there."
                    } else {
                        "${plan.assignedDialogCount} chats will move out of other " +
                            "workspaces into \"${plan.workspace.name}\". They will only " +
                            "be shown there."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        AppSettingsStore.update { current ->
                            current.applyAccountWorkspace(plan)
                        }
                        pendingAccountPlan = null
                        NoticeCenter.info("Workspace created")
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingAccountPlan = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    moveEntries?.let { rowEntries ->
        MoveToWorkspaceDialog(
            entries = rowEntries,
            onDismiss = { moveEntries = null },
            onMove = { targetId ->
                val keys = rowEntries.map { entry ->
                    workspaceDialogKey(entry.account.id, entry.dialog.providerDialogId)
                }

                AppSettingsStore.update { current ->
                    current.moveDialogsToWorkspace(keys, targetId)
                }

                val targetName = AppSettingsStore.state.value
                    .workspaceById(targetId)
                    ?.name
                    ?: "workspace"

                NoticeCenter.info("Moved to \"$targetName\"")
                moveEntries = null
            }
        )
    }
}

private fun newWorkspaceId(): String =
    "ws-${currentTimeMillis().toString(36)}-${Random.nextInt().toString(36)}"

private fun workspaceAccountName(accountId: String): String =
    ApiManager.accountState.value.accounts
        .firstOrNull { account -> account.id == accountId }
        ?.displayName
        ?: "This account"