package com.mrboomdev.scrollix.testing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.system.exitProcess
import com.mrboomdev.scrollix.data.api.TelegramSession
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.storage.createPlatformStorage

/**
 * Temporary API probe for channel comments. It never opens the UI and never
 * writes to a chat: it lists channel posts that report comments and dumps what
 * `getMessageThread` returns for each of them.
 *
 *   SCROLLIX_COMMENTS_PROBE=1 ./kotlin run -m tests
 *
 * Set `SCROLLIX_COMMENTS_CHAT=<dialog id>` to probe one channel, and
 * `SCROLLIX_COMMENTS_MESSAGE=<id>` to probe one post.
 */
suspend fun runCommentsProbe(project: File) {
    val directory = File(
        project,
        System.getenv("SCROLLIX_COMMENTS_DIR") ?: ".test_session"
    )
    val account = readAccount(File(directory, "accounts.json"))

    if (account == null) {
        println("FAIL comments: no account in ${directory.absolutePath}/accounts.json")
        exitProcess(1)
    }

    System.setProperty("scrollix.storageDir", directory.absolutePath)
    val storage = createPlatformStorage()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val session = TelegramSession(account, storage, scope)

    try {
        session.start()

        val ready = withTimeoutOrNull(90_000L) {
            while (session.authState.value !is AuthState.Ready) delay(200)
            true
        } == true

        if (!ready) {
            println("FAIL comments: auth state=${session.authState.value}")
            exitProcess(1)
        }

        val dialogs = withTimeoutOrNull(90_000L) {
            while (session.dialogs.value.isEmpty()) delay(250)
            session.dialogs.value
        }.orEmpty()

        val requestedChat = System.getenv("SCROLLIX_COMMENTS_CHAT")
        val channels = dialogs
            .filter { dialog -> dialog.kind == DialogKind.Channel }
            .filter { dialog -> requestedChat == null || dialog.providerDialogId == requestedChat }

        println("INFO channels=${channels.size} dialogs=${dialogs.size}")
        channels.forEach { channel ->
            println("CHANNEL '${channel.title}' id=${channel.providerDialogId}")
        }

        if (channels.isEmpty()) {
            println("INFO no channel dialogs on this account")
            return
        }

        val requestedMessage = System.getenv("SCROLLIX_COMMENTS_MESSAGE")?.toLongOrNull()

        channels.forEach { channel ->
            session.loadMessages(channel.providerDialogId, 50)
            val messages = session.messageHistory(channel.providerDialogId).value.messages

            val posts = messages.filter { message ->
                requestedMessage == null || message.messageId == requestedMessage
            }

            println(
                "INFO ${channel.title}: loaded=${messages.size} " +
                    "withComments=${messages.count { message -> message.canOpenComments }}"
            )

            posts.filter { message -> message.canOpenComments }.forEach { post ->
                println(
                    "POST id=${post.messageId} comments=${post.commentsCount} " +
                        "replies=${post.replyCount} thread=${post.messageThreadId} " +
                        "text=${post.text.take(60).replace('\n', ' ')}"
                )

                val thread = session.loadMessageThread(channel.providerDialogId, post.messageId)

                thread.onSuccess { loaded ->
                    println(
                        "  THREAD chat=${loaded.chatId} threadId=${loaded.messageThreadId} " +
                            "messages=${loaded.messages.size} replies=${loaded.replyCount} " +
                            "unread=${loaded.unreadCount}"
                    )

                    loaded.messages.take(5).forEach { message ->
                        println(
                            "    - ${message.messageId} '${message.senderName ?: "?"}': " +
                                message.text.take(80).replace('\n', ' ')
                        )
                    }
                }.onFailure { failure ->
                    println("  THREAD FAILED: ${failure::class.simpleName}: ${failure.message}")
                }
            }
        }
    } finally {
        runCatching { session.close() }
        scope.cancel()
    }
}
