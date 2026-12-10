package com.mrboomdev.scrollix.features.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.ui.components.EmptyState
import com.mrboomdev.scrollix.ui.components.SkeletonList
import com.mrboomdev.scrollix.ui.icons.chat_bubble_icon
import com.mrboomdev.scrollix.ui.icons.keep_icon
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

internal fun HomePage.orderKey(): String = when (this) {
    HomePage.All -> "all"
    is HomePage.Tab -> "tab:$index"
}

internal fun HomePage.chipTitle(): String = when (this) {
    HomePage.All -> "All"
    is HomePage.Tab -> when (index) {
        TAB_DIRECT -> "DM"
        TAB_GROUPS -> "Groups"
        TAB_CHANNELS -> "Channels"
        TAB_BOTS -> "Bots"
        else -> "Tab $index"
    }
}

@Composable
internal fun DialogList(
    entries: ImmutableList<AccountDialogEntry>,
    mergeDuplicates: Boolean = false,
    isDialogsLoading: Boolean,
    hasAccounts: Boolean,
    selectedDialogAccountId: String?,
    selectedDialogProviderDialogId: String?,
    onOpenAccountsScreen: () -> Unit,
    onOpenDialog: (AccountDialogEntry) -> Unit,
    onMoveToWorkspace: (List<AccountDialogEntry>) -> Unit = {},
    onReorderPinned: () -> Unit,
    customMergedChats: List<com.mrboomdev.scrollix.data.storage.MergedChatGroup> = emptyList(),
    separatedMergedChats: Set<String> = emptySet(),
    /** Locally pinned chats, in display order. */
    pinnedChats: List<String> = emptyList(),
    onTogglePinned: (List<AccountDialogEntry>) -> Unit = {},
    onMergeChat: (AccountDialogEntry) -> Unit = {},
    onSeparateChat: (AccountDialogEntry) -> Unit = {},
    /** While true only pinned rows are shown and dragging owns their order. */
    isReorderingPinned: Boolean = false,
    onMovePinned: (fromRowKey: String, toRowKey: String) -> Unit = { _, _ -> },
    emptyTitle: String? = null,
    emptyMessage: String? = null,
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    /** Changing this resets the list to the top, used by workspace switches. */
    resetScrollKey: Any? = null,
    /** Incremented by a second tap on the Home tab. */
    scrollToTopSignal: Int = 0,
    modifier: Modifier = Modifier
) {
	val rows = remember(
        entries,
        mergeDuplicates,
        customMergedChats,
        separatedMergedChats,
        pinnedChats
    ) {
        sortDialogRows(
            rows = groupDialogs(
                entries = entries,
                mergeDuplicates = mergeDuplicates,
                customGroups = customMergedChats,
                separated = separatedMergedChats
            ),
            pinnedChats = pinnedChats
        ).map { row -> row.toImmutableList() }.toImmutableList()
    }
	// Unpinned chats step aside so the drag deals only with the pins.
	val shownRows = if (isReorderingPinned) {
		rows.filter { row -> row.isPinnedRow(pinnedChats) }
	} else rows

	val listState = rememberLazyListState()

	val reorderState = rememberReorderableLazyListState(listState) { from, to ->
		onMovePinned(from.key.toString(), to.key.toString())
	}

    // The counters are global and survive this composable. Only a change
    // made while the list is on screen may move it: applying the value that
    // was already there when the screen came back from another root scrolled
    // the restored list to the top.
    var handledScrollToTop by remember { mutableStateOf(scrollToTopSignal) }
    var handledResetKey by remember { mutableStateOf(resetScrollKey) }

    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal != handledScrollToTop) {
            handledScrollToTop = scrollToTopSignal
            listState.animateScrollToItem(0)
        }
    }

    LaunchedEffect(resetScrollKey) {
        if (resetScrollKey != handledResetKey) {
            handledResetKey = resetScrollKey
            listState.scrollToItem(0)
        }
    }

    LazyColumn(modifier = modifier, state = listState) {
        items(
            items = shownRows,

            key = { row ->
                row.joinToString("|") { entry ->
                    "${entry.account.id}:${entry.dialog.providerDialogId}"
                }
            },

			contentType = { row ->
				when {
					row.size == 1 -> "item"
					else -> "item_merged"
				}
			}
        ) { row ->
            val rowContent: @Composable () -> Unit = {
            val selectedEntry = row.firstOrNull { entry ->
                entry.account.id == selectedDialogAccountId &&
                    entry.dialog.providerDialogId == selectedDialogProviderDialogId
            }

			val isSelected = selectedEntry != null

            if (row.size == 1) {
                val entry = row.first()

                DialogItem(
                    entry = entry,
                    isSelected = isSelected,
					onClick = { onOpenDialog(entry) },
                    onReorderPinned = onReorderPinned,
                    isPinned = row.isPinnedRow(pinnedChats),
                    onTogglePin = { onTogglePinned(row) },
                    isMerged = customMergedChats.containing(entry.mergedKey()) != null,
                    onMerge = { onMergeChat(entry) },
                    onSeparate = { onSeparateChat(entry) },
                    onMoveToWorkspace = { onMoveToWorkspace(listOf(entry)) },
                    // A plain modifier replaces the tap and long-press gestures,
                    // so a drag never opens the chat or its menu.
                    reorderHandle = if (isReorderingPinned) Modifier else null
                )
            } else {
                MergedDialogItem(
                    entries = row,
					selectedEntry = selectedEntry,
                    isSelected = isSelected,
                    isPinned = row.isPinnedRow(pinnedChats),
                    onTogglePin = { onTogglePinned(row) },
                    onReorderPinned = onReorderPinned,
                    onOpenDialog = onOpenDialog,
                    onMerge = onMergeChat,
                    onSeparate = onSeparateChat,
                    onMoveToWorkspace = { onMoveToWorkspace(row) },
                    reorderHandle = if (isReorderingPinned) Modifier else null
                )
            }
            }

            if (isReorderingPinned) {
                // The library only moves rows along the list's axis, so the
                // drag is vertical by construction.
                ReorderableItem(reorderState, key = row.pinnedRowKey()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .longPressDraggableHandle()
                    ) {
                        rowContent()
                    }
                }
            } else {
                rowContent()
            }
        }

        if (isReorderingPinned && shownRows.isEmpty()) {
            item {
                EmptyState(
                    title = "Nothing pinned",
                    message = "Pin a chat from its menu, then drag the pinned chats here.",
                    icon = keep_icon
                )
            }
        } else if (entries.isEmpty()) {
            item {
                if (isDialogsLoading) {
                    SkeletonList(
                        modifier = Modifier.padding(vertical = 12.dp),
                        rows = 8
                    )
                } else if (hasAccounts) {
                    if (emptyTitle != null) {
                        EmptyState(
                            title = emptyTitle,
                            message = emptyMessage.orEmpty(),
                            icon = chat_bubble_icon,
                            actionLabel = emptyActionLabel,
                            onAction = onEmptyAction
                        )
                    } else {
                        // Home holds only the communities this account subscribed
                        // to, so a fresh or anonymous account starts empty.
                        EmptyState(
                            title = "No dialogs yet",
                            message = "The communities you follow on Reddit appear " +
                                "here. Sign in from Accounts to load your " +
                                "subscriptions.",
                            icon = chat_bubble_icon,
                            actionLabel = "Manage accounts",
                            onAction = onOpenAccountsScreen
                        )
                    }
                } else {
                    EmptyState(
                        title = "No accounts yet",
                        message = "Add a Telegram, MAX or VK account to see its " +
                            "dialogs here.",
                        icon = chat_bubble_icon,
                        actionLabel = "Add account",
                        onAction = onOpenAccountsScreen
                    )
                }
            }
        }
    }
}

