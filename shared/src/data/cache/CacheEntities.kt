package com.mrboomdev.scrollix.data.cache

import androidx.room3.Entity
import androidx.room3.PrimaryKey

/**
 * One cached dialog with every scalar field in its own column. Nested values
 * live in the child tables below; nothing is stored as a serialized payload.
 */
@Entity(tableName = "cached_dialogs", primaryKeys = ["accountId", "providerDialogId"])
internal data class CachedDialogsEntity(
    val accountId: String,
    val providerDialogId: String,
    val providerId: String,
    val identityProviderId: String,
    val identityRemoteId: String,
    val kind: String,
    val title: String,
    val isVerified: Boolean,
    val hasMainWebApp: Boolean,
    val isForum: Boolean,
    val statusText: String?,
    val phoneNumber: String?,
    val emojiStatusId: Long?,
    val preview: String,
    val draftText: String,
    val lastMessageIsOutgoing: Boolean,
    val lastMessageIsRead: Boolean,
    val timestamp: Long,
    val unreadCount: Int,
    val unreadMentionCount: Int,
    val unreadReactionCount: Int,
    val memberCount: Int?,
    val role: String?,
    val canManageChat: Boolean,
    val isPublic: Boolean,
    val username: String?,
    val slowModeSeconds: Int,
    val messageAutoDeleteTime: Int,
    val pendingJoinRequestCount: Int,
    val canBeDeletedForAllUsers: Boolean,
    val pinnedMessageId: Long?,
    val canSendMessages: Boolean,
    val canPinMessages: Boolean,
    val canDeleteMessages: Boolean,
    val isPinned: Boolean,
    val isMarkedAsUnread: Boolean,
    val isSavedMessages: Boolean,
    val sortOrder: Long,
    val avatarInitials: String?,
    val avatarColorSeed: Int?,
    val avatarUrl: String?,
    val avatarImage: ByteArray?,
    val hasWallpaper: Boolean,
    val wallpaperFileId: Int?,
    val wallpaperFileUniqueId: String?,
    val wallpaperThumbnailFileId: Int?,
    val wallpaperThumbnailUniqueId: String?,
    val wallpaperGradientAngle: Int,
    val wallpaperIsPattern: Boolean,
    val wallpaperIntensity: Int,
    val wallpaperDarkThemeDimming: Int
)

@Entity(tableName = "cached_dialog_folder_ids", primaryKeys = ["accountId", "providerDialogId", "folderId"])
internal data class CachedDialogFolderIdEntity(
    val accountId: String,
    val providerDialogId: String,
    val folderId: Int
)

@Entity(
    tableName = "cached_dialog_folder_positions",
    primaryKeys = ["accountId", "providerDialogId", "folderId"]
)
internal data class CachedDialogFolderPositionEntity(
    val accountId: String,
    val providerDialogId: String,
    val folderId: Int,
    val sortOrder: Long,
    val isPinned: Boolean
)

@Entity(tableName = "cached_dialog_wallpaper_colors", primaryKeys = ["accountId", "providerDialogId", "position"])
internal data class CachedDialogWallpaperColorEntity(
    val accountId: String,
    val providerDialogId: String,
    val position: Int,
    val color: Int
)

/** One cached message with every scalar field in its own column. */
@Entity(tableName = "cached_messages", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedMessagesEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val providerId: String,
    val senderName: String?,
    val senderEmojiStatusId: Long?,
    val senderId: Long,
    val senderAvatarInitials: String?,
    val senderAvatarColorSeed: Int?,
    val senderAvatarUrl: String?,
    val senderAvatarImage: ByteArray?,
    val forwardedFromName: String?,
    val forwardedFromDialogId: String?,
    val forwardedAvatarInitials: String?,
    val forwardedAvatarColorSeed: Int?,
    val forwardedAvatarUrl: String?,
    val forwardedAvatarImage: ByteArray?,
    val text: String,
    val timestamp: Long,
    val editDate: Long,
    val autoDeleteAt: Long,
    val isOutgoing: Boolean,
    val isService: Boolean,
    val mediaAlbumId: Long?,
    val messageThreadId: Long,
    val replyCount: Int,
    val commentsCount: Int?,
    val canOpenComments: Boolean,
    val viewCount: Int,
    val shareCount: Int,
    val canBeDeleted: Boolean,
    val canBeDeletedForEveryone: Boolean,
    val canBeForwarded: Boolean,
    val sendState: String,
    val uploadProgress: Float?,
    val isRead: Boolean
)

