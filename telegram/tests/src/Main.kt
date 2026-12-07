package com.mrboomdev.scrollix.testing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.system.exitProcess
import com.mrboomdev.scrollix.data.api.TelegramProvider
import com.mrboomdev.scrollix.data.api.TelegramSession
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.SharedMediaKind
import com.mrboomdev.scrollix.data.storage.createPlatformStorage

/**
 * Drives the Telegram provider against the captured test account.
 *
 * The session database lives in the project's `.test_session` folder (ignored
 * by git), and the storage of this run is pointed at it, so every TDLib file
 * is read from and written there. Nothing here talks to the desktop profile.
 *
 * Run with `./kotlin run -m tests`.
 */
fun main() = runBlocking {
    val project = projectRoot()

    if (System.getenv("SCROLLIX_LOGIN_PHONE") != null) {
        runSecondAccountLogin(project)
        exitProcess(0)
    }

    if (System.getenv("SCROLLIX_READ_CODE") != null) {
        runLoginCodeReader(project)
        exitProcess(0)
    }

    if (System.getenv("SCROLLIX_COMMENTS_PROBE") != null) {
        runCommentsProbe(project)
        exitProcess(0)
    }

    val sessionDirectory = File(project, ".test_session")
    if (!sessionDirectory.isDirectory) {
        println("FAIL session: ${sessionDirectory.absolutePath} is missing")
        exitProcess(1)
    }

    System.setProperty("scrollix.storageDir", sessionDirectory.absolutePath)
    val storage = createPlatformStorage()
    val account = readAccount(File(sessionDirectory, "accounts.json"))
    if (account == null) {
        println("FAIL account: no telegram account in ${sessionDirectory.absolutePath}/accounts.json")
        exitProcess(1)
    }

    println("INFO session directory: ${storage.rootDirectory}")
    println("INFO account: ${account.displayName} (${account.id})")

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val session = TelegramSession(account, storage, scope)
    val results = mutableListOf<Pair<String, String?>>()

    fun check(name: String, error: String?) {
        results += name to error
        println((if (error == null) "PASS " else "FAIL ") + name + (error?.let { ": $it" } ?: ""))
    }

    fun Result<*>.error(): String? = exceptionOrNull()?.let { error ->
        "${error::class.simpleName}: ${error.message ?: "no message"}"
    }

    try {
        session.start()

        val ready = withTimeoutOrNull(90_000L) {
            while (session.authState.value !is AuthState.Ready) delay(200)
            true
        } == true

        check("auth ready", if (ready) null else "state=${session.authState.value}")
        if (!ready) {
            println("INFO auth state: ${session.authState.value}")
            finish(results)
            return@runBlocking
        }

        val profile = withTimeoutOrNull(15_000L) {
            while (session.profile.value == null) delay(200)
            session.profile.value
        }
        check("profile", if (profile != null) null else "profile is null")
        println("INFO profile: ${profile?.displayName} @${profile?.nickname}")

        val dialogs = withTimeoutOrNull(90_000L) {
            while (session.dialogs.value.isEmpty()) delay(250)
            session.dialogs.value
        }.orEmpty()
        check("dialogs", if (dialogs.isNotEmpty()) null else "no dialogs loaded")
        println("INFO dialogs: ${dialogs.size}, pinned: ${dialogs.count { it.isPinned }}, " +
            "folders: ${session.folders.value.size}")
        dialogs.forEach { dialog ->
            println(
                "INFO dialog '${dialog.title}' ${dialog.kind} saved=${dialog.isSavedMessages} " +
                    "canSend=${dialog.canSendMessages} id=${dialog.providerDialogId}"
            )
        }

        val chat = dialogs.firstOrNull(Dialog::isSavedMessages)
            ?: dialogs.firstOrNull { it.canSendMessages }

        if (chat == null) {
            check("history", "no dialog to open")
            finish(results)
            return@runBlocking
        }

        println("INFO chat under test: '${chat.title}' (${chat.kind}) id=${chat.providerDialogId}")

        check("load messages", session.loadMessages(chat.providerDialogId, 20).error())
        val history = session.messageHistory(chat.providerDialogId).value
        check("history has messages", if (history.messages.isNotEmpty()) null else "empty window")
        println("INFO history: ${history.messages.size} messages, hasMoreOlder=${history.hasMoreOlder}")

        check("load older page", session.loadOlderMessages(chat.providerDialogId, 20).error())

        val query = history.messages
            .asReversed()
            .firstOrNull { message -> message.text.isNotBlank() }
            ?.text
            ?.take(3)
            ?.trim()
            ?.takeIf { it.length >= 3 }
            ?: "a"
        check(
            "search in chat",
            session.searchMessages(chat.providerDialogId, query, 5).error()
        )
        check("search chats", session.searchChats(query, 5).error())

        val ownProfile = session.loadOwnProfile()
        check("own profile", ownProfile.error())
        check("active sessions", session.loadActiveSessions().error())
        check("notification settings", session.loadNotificationSettings().error())
        check("blocked users", session.loadBlockedUsers().error())
        check("pinned message id", session.loadPinnedMessageId(chat.providerDialogId).error())

        val anchor = history.messages.lastOrNull()
        if (anchor != null) {
            check("load single message", session.loadMessage(chat.providerDialogId, anchor.messageId).error())
            check(
                "load messages around",
                session.loadMessagesAround(chat.providerDialogId, anchor.messageId, 10).error()
            )
            check(
                "available reactions",
                session.loadAvailableReactions(chat.providerDialogId, anchor.messageId).error()
            )
            check(
                "shared photos",
                session.loadSharedMedia(chat.providerDialogId, SharedMediaKind.Photo, 0, 5).error()
            )
        }

        if (System.getenv("SCROLLIX_ALBUM_PROBE") != null) {
            runAlbumProbe(session, chat.providerDialogId, File(sessionDirectory, "media"))
            finish(results)
            return@runBlocking
        }

        val override = System.getenv("SCROLLIX_TEST_CHAT")?.takeIf { it.isNotBlank() }?.toLongOrNull()
        val settingsChat = dialogs.firstOrNull { dialog ->
            dialog.canSendMessages && dialog.kind.isPeer &&
                !dialog.isSavedMessages && dialog.providerDialogId != "777000"
        }?.providerDialogId

        runMutatingChecks(
            session = session,
            selfUserId = override ?: ownProfile.getOrNull()?.userId,
            settingsChatId = settingsChat,
            results = results,
            workDirectory = File(sessionDirectory, "media")
        )

        runTwoAccountChecks(
            project = project,
            primary = session,
            primaryChats = dialogs,
            results = results
        )
    } finally {
        runCatching { session.close() }
        scope.cancel()
    }

    finish(results)
}

