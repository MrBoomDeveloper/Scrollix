package com.mrboomdev.scrollix.data.api

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.test.Test
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.storage.PlatformStorage

/**
 * Opt-in live session used while validating the provider against the Telegram
 * test server. It never runs in a normal test session: the phone number has to
 * be passed through TELEGRAM_TEST_PHONE.
 *
 * The TDLib database lives in TELEGRAM_TEST_STORAGE (a fixed directory), so a
 * successful login survives between runs. When TELEGRAM_TEST_CODE is unset the
 * process waits for the code in TELEGRAM_TEST_CODE_FILE and reports the auth
 * state to TELEGRAM_TEST_STATE_FILE, which lets a human read the SMS code.
 */
class TelegramLiveProbeTest {
    @Test
    fun authProbe() = runBlocking {
        val phone = System.getenv("TELEGRAM_TEST_PHONE") ?: return@runBlocking
        val code = System.getenv("TELEGRAM_TEST_CODE")
        val codeFile = File(System.getenv("TELEGRAM_TEST_CODE_FILE") ?: "/tmp/scrollix-live-code")
        val stateFile = File(System.getenv("TELEGRAM_TEST_STATE_FILE") ?: "/tmp/scrollix-live-state")
        val password = System.getenv("TELEGRAM_TEST_PASSWORD")
        val root = File(System.getenv("TELEGRAM_TEST_STORAGE") ?: "/tmp/scrollix-live-profile")

        fun report(state: AuthState) {
            val line = "LIVE state: $state"
            println(line)
            stateFile.writeText(line)
        }

        root.mkdirs()
        val storage = FileStorage(root)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val account = AccountRecord(
            id = "live-probe",
            providerId = TelegramProvider.id,
            displayName = "Live probe",
            isPending = true,
            addedAt = 0L,
            lastUsedAt = 0L
        )
        val session = TelegramSession(account, storage, scope)

        try {
            session.start()

            if (!awaitReady(session, 30_000L)) {
                var state = awaitChallenge(session)
                report(state)
                println("LIVE initial state: $state")

                if (state is AuthState.Challenge && state.challenge.id == "phone") {
                    session.submitAuth(mapOf("phone" to phone))
                    state = awaitSettled(session)
                    report(state)
                    println("LIVE after phone: $state")
                }

                if (state is AuthState.Challenge && state.challenge.id == "code") {
                    val entered = code ?: awaitCodeFile(codeFile)
                    if (entered == null) {
                        println("LIVE no code provided; leaving the session open")
                        return@runBlocking
                    }

                    session.submitAuth(mapOf("code" to entered))
                    state = awaitSettled(session)
                    report(state)
                    println("LIVE after code: $state")
                }

                if (state is AuthState.Challenge && state.challenge.id == "registration") {
                    session.submitAuth(
                        mapOf(
                            "first_name" to "Scrollix",
                            "last_name" to "Test"
                        )
                    )
                    state = awaitSettled(session)
                    report(state)
                    println("LIVE after registration: $state")
                }

                if (state is AuthState.Challenge && state.challenge.id == "password") {
                    if (password != null) {
                        session.submitAuth(mapOf("password" to password))
                        state = awaitSettled(session)
                        report(state)
                        println("LIVE after password: $state")
                    } else {
                        println("LIVE password required but TELEGRAM_TEST_PASSWORD is unset")
                    }
                }
            }

            val ready = awaitReady(session, 90_000L)
            val profile = session.profile.value
            report(session.authState.value)
            println("LIVE ready: $ready, profile: $profile")

            if (ready) {
                withTimeoutOrNull(90_000L) {
                    while (session.dialogs.value.isEmpty()) delay(200)
                }
                val dialogs = session.dialogs.value
                println("LIVE dialogs count: ${dialogs.size}")
                dialogs.take(20).forEach { dialog ->
                    println(
                        "LIVE dialog ${dialog.providerDialogId} ${dialog.kind} " +
                            "'${dialog.title}' saved=${dialog.isSavedMessages}"
                    )
                }
            }
        } finally {
            session.close()
            scope.cancel()
        }
    }

    private suspend fun awaitReady(session: TelegramSession, timeout: Long): Boolean {
        return withTimeoutOrNull(timeout) {
            while (session.authState.value != AuthState.Ready) delay(200)
            true
        } == true
    }

    private suspend fun awaitChallenge(session: TelegramSession): AuthState {
        withTimeoutOrNull(60_000L) {
            while (session.authState.value is AuthState.Initializing) delay(200)
        }
        return session.authState.value
    }

    private suspend fun awaitSettled(session: TelegramSession): AuthState {
        withTimeoutOrNull(60_000L) {
            while (true) {
                val state = session.authState.value
                if (state is AuthState.Challenge && state.challenge.isSubmitting) {
                    delay(200)
                    continue
                }
                return@withTimeoutOrNull state
            }
        }
        return session.authState.value
    }

    private suspend fun awaitCodeFile(file: File): String? {
        println("LIVE waiting for the code in ${file.absolutePath}")
        return withTimeoutOrNull(15 * 60_000L) {
            while (true) {
                if (file.isFile) {
                    val value = file.readText().trim()
                    file.delete()
                    if (value.isNotEmpty()) return@withTimeoutOrNull value
                }
                delay(1_000L)
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }
    }
}

private class FileStorage(private val root: File) : PlatformStorage {
    override val rootDirectory: String = root.absolutePath

    private fun file(relativePath: String) = File(root, relativePath)

    override fun readText(relativePath: String): String? =
        file(relativePath).takeIf(File::isFile)?.readText()

    override fun writeText(relativePath: String, text: String) {
        val target = file(relativePath)
        target.parentFile?.mkdirs()
        target.writeText(text)
    }

    override fun readBytes(relativePath: String): ByteArray? =
        file(relativePath).takeIf(File::isFile)?.readBytes()

    override fun writeBytes(relativePath: String, bytes: ByteArray) {
        val target = file(relativePath)
        target.parentFile?.mkdirs()
        target.writeBytes(bytes)
    }

    override fun delete(relativePath: String) {
        file(relativePath).deleteRecursively()
    }

    override fun ensureDirectory(relativePath: String): String =
        file(relativePath).apply { mkdirs() }.absolutePath

    override fun absolutePath(relativePath: String): String = file(relativePath).absolutePath

    override fun exists(relativePath: String): Boolean = file(relativePath).exists()

    override fun listFiles(relativePath: String): List<String> {
        val directory = file(relativePath)
        if (!directory.isDirectory) return emptyList()
        return directory.walkTopDown()
            .filter(File::isFile)
            .map { entry -> entry.relativeTo(directory).path }
            .toList()
    }

    override fun size(relativePath: String): Long {
        val directory = file(relativePath)
        if (!directory.exists()) return 0L
        return directory.walkTopDown().filter(File::isFile).sumOf(File::length)
    }
}
