package com.mrboomdev.scrollix.data.vk

import kotlinx.coroutines.CancellationException
import com.mrboomdev.scrollix.data.model.ChatActivity
import com.mrboomdev.scrollix.data.vk.network.parsePeerId
import com.mrboomdev.scrollix.data.vk.network.peerGroupId

/**
 * VK reports activity with `messages.setActivity`. It only has a `typing`
 * kind, so choosing a sticker is reported as typing; a community chat also
 * needs its group id.
 */
internal suspend fun VkSession.sendChatActivityImpl(
    providerDialogId: String,
    activity: ChatActivity
): Result<Unit> {
    val peerId = parsePeerId(providerDialogId)
        ?: return Result.success(Unit)

    return try {
        api?.call(
            "messages.setActivity",
            buildMap {
                put("peer_id", peerId.toString())
                put("type", "typing")
                peerGroupId(peerId)?.let { group -> put("group_id", group.toString()) }
            }
        )

        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.success(Unit)
    }
}
