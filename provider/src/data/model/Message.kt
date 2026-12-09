package com.mrboomdev.scrollix.data.model

import androidx.compose.runtime.Stable
import kotlinx.serialization.Serializable

@Serializable
enum class MessageMediaKind {
    Photo,
    File,
    Sticker,
    Video,
    VideoNote,
    VoiceNote,
    Audio,
    Animation
}

@Stable
@Serializable
data class CustomEmojiSpan(
    val start: Int,
    val end: Int,
    val emojiId: Long
)

/** Loaded custom emoji bytes together with their recolor metadata. */
data class CustomEmojiAsset(
    val data: ByteArray,
    val needsRepainting: Boolean = false
)

@Serializable
enum class MessageStickerFormat {
    Webp,
    Tgs,
    Webm
}

@Serializable
enum class MessageSendState {
    Sending,
    Sent,
    Failed
}

/** One selectable re-encoded quality of a video. */
@Serializable
data class MessageVideoQuality(
    val width: Int = 0,
    val height: Int = 0,
    val codec: String = "",
    val fileId: Int? = null,
    val fileUniqueId: String? = null,
    val size: Long = 0
) {
    /** Human readable label such as `720p`. */
    val label: String
        get() = if (height > 0) "${height}p" else "${width}×${height}"
}

@Stable
@Serializable
data class MessageMedia(
    val kind: MessageMediaKind,
    val previewFileId: Int? = null,
    /**
     * Durable content id of the preview. Runtime file ids are only valid for
     * one run, so cached messages must load media by these ids instead of
     * trusting a file id that may now point at a completely different file.
     */
    val previewUniqueId: String? = null,
    val fileId: Int? = null,
    val fileUniqueId: String? = null,
    val stickerUniqueId: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val size: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val minithumbnail: ByteArray? = null,
    val durationSeconds: Int = 0,
    val waveform: ByteArray? = null,
    val stickerFileId: Int? = null,
    val stickerFormat: MessageStickerFormat = MessageStickerFormat.Webp,
    val stickerSetId: Long? = null,
    /** The TDLib sticker id, which is also the custom emoji entity id. */
    val stickerId: Long? = null,
    /** The emoji a custom emoji sticker stands for. */
    val stickerEmoji: String? = null,
    /** Whether the sticker should be drawn in the theme's primary color. */
    val needsRepainting: Boolean = false,
    /**
     * Lottie JSON URL of an animated sticker from providers that ship their
     * stickers as Lottie animations (MAX). When set, the sticker is rendered
     * from this animation instead of the static preview image.
     */
    val lottieUrl: String? = null,
    /** Alternative encodings of a video, best last. */
    val videoQualities: List<MessageVideoQuality> = emptyList(),
    /**
     * True when the provider marks the media as a spoiler. The UI blurs it
     * until the reader taps it at least once.
     */
    val isSpoiler: Boolean = false
)

@Stable
data class MessageReactionOption(
    val emoji: String,
    val customEmojiId: Long? = null
) {
    /**
     * The emoji as providers key it. Telegram stores "❤" while the system
     * keyboard writes "❤️" with a variation selector; sending the selector
     * made the reaction invalid, so the heart from the pinned bar silently
     * failed while the same heart from the server list worked.
     */
    val sendableEmoji: String
        get() = emoji.filterNot { character -> character == '\uFE0F' }

    val key: String
        get() = customEmojiId?.let { "custom:$it" } ?: "emoji:$sendableEmoji"
}

/** One account that reacted with a given reaction. */
@Serializable
data class MessageReactionReactor(
    val id: Long,
    /** Display name, empty until the provider knows the account. */
    val name: String = "",
    val avatar: Avatar? = null
)

@Serializable
data class MessageReactionInfo(
    val emoji: String,
    val count: Int,
    /** Telegram's paid Star reaction; it is always shown first on a channel post. */
    val isPaid: Boolean = false,
    val isChosen: Boolean = false,
    val reactorIds: List<Long> = emptyList(),
    val reactorAvatars: List<Avatar> = emptyList(),
    /**
     * The reactors the provider lists for this reaction. Telegram only sends a
     * recent window, so [count] can be larger; see
     * `reactionExtraCount`. Older cached messages decode this as empty.
     */
    val reactors: List<MessageReactionReactor> = emptyList(),
    val customEmojiId: Long? = null
)

/**
 * Media a channel sells for Stars. Until the post is bought Telegram sends only
 * a tiny preview, so the UI can blur it and offer the unlock action.
 */
