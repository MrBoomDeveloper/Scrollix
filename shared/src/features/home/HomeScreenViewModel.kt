package com.mrboomdev.scrollix.features.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.storage.AppSettings
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import kotlinx.coroutines.launch

private const val HOME_LOG_TAG = "home"

/** Unread counters for the chip row, split the way the chips consume them. */
internal data class HomeUnreadCounts(
    val all: Int = 0,
    val tabs: Map<Int, Int> = emptyMap()
)

/**
 * Owns the chat-list screen state: the selected chip, the pinned-chat reorder
 * dialog and the counters derived from the loaded dialogs. Pager geometry
 * stays in the composable because it only describes the layout.
 */
/**
 * The selected chip outlives the screen: switching tabs disposes the home
 * entry and its view model, and the folder used to jump back to the default.
 */
internal object HomeTabMemory {
    var selectedTab: Int? = null
}

internal class HomeScreenViewModel : ViewModel() {
    var selectedTab by mutableStateOf(HomeTabMemory.selectedTab ?: TAB_DIRECT)
        private set

    /** While true the chat list shows only pinned rows and drags them. */
    var isReorderingPinned by mutableStateOf(false)
        private set

    /** Draft order of `accountId:providerDialogId` keys while reordering. */
    var pinnedOrderDraft by mutableStateOf<List<String>?>(null)
        private set

    private var defaultTabApplied = false

    init {
        // Applied before the screen builds its PagerState, so the first
        // frame already sits on the configured tab instead of animating there
        // from `All`.
        applyDefaultTab(AppSettingsStore.state.value)
    }

    /** Applies the configured start tab once, after the settings are loaded. */
    fun applyDefaultTab(settings: AppSettings) {
        if (defaultTabApplied) return
        defaultTabApplied = true

        // Coming back to this screen keeps the chip the user last picked.
        HomeTabMemory.selectedTab?.let { remembered ->
            selectedTab = remembered
            return
        }

        select(defaultTabFor(settings))
    }

    /**
     * A workspace switch deliberately forgets the previous chip: each workspace
     * starts on the configured default tab at the top of the list.
     */
    fun resetToDefaultTab(settings: AppSettings) {
        select(defaultTabFor(settings))
    }

    private fun defaultTabFor(settings: AppSettings): Int = when (settings.defaultHomeTab) {
        "direct" -> TAB_DIRECT
        "groups" -> TAB_GROUPS
        "channels" -> TAB_CHANNELS
        "bots" -> TAB_BOTS
        else -> if (settings.showAllChatsTab) TAB_ALL else TAB_DIRECT
    }

    fun selectAll() = select(TAB_ALL)

    fun selectTab(index: Int) = select(index)

    private fun select(tab: Int) {
        selectedTab = tab
        HomeTabMemory.selectedTab = tab
    }

    fun beginPinnedOrder(pinnedChats: List<String>) {
        pinnedOrderDraft = pinnedChats
        isReorderingPinned = true
    }

    /**
     * Moves one row of the draft. Row keys are the chat list's `|`-joined
     * `accountId:providerDialogId` members, so a merged group moves as one
     * block. Only the y axis is involved: the drag never changes the keys
     * inside a row.
     */
    fun movePinnedRow(fromRowKey: String, toRowKey: String) {
        val draft = pinnedOrderDraft ?: return
        pinnedOrderDraft = movePinnedRowInOrder(draft, fromRowKey, toRowKey)
    }

    /**
     * Clears the unread counters of every account whose provider can do it in
     * bulk. A failure is only logged: the counters that remain already show
     * what is left, so there is nothing to revert in the UI.
     */
    fun markAllChatsRead() {
        viewModelScope.launch {
            ApiManager.markAllChatsRead().onFailure { cause ->
                AppLog.warning(HOME_LOG_TAG, "Mark all as read failed", cause)
            }
        }
    }

    /**
     * Pins live only in this install, so the reorder writes the new key order
     * to the settings and never touches the provider. Keys are
     * `accountId:providerDialogId`.
     */
    fun commitPinnedOrder() {
        val keys = pinnedOrderDraft ?: return
        isReorderingPinned = false
        pinnedOrderDraft = null

        AppSettingsStore.update { current ->
            current.copy(pinnedChats = keys)
        }
    }
}

/** Unread chips are counted per built-in tab. */
internal fun homeUnreadCounts(entries: List<AccountDialogEntry>): HomeUnreadCounts {
    // The same chat exists in every account that joined it. A chip answers
    // "how many chats", so an identity is counted once instead of once per
    // account row; counting rows made the number jump with every account that
    // finished loading.
    val counted = mutableSetOf<DialogIdentity>()

    var all = 0
    val tabs = mutableMapOf<Int, Int>()

    entries.forEach { entry ->
        if (!entry.dialog.hasUnreadIndicator()) return@forEach
        if (!counted.add(entry.dialog.identity)) return@forEach

        all++

        val tab = when (entry.dialog.kind) {
            DialogKind.Direct, DialogKind.Secret -> TAB_DIRECT
            DialogKind.Group -> TAB_GROUPS
            DialogKind.Channel -> TAB_CHANNELS
            DialogKind.Bot -> TAB_BOTS
        }

        tabs[tab] = (tabs[tab] ?: 0) + 1
    }

    return HomeUnreadCounts(all = all, tabs = tabs)
}
