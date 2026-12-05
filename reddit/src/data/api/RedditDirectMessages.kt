package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.provider.MessagePage
import com.mrboomdev.scrollix.data.reddit.network.bool
import com.mrboomdev.scrollix.data.reddit.network.long
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.objects
import com.mrboomdev.scrollix.data.reddit.network.string
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Prefix of a Reddit private message thread. Reddit's message API is addressed
 * by the other user, not by a thread id, so the peer's name is the dialog id.
 */
internal const val RedditDirectMessagePrefix = "dm:"

private const val DirectMessagePageSize = 100
private const val DirectMessagePreviewLimit = 160

internal fun redditDirectMessageId(peer: String): String =
    "$RedditDirectMessagePrefix${peer.lowercase()}"

internal fun isRedditDirectMessage(providerDialogId: String): Boolean =
    providerDialogId.startsWith(RedditDirectMessagePrefix, ignoreCase = true)

/** The peer a [redditDirectMessageId] was built for. */
internal fun redditDirectMessagePeer(providerDialogId: String): String? =
    providerDialogId
        .takeIf(::isRedditDirectMessage)
        ?.removePrefix(RedditDirectMessagePrefix)
        ?.takeIf { value -> value.isNotBlank() }

/**
 * Loads the private message threads of a signed-in reader.
 *
 * Reddit keeps received and sent messages in two listings and has no thread
 * endpoint, so both are read and grouped by the other participant. The newest
 * message of a group becomes the dialog's preview and timestamp.
 */
internal suspend fun RedditSession.loadDirectMessageDialogs(): List<Dialog> {
    val own = ownUsername
    val inbox = api.listing(
        path = "message/inbox",
        query = mapOf("limit" to DirectMessagePageSize.toString(), "raw_json" to "1")
    )
    val sent = api.listing(
        path = "message/sent",
        query = mapOf("limit" to DirectMessagePageSize.toString(), "raw_json" to "1")
    )

    val threads = mutableMapOf<String, MutableList<JsonObject>>()
    (inbox.children + sent.children).forEach { child ->
        val data = child.obj("data") ?: return@forEach
        val peer = directMessagePeerOf(data, own) ?: return@forEach

        threads.getOrPut(peer) { mutableListOf() }.add(data)
    }

    val dialogs = threads.mapNotNull { (peer, messages) ->
        val ordered = messages.sortedByDescending { message -> message.long("created") ?: 0L }
        val latest = ordered.firstOrNull() ?: return@mapNotNull null
        val outgoing = latest.string("author").equals(own, ignoreCase = true)
        val unread = ordered.count { message ->
            message.bool("new") == true && !message.string("author").equals(own, true)
        }
        val providerDialogId = redditDirectMessageId(peer)

        latest.string("subject")?.takeIf { it.isNotBlank() }?.let { subject ->
            rememberDirectMessageSubject(providerDialogId, subject)
        }

        Dialog(
            providerId = RedditProviderId,
            accountId = accountId,
            providerDialogId = providerDialogId,
            identity = DialogIdentity(RedditProviderId, providerDialogId),
            kind = DialogKind.Direct,
            title = "u/$peer",
            statusText = null,
            preview = latest.string("body")
                ?.replace('\n', ' ')
                ?.trim()
                ?.take(DirectMessagePreviewLimit)
                ?.ifBlank { null }
                ?: "Private message",
            timestamp = (latest.long("created") ?: 0L) * 1_000L,
            unreadCount = unread,
            username = peer,
            lastMessageIsOutgoing = outgoing,
            lastMessageIsRead = unread == 0,
            canSendMessages = true,
            canPinMessages = false,
            canDeleteMessages = false,
            canBeDeletedForAllUsers = false,
            avatar = Avatar.fromName(peer)
        )
    }

    return dialogs.sortedByDescending { dialog -> dialog.timestamp }
}

/**
 * One page of a private message thread, oldest first. Both listings are read
 * and filtered by the peer; Reddit has no cursor for a single conversation.
 */