/** Key of one row in the chat list, shared with the drag-reorder state. */
internal fun List<AccountDialogEntry>.pinnedRowKey(): String =
    joinToString("|") { entry ->
        "${entry.account.id}:${entry.dialog.providerDialogId}"
    }

internal sealed interface HomePage {
    data object All : HomePage
    data class Tab(val index: Int) : HomePage
}

/** The pager pages in chip order. `All` exists only while the chip is shown. */
internal fun homePages(isAllShown: Boolean): List<HomePage> = buildList {
    if (isAllShown) add(HomePage.All)

    add(HomePage.Tab(TAB_DIRECT))
    add(HomePage.Tab(TAB_GROUPS))
    add(HomePage.Tab(TAB_CHANNELS))
    add(HomePage.Tab(TAB_BOTS))
}

/** Page index of [tab] for the pager's `initialPage`, clamped to a real page. */
internal fun folderPageFor(tab: Int, isAllShown: Boolean): Int {
    return homePages(isAllShown).indexOfFirst { page ->
        when (page) {
            HomePage.All -> tab == TAB_ALL
            is HomePage.Tab -> tab == page.index
        }
    }.coerceAtLeast(0)
}

/** Entries shown by one pager page. */
internal fun entriesForPage(
    page: HomePage?,
    entries: List<AccountDialogEntry>
): ImmutableList<AccountDialogEntry> {
    return when (page) {
        is HomePage.Tab -> entries
            .filter { entry ->
                when (page.index) {
                    TAB_DIRECT -> entry.dialog.kind == DialogKind.Direct ||
                        entry.dialog.kind == DialogKind.Secret

                    TAB_GROUPS -> entry.dialog.kind == DialogKind.Group
                    TAB_CHANNELS -> entry.dialog.kind == DialogKind.Channel
                    TAB_BOTS -> entry.dialog.kind == DialogKind.Bot
                    else -> true
                }
            }
            .let(::sortDialogs)

        HomePage.All, null -> sortDialogs(entries)
    }
}

