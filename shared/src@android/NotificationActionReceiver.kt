package com.mrboomdev.scrollix

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.outbox.OutboxManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Key of the inline reply text carried by the notification action. */
internal const val NotificationReplyKey = "com.mrboomdev.scrollix.notification.reply"

/**
 * Runs the notification actions without opening a window. A reply is queued
 * through [OutboxManager], so it survives the process and keeps the single
 * retry path; marking a chat read goes through the provider capability.
 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val notificationId = intent.getIntExtra(ExtraNotificationId, 0)

        if (intent.action == ActionDismiss) {
            forgetNotificationHistory(notificationId)
            return
        }

        val accountId = intent.getStringExtra(NotificationExtras.AccountId)
        val providerDialogId = intent.getStringExtra(NotificationExtras.ProviderDialogId)

        if (accountId.isNullOrBlank() || providerDialogId.isNullOrBlank()) return

        when (intent.action) {
            ActionReply -> {
                val text = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(NotificationReplyKey)
                    ?.toString()
                    ?.trim()
                    .orEmpty()

                if (text.isEmpty()) return

                val pending = goAsync()

                scope.launch {
                    try {
                        ApiManager.init()

                        val account = ApiManager.accountState.value.accounts
                            .firstOrNull { record -> record.id == accountId }

                        if (account != null) {
                            val entry = OutboxManager.enqueueText(
                                providerId = account.providerId,
                                accountId = accountId,
                                providerDialogId = providerDialogId,
                                text = text
                            )

                            // Enqueueing only persists the entry; the send is
                            // started here, with the same retry path the chat
                            // composer uses.
                            OutboxManager.sendNow(entry.id)

                            // The queued message is visible in the chat; the
                            // alert has done its job.
                            dismissMessageNotification(notificationId)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }

            ActionMarkRead -> {
                val pending = goAsync()

                scope.launch {
                    try {
                        ApiManager.init()

                        val result = ApiManager.session(accountId)
                            ?.markDialogRead(providerDialogId)

                        if (result?.isSuccess == true) {
                            dismissMessageNotification(notificationId)
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ActionReply = "com.mrboomdev.scrollix.notification.REPLY"
        const val ActionMarkRead = "com.mrboomdev.scrollix.notification.MARK_READ"
        const val ActionDismiss = "com.mrboomdev.scrollix.notification.DISMISS"
        const val ExtraNotificationId = "com.mrboomdev.scrollix.notification.id"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
