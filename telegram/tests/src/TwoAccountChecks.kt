package com.mrboomdev.scrollix.testing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import com.mrboomdev.scrollix.data.api.TelegramSession
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.storage.createPlatformStorage

/**
 * Cross-account checks: the first account writes to the second one, and both
 * sides observe the result. The second account's session lives in
 * `.test_session_2` (see `runSecondAccountLogin`).
 */
suspend fun runTwoAccountChecks(
    project: File,
    primary: TelegramSession,
    primaryChats: List<Dialog>,
    results: MutableList<Pair<String, String?>>
) {
    fun check(name: String, error: String?) {
        results += name to error
        println((if (error == null) "PASS " else "FAIL ") + name + (error?.let { ": $it" } ?: ""))
    }

    val directory = File(project, ".test_session_2")
    val secondaryAccount = readAccount(File(directory, "accounts.json"))
    if (secondaryAccount == null) {
        println("INFO second account is not signed in, skipping two-account checks")
        return
    }

    val previousRoot = System.getProperty("scrollix.storageDir")
    System.setProperty("scrollix.storageDir", directory.absolutePath)
    val secondaryStorage = createPlatformStorage()
    if (previousRoot != null) System.setProperty("scrollix.storageDir", previousRoot)

    val secondaryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val secondary = TelegramSession(secondaryAccount, secondaryStorage, secondaryScope)
    val marker = "scrollix-two-account-${System.currentTimeMillis()}"

    try {
        secondary.start()
        val ready = withTimeoutOrNull(120_000L) {
            while (secondary.authState.value !is AuthState.Ready) delay(300)
            true
        } == true
        check("second account ready", if (ready) null else "state=${secondary.authState.value}")
        if (!ready) return

        val secondaryProfile = withTimeoutOrNull(30_000L) {
            while (secondary.profile.value == null) delay(300)
            secondary.profile.value
        }
        val primaryProfile = primary.profile.value
        val primaryName = primaryProfile?.displayName ?: marker
        val secondaryName = secondaryProfile?.displayName ?: marker
        check("second account profile", if (secondaryProfile != null) null else "profile is null")
        println("INFO accounts: '$primaryName' <-> '$secondaryName'")

        val secondaryUser = secondary.loadOwnProfile().getOrNull()?.userId
        check("second account user id", if (secondaryUser != null) null else "no user id")

        val secondaryChats = withTimeoutOrNull(60_000L) {
            while (secondary.dialogs.value.isEmpty()) delay(300)
            secondary.dialogs.value
        }.orEmpty()

        // The accounts already know each other: the direct chat is found by
        // the peer's name instead of creating a new one.
        val primaryToSecondary = primaryChats.firstOrNull { dialog ->
            dialog.kind == DialogKind.Direct && dialog.title == secondaryName
        } ?: primaryChats.firstOrNull { dialog ->
            dialog.kind == DialogKind.Direct &&
                !dialog.isSavedMessages &&
                dialog.providerDialogId != "777000"
        }

        val secondaryToPrimary = secondaryChats.firstOrNull { dialog ->
            dialog.kind == DialogKind.Direct && dialog.title == primaryName
        } ?: secondaryChats.firstOrNull { dialog ->
            dialog.kind == DialogKind.Direct &&
                !dialog.isSavedMessages &&
                dialog.providerDialogId != "777000"
        }

        check("direct chat on the first account", if (primaryToSecondary != null) null else "no direct chat")
        check("direct chat on the second account", if (secondaryToPrimary != null) null else "no direct chat")
        if (primaryToSecondary == null || secondaryToPrimary == null) return

        val outbound = primary.sendMessage(primaryToSecondary.providerDialogId, marker)
        check("send between accounts", outbound.exceptionOrNull()?.message)

        val delivered = secondary.awaitMessage(secondaryToPrimary.providerDialogId) { it.text == marker }
        check("message delivered", if (delivered != null) null else "not visible on the second account")

        if (delivered != null) {
            secondary.markMessagesRead(
                secondaryToPrimary.providerDialogId,
                longArrayOf(delivered.messageId)
            )

            // The message id belongs to the second account's chat; the read
            // receipt is asked with the id the first account knows.
            val ownCopy = primary.awaitMessage(primaryToSecondary.providerDialogId) {
                it.text == marker
            }
            // The receipt travels through the server, so it is polled for a
            // while before the check gives up.
            val readError = if (ownCopy == null) {
                "sent message not found on the first account"
            } else {
                withTimeoutOrNull(60_000L) {
                    while (true) {
                        val date = primary.loadMessageReadDate(
                            primaryToSecondary.providerDialogId,
                            ownCopy.messageId
                        )
                        if (date.isSuccess) return@withTimeoutOrNull null
                        delay(1_000)
                    }
                    @Suppress("UNREACHABLE_CODE")
                    null
                } ?: "read receipt did not arrive"
            }
            check("read receipt", readError)
        }

        val replyText = "$marker reply"
        check(
            "reply between accounts",
            secondary.sendMessage(secondaryToPrimary.providerDialogId, replyText).exceptionOrNull()?.message
        )
        val reply = primary.awaitMessage(primaryToSecondary.providerDialogId) { it.text == replyText }
        check("reply delivered", if (reply != null) null else "reply not visible on the first account")

        // --- a group with both accounts --------------------------------------
        if (secondaryUser != null) {
            val group = primary.createGroup("$marker group", listOf(secondaryUser))
            check("group with both accounts", group.exceptionOrNull()?.message)
            val groupId = group.getOrNull()

            if (groupId != null) {
                val groupText = "$marker group message"
                check("group message", primary.sendMessage(groupId, groupText).exceptionOrNull()?.message)

                // Chat ids are per account, so the second account opens its
                // copy of the group through the invite link.
                val link = primary.loadChatInviteLink(groupId).getOrNull()
                check(
                    "group invite link for the second account",
                    if (link != null) null else "the group has no invite link"
                )

                val secondaryGroupId = link?.let { invite ->
                    withTimeoutOrNull(30_000L) {
                        while (true) {
                            val resolved = secondary.resolveTelegramLink(invite).getOrNull()
                            if (resolved != null) return@withTimeoutOrNull resolved
                            delay(1_000)
                        }
                        @Suppress("UNREACHABLE_CODE")
                        null
                    }
                }
                check(
                    "group opens on the second account",
                    if (secondaryGroupId != null) null else "invite link did not resolve"
                )

                if (secondaryGroupId != null) {
                    // The join is asynchronous on the server: the history is
                    // fetched again after a short pause.
                    delay(3_000)
                    secondary.loadMessages(secondaryGroupId, 50)
                    val groupMessage = secondary.awaitMessage(
                        secondaryGroupId,
                        timeoutMillis = 45_000L
                    ) { it.text == groupText }
                    check(
                        "group message delivered",
                        if (groupMessage != null) null else "message not visible to the second account"
                    )
                }

                secondary.deleteDialog(secondaryGroupId ?: groupId)
                primary.deleteDialog(groupId)
            }
        }

        primary.loadMessages(primaryToSecondary.providerDialogId, 50)
        val leftovers = primary.messageHistory(primaryToSecondary.providerDialogId).value.messages
            .filter { message -> message.text.contains(marker) }
            .map(ChatMessage::messageId)
        if (leftovers.isNotEmpty()) {
            check(
                "cleanup direct messages",
                primary.deleteMessages(
                    primaryToSecondary.providerDialogId,
                    leftovers.toLongArray()
                ).exceptionOrNull()?.message
            )
        }
    } finally {
        runCatching { secondary.close() }
        secondaryScope.cancel()
    }
}