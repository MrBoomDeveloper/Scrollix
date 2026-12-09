package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.dto.ChatAction
import dev.g000sha256.tdl.dto.ChatActionChoosingSticker
import dev.g000sha256.tdl.dto.ChatActionTyping
import kotlinx.coroutines.CancellationException
import com.mrboomdev.scrollix.data.model.ChatActivity

/**
 * TDLib drops a chat action after five seconds, so the composer repeats it
 * while the user keeps typing. A forum topic is addressed by the general
 * topic (`topicId = null`): the hint does not need to name the thread.
 */
internal suspend fun TelegramSession.sendChatActivityImpl(
    providerDialogId: String,
    activity: ChatActivity
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.success(Unit)

    val action: ChatAction = when (activity) {
        ChatActivity.Typing -> ChatActionTyping()
        ChatActivity.ChoosingSticker -> ChatActionChoosingSticker()
    }

    return try {
        client.sendChatAction(
            chatId = chatId,
            topicId = null,
            businessConnectionId = "",
            action = action
        )

        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        // A lost hint must never fail the composer.
        Result.success(Unit)
    }
}