internal suspend fun RedditSession.fetchDirectMessageHistory(
    providerDialogId: String,
    limit: Int
): MessagePage {
    val peer = redditDirectMessagePeer(providerDialogId)
        ?: throw SessionException(
            SessionErrorCode.InvalidRequest,
            "The Reddit conversation is missing its peer"
        )

    val own = ownUsername
    val query = mapOf(
        "limit" to DirectMessagePageSize.toString(),
        "raw_json" to "1"
    )

    val inbox = api.listing(path = "message/inbox", query = query)
    val sent = api.listing(path = "message/sent", query = query)

    val messages = (inbox.children + sent.children)
        .mapNotNull { child -> child.obj("data") }
        .filter { data ->
            directMessagePeerOf(data, own)?.equals(peer, ignoreCase = true) == true
        }
        .onEach { data ->
            data.string("subject")?.takeIf { it.isNotBlank() }?.let { subject ->
                rememberDirectMessageSubject(providerDialogId, subject)
            }
        }
        .mapNotNull { data ->
            mapRedditDirectMessage(accountId, providerDialogId, data, own)
        }
        .distinctBy { message -> message.messageId }
        .sortedBy { message -> message.timestamp }
        .takeLast(limit.coerceIn(1, DirectMessagePageSize * 2))

    return MessagePage(messages = messages)
}

/**
 * Sends one private message. Reddit's compose endpoint always needs a subject,
 * so a reply reuses the conversation's subject to stay in the same thread.
 */
internal suspend fun RedditSession.sendDirectMessage(
    providerDialogId: String,
    text: String
): Result<Unit> {
    val peer = redditDirectMessagePeer(providerDialogId)
        ?: return Result.failure(
            SessionException(
                SessionErrorCode.InvalidRequest,
                "The Reddit conversation is missing its peer"
            )
        )

    val subject = directMessageSubject(providerDialogId)
    val response = try {
        api.postForm(
            path = "api/compose",
            form = mapOf(
                "api_type" to "json",
                "raw_json" to "1",
                "to" to peer,
                "subject" to subject,
                "text" to text
            )
        )
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        return Result.failure(exception.asSessionException())
    }

    val errors = (response.obj("json")?.get("errors") as? JsonArray)
        ?.mapNotNull { error -> error as? JsonArray }

    if (!errors.isNullOrEmpty()) {
        val parts = errors.first().mapNotNull { part -> (part as? JsonPrimitive)?.content }
        val message = parts.getOrNull(1) ?: parts.firstOrNull()

        return Result.failure(
            SessionException(
                SessionErrorCode.InvalidRequest,
                message ?: "Reddit refused the message"
            )
        )
    }

    return Result.success(Unit)
}

/** One received or sent private message as a chat message. */
internal fun mapRedditDirectMessage(
    accountId: String,
    providerDialogId: String,
    data: JsonObject,
    ownUsername: String
): ChatMessage? {
    val id36 = data.string("id")
        ?: data.string("name")?.removePrefix("t4_")
        ?: return null

    val messageId = redditId36ToLong(id36) ?: return null
    val author = data.string("author") ?: "[deleted]"
    val outgoing = author.equals(ownUsername, ignoreCase = true)
    val subject = data.string("subject").orEmpty()
    val body = data.string("body").orEmpty()

    return ChatMessage(
        providerId = RedditProviderId,
        accountId = accountId,
        providerDialogId = providerDialogId,
        messageId = messageId,
        senderName = "u/$author",
        senderAvatar = Avatar.fromName(author),
        senderId = author.hashCode().toLong(),
        text = body.ifBlank { subject },
        timestamp = (data.long("created") ?: 0L) * 1_000L,
        isOutgoing = outgoing,
        isRead = outgoing || (data.bool("new") != true),
        canBeDeleted = false,
        canBeDeletedForEveryone = false,
        canBeForwarded = false,
        isService = false
    )
}

/**
 * The other participant of a message: the author for a received one and the
 * recipient for a sent one. Self-addressed messages have neither peer.
 */
private fun directMessagePeerOf(data: JsonObject, ownUsername: String): String? {
    val author = data.string("author")
    val dest = data.string("dest")

    val peer = when {
        author.isNullOrBlank() -> dest
        author.equals(ownUsername, ignoreCase = true) -> dest
        dest.isNullOrBlank() || dest.equals(ownUsername, ignoreCase = true) -> author
        else -> author
    }

    return peer?.takeIf { name -> !name.equals(ownUsername, ignoreCase = true) }
}
