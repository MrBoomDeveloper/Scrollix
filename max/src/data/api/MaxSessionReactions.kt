package com.mrboomdev.scrollix.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.mrboomdev.scrollix.data.max.network.maxInvalidChatId
import com.mrboomdev.scrollix.data.max.network.maxNotConnected
import com.mrboomdev.scrollix.data.max.network.obj
import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.model.MessageReactionOption

internal suspend fun MaxSession.addMessageReactionImpl(providerDialogId: String, messageId: Long, emoji: String, customEmojiId: Long?): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(maxInvalidChatId())
    val active = rpc ?: return Result.failure(maxNotConnected())

    // MSG_REACTION (178) takes a numeric message id and a reaction of
    // `{reactionType: "EMOJI", id: <emoji>}` (see the MAX SDK's
    // `MessagesService.sendReaction`). Sending the id as a string or with a
    // different reaction shape makes the server reject the frame.
    val payload = buildJsonObject {
        put("chatId", chatId)
        put("messageId", messageId)
        put(
            "reaction",
            buildJsonObject {
                put("reactionType", "EMOJI")
                put("id", emoji)
            }
        )
    }

    return try {
        val response = active.request(opcode = 178, payload = payload)

        response?.obj("reactionInfo")?.let { info ->
            updateReactions(chatId, messageId, mapReactions(info))
        }

        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }
}

internal suspend fun MaxSession.removeMessageReactionImpl(providerDialogId: String, messageId: Long, emoji: String, customEmojiId: Long?): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(maxInvalidChatId())
    val active = rpc ?: return Result.failure(maxNotConnected())

    return try {
        active.request(
            opcode = 179,
            payload = buildJsonObject {
                put("chatId", chatId)
                put("messageId", messageId)
            }
        )

        histories.value[providerDialogId]?.mutate { message ->
            if (message.messageId != messageId) {
                message
            } else {
                message.copy(reactions = message.reactions.filterNot { it.emoji == emoji })
            }
        }

        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }
}

internal suspend fun MaxSession.loadAvailableReactionsImpl(providerDialogId: String, messageId: Long): Result<List<MessageReactionOption>> {
    val reactions = listOf("👍", "❤️", "🔥", "😂", "😮", "😢", "👏", "💯")
        .map { emoji -> MessageReactionOption(emoji) }

    return Result.success(reactions)
}

// -------------------------------------------------------------- search --