@Serializable
data class MessagePaidMediaInfo(
    val starCount: Long,
    val caption: String = "",
    val isPurchased: Boolean = false,
    val preview: MessageMedia? = null,
    val media: MessageMedia? = null,
    val showCaptionAboveMedia: Boolean = false
)

@Serializable
data class MessageDraft(
    val text: String = "",
    val customEmojis: List<CustomEmojiSpan> = emptyList(),
    val formatting: List<MessageTextFormat> = emptyList()
)

@Serializable
data class MessageLinkPreview(
    val url: String,
    val displayUrl: String = "",
    val siteName: String = "",
    val title: String = "",
    val description: String = "",
    val showAboveText: Boolean = false
)

/** A point shared in a chat, optionally as an ongoing live location. */
@Serializable
data class MessageLocationInfo(
    val latitude: Double,
    val longitude: Double,
    val isLive: Boolean = false,
    val expiresInSeconds: Int = 0
)

/** Kinds of media that a chat can expose through the shared media tabs. */
enum class SharedMediaKind {
    Photo,
    Video,
    Animation,
    Voice,
    Link,
    File
}

@Serializable
data class MessageReply(
    val messageId: Long,
    val senderName: String? = null,
    /** Author id of the quoted message, when the provider exposes it. */
    val senderId: Long? = null,
    val text: String = "",
    val media: MessageMedia? = null
)

/**
 * A chosen passage of the replied-to message. [position] is the UTF-16 offset
 * of [text] in the original message, which is what the provider stores so the
 * quote can be highlighted for every reader.
 */
@Serializable
data class MessageReplyQuote(
    val text: String,
    val position: Int = 0
)

@Serializable
enum class MessageGiftKind {
    Gift,
    Giveaway,
    GiveawayWinners,
    GiveawayCompleted
}

/** A gift or giveaway message, rendered as a card instead of plain text. */
@Serializable
data class MessageGiftInfo(
    val kind: MessageGiftKind,
    val title: String,
    val subtitle: String = "",
    val starCount: Long = 0,
    val isUpgraded: Boolean = false,
    val isRefunded: Boolean = false
)

/**
 * One forum topic of a chat: a thread with its own title, icon and unread
 * counter. Telegram channels keep comment threads as direct-message topics,
 * while supergroups expose them as forum topics; both map onto this shape.
 */
data class ChatTopic(
    val id: Long,
    val title: String,
    val unreadCount: Int = 0,
    val isClosed: Boolean = false,
    val lastMessageText: String = "",
    val lastMessageTimestamp: Long = 0,
    val iconCustomEmojiId: Long? = null,
    /** The General topic cannot be renamed, closed or pinned. */
    val isGeneral: Boolean = false,
    val isPinned: Boolean = false,
    /** Notifications of this topic are muted on the server. */
    val isMuted: Boolean = false
)

/** A user mentioned by a service message, kept clickable in the chat. */
@Serializable
data class MessageServiceUser(
    val id: Long,
    val name: String
)

/** Extra content of a service message beyond its plain label. */
@Stable
@Serializable
data class MessageServiceInfo(
    val users: List<MessageServiceUser> = emptyList()
)

/** A provider message thread, with the chat that actually holds the replies. */
data class ChatMessageThread(
    val chatId: String,
    val messageThreadId: Long,
    val messages: List<ChatMessage> = emptyList(),
    val replyCount: Int = 0,
    val unreadCount: Int = 0
)

/**
 * One inline keyboard button of a message. A web app button is opened inside
 * the messenger instead of the system browser, so it keeps its init data and
 * can talk back to the app.
 */
@Serializable
data class MessageButton(
    val text: String,
    /** Plain link button (`http` or `tg` URL). */
    val url: String? = null,
    /** URL to pass to the provider's "open web app" call. */
    val webAppUrl: String? = null,
    /** Sender of the message: the bot that owns the web app. */
    val botUserId: Long? = null,
    /** Payload sent to the bot through `pressCallbackButton`. */
    val callbackData: String? = null,
    /** Text copied to the clipboard instead of sending anything. */
    val copyText: String? = null,
    /** Profile the button opens. */
    val userId: Long? = null,
    /** The bot disabled the button; it is shown, but does nothing. */
    val isDisabled: Boolean = false
) {
    /** True when pressing the button needs a provider call. */
    val isCallback: Boolean get() = callbackData != null
}

