package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.mrboomdev.scrollix.data.model.ChatAdminPermissions
import com.mrboomdev.scrollix.data.model.ChatDefaultPermissions
import com.mrboomdev.scrollix.data.model.ChatEventInfo
import com.mrboomdev.scrollix.data.model.ChatInviteLinkInfo
import com.mrboomdev.scrollix.data.model.ChatManageInfo
import com.mrboomdev.scrollix.data.model.ChatMemberInfo
import com.mrboomdev.scrollix.data.model.ChatMembersFilter
import com.mrboomdev.scrollix.data.model.ChatMembersPage
import com.mrboomdev.scrollix.data.model.ChatRole
import com.mrboomdev.scrollix.data.model.DialogKind

/** Role of this account in one chat plus the rights that come with it. */
internal data class ChatRoleState(
    val role: ChatRole,
    val permissions: ChatAdminPermissions = ChatAdminPermissions()
)

internal fun ChatMemberStatus.toRoleState(): ChatRoleState = when (this) {
    is ChatMemberStatusCreator -> ChatRoleState(
        role = ChatRole.Owner,
        permissions = ChatAdminPermissions.Owner
    )

    is ChatMemberStatusAdministrator -> ChatRoleState(
        role = ChatRole.Administrator,
        permissions = rights.toAdminPermissions()
    )

    is ChatMemberStatusRestricted -> ChatRoleState(
        role = if (isMember) ChatRole.Restricted else ChatRole.Banned
    )

    is ChatMemberStatusBanned -> ChatRoleState(role = ChatRole.Banned)
    else -> ChatRoleState(role = ChatRole.Member)
}

internal fun ChatAdministratorRights.toAdminPermissions() = ChatAdminPermissions(
    canManageChat = canManageChat,
    canChangeInfo = canChangeInfo,
    canPostMessages = canPostMessages,
    canEditMessages = canEditMessages,
    canDeleteMessages = canDeleteMessages,
    canInviteUsers = canInviteUsers,
    canRestrictMembers = canRestrictMembers,
    canPinMessages = canPinMessages,
    canManageTopics = canManageTopics,
    canPromoteMembers = canPromoteMembers,
    canManageVideoChats = canManageVideoChats,
    canPostStories = canPostStories,
    canEditStories = canEditStories,
    canDeleteStories = canDeleteStories,
    canManageDirectMessages = canManageDirectMessages,
    canManageTags = canManageTags,
    isAnonymous = isAnonymous
)

internal fun ChatAdminPermissions.toRights() = ChatAdministratorRights(
    canManageChat = canManageChat,
    canChangeInfo = canChangeInfo,
    canPostMessages = canPostMessages,
    canEditMessages = canEditMessages,
    canDeleteMessages = canDeleteMessages,
    canInviteUsers = canInviteUsers,
    canRestrictMembers = canRestrictMembers,
    canPinMessages = canPinMessages,
    canManageTopics = canManageTopics,
    canPromoteMembers = canPromoteMembers,
    canManageVideoChats = canManageVideoChats,
    canPostStories = canPostStories,
    canEditStories = canEditStories,
    canDeleteStories = canDeleteStories,
    canManageDirectMessages = canManageDirectMessages,
    canManageTags = canManageTags,
    canSendWelcomeMessages = false,
    isAnonymous = isAnonymous
)

internal fun ChatDefaultPermissions.toPermissions() = ChatPermissions(
    canSendBasicMessages = canSendBasicMessages,
    canSendAudios = canSendMedia,
    canSendDocuments = canSendMedia,
    canSendPhotos = canSendMedia,
    canSendVideos = canSendMedia,
    canSendVideoNotes = canSendMedia,
    canSendVoiceNotes = canSendMedia,
    canSendPolls = canSendPolls,
    canSendOtherMessages = canSendMedia,
    canAddLinkPreviews = canAddLinkPreviews,
    canReactToMessages = canReactToMessages,
    canEditTag = true,
    canChangeInfo = canChangeInfo,
    canInviteUsers = canInviteUsers,
    canPinMessages = canPinMessages,
    canCreateTopics = canSendBasicMessages
)

