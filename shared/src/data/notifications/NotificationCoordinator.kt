package com.mrboomdev.scrollix.data.notifications

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.NotificationScope
import com.mrboomdev.scrollix.data.model.NotificationSettings
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import com.mrboomdev.scrollix.data.workspaces.isWorkspaceMuted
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

    /**
     * A reaction does not increase the unread message count, so its counter
     * and the reply badge are watched separately; otherwise a reaction to an
     * already-read message never raised a notification at all.
     */
    private val seenReactions = mutableMapOf<String, Int>()
    private val seenReplies = mutableMapOf<String, Int>()
    private val settingsCache = mutableMapOf<String, CachedNotificationSettings>()

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return

        job = scope.launch {
            // The listener must outlive a single failure. It used to die on
            // the first exception (a provider call that timed out, a
            // notification Android rejected), and nothing restarted it: the
            // background service notification stayed in the shade while every
            // later message stayed silent. `START_STICKY` and a fresh process
            // do not help, because [ApiManager] is already initialized then.
            while (isActive) {
                try {
                    ApiManager.dialogs.collect(::handleDialogs)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    AppLog.error(
                        "notifications",
                        "The notification listener stopped; retrying",
                        exception
                    )

                    delay(RestartDelayMillis)
                }
            }
        }
    }

    private suspend fun handleDialogs(entries: List<AccountDialogEntry>) {
        // An empty provider refresh must not erase the seen counters. Only
        // accounts that disappeared from the account list are forgotten, so
        // the next dialog load cannot notify twice.
        val liveAccounts = ApiManager.accountState.value.accounts
            .mapTo(HashSet()) { account -> account.id }

        // An account that was removed must not keep its last unread count
        // alive; a later re-add starts from the current state.
        if (liveAccounts.isNotEmpty()) {
            seenUnread.keys.removeAll { key ->
                key.substringBefore(':') !in liveAccounts
            }
            seenReactions.keys.removeAll { key ->
                key.substringBefore(':') !in liveAccounts
            }
            seenReplies.keys.removeAll { key ->
                key.substringBefore(':') !in liveAccounts
            }
            settingsCache.keys.removeAll { accountId -> accountId !in liveAccounts }
        }

        for (entry in entries) {
            try {
                handleDialog(entry)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                // One chat must not silence the others. The reason is kept on
                // device so Diagnostics explains a missing notification.
                AppLog.warning(
                    "notifications",
                    "Could not notify about ${entry.dialog.providerDialogId}: " +
                        exception.message,
                    exception
                )
            }
        }
    }

    private suspend fun handleDialog(entry: AccountDialogEntry) {
        val dialog = entry.dialog
        val key = "${entry.account.id}:${dialog.providerDialogId}"
        val unread = dialog.unreadCount
        val previous = seenUnread.put(key, unread)
        val previousReactions = seenReactions.put(key, dialog.unreadReactionCount)
        val previousReplies = seenReplies.put(key, dialog.unreadReplyCount)

        // Only a real increase can notify. Checking this first keeps the
        // provider's mute lookup off the hot path of every dialog-list
        // re-emission.
        val unreadGrew = previous != null && unread > previous
        val reactionGrew = previousReactions != null &&
            dialog.unreadReactionCount > previousReactions
        val replyGrew = previousReplies != null &&
            dialog.unreadReplyCount > previousReplies

        if (!unreadGrew && !reactionGrew && !replyGrew) return
        if (dialog.isSavedMessages) return

        val visible = VisibleChatTracker.isChatVisible(
            accountId = entry.account.id,
            providerDialogId = dialog.providerDialogId
        )

        if (visible) {
            AppLog.debug("notifications", "${dialog.title}: the chat is open")
            return
        }

        // The workspace switch is local and must never touch provider settings.
        // It wins over an explicitly unmuted dialog and silences every event
        // kind: messages, reactions and replies.
        if (AppSettingsStore.state.value.isWorkspaceMuted(entry.account.id, key)) {
            AppLog.debug("notifications", "${dialog.title}: the workspace is muted")
            return
        }

        val scopeMuted = isScopeMuted(entry.account.id, dialog.kind) == true

        if (scopeMuted) {
            AppLog.debug("notifications", "${dialog.title}: the category is muted")
            return
        }

        val dialogMuted = isDialogMuted(
            entry.account.id,
            dialog.providerDialogId
        )

        // The pure check is about a new unread message. A reaction or a reply
        // to an already-read message changes no unread count, and the mute and
        // visibility rules were applied above, so it passes on its own.
        if (unreadGrew && !shouldShowMessageNotification(
                previousUnread = previous,
                unread = unread,
                isSavedMessages = dialog.isSavedMessages,
                scopeMuted = scopeMuted,
                dialogMuted = dialogMuted,
                isVisible = visible
            )
        ) {
            AppLog.debug("notifications", "${dialog.title}: the chat is muted")
            return
        }

        // TDLib can publish the unread counter before the new preview.
        // Without this beat the notification would show the previous message;
        // every later emission only sees an equal counter and never corrects
        // it.
        delay(PreviewSettleMillis)

        val latest = ApiManager.dialogs.value
            .firstOrNull { candidate ->
                candidate.account.id == entry.account.id &&
                    candidate.dialog.providerDialogId == dialog.providerDialogId
            }
            ?.dialog ?: dialog

        val mediaImage = notificationMedia(entry.account.id, latest)

        // The delay may have absorbed another message. Mark its count as seen
        // so the next emission does not announce it a second time.
        seenUnread[key] = maxOf(
            seenUnread[key] ?: unread,
            latest.unreadCount
        )

        showDesktopNotification(
            title = latest.title,
            body = when {
                unreadGrew -> latest.preview.ifBlank { "New message" }
                reactionGrew -> "Reacted to your message"
                else -> "Replied to your message"
            },
            accountId = entry.account.id,
            providerDialogId = dialog.providerDialogId,
            kind = latest.kind,
            senderName = latest.lastMessageSenderName,
            avatar = latest.lastMessageSenderAvatar ?: latest.avatar,
            mediaImage = mediaImage,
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

        AppLog.info("notifications", "Notified about ${latest.title}")
    }

    fun stop() {
        job?.cancel()
        job = null
        seenUnread.clear()
        seenReactions.clear()
        seenReplies.clear()
        settingsCache.clear()
    }

    /** Forgets an account that was removed while the coordinator was running. */
    fun forgetAccount(accountId: String) {
        seenUnread.keys.removeAll { key -> key.substringBefore(':') == accountId }
        seenReactions.keys.removeAll { key -> key.substringBefore(':') == accountId }
        seenReplies.keys.removeAll { key -> key.substringBefore(':') == accountId }
        settingsCache.remove(accountId)
    }

    /**
     * Thumbnail of the last message's picture for the notification. A spoiler
     * is dropped here, not by the platform: every client must agree that a
     * hidden picture never reaches the lock screen. The preview is read from
     * the media cache first; a download that takes too long falls back to the
     * minithumbnail the dialog already holds, so a background notification
     * never waits on the network for its picture.
     */
    private suspend fun notificationMedia(
        accountId: String,
        dialog: Dialog
    ): ByteArray? {
        val media = dialog.lastMessageMedia
            ?.takeIf(MessageMedia::notificationPictureAllowed)
            ?: return null

        val session = ApiManager.session(accountId)
        val hasPreview = media.previewFileId != null || media.previewUniqueId != null

        val preview = if (session != null && hasPreview) {
            withTimeoutOrNull(MediaTimeoutMillis) {
                session.loadMediaBytes(
                    fileId = media.previewFileId,
                    uniqueId = media.previewUniqueId
                )
            }
        } else {
            null
        }

        return preview?.takeIf { bytes -> bytes.isNotEmpty() }
            ?: media.minithumbnail?.takeIf { bytes -> bytes.isNotEmpty() }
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
    private const val RestartDelayMillis = 5_000L
    private const val MediaTimeoutMillis = 2_000L
}

/**
 * Whether the last message's media belongs in the notification. Only a real
 * picture is drawn: a spoiler must stay hidden, and a sticker, a voice note,
 * an audio track or a file has nothing the notification shade can show.
 */
internal fun MessageMedia.notificationPictureAllowed(): Boolean {
    if (isSpoiler) return false

    return when (kind) {
        MessageMediaKind.Photo,
        MessageMediaKind.Video,
        MessageMediaKind.Animation,
        MessageMediaKind.VideoNote -> true

        else -> false
    }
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
