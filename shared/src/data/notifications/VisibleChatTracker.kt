package com.mrboomdev.scrollix.data.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.mrboomdev.scrollix.isDesktopPlatform

/** The conversation currently shown by the UI. */
data class VisibleChat(
    val accountId: String,
    val providerDialogId: String
)

/**
 * Tells the background notifier which chat the user can actually see right
 * now. A hidden or minimized desktop window means no chat is visible, so the
 * last selected chat still produces a notification.
 */
object VisibleChatTracker {
    private val _chat = MutableStateFlow<VisibleChat?>(null)
    val chat: StateFlow<VisibleChat?> = _chat.asStateFlow()

    // A desktop process starts with a visible window unless the entry point
    // starts it hidden, in which case [setWindowVisible] lowers this before
    // the first notification can arrive.
    private val _windowVisible = MutableStateFlow(isDesktopPlatform())
    val windowVisible: StateFlow<Boolean> = _windowVisible.asStateFlow()

    fun setChat(accountId: String, providerDialogId: String) {
        _chat.value = VisibleChat(accountId, providerDialogId)
    }

    fun clearChat() {
        _chat.value = null
    }

    fun setWindowVisible(visible: Boolean) {
        _windowVisible.value = visible
    }

    /** True only when the window is visible and this exact chat is open. */
    fun isChatVisible(accountId: String, providerDialogId: String): Boolean {
        val open = _chat.value ?: return false
        return _windowVisible.value &&
            open.accountId == accountId &&
            open.providerDialogId == providerDialogId
    }

    internal fun reset() {
        _chat.value = null
        _windowVisible.value = isDesktopPlatform()
    }
}
