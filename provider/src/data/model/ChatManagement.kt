package com.mrboomdev.scrollix.data.model

import androidx.compose.runtime.Stable
import kotlinx.serialization.Serializable

/** What this account is inside a group or channel. */
@Stable
@Serializable
enum class ChatRole {
    Owner,
    Administrator,
    Member,
    Restricted,
    Banned
}

/**
 * Rights of one administrator. Mirrors TDLib's `chatAdministratorRights`, but
 * stays a plain immutable model so the UI and the cache never depend on TDLib
 * types.
 */
@Serializable
data class ChatAdminPermissions(
    val canManageChat: Boolean = false,
    val canChangeInfo: Boolean = false,
    val canPostMessages: Boolean = false,
    val canEditMessages: Boolean = false,
    val canDeleteMessages: Boolean = false,
    val canInviteUsers: Boolean = false,
    val canRestrictMembers: Boolean = false,
    val canPinMessages: Boolean = false,
    val canManageTopics: Boolean = false,
    val canPromoteMembers: Boolean = false,
    val canManageVideoChats: Boolean = false,
    val canPostStories: Boolean = false,
    val canEditStories: Boolean = false,
    val canDeleteStories: Boolean = false,
    val canManageDirectMessages: Boolean = false,
    val canManageTags: Boolean = false,
    val isAnonymous: Boolean = false
) {
    companion object {
        /** Rights an owner always has, regardless of what the server sent. */
        val Owner = ChatAdminPermissions(
            canManageChat = true,
            canChangeInfo = true,
            canPostMessages = true,
            canEditMessages = true,
            canDeleteMessages = true,
            canInviteUsers = true,
            canRestrictMembers = true,
            canPinMessages = true,
            canManageTopics = true,
            canPromoteMembers = true,
            canManageVideoChats = true,
            canPostStories = true,
            canEditStories = true,
            canDeleteStories = true,
            canManageDirectMessages = true,
            canManageTags = true
        )
    }
}

/** What a regular member may do in a group. */
@Serializable
data class ChatDefaultPermissions(
    val canSendBasicMessages: Boolean = true,
    val canSendMedia: Boolean = true,
    val canSendPolls: Boolean = true,
    val canAddLinkPreviews: Boolean = true,
    val canReactToMessages: Boolean = true,
    val canInviteUsers: Boolean = true,
    val canPinMessages: Boolean = true,
    val canChangeInfo: Boolean = true
)

/** One invite link and everything the management screen shows about it. */
@Serializable
data class ChatInviteLinkInfo(
    val url: String,
    val name: String = "",
    val creatorUserId: Long? = null,
    /** Milliseconds since the epoch. */
    val createdAt: Long = 0,
    /** Milliseconds since the epoch; `0` means it never expires. */
    val expireDate: Long = 0,
    /** `0` means unlimited. */
    val memberLimit: Int = 0,
    val memberCount: Int = 0,
    val pendingJoinRequestCount: Int = 0,
    val isPrimary: Boolean = false,
    val isRevoked: Boolean = false,
    val requiresApproval: Boolean = false
)

/** One pending request to join a chat. */
data class ChatJoinRequestInfo(
    val userId: Long,
    val name: String,
    val username: String? = null,
    val avatar: Avatar? = null,
    val date: Long = 0,
    val inviteLink: String? = null
)

/** One entry of the administrators' action log. */
data class ChatEventInfo(
    val id: Long,
    val date: Long,
    val actorName: String,
    val actorAvatar: Avatar? = null,
    /** Human readable action, e.g. `Changed the chat title`. */
    val action: String,
    val description: String? = null
)

/** Editable settings of a group or channel. */
@Serializable
data class ChatAdminSettings(
    val isPublic: Boolean = false,
    val username: String? = null,
    val slowModeSeconds: Int = 0,
    val messageAutoDeleteTime: Int = 0,
    val allHistoryAvailable: Boolean = true,
    val signMessages: Boolean = false,
    val discussionChatId: String? = null,
    val joinRequestsEnabled: Boolean = false,
    val defaultPermissions: ChatDefaultPermissions = ChatDefaultPermissions()
)

/** Everything the management screen needs for one chat. */
data class ChatManageInfo(
    val chatId: String,
    val title: String,
    val description: String,
    val kind: DialogKind,
    val role: ChatRole,
    val memberCount: Int? = null,
    val permissions: ChatAdminPermissions = ChatAdminPermissions(),
    val settings: ChatAdminSettings = ChatAdminSettings(),
    val inviteLinks: List<ChatInviteLinkInfo> = emptyList(),
    val pendingJoinRequests: Int = 0,
    val creatorUserId: Long? = null,
    val isBasicGroup: Boolean = false,
    val canBeDeletedForAllUsers: Boolean = false
)

/** One page of the member list. */
data class ChatMembersPage(
    val members: List<ChatMemberInfo>,
    val totalCount: Int? = null,
    /** Offset for the next page; `null` when the list ended. */
    val nextOffset: Int? = null
)

/** Which part of the member list to load. */
@Serializable
enum class ChatMembersFilter {
    Recent,
    Administrators,
    Banned,
    Restricted
}