@Entity(tableName = "cached_message_ids", primaryKeys = ["accountId", "providerDialogId", "messageId", "position"])
internal data class CachedMessageIdEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val position: Int,
    val value: Long
)

/**
 * One media attachment. [role] tells which slot of the message owns it:
 * `primary`, `album`, `reply`, `pollOption` or `richBlock`; [ownerPosition] is
 * the option or block index for the last two.
 */
@Entity(
    tableName = "cached_message_media",
    primaryKeys = ["accountId", "providerDialogId", "messageId", "role", "ownerPosition", "position"]
)
internal data class CachedMediaEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val role: String,
    val ownerPosition: Int,
    val position: Int,
    val kind: String,
    val previewFileId: Int?,
    val previewUniqueId: String?,
    val fileId: Int?,
    val fileUniqueId: String?,
    val stickerUniqueId: String?,
    val fileName: String?,
    val mimeType: String?,
    val size: Long,
    val width: Int,
    val height: Int,
    val minithumbnail: ByteArray?,
    val durationSeconds: Int,
    val waveform: ByteArray?,
    val stickerFileId: Int?,
    val stickerFormat: String,
    val stickerSetId: Long?,
    val stickerId: Long?,
    val stickerEmoji: String?,
    val needsRepainting: Boolean,
    val lottieUrl: String?,
    val isSpoiler: Boolean
)

@Entity(
    tableName = "cached_media_qualities",
    primaryKeys = ["accountId", "providerDialogId", "messageId", "role", "ownerPosition", "mediaPosition", "position"]
)
internal data class CachedMediaQualityEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val role: String,
    val ownerPosition: Int,
    val mediaPosition: Int,
    val position: Int,
    val width: Int,
    val height: Int,
    val codec: String,
    val fileId: Int?,
    val fileUniqueId: String?,
    val size: Long
)

/** Custom emoji spans, owned by a message, poll, option, checklist or task. */
@Entity(
    tableName = "cached_custom_emojis",
    primaryKeys = ["accountId", "providerDialogId", "messageId", "ownerKind", "ownerPosition", "position"]
)
internal data class CachedCustomEmojiEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val ownerKind: String,
    val ownerPosition: Int,
    val position: Int,
    val start: Int,
    val end: Int,
    val emojiId: Long
)

@Entity(tableName = "cached_text_formats", primaryKeys = ["accountId", "providerDialogId", "messageId", "position"])
internal data class CachedTextFormatEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val position: Int,
    val start: Int,
    val end: Int,
    val bold: Boolean,
    val italic: Boolean,
    val monospace: Boolean,
    val underline: Boolean,
    val strikethrough: Boolean,
    val spoiler: Boolean,
    val block: String?,
    val url: String?
)

@Entity(tableName = "cached_message_polls", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedPollEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val pollId: Long,
    val question: String,
    val totalVoterCount: Int,
    val isClosed: Boolean,
    val isAnonymous: Boolean,
    val allowsMultipleAnswers: Boolean,
    val allowsRevoting: Boolean,
    val canSeeResults: Boolean,
    val isQuiz: Boolean,
    val explanation: String?
)

@Entity(tableName = "cached_poll_options", primaryKeys = ["accountId", "providerDialogId", "messageId", "position"])
internal data class CachedPollOptionEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val position: Int,
    val optionId: String,
    val text: String,
    val voterCount: Int,
    val votePercentage: Int,
    val isChosen: Boolean,
    val isBeingChosen: Boolean
)

@Entity(tableName = "cached_poll_correct_options", primaryKeys = ["accountId", "providerDialogId", "messageId", "position"])
internal data class CachedPollCorrectOptionEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val position: Int,
    val value: Int
)

@Entity(tableName = "cached_checklists", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedChecklistEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val title: String,
    val canMarkTasksAsDone: Boolean,
    val canAddTasks: Boolean
)

@Entity(tableName = "cached_checklist_tasks", primaryKeys = ["accountId", "providerDialogId", "messageId", "position"])
internal data class CachedChecklistTaskEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val position: Int,
    val taskId: Int,
    val text: String,
    val isDone: Boolean,
    val completedById: Long?,
    val completedByName: String?
)

