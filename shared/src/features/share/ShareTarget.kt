package com.mrboomdev.scrollix.features.share

import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.outbox.OutboxAttachment
import com.mrboomdev.scrollix.data.outbox.OutboxManager
import com.mrboomdev.scrollix.ui.notice.AppNotice
import com.mrboomdev.scrollix.ui.notice.NoticeCenter

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One file another app handed to Scrollix. The platform side copies the
 * content URI into the app cache first, so the send queue can still read the
 * file after the sharing app is gone.
 */
data class SharedFile(
    val path: String,
    val name: String,
    val mimeType: String?,
    /** Images shared from a gallery are sent as photos, not documents. */
    val asPhoto: Boolean
)

/** Content another app shared with Scrollix, waiting for target chats. */
data class SharedPayload(
    val text: String = "",
    val files: List<SharedFile> = emptyList(),
    /** Grows with every share, so sharing the same text twice reopens the sheet. */
    val id: Long = 0
) {
    val isEmpty: Boolean get() = text.isBlank() && files.isEmpty()
}

/**
 * Bridge between the system share sheet and the Compose app.
 *
 * The Android entry point publishes a payload after copying the shared streams
 * into the cache; [ShareTargetOverlay] picks it up and asks the user which
 * chats should receive it. Nothing is sent until the sheet is confirmed, and
 * the payload is consumed whether it was sent or dismissed.
 */
object ShareTargetHandler {
    private var nextId = 0L
    private val _pending = MutableStateFlow<SharedPayload?>(null)
    val pending: StateFlow<SharedPayload?> = _pending.asStateFlow()

    fun publish(text: String?, files: List<SharedFile>) {
        val payload = SharedPayload(
            text = text.orEmpty(),
            files = files,
            id = ++nextId
        )

        if (payload.isEmpty) return

        _pending.value = payload
    }

    fun consume() {
        _pending.value = null
    }
}

/**
 * Queues the shared payload for every selected chat through the outbox, so a
 * share works offline and retries the same way a message typed in the chat
 * does. Returns how many chats accepted the send.
 */
internal suspend fun sharePayloadTo(
    payload: SharedPayload,
    targets: List<AccountDialogEntry>
): Int {
    var accepted = 0

    for (target in targets) {
        val result = runCatching {
            if (payload.files.isNotEmpty()) {
                OutboxManager.enqueueFiles(
                    providerId = target.account.providerId,
                    accountId = target.account.id,
                    providerDialogId = target.dialog.providerDialogId,
                    attachments = payload.files.map { file ->
                        OutboxAttachment(path = file.path, asPhoto = file.asPhoto)
                    },
                    caption = payload.text
                )
            } else {
                OutboxManager.enqueueText(
                    providerId = target.account.providerId,
                    accountId = target.account.id,
                    providerDialogId = target.dialog.providerDialogId,
                    text = payload.text
                )
            }
        }

        if (result.isSuccess) {
            accepted++
        } else {
            NoticeCenter.error(
                result.exceptionOrNull()?.message ?: "Could not queue the shared content"
            )
        }
    }

    return accepted
}

/**
 * The chats matching [query]; an empty query keeps the chat list order. Chats
 * this account cannot post to are not offered, so a share never lands in the
 * outbox only to fail there.
 */
internal fun shareTargets(
    entries: List<AccountDialogEntry>,
    query: String
): List<AccountDialogEntry> {
    val trimmed = query.trim()

    return entries.filter { entry ->
        entry.dialog.canSendMessages && (
            trimmed.isEmpty() ||
                entry.dialog.title.contains(trimmed, ignoreCase = true) ||
                entry.account.displayName.contains(trimmed, ignoreCase = true)
            )
    }
}
