package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.ChatMemberStatusBanned
import dev.g000sha256.tdl.dto.ChatTypeBasicGroup
import dev.g000sha256.tdl.dto.ChatTypeSupergroup
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.SupergroupMembersFilterRecent
import kotlinx.coroutines.CancellationException
import com.mrboomdev.scrollix.data.model.ChatMemberInfo

internal suspend fun TelegramSession.createGroupImpl(title: String, userIds: List<Long>): Result<String> {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) {
        return Result.failure(IllegalArgumentException("Chat title is empty"))
    }

    return try {
        // A basic group needs at least one other member; an empty selection
        // starts a supergroup with only this account in it.
        if (userIds.isEmpty()) {
            when (
                val result = client.createNewSupergroupChat(
                    title = trimmed,
                    isForum = false,
                    isChannel = false,
                    description = "",
                    location = null,
                    messageAutoDeleteTime = 0,
                    forImport = false
                )
            ) {
                is TdlResult.Success -> Result.success(result.result.id.toString())
                is TdlResult.Failure -> Result.failure(result.toSessionException())
            }
        } else {
            when (
                val result = client.createNewBasicGroupChat(
                    userIds = userIds.distinct().toLongArray(),
                    title = trimmed,
                    messageAutoDeleteTime = 0
                )
            ) {
                is TdlResult.Success -> Result.success(result.result.chatId.toString())
                is TdlResult.Failure -> Result.failure(result.toSessionException())
            }
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.createChannelImpl(
    title: String,
    description: String,
    isPublic: Boolean
): Result<String> {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) {
        return Result.failure(IllegalArgumentException("Channel title is empty"))
    }

    return try {
        when (
            val result = client.createNewSupergroupChat(
                title = trimmed,
                isForum = false,
                isChannel = true,
                description = description.trim(),
                location = null,
                messageAutoDeleteTime = 0,
                forImport = false
            )
        ) {
            is TdlResult.Success -> Result.success(result.result.id.toString())
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.loadChatMembersImpl(
    providerDialogId: String
): Result<List<ChatMemberInfo>> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))

    return try {
        val chat = when (val result = client.getChat(chatId)) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        val memberIds = when (val type = chat.type) {
            is ChatTypeSupergroup -> {
                when (
                    val result = client.getSupergroupMembers(
                        supergroupId = type.supergroupId,
                        filter = SupergroupMembersFilterRecent(),
                        offset = 0,
                        limit = 100
                    )
                ) {
                    is TdlResult.Success -> result.result.members.mapNotNull { member ->
                        (member.memberId as? MessageSenderUser)?.userId
                    }

                    is TdlResult.Failure -> return Result.failure(result.toSessionException())
                }
            }

            is ChatTypeBasicGroup -> {
                when (val result = client.getBasicGroupFullInfo(type.basicGroupId)) {
                    is TdlResult.Success -> result.result.members.mapNotNull { member ->
                        (member.memberId as? MessageSenderUser)?.userId
                    }

                    is TdlResult.Failure -> return Result.failure(result.toSessionException())
                }
            }

            else -> emptyList()
        }

        val members = memberIds.mapNotNull { userId ->
            when (val result = client.getUser(userId)) {
                is TdlResult.Success -> {
                    val user = result.result
                    ChatMemberInfo(
                        userId = user.id,
                        name = userDisplayName(user),
                        username = user.usernames?.activeUsernames?.firstOrNull(),
                        avatar = userAvatar(user),
                        emojiStatusId = emojiStatusId(user.emojiStatus)
                    )
                }

                is TdlResult.Failure -> null
            }
        }

        Result.success(members)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.addChatMembersImpl(
    providerDialogId: String,
    userIds: List<Long>
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))
    if (userIds.isEmpty()) return Result.success(Unit)

    return try {
        when (val result = client.addChatMembers(chatId, userIds.distinct().toLongArray())) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.removeChatMemberImpl(
    providerDialogId: String,
    userId: Long
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))

    return try {
        val result = client.setChatMemberStatus(
            chatId = chatId,
            memberId = MessageSenderUser(userId),
            status = ChatMemberStatusBanned(bannedUntilDate = 0)
        )

        when (result) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setChatTitleImpl(
    providerDialogId: String,
    title: String
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))
    val trimmed = title.trim()
    if (trimmed.isEmpty()) {
        return Result.failure(IllegalArgumentException("Chat title is empty"))
    }

    return try {
        when (val result = client.setChatTitle(chatId, trimmed)) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setChatDescriptionImpl(
    providerDialogId: String,
    description: String
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))

    return try {
        when (val result = client.setChatDescription(chatId, description.trim())) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.loadChatDescriptionImpl(
    providerDialogId: String
): Result<String> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))

    return try {
        val chat = when (val result = client.getChat(chatId)) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        when (val type = chat.type) {
            is ChatTypeSupergroup -> when (val result = client.getSupergroupFullInfo(type.supergroupId)) {
                is TdlResult.Success -> Result.success(result.result.description)
                is TdlResult.Failure -> Result.failure(result.toSessionException())
            }

            is ChatTypeBasicGroup -> when (val result = client.getBasicGroupFullInfo(type.basicGroupId)) {
                is TdlResult.Success -> Result.success(result.result.description)
                is TdlResult.Failure -> Result.failure(result.toSessionException())
            }

            else -> Result.success("")
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.loadChatInviteLinkImpl(
    providerDialogId: String
): Result<String> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))

    return try {
        val chat = when (val result = client.getChat(chatId)) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        when (val type = chat.type) {
            is ChatTypeSupergroup -> when (
                val result = client.createChatInviteLink(
                    chatId = chatId,
                    name = "",
                    expirationDate = 0,
                    memberLimit = 0,
                    createsJoinRequest = false
                )
            ) {
                is TdlResult.Success -> Result.success(result.result.inviteLink)
                is TdlResult.Failure -> Result.failure(result.toSessionException())
            }

            is ChatTypeBasicGroup -> when (
                val result = client.getBasicGroupFullInfo(type.basicGroupId)
            ) {
                is TdlResult.Success -> {
                    val link = result.result.inviteLink?.inviteLink
                    if (link.isNullOrBlank()) {
                        Result.failure(
                            com.mrboomdev.scrollix.data.model.SessionException(
                                com.mrboomdev.scrollix.data.model.SessionErrorCode.Unsupported,
                                "This chat has no invite link yet"
                            )
                        )
                    } else {
                        Result.success(link)
                    }
                }

                is TdlResult.Failure -> Result.failure(result.toSessionException())
            }

            else -> Result.failure(IllegalArgumentException("This chat has no invite link"))
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}