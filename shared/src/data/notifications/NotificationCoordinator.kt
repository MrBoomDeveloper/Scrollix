package com.mrboomdev.scrollix.data.notifications

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.NotificationScope
import com.mrboomdev.scrollix.data.model.NotificationSettings
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import com.mrboomdev.scrollix.showAppWindow
import com.mrboomdev.scrollix.showDesktopNotification

/**
 * Turns unread-counter increases into OS notifications without depending on
 * Compose being mounted. Android's foreground service and the desktop tray
 * process both keep [ApiManager] alive, so the collector lives there.
 */
object NotificationCoordinator {
    private var job: Job? = null
    private val seenUnread = mutableMapOf<String, Int>()
    private val settingsCache = mutableMapOf<String, CachedNotificationSettings>()

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return

        job = scope.launch {
            ApiManager.dialogs.collect { entries ->
                // An empty provider refresh must not erase the seen counters.
                // Only accounts that disappeared from the account list are
                // forgotten, so the next dialog load cannot notify twice.
                val liveAccounts = ApiManager.accountState.value.accounts
                    .mapTo(HashSet()) { account -> account.id }

                // An account that was removed must not keep its last unread
                // count alive; a later re-add starts from the current state.
                if (liveAccounts.isNotEmpty()) {
                    seenUnread.keys.removeAll { key ->
                        key.substringBefore(':') !in liveAccounts
                    }
                    settingsCache.keys.removeAll { accountId -> accountId !in liveAccounts }
                }

                entries.forEach { entry ->
                    val dialog = entry.dialog
                    val key = "${entry.account.id}:${dialog.providerDialogId}"
                    val unread = dialog.unreadCount
                    val previous = seenUnread.put(key, unread)

                    // Only a real increase can notify. Checking this first
                    // keeps the provider's mute lookup off the hot path of
                    // every dialog-list re-emission.
                    if (previous == null || unread <= previous) return@forEach
                    if (dialog.isSavedMessages) return@forEach

                    val visible = VisibleChatTracker.isChatVisible(
                        accountId = entry.account.id,
                        providerDialogId = dialog.providerDialogId
                    )

                    if (visible) return@forEach

                    val scopeMuted = isScopeMuted(entry.account.id, dialog.kind) == true
                    if (scopeMuted) return@forEach

                    val dialogMuted = isDialogMuted(
                        entry.account.id,
                        dialog.providerDialogId
                    )

                    if (!shouldShowMessageNotification(
                            previousUnread = previous,
                            unread = unread,
                            isSavedMessages = dialog.isSavedMessages,
                            scopeMuted = scopeMuted,
                            dialogMuted = dialogMuted,
                            isVisible = visible
                        )
                    ) {
                        return@forEach
                    }

                    // TDLib can publish the unread counter before the new
                    // preview. Without this beat the notification would show
                    // the previous message; every later emission only sees an
                    // equal counter and never corrects it.
                    delay(PreviewSettleMillis)

                    val latest = ApiManager.dialogs.value
                        .firstOrNull { candidate ->
                            candidate.account.id == entry.account.id &&
                                candidate.dialog.providerDialogId == dialog.providerDialogId
                        }
                        ?.dialog ?: dialog

                    // The delay may have absorbed another message. Mark its
                    // count as seen so the next emission does not announce it
                    // a second time.
                    seenUnread[key] = maxOf(
                        seenUnread[key] ?: unread,
                        latest.unreadCount
                    )

                    showDesktopNotification(
                        title = latest.title,
                        body = latest.preview.ifBlank { "New message" },
                        accountId = entry.account.id,
                        providerDialogId = dialog.providerDialogId,
                        kind = latest.kind,
                        senderName = latest.lastMessageSenderName,
                        avatar = latest.lastMessageSenderAvatar ?: latest.avatar,
                        unreadCount = latest.unreadCount,
                        canReply = latest.canSendMessages,
                        canMarkRead = ApiManager.session(entry.account.id)
                            ?.supportsMarkDialogRead == true,
                        onOpen = {
                            showAppWindow()
                            com.mrboomdev.scrollix.ChatOpenHandler.publish(
                                accountId = entry.account.id,
                                providerDialogId = dialog.providerDialogId
                            )
                        }
                    )
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        seenUnread.clear()
        settingsCache.clear()
    }

    /** Forgets an account that was removed while the coordinator was running. */
    fun forgetAccount(accountId: String) {
        seenUnread.keys.removeAll { key -> key.substringBefore(':') == accountId }
        settingsCache.remove(accountId)
    }

    private suspend fun isScopeMuted(
        accountId: String,
        kind: DialogKind
    ): Boolean? {
        val settings = notificationSettings(accountId) ?: return null
        val scope = when (kind) {
            DialogKind.Group -> NotificationScope.Groups
            DialogKind.Channel -> NotificationScope.Channels
            else -> NotificationScope.PrivateChats
        }

        return settings.isMuted(scope)
    }

    private suspend fun isDialogMuted(
        accountId: String,
        providerDialogId: String
    ): Boolean {
        return try {
            ApiManager.session(accountId)?.isDialogMuted(providerDialogId) == true
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLog.warning(
                "notifications",
                "Could not read the mute state of $providerDialogId: ${exception.message}"
            )
            false
        }
    }

    private suspend fun notificationSettings(accountId: String): NotificationSettings? {
        val now = currentTimeMillis()
        val cached = settingsCache[accountId]
        if (cached != null && now - cached.readAt < CacheLifetimeMillis) {
            return cached.settings
        }

        val settings = try {
            ApiManager.session(accountId)?.loadNotificationSettings()?.getOrNull()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLog.warning(
                "notifications",
                "Could not read notification settings of $accountId: ${exception.message}"
            )
            null
        }

        settingsCache[accountId] = CachedNotificationSettings(
            readAt = now,
            settings = settings
        )

        return settings
    }

    private data class CachedNotificationSettings(
        val readAt: Long,
        val settings: NotificationSettings?
    )

    private const val CacheLifetimeMillis = 60_000L
    private const val PreviewSettleMillis = 600L
}

/**
 * The one decision the coordinator makes. Kept pure so the first-observation
 * rule, mute rules and visibility rule are covered without a provider.
 */
internal fun shouldShowMessageNotification(
    previousUnread: Int?,
    unread: Int,
    isSavedMessages: Boolean,
    scopeMuted: Boolean,
    dialogMuted: Boolean,
    isVisible: Boolean
): Boolean {
    // The first observation only seeds the counter. Opening the app after a
    // restart must not replay every chat that was already unread.
    if (previousUnread == null) return false
    if (unread <= previousUnread) return false
    if (isSavedMessages) return false
    if (scopeMuted || dialogMuted) return false
    if (isVisible) return false

    return true
}
