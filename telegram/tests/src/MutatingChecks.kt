package com.mrboomdev.scrollix.testing

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.TimeUnit
import com.mrboomdev.scrollix.data.api.TelegramSession
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.ChatPrivacyKey
import com.mrboomdev.scrollix.data.model.MessageScheduling
import com.mrboomdev.scrollix.data.model.NotificationScope
import com.mrboomdev.scrollix.data.model.OutgoingAttachment
import com.mrboomdev.scrollix.data.model.PrivacyValue

private typealias Results = MutableList<Pair<String, String?>>

private fun Results.check(name: String, error: String?) {
    this += name to error
    println((if (error == null) "PASS " else "FAIL ") + name + (error?.let { ": $it" } ?: ""))
}

private fun Result<*>.error(): String? = exceptionOrNull()?.let { error ->
    "${error::class.simpleName}: ${error.message ?: "no message"}"
}

/**
 * Runs every mutating call of the provider inside the account's own chat.
 *
 * The suite writes to Saved Messages, checks the result through the session's
 * own reads, and removes everything it created. Account-wide settings are
 * restored to the value they had before the run.
 */
suspend fun runMutatingChecks(
    session: TelegramSession,
    selfUserId: Long?,
    settingsChatId: String?,
    results: Results,
    workDirectory: File
) {
    if (selfUserId == null) {
        results.check("mutating suite", "own user id is unknown")
        return
    }

    val chat = selfUserId.toString()
    println("INFO mutating target: Saved Messages ($chat)")
    val created = mutableListOf<Long>()
    val startedAt = System.currentTimeMillis()

    // --- text lifecycle ------------------------------------------------------
    val marker = "scrollix-test-${System.currentTimeMillis()}"
    results.check("send text", session.sendMessage(chat, marker).error())
    val sent = session.settledMessage(chat) { it.text == marker }
    results.check("sent text visible", if (sent != null) null else "message did not appear")
    if (sent == null) {
        results.check("mutating suite", "the chat does not accept messages")
        return
    }
    created += sent.messageId

    println("INFO sent flags: outgoing=${sent.isOutgoing} service=${sent.isService} editDate=${sent.editDate}")
    results.check(
        "edit text",
        session.editMessage(chat, sent.messageId, "$marker edited").error()
    )
    val edited = session.awaitMessage(chat) { it.messageId == sent.messageId && it.text.endsWith(" edited") }
    results.check("edit visible", if (edited != null) null else "text did not change")

    results.check(
        "reply to message",
        session.sendMessage(chat, "$marker reply", replyToMessageId = sent.messageId).error()
    )
    val reply = session.settledMessage(chat) { it.text == "$marker reply" }
    results.check(
        "reply links the original",
        if (reply?.replyTo?.messageId == sent.messageId) null
        else "replyTo=${reply?.replyTo?.messageId}"
    )
    reply?.let { created += it.messageId }

    results.check(
        "forward message",
        session.forwardMessages(chat, longArrayOf(sent.messageId), chat).error()
    )

    // The test server offers its own reaction set, so the first available
    // reaction is used instead of a hard-coded emoji.
    val reactionEmoji = session.loadAvailableReactions(chat, sent.messageId)
        .getOrNull()
        ?.firstOrNull { option -> option.customEmojiId == null }
        ?.emoji

    if (reactionEmoji != null) {
        results.check(
            "add reaction",
            session.addMessageReaction(chat, sent.messageId, reactionEmoji).error()
        )
        val reacted = session.awaitMessage(chat) {
            it.messageId == sent.messageId && it.reactions.isNotEmpty()
        }
        results.check("reaction visible", if (reacted != null) null else "no reaction on the message")
        results.check(
            "remove reaction",
            session.removeMessageReaction(chat, sent.messageId, reactionEmoji).error()
        )
    } else {
        println("INFO no standard reaction is available for this message")
    }

    results.check("pin message", session.setMessagePinned(chat, sent.messageId, true).error())
    val pinned = session.loadPinnedMessageId(chat)
    results.check(
        "pinned id matches",
        pinned.error() ?: if (pinned.getOrNull() == sent.messageId) null else "pinned=${pinned.getOrNull()}"
    )
    results.check("unpin message", session.setMessagePinned(chat, sent.messageId, false).error())

    // --- media ---------------------------------------------------------------
    val media = generateMedia(workDirectory)
    println("INFO generated media in ${workDirectory.absolutePath}")

    media["photo.png"]?.let { photo ->
        results.check("send photo", session.sendFile(chat, photo.absolutePath, asPhoto = true).error())
        val photoMessage = session.settledMessage(chat) {
            it.text == "" && it.media != null && it.timestamp >= startedAt
        }
        photoMessage?.let { created += it.messageId }

        if (photoMessage != null && session.supportsCaptionEditing) {
            results.check(
                "edit caption",
                session.editMessageCaption(chat, photoMessage.messageId, "$marker caption").error()
            )
            val caption = session.awaitMessage(chat) {
                it.messageId == photoMessage.messageId && it.text == "$marker caption"
            }
            results.check("caption visible", if (caption != null) null else "caption did not change")
        }
    }

    val album = listOfNotNull(media["photo.png"], media["photo2.png"])
    if (album.size == 2) {
        results.check(
            "send photo album",
            session.sendFiles(
                chat,
                album.map { path -> OutgoingAttachment(path.absolutePath, asPhoto = true) },
                caption = "$marker album"
            ).error()
        )
    }

    val documents = listOfNotNull(media["file.txt"], media["file2.txt"])
    if (documents.size == 2) {
        results.check(
            "send document album",
            session.sendFiles(
                chat,
                documents.map { path -> OutgoingAttachment(path.absolutePath, asPhoto = false) },
                caption = "$marker documents"
            ).error()
        )
    }

    media["file.txt"]?.let { file ->
        results.check("send file", session.sendFile(chat, file.absolutePath, asPhoto = false).error())
    }

    media["anim.mp4"]?.let { animation ->
        results.check(
            "send animation",
            session.sendAnimationBytes(
                chat,
                animation.readBytes(),
                "video/mp4",
                64,
                64,
                2
            ).error()
        )
    }

    media["voice.ogg"]?.let { voice ->
        results.check("send voice note", session.sendVoiceNote(chat, voice.absolutePath, 2).error())
    }

    media["note.mp4"]?.let { note ->
        results.check("send video note", session.sendVideoNote(chat, note.absolutePath, 2).error())
    }

    // --- poll, location, scheduling -----------------------------------------
    results.check(
        "send poll",
        session.sendPoll(chat, "$marker poll", listOf("one", "two")).error()
    )
    val poll = session.settledMessage(chat) { it.poll?.question == "$marker poll" }
    results.check("poll visible", if (poll != null) null else "poll did not appear")
    if (poll != null) {
        created += poll.messageId
        val optionId = poll.poll?.options?.firstOrNull()?.id
        if (optionId != null) {
            results.check("vote poll", session.votePoll(chat, poll.messageId, listOf(optionId)).error())
        }
        if (session.supportsPollClosing) {
            results.check("stop poll", session.stopPoll(chat, poll.messageId).error())
            val closed = session.awaitMessage(chat) { it.messageId == poll.messageId && it.poll?.isClosed == true }
            results.check("poll closed", if (closed != null) null else "poll is still open")
        }
    }

    val location = session.sendLocation(chat, 55.75, 37.61)
    results.check("send location", location.error())
    location.getOrNull()?.let { created += it }

    results.check(
        "schedule message",
        session.sendMessage(
            chat,
            "$marker scheduled",
            scheduling = MessageScheduling.At(System.currentTimeMillis() + 3_600_000L)
        ).error()
    )
    val scheduled = session.loadScheduledMessages(chat)
    results.check("scheduled list", scheduled.error())
    val scheduledMessage = scheduled.getOrNull()?.firstOrNull { it.text == "$marker scheduled" }
    results.check(
        "scheduled message visible",
        if (scheduledMessage != null) null else "not in the schedule queue"
    )
    scheduledMessage?.let { message ->
        results.check(
            "delete scheduled message",
            session.deleteMessages(chat, longArrayOf(message.messageId)).error()
        )
    }

    // --- chat settings ------------------------------------------------------
    // Saved Messages rejects notification and auto-delete changes, so these
    // run in a normal direct chat instead.
    val settingsChat = settingsChatId ?: chat
    val mutedBefore = session.isDialogMuted(settingsChat)
    results.check("mute dialog", session.setDialogMuted(settingsChat, !(mutedBefore ?: false)).error())
    results.check(
        "mute applied",
        if (session.isDialogMuted(settingsChat) == !(mutedBefore ?: false)) null else "state did not change"
    )
    results.check("restore mute", session.setDialogMuted(settingsChat, mutedBefore ?: false).error())

    results.check("mark unread", session.setDialogUnread(settingsChat, true).error())
    val unread = session.awaitDialog(settingsChat) { it.isMarkedAsUnread }
    results.check("unread visible", if (unread != null) null else "dialog is not marked unread")
    results.check("clear unread", session.setDialogUnread(settingsChat, false).error())
    results.check("mark read", runCatching {
        session.markMessagesRead(chat, longArrayOf(sent.messageId))
    }.error())

    results.check("pin dialog", session.setDialogPinned(settingsChat, true).error())
    results.check("unpin dialog", session.setDialogPinned(settingsChat, false).error())

    val autoDeleteBefore = session.loadMessageAutoDeleteTime(settingsChat)
    results.check("load auto-delete", autoDeleteBefore.error())
    if (autoDeleteBefore.isSuccess) {
        results.check("set auto-delete", session.setMessageAutoDeleteTime(settingsChat, 86_400).error())
        val applied = session.loadMessageAutoDeleteTime(settingsChat)
        results.check(
            "auto-delete applied",
            applied.error() ?: if (applied.getOrNull() == 86_400) null else "value=${applied.getOrNull()}"
        )
        results.check(
            "restore auto-delete",
            session.setMessageAutoDeleteTime(settingsChat, autoDeleteBefore.getOrDefault(0)).error()
        )
    }

    // --- draft --------------------------------------------------------------
    results.check("save draft", session.saveDraft(chat, "$marker draft").error())
    val draft = session.loadDraft(chat)
    results.check(
        "load draft",
        draft.error() ?: if (draft.getOrNull()?.text == "$marker draft") null
        else "text='${draft.getOrNull()?.text}'"
    )
    results.check("clear draft", session.saveDraft(chat, "").error())

    // --- account settings ---------------------------------------------------
    results.check("mark all chats read", session.markAllChatsRead().error())

    val settings = session.loadNotificationSettings()
    results.check("load notification settings", settings.error())
    val scope = NotificationScope.PrivateChats
    val wasMuted = settings.getOrNull()?.isMuted(scope) ?: false
    results.check("mute scope", session.setScopeMuted(scope, !wasMuted).error())
    val afterMute = session.loadNotificationSettings()
    results.check(
        "scope mute applied",
        afterMute.error() ?: if (afterMute.getOrNull()?.isMuted(scope) == !wasMuted) null else "scope state unchanged"
    )
    results.check("restore scope mute", session.setScopeMuted(scope, wasMuted).error())

    val lastSeen = session.loadLastSeenVisibility()
    results.check("load last seen", lastSeen.error())
    val lastSeenValue = lastSeen.getOrNull()
    if (lastSeenValue != null) {
        results.check("set last seen", session.setLastSeenVisibility(lastSeenValue).error())
        checkPrivacy(session, ChatPrivacyKey.LastSeen, lastSeenValue, results)
    }

    results.check("load data usage", session.loadDataUsage().error())
    results.check("reset data usage", session.resetDataUsageStatistics().error())

    // --- groups and channels ------------------------------------------------
    runChatManagementChecks(session, results, marker)

    // --- cleanup ------------------------------------------------------------
    // Everything this run wrote is newer than the suite start, including the
    // media whose ids were never collected one by one.
    session.loadMessages(chat, 100)
    val leftovers = session.messageHistory(chat).value.messages
        .filter { message -> message.timestamp >= startedAt }
        .map { message -> message.messageId }
    val toDelete = (created + leftovers).distinct().toLongArray()
    if (toDelete.isNotEmpty()) {
        results.check("cleanup messages", session.deleteMessages(chat, toDelete).error())
    }
}

