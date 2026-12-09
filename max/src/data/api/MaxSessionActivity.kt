package com.mrboomdev.scrollix.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.mrboomdev.scrollix.data.model.ChatActivity

/**
 * MSG_TYPING (65) takes only the chat id; MAX has no activity kind, so
 * choosing a sticker is reported as plain typing instead of being dropped.
 */
internal suspend fun MaxSession.sendChatActivityImpl(
    providerDialogId: String,
    activity: ChatActivity
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.success(Unit)

    return try {
        requestOnLiveConnection(
            opcode = 65,
            payload = buildJsonObject {
                put("chatId", chatId)
            }
        )

        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.success(Unit)
    }
}
