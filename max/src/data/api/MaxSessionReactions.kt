package com.mrboomdev.scrollix.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.mrboomdev.scrollix.data.max.network.array
import com.mrboomdev.scrollix.data.max.network.asLongOrNull
import com.mrboomdev.scrollix.data.max.network.maxInvalidChatId
import com.mrboomdev.scrollix.data.max.network.maxNotConnected
import com.mrboomdev.scrollix.data.max.network.obj
import com.mrboomdev.scrollix.data.max.network.objects
import com.mrboomdev.scrollix.data.max.network.string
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

/**
 * MAX keeps the reaction palette on the server: ASSETS_UPDATE (27) with
 * `type = REACTION` returns the reaction animoji ids, and
 * ASSETS_GET_BY_IDS (28) turns those ids into `{id, emoji, …}` objects.
 * The old hardcoded eight were only a subset of that palette.
 */
internal suspend fun MaxSession.loadAvailableReactionsImpl(
    providerDialogId: String,
    messageId: Long
): Result<List<MessageReactionOption>> {
    val fallback = listOf(
        "👍", "❤️", "🔥", "😂", "😮", "😢", "👏", "💯",
        "🤔", "😍", "🙏", "🎉", "🤯", "🥰", "😅", "😊"
    )

    cachedReactionEmojis?.let { emojis ->
        return Result.success(emojis.map(::MessageReactionOption))
    }

    val active = rpc ?: return Result.success(fallback.map(::MessageReactionOption))

    return try {
        val preset = active.request(
            opcode = 27,
            payload = buildJsonObject {
                put("type", "REACTION")
                put("sync", 0)
            }
        )

        val ids = LinkedHashSet<Long>()
        preset?.array("sections")?.objects()?.forEach { section ->
            section.array("reactions")?.forEach { id ->
                id.asLongOrNull()?.let(ids::add)
            }
        }

        // Some deployments only publish the ids through `animojiUpdates`.
        if (ids.isEmpty()) {
            preset?.obj("animojiUpdates")?.keys?.forEach { key ->
                key.toLongOrNull()?.let(ids::add)
            }
        }

        val loaded = if (ids.isEmpty()) {
            emptyList()
        } else {
            val response = active.request(
                opcode = 28,
                payload = buildJsonObject {
                    put("type", "ANIMOJI")
                    put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
                }
            )

            response?.array("animoji")?.objects()
                ?.mapNotNull { animoji -> animoji.string("emoji") }
                .orEmpty()
        }

        val emojis = loaded.distinct().ifEmpty { fallback }
        cachedReactionEmojis = emojis
        Result.success(emojis.map(::MessageReactionOption))
    } catch (exception: CancellationException) {
        throw exception
    } catch (_: Exception) {
        // A failed palette request must not hide the picker.
        Result.success(fallback.map(::MessageReactionOption))
    }
}

// -------------------------------------------------------------- search --