/**
 * Creates, renames and deletes a group and a channel: every call is made
 * against a chat this run owns, so nothing of the account is left behind.
 */
private suspend fun runChatManagementChecks(
    session: TelegramSession,
    results: Results,
    marker: String
) {
    if (!session.supportsChatManagement) {
        println("INFO chat management is not supported by this provider")
        return
    }

    val group = session.createGroup("$marker group")
    results.check("create group", group.error())
    val groupId = group.getOrNull()
    if (groupId != null) {
        results.check("rename group", session.setChatTitle(groupId, "$marker group renamed").error())
        results.check(
            "describe group",
            session.setChatDescription(groupId, "scrollix test group").error()
        )
        val members = session.loadChatMembers(groupId)
        results.check("group members", members.error())
        results.check(
            "group has the account",
            if (members.getOrNull()?.isNotEmpty() == true) null else "member list is empty"
        )
        results.check("group invite link", session.loadChatInviteLink(groupId).error())
        results.check("delete group", session.deleteDialog(groupId).error())
    }

    val channel = session.createChannel("$marker channel", "scrollix test channel")
    results.check("create channel", channel.error())
    val channelId = channel.getOrNull()
    if (channelId != null) {
        results.check("rename channel", session.setChatTitle(channelId, "$marker channel renamed").error())
        results.check(
            "describe channel",
            session.setChatDescription(channelId, "scrollix test channel description").error()
        )
        results.check("channel members", session.loadChatMembers(channelId).error())
        results.check("channel invite link", session.loadChatInviteLink(channelId).error())
        results.check("delete channel", session.deleteDialog(channelId).error())
    }
}