/** A mini app the provider agreed to launch, with the URL to render. */
data class WebAppLaunch(
    val id: Long,
    val url: String,
    val requireSameOrigin: Boolean = false
)

/** A local attachment waiting in the composer before it is sent. */
data class OutgoingAttachment(
    val path: String,
    /** True for image picker selections, false for document picker selections. */
    val asPhoto: Boolean,
    /** Hides the picture behind a spoiler until the reader taps it. */
    val isSpoiler: Boolean = false
)

/** One task of a checklist message. */
@Serializable
data class MessageChecklistTaskInfo(
    val id: Int,
    val text: String,
    val isDone: Boolean = false,
    /** Account that marked the task done, before its name is resolved. */
    val completedById: Long? = null,
    /** Whoever marked the task done, when the provider names them. */
    val completedByName: String? = null,
    val customEmojis: List<CustomEmojiSpan> = emptyList()
)

/**
 * A checklist message: a titled list whose tasks can be marked done. Whether
 * this account may toggle them is decided by the provider, because Telegram
 * gates it behind message properties and a premium subscription.
 */
@Serializable
data class MessageChecklistInfo(
    val title: String,
    val tasks: List<MessageChecklistTaskInfo> = emptyList(),
    val canMarkTasksAsDone: Boolean = false,
    /** This account may append tasks to the list. */
    val canAddTasks: Boolean = false,
    val customEmojis: List<CustomEmojiSpan> = emptyList()
) {
    /** How many tasks are already completed, for the progress line. */
    val completedCount: Int
        get() = tasks.count { task -> task.isDone }
}

@Serializable
data class MessagePollOptionInfo(
    val id: String,
    val text: String,
    val voterCount: Int = 0,
    val votePercentage: Int = 0,
    val isChosen: Boolean = false,
    val isBeingChosen: Boolean = false,
    val media: MessageMedia? = null,
    val customEmojis: List<CustomEmojiSpan> = emptyList()
)

@Serializable
data class MessagePollInfo(
    val id: Long,
    val question: String,
    val customEmojis: List<CustomEmojiSpan> = emptyList(),
    val options: List<MessagePollOptionInfo> = emptyList(),
    val totalVoterCount: Int = 0,
    val isClosed: Boolean = false,
    val isAnonymous: Boolean = true,
    val allowsMultipleAnswers: Boolean = false,
    /** Whether voters may retract or change their vote. */
    val allowsRevoting: Boolean = true,
    val canSeeResults: Boolean = true,
    val isQuiz: Boolean = false,
    val correctOptionIds: List<Int> = emptyList(),
    val explanation: String? = null
)

@Serializable
enum class MessageRichTextStyle {
    Title,
    Header,
    Subheader,
    Paragraph,
    Preformatted,
    Quote,
    Footer
}

/** Styling of a piece of rich text, with offsets relative to the block text. */
@Serializable
data class RichTextSpan(
    val start: Int,
    val end: Int,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderlined: Boolean = false,
    val isStrikethrough: Boolean = false,
    val isMonospace: Boolean = false,
    val isSpoiler: Boolean = false,
    val url: String? = null
)

@Serializable
sealed interface MessageRichBlock {
    @Serializable
    data class Text(
        val text: String,
        val style: MessageRichTextStyle = MessageRichTextStyle.Paragraph,
        val spans: List<RichTextSpan> = emptyList(),
        val bullet: String? = null
    ) : MessageRichBlock

    @Serializable
    data class Media(
        val media: MessageMedia,
        val caption: String = ""
    ) : MessageRichBlock

    @Serializable
    object Divider : MessageRichBlock
}

data class StickerSetInfo(
    val id: Long,
    val title: String,
    val name: String = "",
    val isInstalled: Boolean = false,
    val stickers: List<MessageMedia> = emptyList(),
    /** Whether this is a sticker or a custom-emoji pack. */
    val kind: StickerPackKind = StickerPackKind.Sticker
)

