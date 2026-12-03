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
import com.mrboomdev.scrollix.data.storage.createPlatformStorage

/**
 * Prints the newest Telegram login code from the stored session, so a code
 * that was delivered to an already signed-in client can be read without
 * opening the app:
 *
 *   SCROLLIX_READ_CODE=1 ./kotlin run -m tests
 *   SCROLLIX_READ_CODE=1 SCROLLIX_READ_CODE_DIR=.test_session_2 ./kotlin run -m tests
 */
suspend fun runLoginCodeReader(project: File) {
    val directoryName = System.getenv("SCROLLIX_READ_CODE_DIR") ?: ".test_session"
    val directory = File(project, directoryName)
    val account = readAccount(File(directory, "accounts.json"))
    if (account == null) {
        println("FAIL code: no account in ${directory.absolutePath}/accounts.json")
        exitProcess(1)
    }

    System.setProperty("scrollix.storageDir", directory.absolutePath)
    val storage = createPlatformStorage()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val session = TelegramSession(account, storage, scope)

    try {
        session.start()
        val ready = withTimeoutOrNull(60_000L) {
            while (session.authState.value !is AuthState.Ready) delay(200)
            true
        } == true

        if (!ready) {
            println("FAIL code: session state=${session.authState.value}")
            exitProcess(1)
        }

        val chat = withTimeoutOrNull(30_000L) {
            while (true) {
                val found = session.dialogs.value.firstOrNull { dialog ->
                    dialog.providerDialogId == "777000" ||
                        dialog.title.equals("Telegram Notifications", ignoreCase = true)
                }
                if (found != null) return@withTimeoutOrNull found
                delay(300)
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }

        if (chat == null) {
            println("FAIL code: notifications chat is not loaded")
            exitProcess(1)
        }

        // A code is only useful when it was sent during this run: older
        // messages in the chat are already expired.
        val requestedAt = System.currentTimeMillis() - 15_000L
        val codeMessage = withTimeoutOrNull(90_000L) {
            while (true) {
                session.loadMessages(chat.providerDialogId, 20)
                val fresh = session.messageHistory(chat.providerDialogId).value.messages
                    .asReversed()
                    .firstOrNull { message ->
                        message.timestamp >= requestedAt &&
                            extractCode(message.text) != null
                    }
                if (fresh != null) return@withTimeoutOrNull fresh
                delay(2_000L)
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }

        println("CODE_TEXT: ${codeMessage?.text ?: "<none>"}")
        println("CODE_VALUE: ${codeMessage?.text?.let(::extractCode) ?: "<none>"}")
    } finally {
        runCatching { session.close() }
        scope.cancel()
    }
}

private fun extractCode(text: String): String? {
    return Regex("\\b(\\d{4,6})\\b").find(text)?.groupValues?.get(1)
}