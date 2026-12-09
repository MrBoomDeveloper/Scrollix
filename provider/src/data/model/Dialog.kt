package com.mrboomdev.scrollix.data.model

import androidx.compose.runtime.Stable
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Stable
@Serializable
data class DialogIdentity(
    val providerId: String,
    val remoteId: String
)

@Stable
@Serializable
enum class DialogKind(
    val isPeer: Boolean
) {
    Direct(isPeer = true),
    Group(isPeer = false),
    Channel(isPeer = true),
    Bot(isPeer = true),
    Secret(isPeer = true)
}

@Stable
@Serializable
data class ChatWallpaper(
    val fileId: Int? = null,
    /**
     * Durable content id of the wallpaper file. Runtime file ids are only
     * valid for a single run, so cached wallpapers are looked up by this.
     */
    val fileUniqueId: String? = null,
    val thumbnailFileId: Int? = null,
    val thumbnailUniqueId: String? = null,
    val colors: List<Int> = emptyList(),
    val gradientAngle: Int = 0,
    val isPattern: Boolean = false,
    val intensity: Int = 100,
    val darkThemeDimming: Int = 0
)

@Stable
@Serializable
data class DialogFolderPosition(
    val folderId: Int,
    val order: Long,
    val isPinned: Boolean = false
)

@Stable
@Serializable
data class Dialog(
    val providerId: String,
    val accountId: String,
    val providerDialogId: String,
    val identity: DialogIdentity,
    val kind: DialogKind,
    val title: String,
    /** Peer or channel carries the provider's verification mark. */
    val isVerified: Boolean = false,
    /** The bot behind this dialog exposes a main mini app. */
    val hasMainWebApp: Boolean = false,
    /** The chat is displayed as a list of forum topics. */
    val isForum: Boolean = false,
    val statusText: String? = null,
    /** Phone number of a direct chat's peer, when the provider exposes it. */
    val phoneNumber: String? = null,
    /** Transient chat action hint (typing, sending a photo…), cleared by the session. */
    val typingText: String? = null,
    val emojiStatusId: Long? = null,
    val preview: String,
    /** Unsent composer text, empty when the chat has no draft. */
    val draftText: String = "",
    @Transient val previewCustomEmojis: List<CustomEmojiSpan> = emptyList(),
    /** Spoiler/bold ranges of [preview], used to keep spoilers hidden in the list. */
    @Transient val previewFormatting: List<MessageTextFormat> = emptyList(),
    @Transient val lastMessageMedia: MessageMedia? = null,
    /** Author of the last incoming message in a group, for the list preview. */
    @Transient val lastMessageSenderName: String? = null,
    @Transient val lastMessageSenderAvatar: Avatar? = null,
    val lastMessageIsOutgoing: Boolean = false,
    val lastMessageIsRead: Boolean = false,
    val timestamp: Long,
    val unreadCount: Int = 0,
    /**
     * Id of the last incoming message the account read, as the provider knows
     * it. The row after it is the first unread one; the chat opens there
     * instead of at the newest message. Not cached, so it is 0 on an offline
     * start and the unread count alone estimates the boundary.
     */
    @Transient val lastReadInboxMessageId: Long = 0,
    /** Provider-reported unread mentions of this account in the chat. */
    val unreadMentionCount: Int = 0,
    /** Provider-reported unread reactions to this account's messages. */
    val unreadReactionCount: Int = 0,
    /**
     * Unread replies to this account's messages. No provider exposes this as
     * a counter, so the session derives it from live updates and keeps it in
     * memory; an offline start simply has no reply badge.
     */
    @Transient val unreadReplyCount: Int = 0,
    val memberCount: Int? = null,
    /** Role of this account in a group or channel; `null` for direct chats. */
    val role: ChatRole? = null,
    /** Whether this account may open the management screen. */
    val canManageChat: Boolean = false,
    /** Whether this account may change the chat's info and auto-delete timer. */
    @Transient val canChangeInfo: Boolean = false,
    @Transient val canInviteUsers: Boolean = false,
    @Transient val canRestrictMembers: Boolean = false,
    @Transient val canPromoteMembers: Boolean = false,
    @Transient val canManageVideoChats: Boolean = false,
    val isPublic: Boolean = false,
    val username: String? = null,
    val slowModeSeconds: Int = 0,
    val messageAutoDeleteTime: Int = 0,
    val pendingJoinRequestCount: Int = 0,
    /** The server lets the owner delete this chat for everyone. */
    val canBeDeletedForAllUsers: Boolean = false,
    val pinnedMessageId: Long? = null,
    val canSendMessages: Boolean = true,
    /** Whether this account may pin messages in the chat. */
    val canPinMessages: Boolean = true,
    /**
     * Whether this account may delete other people's messages (group and
     * channel moderators). Own messages are always deletable.
     */
    val canDeleteMessages: Boolean = false,
    val isPinned: Boolean = false,
    val isMarkedAsUnread: Boolean = false,
    val isSavedMessages: Boolean = false,
    val order: Long = 0,
    val folderIds: Set<Int> = emptySet(),
    val folderPositions: List<DialogFolderPosition> = emptyList(),
    val wallpaper: ChatWallpaper? = null,
    val avatar: Avatar? = null
)

@Stable
data class AccountDialogEntry(
    val account: AccountRecord,
    val dialog: Dialog,
    val showAccountBadge: Boolean = false
)