@Entity(tableName = "cached_message_gifts", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedGiftEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val kind: String,
    val title: String,
    val subtitle: String,
    val starCount: Long,
    val isUpgraded: Boolean,
    val isRefunded: Boolean
)

@Entity(tableName = "cached_message_invoices", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedInvoiceEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val title: String,
    val description: String,
    val currency: String,
    val totalAmount: Long,
    val isTest: Boolean
)

@Entity(tableName = "cached_message_scheduling", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedSchedulingEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val kind: String,
    val sendDateMillis: Long?
)

@Entity(tableName = "cached_rich_blocks", primaryKeys = ["accountId", "providerDialogId", "messageId", "position"])
internal data class CachedRichBlockEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val position: Int,
    val type: String,
    val text: String?,
    val style: String?,
    val bullet: String?,
    val caption: String?
)

@Entity(tableName = "cached_rich_spans", primaryKeys = ["accountId", "providerDialogId", "messageId", "blockPosition", "position"])
internal data class CachedRichSpanEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val blockPosition: Int,
    val position: Int,
    val start: Int,
    val end: Int,
    val isBold: Boolean,
    val isItalic: Boolean,
    val isUnderlined: Boolean,
    val isStrikethrough: Boolean,
    val isMonospace: Boolean,
    val isSpoiler: Boolean,
    val url: String?
)

@Entity(tableName = "cached_link_previews", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedLinkPreviewEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val url: String,
    val displayUrl: String,
    val siteName: String,
    val title: String,
    val description: String,
    val showAboveText: Boolean
)

@Entity(tableName = "cached_message_locations", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedLocationEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val latitude: Double,
    val longitude: Double,
    val isLive: Boolean,
    val expiresInSeconds: Int
)

@Entity(tableName = "cached_message_replies", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedReplyEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val replyMessageId: Long,
    val senderName: String?,
    val text: String
)

@Entity(tableName = "cached_message_buttons", primaryKeys = ["accountId", "providerDialogId", "messageId", "row", "position"])
internal data class CachedMessageButtonEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val row: Int,
    val position: Int,
    val text: String,
    val url: String?,
    val webAppUrl: String?,
    val botUserId: Long?,
    val callbackData: String?,
    val copyText: String?,
    val userId: Long?,
    val isDisabled: Boolean
)

@Entity(tableName = "cached_reply_keyboards", primaryKeys = ["accountId", "providerDialogId", "messageId"])
internal data class CachedReplyKeyboardEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val placeholder: String,
    val isPersistent: Boolean,
    val isOneTime: Boolean
)

@Entity(
    tableName = "cached_reply_keyboard_buttons",
    primaryKeys = ["accountId", "providerDialogId", "messageId", "row", "position"]
)
internal data class CachedReplyKeyboardButtonEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val row: Int,
    val position: Int,
    val text: String,
    val kind: String,
    val webAppUrl: String?,
    val botUserId: Long?
)

@Entity(tableName = "cached_message_reactions", primaryKeys = ["accountId", "providerDialogId", "messageId", "position"])
internal data class CachedReactionEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val position: Int,
    val emoji: String,
    val count: Int,
    val isChosen: Boolean,
    val customEmojiId: Long?
)

@Entity(
    tableName = "cached_reaction_ids",
    primaryKeys = ["accountId", "providerDialogId", "messageId", "reactionPosition", "position"]
)
internal data class CachedReactionIdEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val reactionPosition: Int,
    val position: Int,
    val value: Long
)

@Entity(
    tableName = "cached_reaction_avatars",
    primaryKeys = ["accountId", "providerDialogId", "messageId", "reactionPosition", "position"]
)
internal data class CachedReactionAvatarEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val reactionPosition: Int,
    val position: Int,
    val initials: String,
    val colorSeed: Int,
    val image: ByteArray?,
    val url: String?
)

@Entity(
    tableName = "cached_reaction_reactors",
    primaryKeys = ["accountId", "providerDialogId", "messageId", "reactionPosition", "position"]
)
internal data class CachedReactionReactorEntity(
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val reactionPosition: Int,
    val position: Int,
    val reactorId: Long,
    val name: String,
    val initials: String?,
    val colorSeed: Int?,
    val image: ByteArray?,
    val url: String?
)