private fun finish(results: List<Pair<String, String?>>) {
    val failed = results.count { it.second != null }
    println("SUMMARY ${results.size - failed}/${results.size} passed, $failed failed")
    exitProcess(if (failed == 0) 0 else 1)
}

/** Finds the project root by walking up until the module file is visible. */
private fun projectRoot(): File {
    var directory = File(System.getProperty("user.dir")).absoluteFile
    repeat(6) {
        if (File(directory, "project.yaml").isFile) return directory
        directory = directory.parentFile ?: return@repeat
    }

    error("Cannot find the project root from ${System.getProperty("user.dir")}")
}

internal fun readAccount(file: File): AccountRecord? {
    if (!file.isFile) return null

    val root = Json.parseToJsonElement(file.readText()).jsonObject
    val entry = root["accounts"]?.jsonArray
        ?.map { it.jsonObject }
        ?.firstOrNull { it["providerId"]?.jsonPrimitive?.content == TelegramProvider.id }
        ?: return null

    fun string(key: String): String? = entry[key]?.jsonPrimitive?.content
    fun long(key: String): Long = string(key)?.toLongOrNull() ?: 0L

    return AccountRecord(
        id = string("id") ?: return null,
        providerId = TelegramProvider.id,
        displayName = string("displayName") ?: "Test account",
        nickname = string("nickname"),
        isPending = false,
        addedAt = long("addedAt"),
        lastUsedAt = long("lastUsedAt")
    )
}