internal fun ChatPermissions.toDefaultPermissions() = ChatDefaultPermissions(
    canSendBasicMessages = canSendBasicMessages,
    canSendMedia = canSendAudios ||
        canSendDocuments ||
        canSendPhotos ||
        canSendVideos ||
        canSendVideoNotes ||
        canSendVoiceNotes,
    canSendPolls = canSendPolls,
    canAddLinkPreviews = canAddLinkPreviews,
    canReactToMessages = canReactToMessages,
    canInviteUsers = canInviteUsers,
    canPinMessages = canPinMessages,
    canChangeInfo = canChangeInfo
)

internal fun ChatInviteLink.toInfo() = ChatInviteLinkInfo(
    url = inviteLink,
    name = name,
    creatorUserId = creatorUserId.takeIf { it != 0L },
    createdAt = date.toLong() * 1000L,
    expireDate = expirationDate.toLong() * 1000L,
    memberLimit = memberLimit,
    memberCount = memberCount,
    pendingJoinRequestCount = pendingJoinRequestCount,
    isPrimary = isPrimary,
    isRevoked = isRevoked,
    requiresApproval = createsJoinRequest
)

/**
 * Loads the role of this account in a group or channel once per chat, so the
 * dialog list can decide whether to show the management entry point.
 */
internal fun TelegramSession.requestChatRole(chat: Chat) {
    val key = when (val type = chat.type) {
        is ChatTypeSupergroup -> "supergroup:${type.supergroupId}"
        is ChatTypeBasicGroup -> "basicGroup:${type.basicGroupId}"
        else -> return
    }

    if (_chatRoles.value.containsKey(key) || key in _requestedChatRoles.value) {
        return
    }

    _requestedChatRoles.update { it + key }

    scope.launch {
        // The signed-in user may not be cached yet when the first chats are
        // restored, which used to drop the role request for good and left the
        // admin-only actions (auto-delete, management) hidden.
        val ownUserId = resolveCurrentUserId() ?: run {
            _requestedChatRoles.update { it - key }
            return@launch
        }

        val status = try {
            when (
                val result = client.getChatMember(
                    chatId = chat.id,
                    memberId = MessageSenderUser(ownUserId)
                )
            ) {
                is TdlResult.Success -> result.result.status
                is TdlResult.Failure -> null
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            null
        }

        if (status == null) {
            // Allow a later update to try again instead of caching the failure.
            _requestedChatRoles.update { it - key }
            return@launch
        }

        _chatRoles.update { it + (key to status.toRoleState()) }
        emitDialogs()
    }
}

internal suspend fun TelegramSession.transferChatOwnershipImpl(
    providerDialogId: String,
    userId: Long,
    password: String?
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        when (
            val result = client.transferChatOwnership(
                chatId = chatId,
                userId = userId,
                password = password.orEmpty()
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.loadChatEventLogImpl(
    providerDialogId: String,
    fromEventId: Long,
    limit: Int
): Result<List<ChatEventInfo>> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        val page = when (
            val result = client.getChatEventLog(
                chatId = chatId,
                query = "",
                fromEventId = fromEventId,
                limit = limit.coerceIn(1, 100),
                filters = null,
                userIds = longArrayOf()
            )
        ) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        val events = page.events.map { event ->
            val actorId = (event.memberId as? MessageSenderUser)?.userId
            val actor = actorId?.let { userId ->
                when (val result = client.getUser(userId)) {
                    is TdlResult.Success -> result.result
                    is TdlResult.Failure -> null
                }
            }

            val (action, description) = event.action.describe()

            ChatEventInfo(
                id = event.id,
                date = event.date.toLong() * 1000L,
                actorName = actor?.let { userDisplayName(it) } ?: "Someone",
                actorAvatar = actor?.let { userAvatar(it) },
                action = action,
                description = description
            )
        }

        Result.success(events)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

private fun ChatEventAction.describe(): Pair<String, String?> = when (this) {
    is ChatEventTitleChanged -> "Changed the chat title" to "\"$oldTitle\" → \"$newTitle\""
    is ChatEventDescriptionChanged -> "Changed the chat description" to null
    is ChatEventUsernameChanged -> "Changed the username" to when {
        newUsername.isBlank() -> "Removed @$oldUsername"
        oldUsername.isBlank() -> "Set @$newUsername"
        else -> "@$oldUsername → @$newUsername"
    }

    is ChatEventPhotoChanged -> "Changed the chat photo" to null
    is ChatEventPermissionsChanged -> "Changed default permissions" to null
    is ChatEventMemberJoined -> "Joined the chat" to null
    is ChatEventMemberJoinedByInviteLink -> "Joined by invite link" to null
    is ChatEventMemberJoinedByRequest -> "Joined by request" to null
    is ChatEventMemberLeft -> "Left the chat" to null
    is ChatEventMemberInvited -> "Added a member" to null
    is ChatEventMemberPromoted -> "Changed administrator rights" to null
    is ChatEventMemberRestricted -> "Changed member restrictions" to null
    is ChatEventMemberTagChanged -> "Changed a member tag" to when {
        newTag.isBlank() -> "Removed \"$oldTag\""
        oldTag.isBlank() -> "Set \"$newTag\""
        else -> "\"$oldTag\" → \"$newTag\""
    }
    is ChatEventMessageDeleted -> "Deleted a message" to null
    is ChatEventMessageEdited -> "Edited a message" to null
    is ChatEventMessagePinned -> "Pinned a message" to null
    is ChatEventMessageUnpinned -> "Unpinned a message" to null
    is ChatEventSlowModeDelayChanged -> "Changed slow mode" to
        "$oldSlowModeDelay s → $newSlowModeDelay s"

    is ChatEventMessageAutoDeleteTimeChanged -> "Changed auto-delete" to
        "$oldMessageAutoDeleteTime s → $newMessageAutoDeleteTime s"

    is ChatEventInvitesToggled -> "Changed who can invite" to
        if (canInviteUsers) "Members can invite" else "Only admins can invite"

    is ChatEventSignMessagesToggled -> "Changed message signatures" to
        if (signMessages) "Enabled" else "Disabled"

    is ChatEventShowMessageSenderToggled -> "Changed sender visibility" to
        if (showMessageSender) "Enabled" else "Disabled"

    is ChatEventIsAllHistoryAvailableToggled -> "Changed history for new members" to
        if (isAllHistoryAvailable) "Enabled" else "Disabled"

    is ChatEventInviteLinkEdited -> "Edited an invite link" to null
    is ChatEventInviteLinkRevoked -> "Revoked an invite link" to null
    is ChatEventInviteLinkDeleted -> "Deleted an invite link" to null
    is ChatEventLinkedChatChanged -> "Changed the discussion group" to null
    is ChatEventVideoChatCreated -> "Started a video chat" to null
    is ChatEventVideoChatEnded -> "Ended a video chat" to null
    is ChatEventLocationChanged -> "Changed the chat location" to null
    is ChatEventStickerSetChanged -> "Changed the sticker set" to null
    is ChatEventHasProtectedContentToggled -> "Changed content protection" to null
    is ChatEventIsForumToggled -> "Changed the forum mode" to null
    else -> "Updated the chat" to null
}

internal suspend fun TelegramSession.setChatSlowModeImpl(
    providerDialogId: String,
    seconds: Int
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        when (val result = client.setChatSlowModeDelay(chatId, seconds.coerceAtLeast(0))) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setChatAutoDeleteTimeImpl(
    providerDialogId: String,
    seconds: Int
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        when (
            val result = client.setChatMessageAutoDeleteTime(
                chatId,
                seconds.coerceAtLeast(0)
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setChatHistoryVisibleToNewMembersImpl(
    providerDialogId: String,
    visible: Boolean
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        val chat = when (val result = client.getChat(chatId)) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        val type = chat.type as? ChatTypeSupergroup
            ?: return Result.failure(
                com.mrboomdev.scrollix.data.model.SessionException(
                    com.mrboomdev.scrollix.data.model.SessionErrorCode.InvalidRequest,
                    "Chat history is limited to supergroups"
                )
            )

        when (
            val result = client.toggleSupergroupIsAllHistoryAvailable(
                supergroupId = type.supergroupId,
                isAllHistoryAvailable = visible
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setChannelSignMessagesImpl(
    providerDialogId: String,
    enabled: Boolean
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        val chat = when (val result = client.getChat(chatId)) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        val type = chat.type as? ChatTypeSupergroup
            ?: return Result.failure(
                com.mrboomdev.scrollix.data.model.SessionException(
                    com.mrboomdev.scrollix.data.model.SessionErrorCode.InvalidRequest,
                    "Only channels can sign messages"
                )
            )

        when (
            val result = client.toggleSupergroupSignMessages(
                supergroupId = type.supergroupId,
                signMessages = enabled,
                showMessageSender = enabled
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setChatDiscussionGroupImpl(
    providerDialogId: String,
    discussionDialogId: String?
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    val discussionChatId = discussionDialogId?.toLongOrNull() ?: 0L

    return try {
        when (val result = client.setChatDiscussionGroup(chatId, discussionChatId)) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setDefaultChatPermissionsImpl(
    providerDialogId: String,
    permissions: ChatDefaultPermissions
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        when (
            val result = client.setChatPermissions(chatId, permissions.toPermissions())
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.loadChatInviteLinksImpl(
    providerDialogId: String
): Result<List<ChatInviteLinkInfo>> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        val chat = when (val result = client.getChat(chatId)) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        when (val type = chat.type) {
            is ChatTypeSupergroup -> when (
                val result = client.getChatInviteLinks(
                    chatId = chatId,
                    creatorUserId = 0,
                    isRevoked = false,
                    offsetDate = 0,
                    offsetInviteLink = "",
                    limit = 100
                )
            ) {
                is TdlResult.Success -> Result.success(
                    result.result.inviteLinks.map { it.toInfo() }
                )

                is TdlResult.Failure -> Result.failure(result.toSessionException())
            }

            is ChatTypeBasicGroup -> when (
                val result = client.getBasicGroupFullInfo(type.basicGroupId)
            ) {
                is TdlResult.Success -> Result.success(
                    listOfNotNull(result.result.inviteLink?.toInfo())
                )

                is TdlResult.Failure -> Result.failure(result.toSessionException())
            }

            else -> Result.success(emptyList())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.createChatInviteLinkImpl(
    providerDialogId: String,
    name: String,
    expireDate: Long,
    memberLimit: Int,
    requiresApproval: Boolean
): Result<ChatInviteLinkInfo> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        when (
            val result = client.createChatInviteLink(
                chatId = chatId,
                name = name.trim().take(32),
                expirationDate = (expireDate / 1000L).toInt().coerceAtLeast(0),
                memberLimit = memberLimit.coerceAtLeast(0),
                createsJoinRequest = requiresApproval
            )
        ) {
            is TdlResult.Success -> Result.success(result.result.toInfo())
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.editChatInviteLinkImpl(
    providerDialogId: String,
    url: String,
    name: String,
    expireDate: Long,
    memberLimit: Int,
    requiresApproval: Boolean
): Result<ChatInviteLinkInfo> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        when (
            val result = client.editChatInviteLink(
                chatId = chatId,
                inviteLink = url,
                name = name.trim().take(32),
                expirationDate = (expireDate / 1000L).toInt().coerceAtLeast(0),
                memberLimit = memberLimit.coerceAtLeast(0),
                createsJoinRequest = requiresApproval
            )
        ) {
            is TdlResult.Success -> Result.success(result.result.toInfo())
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.revokeChatInviteLinkImpl(
    providerDialogId: String,
    url: String
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        when (val result = client.revokeChatInviteLink(chatId, url)) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.loadChatJoinRequestsImpl(
    providerDialogId: String,
    offset: Int,
    limit: Int
): Result<List<com.mrboomdev.scrollix.data.model.ChatJoinRequestInfo>> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        val page = when (
            val result = client.getChatJoinRequests(
                chatId = chatId,
                inviteLink = "",
                query = "",
                offsetRequest = null,
                limit = limit.coerceIn(1, 100)
            )
        ) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        val requests = page.requests
            .drop(offset.coerceAtLeast(0))
            .mapNotNull { request ->
                val user = when (val result = client.getUser(request.userId)) {
                    is TdlResult.Success -> result.result
                    is TdlResult.Failure -> return@mapNotNull null
                }

                com.mrboomdev.scrollix.data.model.ChatJoinRequestInfo(
                    userId = user.id,
                    name = userDisplayName(user),
                    username = user.usernames?.activeUsernames?.firstOrNull(),
                    avatar = userAvatar(user),
                    date = request.date.toLong() * 1000L
                )
            }

        Result.success(requests)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.processChatJoinRequestImpl(
    providerDialogId: String,
    userId: Long,
    approve: Boolean
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        when (val result = client.processChatJoinRequest(chatId, userId, approve)) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.loadChatMembersPageImpl(
    providerDialogId: String,
    filter: ChatMembersFilter,
    offset: Int,
    limit: Int
): Result<ChatMembersPage> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    val safeOffset = offset.coerceAtLeast(0)
    val safeLimit = limit.coerceIn(1, 200)

    return try {
        val chat = when (val result = client.getChat(chatId)) {
            is TdlResult.Success -> result.result
            is TdlResult.Failure -> return Result.failure(result.toSessionException())
        }

        when (val type = chat.type) {
            is ChatTypeSupergroup -> {
                val membersFilter = when (filter) {
                    ChatMembersFilter.Recent -> SupergroupMembersFilterRecent()
                    ChatMembersFilter.Administrators -> SupergroupMembersFilterAdministrators()
                    ChatMembersFilter.Banned -> SupergroupMembersFilterBanned(query = "")
                    ChatMembersFilter.Restricted -> SupergroupMembersFilterRestricted(query = "")
                }

                val page = when (
                    val result = client.getSupergroupMembers(
                        supergroupId = type.supergroupId,
                        filter = membersFilter,
                        offset = safeOffset,
                        limit = safeLimit
                    )
                ) {
                    is TdlResult.Success -> result.result
                    is TdlResult.Failure -> return Result.failure(result.toSessionException())
                }

                val members = page.members.mapNotNull { member ->
                    toChatMemberInfo(member)
                }

                Result.success(
                    ChatMembersPage(
                        members = members,
                        totalCount = page.totalCount,
                        nextOffset = if (page.members.size < safeLimit) {
                            null
                        } else {
                            safeOffset + page.members.size
                        }
                    )
                )
            }

            is ChatTypeBasicGroup -> {
                val full = when (
                    val result = client.getBasicGroupFullInfo(type.basicGroupId)
                ) {
                    is TdlResult.Success -> result.result
                    is TdlResult.Failure -> return Result.failure(result.toSessionException())
                }

                val creatorId = full.creatorUserId.takeIf { it != 0L }
                val allIds = full.members.mapNotNull { member ->
                    (member.memberId as? MessageSenderUser)?.userId
                }

                val filteredIds = when (filter) {
                    ChatMembersFilter.Recent -> allIds
                    ChatMembersFilter.Administrators -> listOfNotNull(creatorId)
                    ChatMembersFilter.Banned,
                    ChatMembersFilter.Restricted -> emptyList()
                }

                val slice = filteredIds.drop(safeOffset).take(safeLimit)
                val members = slice.mapNotNull { userId ->
                    val user = when (val result = client.getUser(userId)) {
                        is TdlResult.Success -> result.result
                        is TdlResult.Failure -> return@mapNotNull null
                    }

                    val roleState = if (userId == creatorId) {
                        ChatRoleState(ChatRole.Owner, ChatAdminPermissions.Owner)
                    } else {
                        ChatRoleState(ChatRole.Member)
                    }

                    ChatMemberInfo(
                        userId = user.id,
                        name = userDisplayName(user),
                        username = user.usernames?.activeUsernames?.firstOrNull(),
                        avatar = userAvatar(user),
                        emojiStatusId = emojiStatusId(user.emojiStatus),
                        role = roleState.role,
                        permissions = roleState.permissions
                            .takeIf { roleState.role == ChatRole.Owner }
                    )
                }

                Result.success(
                    ChatMembersPage(
                        members = members,
                        totalCount = filteredIds.size,
                        nextOffset = if (safeOffset + slice.size < filteredIds.size) {
                            safeOffset + slice.size
                        } else {
                            null
                        }
                    )
                )
            }

            else -> Result.success(ChatMembersPage(members = emptyList()))
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

private suspend fun TelegramSession.toChatMemberInfo(member: ChatMember): ChatMemberInfo? {
    val userId = (member.memberId as? MessageSenderUser)?.userId ?: return null

    val user = when (val result = client.getUser(userId)) {
        is TdlResult.Success -> result.result
        is TdlResult.Failure -> return null
    }

    val roleState = member.status.toRoleState()

    return ChatMemberInfo(
        userId = user.id,
        name = userDisplayName(user),
        username = user.usernames?.activeUsernames?.firstOrNull(),
        avatar = userAvatar(user),
        emojiStatusId = emojiStatusId(user.emojiStatus),
        role = roleState.role,
        customTitle = member.tag.ifBlank { null },
        isAnonymous = roleState.permissions.isAnonymous,
        permissions = roleState.permissions.takeIf {
            roleState.role == ChatRole.Owner || roleState.role == ChatRole.Administrator
        }
    )
}

internal suspend fun TelegramSession.promoteChatMemberImpl(
    providerDialogId: String,
    userId: Long,
    permissions: ChatAdminPermissions
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return setChatMemberStatusImpl(
        chatId = chatId,
        userId = userId,
        status = ChatMemberStatusAdministrator(
            canBeEdited = true,
            rights = permissions.toRights()
        )
    )
}

internal suspend fun TelegramSession.demoteChatMemberImpl(
    providerDialogId: String,
    userId: Long
): Result<Unit> = unbanChatMemberImpl(providerDialogId, userId)

internal suspend fun TelegramSession.restrictChatMemberImpl(
    providerDialogId: String,
    userId: Long,
    permissions: ChatDefaultPermissions
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return setChatMemberStatusImpl(
        chatId = chatId,
        userId = userId,
        status = ChatMemberStatusRestricted(
            isMember = true,
            restrictedUntilDate = 0,
            permissions = permissions.toPermissions()
        )
    )
}

internal suspend fun TelegramSession.unbanChatMemberImpl(
    providerDialogId: String,
    userId: Long
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return setChatMemberStatusImpl(
        chatId = chatId,
        userId = userId,
        status = ChatMemberStatusMember(memberUntilDate = 0)
    )
}

private suspend fun TelegramSession.setChatMemberStatusImpl(
    chatId: Long,
    userId: Long,
    status: ChatMemberStatus
): Result<Unit> {
    return try {
        when (
            val result = client.setChatMemberStatus(
                chatId = chatId,
                memberId = MessageSenderUser(userId),
                status = status
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setChatPhotoImpl(
    providerDialogId: String,
    bytes: ByteArray
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    if (bytes.isEmpty()) {
        return Result.failure(IllegalArgumentException("Photo is empty"))
    }

    val path = "chats/photos/$chatId-${bytes.contentHashCode()}-${bytes.size}.jpg"

    runCatching { storage.writeBytes(path, bytes) }
        .getOrElse { return Result.failure(it) }

    return try {
        when (
            val result = client.setChatPhoto(
                chatId = chatId,
                photo = InputChatPhotoStatic(
                    photo = InputFileLocal(storage.absolutePath(path))
                )
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.deleteChatPhotoImpl(
    providerDialogId: String
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    return try {
        when (val result = client.setChatPhoto(chatId = chatId, photo = null)) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.checkChatUsernameImpl(
    providerDialogId: String,
    username: String
): Result<Boolean> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    val cleaned = username.trim().removePrefix("@")
    if (cleaned.isBlank()) return Result.success(false)

    return try {
        when (val result = client.checkChatUsername(chatId, cleaned)) {
            is TdlResult.Success -> Result.success(
                result.result is CheckChatUsernameResultOk
            )

            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

/**
 * Makes a supergroup public under [username] or private when [isPublic] is
 * false. Basic groups have no username and are rejected up front instead of
 * failing somewhere inside TDLib.
 */
internal suspend fun TelegramSession.setChatPublicImpl(
    providerDialogId: String,
    isPublic: Boolean,
    username: String?
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid chat id"))

    val chat = when (val result = client.getChat(chatId)) {
        is TdlResult.Success -> result.result
        is TdlResult.Failure -> return Result.failure(result.toSessionException())
    }

    val supergroup = chat.type as? ChatTypeSupergroup
        ?: return Result.failure(
            com.mrboomdev.scrollix.data.model.SessionException(
                code = com.mrboomdev.scrollix.data.model.SessionErrorCode.InvalidRequest,
                message = "Only channels and supergroups can have a username"
            )
        )

    val cleaned = username.orEmpty().trim().removePrefix("@")

    if (isPublic && cleaned.isBlank()) {
        return Result.failure(
            com.mrboomdev.scrollix.data.model.SessionException(
                code = com.mrboomdev.scrollix.data.model.SessionErrorCode.InvalidRequest,
                message = "A public chat needs a username"
            )
        )
    }

    return try {
        if (isPublic) {
            when (val check = client.checkChatUsername(chatId, cleaned)) {
                is TdlResult.Success -> if (check.result !is CheckChatUsernameResultOk) {
                    return Result.failure(
                        com.mrboomdev.scrollix.data.model.SessionException(
                            code = com.mrboomdev.scrollix.data.model.SessionErrorCode.InvalidRequest,
                            message = "@$cleaned is not available"
                        )
                    )
                }

                is TdlResult.Failure -> return Result.failure(check.toSessionException())
            }
        }

        when (
            val result = client.setSupergroupUsername(
                supergroupId = supergroup.supergroupId,
                username = if (isPublic) cleaned else ""
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.loadChatManageInfoImpl(
    providerDialogId: String
): Result<ChatManageInfo> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(
            com.mrboomdev.scrollix.data.model.SessionException(
                code = com.mrboomdev.scrollix.data.model.SessionErrorCode.InvalidRequest,
                message = "Invalid chat id: $providerDialogId"
            )
        )

    val chat = when (val result = client.getChat(chatId)) {
        is TdlResult.Success -> result.result
        is TdlResult.Failure -> return Result.failure(result.toSessionException())
    }

    val ownUserId = currentUserId

    val roleState = if (ownUserId == null) {
        ChatRoleState(ChatRole.Member)
    } else {
        when (
            val result = client.getChatMember(
                chatId = chatId,
                memberId = MessageSenderUser(ownUserId)
            )
        ) {
            is TdlResult.Success -> result.result.status.toRoleState()
            is TdlResult.Failure -> ChatRoleState(ChatRole.Member)
        }
    }

    var supergroup: Supergroup? = null
    var supergroupFull: SupergroupFullInfo? = null
    var basicGroupFull: BasicGroupFullInfo? = null

    when (val type = chat.type) {
        is ChatTypeSupergroup -> {
            supergroup = when (val result = client.getSupergroup(type.supergroupId)) {
                is TdlResult.Success -> result.result
                is TdlResult.Failure -> null
            }

            supergroupFull = when (
                val result = client.getSupergroupFullInfo(type.supergroupId)
            ) {
                is TdlResult.Success -> result.result
                is TdlResult.Failure -> null
            }
        }

        is ChatTypeBasicGroup -> {
            basicGroupFull = when (
                val result = client.getBasicGroupFullInfo(type.basicGroupId)
            ) {
                is TdlResult.Success -> result.result
                is TdlResult.Failure -> null
            }
        }

        else -> Unit
    }

    val kind = when (val type = chat.type) {
        is ChatTypeSupergroup -> {
            if (type.isChannel) DialogKind.Channel else DialogKind.Group
        }

        is ChatTypeBasicGroup -> DialogKind.Group
        else -> DialogKind.Direct
    }

    val username = supergroup
        ?.usernames
        ?.activeUsernames
        ?.firstOrNull()
        ?.ifBlank { null }

    val inviteLinks = when (val type = chat.type) {
        is ChatTypeSupergroup -> when (
            val result = client.getChatInviteLinks(
                chatId = chatId,
                creatorUserId = 0,
                isRevoked = false,
                offsetDate = 0,
                offsetInviteLink = "",
                limit = 100
            )
        ) {
            is TdlResult.Success -> result.result.inviteLinks.map { it.toInfo() }
            is TdlResult.Failure -> emptyList()
        }

        is ChatTypeBasicGroup -> listOfNotNull(basicGroupFull?.inviteLink?.toInfo())
        else -> emptyList()
    }

    val description = supergroupFull?.description ?: basicGroupFull?.description.orEmpty()
    val memberCount = supergroupFull?.memberCount?.takeIf { it > 0 }
        ?: basicGroupFull?.members?.size

    return Result.success(
        ChatManageInfo(
            chatId = chatId.toString(),
            title = chat.title,
            description = description,
            kind = kind,
            role = roleState.role,
            memberCount = memberCount,
            permissions = roleState.permissions,
            settings = com.mrboomdev.scrollix.data.model.ChatAdminSettings(
                isPublic = !username.isNullOrBlank(),
                username = username,
                slowModeSeconds = supergroupFull?.slowModeDelay ?: 0,
                messageAutoDeleteTime = chat.messageAutoDeleteTime,
                allHistoryAvailable = supergroupFull?.isAllHistoryAvailable ?: true,
                signMessages = supergroup?.signMessages == true,
                discussionChatId = supergroupFull
                    ?.linkedChatId
                    ?.takeIf { it != 0L }
                    ?.toString(),
                joinRequestsEnabled = supergroup?.joinByRequest == true,
                defaultPermissions = chat.permissions.toDefaultPermissions()
            ),
            inviteLinks = inviteLinks,
            pendingJoinRequests = inviteLinks.sumOf { it.pendingJoinRequestCount },
            creatorUserId = basicGroupFull?.creatorUserId?.takeIf { it != 0L },
            isBasicGroup = chat.type is ChatTypeBasicGroup,
            canBeDeletedForAllUsers = chat.canBeDeletedForAllUsers
        )
    )
}