@Composable
internal fun HomeTab(
    modifier: Modifier = Modifier,
    selected: Boolean,
    label: String,
    icon: ImageVector,
    unreadCount: Int = 0,
    onClick: () -> Unit
) {
    FilterChip(
        modifier = modifier,
        selected = selected,
        onClick = onClick,
        
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
        ),

        label = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    overflow = TextOverflow.Visible,
                    softWrap = false,
                    text = label
                )

                if (unreadCount > 0) {
                    UnreadCountBadge(
                        count = unreadCount,
                        selected = selected
                    )
                }
            }
        },
        
        leadingIcon = {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = icon,
                contentDescription = null
            )
        }
    )
}

/**
 * Rows of the dialog list. With merging enabled, every account copy of the
 * same chat becomes one row. Saved Messages merges per provider, and secret
 * chats merge by their peer (the provider identity already keys them that
 * way); identities without a provider id stay separate.
 */
internal fun groupDuplicateDialogs(
    entries: List<AccountDialogEntry>
): ImmutableList<ImmutableList<AccountDialogEntry>> {
    val byIdentity = LinkedHashMap<String, MutableList<AccountDialogEntry>>()
    val rows = mutableListOf<List<AccountDialogEntry>>()

    for (entry in entries) {
        val identity = entry.dialog.identity

        val key = when {
            // Every account has its own Saved Messages chat, but they describe
            // the same idea and merge across accounts of one provider.
            entry.dialog.isSavedMessages -> "saved:${identity.providerId}"

            identity.remoteId.isBlank() -> {
                rows += listOf(entry)
                continue
            }

            else -> "${identity.providerId}:${identity.remoteId}"
        }

        val existing = byIdentity[key]

        if (existing == null) {
            val group = mutableListOf(entry)
            byIdentity[key] = group
            rows += group
        } else {
            existing += entry
        }
    }

    return rows.map { row ->
		row.toImmutableList()
	}.toImmutableList()
}