@Stable
@Serializable
data class ChatMessage(
    val providerId: String,
    val accountId: String,
    val providerDialogId: String,
    val messageId: Long,
    val senderName: String? = null,
    val senderAvatar: Avatar? = null,
    val senderEmojiStatusId: Long? = null,
    val senderId: Long,
    /** Title/name of the chat or user this message was forwarded from. */
    val forwardedFromName: String? = null,
    val forwardedFromAvatar: Avatar? = null,
    /**
     * Provider id of the chat the forward came from, when the provider knows
     * it. The forwarded header opens that dialog; null keeps it plain text.
     */
    val forwardedFromDialogId: String? = null,
    val text: String,
    val timestamp: Long,
    /** When the message was last edited, in millis; 0 while it never was. */
    val editDate: Long = 0,
    /**
     * Absolute time, in millis, when the message deletes itself; 0 when the
     * chat has no auto-delete timer. Providers report the time left, so the
     * deadline is computed once when the message is mapped and stays stable
     * across caching and the countdown's ticking.
     */
    val autoDeleteAt: Long = 0,
    val isOutgoing: Boolean,
    /**
     * True for Telegram service messages (wallpaper changed, gift, pin…).
     * Their text is informational, so it cannot be copied or edited.
     */
    val isService: Boolean = false,
    /** Clickable people named by a service message. Not cached. */
    val serviceInfo: MessageServiceInfo? = null,
    val media: MessageMedia? = null,
    /** Non-zero when this message is one item of a media album. */
    val mediaAlbumId: Long? = null,
    /** All attachments of a grouped album; empty for a single-media message. */
    val mediaItems: List<MessageMedia> = emptyList(),
    /** TDLib message ids merged into this row; empty unless this is an album. */
    val messageIds: List<Long> = emptyList(),
    val poll: MessagePollInfo? = null,
    /** Non-null for a checklist message. */
    val checklist: MessageChecklistInfo? = null,
    /** Non-null for a gift or giveaway message. */
    val gift: MessageGiftInfo? = null,
    /** Non-null when a bot attached an invoice to this message. */
    val invoice: MessageInvoiceInfo? = null,
    val customEmojis: List<CustomEmojiSpan> = emptyList(),
    val formatting: List<MessageTextFormat> = emptyList(),
    /** Non-null while the message waits in the chat's schedule queue. */
    val scheduling: MessageScheduling? = null,
    val richBlocks: List<MessageRichBlock> = emptyList(),
    val linkPreview: MessageLinkPreview? = null,
    val location: MessageLocationInfo? = null,
    val replyTo: MessageReply? = null,
    /** Forum topic id of the message; 0 when it is not in a topic. */
    val messageThreadId: Long = 0,
    /** Number of replies in the message's thread, when the provider knows. */
    val replyCount: Int = 0,
    /**
     * Comments of a channel post, or null when no interaction info was
     * reported. Null is not zero: such a post can still have a thread.
     */
    val commentsCount: Int? = null,
    /** Whether the post has a discussion thread this client can open. */
    val canOpenComments: Boolean = false,
    /** Inline keyboard rows, already filtered to supported button types. */
    val keyboard: List<List<MessageButton>> = emptyList(),
    /**
     * Reply keyboard the bot installed with this message, if any. The composer
     * uses the newest message that has one, so it outlives the message itself.
     */
    val replyKeyboard: MessageReplyKeyboard? = null,
    /** Set when the post's photos or videos are sold for Telegram Stars. */
    val paidMedia: MessagePaidMediaInfo? = null,
    val reactions: List<MessageReactionInfo> = emptyList(),
    val viewCount: Int = 0,
    val shareCount: Int = 0,
    /** Whether this account may delete the message (own or moderated). */
    val canBeDeleted: Boolean = true,
    /** Whether the delete reaches every participant, not only this account. */
    val canBeDeletedForEveryone: Boolean = true,
    val canBeForwarded: Boolean = true,
    val sendState: MessageSendState = MessageSendState.Sent,
    /** Fraction of an outgoing file uploaded so far, null when unknown. */
    val uploadProgress: Float? = null,
    val isRead: Boolean = false
) {
    /** Every attachment in display order, including a single-media message. */
    val allMedia: List<MessageMedia>
        get() = mediaItems.ifEmpty { listOfNotNull(media) }

    /** Every TDLib message id represented by this row, albums included. */
    val allMessageIds: List<Long>
        get() = messageIds.ifEmpty { listOf(messageId) }

    /**
     * Stable identity for list rows. An album keeps the same row id for its
     * whole life, even when an older member loads and changes the base
     * [messageId]. Accounts and providers are part of the id so a combined
     * search list can never produce duplicate keys.
     */
    val rowId: String
        get() = buildString {
            append(accountId)
            append(':')
            append(providerId)
            append(':')

            val albumId = mediaAlbumId
            if (albumId != null) {
                append("album:")
                append(albumId)
            } else {
                append("message:")
                append(messageId)
            }
        }
}