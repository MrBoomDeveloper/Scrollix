package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.BlockedUser
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.BlockListMain
import dev.g000sha256.tdl.dto.MessageSender
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Page size of the block list; Telegram returns at most this many per call. */
private const val BlockedUsersPageSize = 100

/** A hard stop so a provider that never reports the end cannot loop forever. */
private const val BlockedUsersMaxPages = 10

internal fun blockedUserOf(user: User): BlockedUser {
    val name = listOf(user.firstName, user.lastName)
        .filter { part -> part.isNotBlank() }
        .joinToString(" ")
        .ifBlank { "Unknown user" }

    return BlockedUser(
        userId = user.id,
        displayName = name,
        username = user.usernames?.activeUsernames?.firstOrNull(),
        // Avatars are drawn from the name here: the list is short and opening
        // the screen must not start a download per row.
        avatar = Avatar.fromName(name)
    )
}

internal suspend fun TelegramSession.loadBlockedUsersImpl(): Result<List<BlockedUser>> {
    return try {
        val senders = mutableListOf<MessageSender>()
        var offset = 0
        var pages = 0

        while (pages < BlockedUsersMaxPages) {
            val page = when (
                val result = client.getBlockedMessageSenders(
                    blockList = BlockListMain(),
                    offset = offset,
                    limit = BlockedUsersPageSize
                )
            ) {
                is TdlResult.Success -> result.result
                is TdlResult.Failure -> return Result.failure(result.toSessionException())
            }

            senders += page.senders
            offset += page.senders.size
            pages++

            if (page.senders.isEmpty() || offset >= page.totalCount) break
        }

        // Names come from the user objects, so they are fetched in parallel;
        // a failed lookup drops only its own row.
        val users = coroutineScope {
            senders
                .filterIsInstance<MessageSenderUser>()
                .map { sender -> async { client.getUser(sender.userId) } }
                .awaitAll()
                .mapNotNull { result -> (result as? TdlResult.Success)?.result }
        }

        Result.success(users.map(::blockedUserOf))
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}