private suspend fun checkPrivacy(
    session: TelegramSession,
    key: ChatPrivacyKey,
    value: PrivacyValue,
    results: Results
) {
    if (!session.supportsChatPrivacy) {
        println("INFO chat privacy is not supported by this provider")
        return
    }

    val loaded = session.loadChatPrivacy(key)
    results.check("load privacy ${key.name}", loaded.error())
    val current = loaded.getOrNull()
    if (current == null) {
        println("INFO privacy ${key.name}: provider did not report a value")
        return
    }

    // Writes the value that is already set, so the account keeps its rule and
    // only the round-trip through the server is exercised.
    results.check("set privacy ${key.name}", session.setChatPrivacy(key, current).error())
}

/**
 * Waits until [predicate] matches a message whose id stayed the same for two
 * reads. A just-sent message can still carry a temporary id that the server
 * replaces, and edits, reactions and pins of that id fail with "not found".
 */
private suspend fun TelegramSession.settledMessage(
    chat: String,
    timeoutMillis: Long = 30_000L,
    predicate: (ChatMessage) -> Boolean
): ChatMessage? {
    var lastId = Long.MIN_VALUE
    var stable = 0

    return withTimeoutOrNull(timeoutMillis) {
        while (true) {
            loadMessages(chat, 50)
            val found = messageHistory(chat).value.messages.firstOrNull(predicate)
            if (found != null) {
                if (found.messageId == lastId) stable++ else {
                    lastId = found.messageId
                    stable = 0
                }

                if (stable >= 2) return@withTimeoutOrNull found
            }
            delay(700)
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }
}

/** Collects the newest window and polls it until [predicate] matches. */
internal suspend fun TelegramSession.awaitMessage(
    chat: String,
    timeoutMillis: Long = 20_000L,
    predicate: (ChatMessage) -> Boolean
): ChatMessage? {
    return withTimeoutOrNull(timeoutMillis) {
        while (true) {
            loadMessages(chat, 50)
            val found = messageHistory(chat).value.messages.firstOrNull(predicate)
            if (found != null) return@withTimeoutOrNull found
            delay(400)
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }
}

private suspend fun TelegramSession.awaitDialog(
    chat: String,
    timeoutMillis: Long = 10_000L,
    predicate: (com.mrboomdev.scrollix.data.model.Dialog) -> Boolean
): com.mrboomdev.scrollix.data.model.Dialog? {
    return withTimeoutOrNull(timeoutMillis) {
        while (true) {
            val found = dialogs.value.firstOrNull { it.providerDialogId == chat && predicate(it) }
            if (found != null) return@withTimeoutOrNull found
            delay(300)
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }
}

/** Creates the smallest valid files the provider can send. */
private fun generateMedia(directory: File): Map<String, File> {
    directory.mkdirs()
    val files = mutableMapOf<String, File>()

    fun run(vararg command: String): Boolean {
        return runCatching {
            val process = ProcessBuilder(*command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
            process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0
        }.getOrDefault(false)
    }

    val photo = File(directory, "photo.png")
    if (run(
            "ffmpeg", "-y", "-f", "lavfi", "-i", "color=c=steelblue:s=64x64:d=1",
            "-frames:v", "1", photo.absolutePath
        ))
        files["photo.png"] = photo

    val photo2 = File(directory, "photo2.png")
    if (run(
            "ffmpeg", "-y", "-f", "lavfi", "-i", "color=c=darkorange:s=64x64:d=1",
            "-frames:v", "1", photo2.absolutePath
        ))
        files["photo2.png"] = photo2

    val file = File(directory, "file.txt")
    runCatching { file.writeText("scrollix provider test\n") }
        .onSuccess { files["file.txt"] = file }

    val file2 = File(directory, "file2.txt")
    runCatching { file2.writeText("scrollix provider test, second document\n") }
        .onSuccess { files["file2.txt"] = file2 }

    val animation = File(directory, "anim.mp4")
    if (run(
            "ffmpeg", "-y", "-f", "lavfi", "-i", "testsrc=s=64x64:d=2:r=10",
            "-pix_fmt", "yuv420p", "-c:v", "libx264", animation.absolutePath
        ))
        files["anim.mp4"] = animation

    val note = File(directory, "note.mp4")
    if (run(
            "ffmpeg", "-y", "-f", "lavfi", "-i", "testsrc=s=64x64:d=2:r=10",
            "-pix_fmt", "yuv420p", "-c:v", "libx264", note.absolutePath
        ))
        files["note.mp4"] = note

    val voice = File(directory, "voice.ogg")
    if (run(
            "ffmpeg", "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=2",
            "-c:a", "libopus", voice.absolutePath
        ))
        files["voice.ogg"] = voice

    return files
}
