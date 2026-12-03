package com.mrboomdev.scrollix.testing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.system.exitProcess
import com.mrboomdev.scrollix.data.api.TelegramSession
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.storage.createPlatformStorage

/**
 * Signs the second test account in and keeps its TDLib session in
 * `.test_session_2`. The login code is read from `login-code.txt` in that
 * folder, so a human can pass it without the harness holding a console:
 *
 *   SCROLLIX_LOGIN_PHONE=+7... ./kotlin run -m tests
 *   echo 12345 > .test_session_2/login-code.txt
 */
suspend fun runSecondAccountLogin(project: File) {
    val phone = System.getenv("SCROLLIX_LOGIN_PHONE")
    if (phone.isNullOrBlank()) {
        println("FAIL login: SCROLLIX_LOGIN_PHONE is not set")
        exitProcess(1)
    }

    val directory = File(project, ".test_session_2")
    directory.mkdirs()
    System.setProperty("scrollix.storageDir", directory.absolutePath)

    val storage = createPlatformStorage()
    val accountsFile = File(directory, "accounts.json")
    val existing = readSecondAccount(accountsFile)
    val now = System.currentTimeMillis()
    val account = existing ?: AccountRecord(
        id = "second-test-account",
        providerId = "telegram",
        displayName = "Second test account",
        isPending = true,
        addedAt = now,
        lastUsedAt = now
    )

    println("INFO login storage: ${storage.rootDirectory}")
    println("INFO login account: ${account.id}")

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val session = TelegramSession(account, storage, scope)
    val codeFile = File(directory, "login-code.txt")
    val passwordFile = File(directory, "login-password.txt")

    try {
        session.start()

        val ready = withTimeoutOrNull(60 * 60_000L) {
            while (true) {
                when (val state = session.authState.value) {
                    is AuthState.Ready -> return@withTimeoutOrNull true
                    is AuthState.Initializing -> {
                        delay(200)
                        continue
                    }

                    is AuthState.Error -> {
                        println("FAIL login: ${state.message}")
                        return@withTimeoutOrNull false
                    }

                    is AuthState.Closed -> return@withTimeoutOrNull false
                    is AuthState.Challenge -> Unit
                }

                val challenge = (session.authState.value as AuthState.Challenge).challenge
                if (challenge.isSubmitting) {
                    delay(200)
                    continue
                }

                when (challenge.id) {
                    "phone" -> {
                        println("INFO submitting phone $phone")
                        session.submitAuth(mapOf("phone" to phone))
                    }

                    "code" -> {
                        println("WAITING code: put it into ${codeFile.absolutePath}")
                        val code = awaitFile(codeFile, 30 * 60_000L)
                        if (code == null) {
                            println("FAIL login: no code provided")
                            return@withTimeoutOrNull false
                        }

                        println("INFO submitting code")
                        session.submitAuth(mapOf("code" to code))
                    }

                    "password" -> {
                        println("WAITING password: put it into ${passwordFile.absolutePath}")
                        val password = awaitFile(passwordFile, 30 * 60_000L)
                        if (password == null) {
                            println("FAIL login: no password provided")
                            return@withTimeoutOrNull false
                        }

                        session.submitAuth(mapOf("password" to password))
                    }

                    "registration" -> {
                        session.submitAuth(
                            mapOf(
                                "first_name" to "Scrollix",
                                "last_name" to "Second"
                            )
                        )
                    }

                    else -> {
                        println("INFO unhandled challenge: ${challenge.id} ${challenge.description}")
                        return@withTimeoutOrNull false
                    }
                }

                // The same challenge comes back until TDLib answers; wait for
                // the submission to settle so it is not sent twice.
                withTimeoutOrNull(60_000L) {
                    while (true) {
                        val updated = session.authState.value
                        if (updated is AuthState.Challenge) {
                            if (updated.challenge.isSubmitting) {
                                delay(200)
                                continue
                            }
                            // A new challenge id means the previous step passed.
                            if (updated.challenge.id != challenge.id) break
                        }
                        delay(300)
                    }
                }
            }

            @Suppress("UNREACHABLE_CODE")
            false
        } == true

        if (!ready) {
            println("FAIL login: state=${session.authState.value}")
            return
        }

        val profile = session.profile.value
        println("PASS login: ${profile?.displayName} @${profile?.nickname}")

        val signedIn = account.copy(
            displayName = profile?.displayName ?: account.displayName,
            nickname = profile?.nickname,
            isPending = false,
            lastUsedAt = System.currentTimeMillis()
        )

        accountsFile.writeText(
            buildJsonObject {
                put("version", 1)
                put(
                    "accounts",
                    buildJsonArray {
                        add(Json.encodeToJsonElement(AccountRecord.serializer(), signedIn))
                    }
                )
                put("activeAccountId", signedIn.id)
            }.toString()
        )

        println("INFO session saved: ${accountsFile.absolutePath}")
    } finally {
        runCatching { session.close() }
        scope.cancel()
    }
}

private suspend fun awaitFile(file: File, timeoutMillis: Long): String? {
    return withTimeoutOrNull(timeoutMillis) {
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

private fun readSecondAccount(file: File): AccountRecord? {
    if (!file.isFile) return null

    return runCatching {
        val root = Json.parseToJsonElement(file.readText())
            .let { it as kotlinx.serialization.json.JsonObject }
        val entry = root["accounts"]
            ?.let { it as kotlinx.serialization.json.JsonArray }
            ?.firstOrNull()
            ?: return@runCatching null

        Json.decodeFromJsonElement(
            AccountRecord.serializer(),
            entry
        )
    }.getOrNull()
}