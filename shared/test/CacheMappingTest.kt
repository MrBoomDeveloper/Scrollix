package com.mrboomdev.scrollix.data.cache

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.ChatRole
import com.mrboomdev.scrollix.data.model.ChatWallpaper
import com.mrboomdev.scrollix.data.model.CustomEmojiSpan
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogFolderPosition
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.MessageButton
import com.mrboomdev.scrollix.data.model.MessageChecklistInfo
import com.mrboomdev.scrollix.data.model.MessageChecklistTaskInfo
import com.mrboomdev.scrollix.data.model.MessageGiftInfo
import com.mrboomdev.scrollix.data.model.MessageGiftKind
import com.mrboomdev.scrollix.data.model.MessageInvoiceInfo
import com.mrboomdev.scrollix.data.model.MessageLinkPreview
import com.mrboomdev.scrollix.data.model.MessageLocationInfo
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.MessagePollInfo
import com.mrboomdev.scrollix.data.model.MessagePollOptionInfo
import com.mrboomdev.scrollix.data.model.MessageReactionInfo
import com.mrboomdev.scrollix.data.model.MessageReactionReactor
import com.mrboomdev.scrollix.data.model.MessageReply
import com.mrboomdev.scrollix.data.model.MessageReplyKeyboard
import com.mrboomdev.scrollix.data.model.MessageRichBlock
import com.mrboomdev.scrollix.data.model.MessageRichTextStyle
import com.mrboomdev.scrollix.data.model.MessageScheduling
import com.mrboomdev.scrollix.data.model.MessageStickerFormat
import com.mrboomdev.scrollix.data.model.MessageTextBlock
import com.mrboomdev.scrollix.data.model.MessageTextFormat
import com.mrboomdev.scrollix.data.model.MessageVideoQuality
import com.mrboomdev.scrollix.data.model.ReplyKeyboardButton
import com.mrboomdev.scrollix.data.model.ReplyKeyboardButtonKind
import com.mrboomdev.scrollix.data.model.RichTextSpan

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The cache no longer stores model objects, so every field has to survive the
 * trip through its columns and child tables. A missing column or a wrong child
 * key would silently blank a part of the restored chat.
 */
class CacheMappingTest {
    @Test
    fun `a dialog survives the trip through typed rows`() {
        val dialog = Dialog(
            providerId = "telegram",
            accountId = "account",
            providerDialogId = "42",
            identity = DialogIdentity("telegram", "42"),
            kind = DialogKind.Channel,
            title = "Channel",
            isVerified = true,
            hasMainWebApp = true,
            isForum = true,
            statusText = "online",
            phoneNumber = "+100",
            emojiStatusId = 7,
            preview = "preview",
            draftText = "draft",
            lastMessageIsOutgoing = true,
            lastMessageIsRead = true,
            timestamp = 100,
            unreadCount = 3,
            unreadMentionCount = 2,
            unreadReactionCount = 1,
            memberCount = 500,
            role = ChatRole.Administrator,
            canManageChat = true,
            isPublic = true,
            username = "channel",
            slowModeSeconds = 10,
            messageAutoDeleteTime = 60,
            pendingJoinRequestCount = 4,
            canBeDeletedForAllUsers = true,
            pinnedMessageId = 9,
            canSendMessages = false,
            canPinMessages = false,
            canDeleteMessages = true,
            isPinned = true,
            isMarkedAsUnread = true,
            isSavedMessages = true,
            order = 11,
            folderIds = setOf(1, 2),
            folderPositions = listOf(
                DialogFolderPosition(folderId = 1, order = 2, isPinned = true),
                DialogFolderPosition(folderId = 2, order = 1)
            ),
            wallpaper = ChatWallpaper(
                fileId = 4,
                fileUniqueId = "wall",
                thumbnailFileId = 5,
                thumbnailUniqueId = "thumb",
                colors = listOf(1, 2, 3),
                gradientAngle = 45,
                isPattern = true,
                intensity = 80,
                darkThemeDimming = 20
            ),
            avatar = Avatar(initials = "CH", colorSeed = 12, url = "https://example.com/a")
        )

        val bundle = listOf(dialog).toDialogsBundle()
        val restored = dialogsFromRows(
            rows = bundle.dialogs,
            folderIds = bundle.folderIds,
            folderPositions = bundle.folderPositions,
            wallpaperColors = bundle.wallpaperColors
        )

        assertEquals(listOf(dialog), restored)
    }

    @Test
    fun `a message with every nested structure survives the trip through typed rows`() {
        val message = ChatMessage(
            providerId = "telegram",
            accountId = "account",
            providerDialogId = "42",
            messageId = 5,
            senderName = "Alice",
            senderAvatar = Avatar("AL", 1, url = "https://example.com/s"),
            senderEmojiStatusId = 3,
            senderId = 6,
            forwardedFromName = "Bob",
            forwardedFromAvatar = Avatar("BO", 2, url = "https://example.com/f"),
            forwardedFromDialogId = "77",
            text = "hello",
            timestamp = 10,
            editDate = 11,
            autoDeleteAt = 12,
            isOutgoing = true,
            isService = true,
            media = media(MessageMediaKind.Photo, "a"),
            mediaAlbumId = 99,
            mediaItems = listOf(
                media(MessageMediaKind.Video, "b"),
                media(MessageMediaKind.File, "c")
            ),
            messageIds = listOf(5, 6, 7),
            poll = MessagePollInfo(
                id = 8,
                question = "Question",
                customEmojis = listOf(CustomEmojiSpan(0, 1, 100)),
                options = listOf(
                    MessagePollOptionInfo(
                        id = "o1",
                        text = "One",
                        voterCount = 2,
                        votePercentage = 50,
                        isChosen = true,
                        isBeingChosen = true,
                        media = media(MessageMediaKind.Photo, "option"),
                        customEmojis = listOf(CustomEmojiSpan(0, 1, 101))
                    )
                ),
                totalVoterCount = 4,
                isClosed = true,
                isAnonymous = false,
                allowsMultipleAnswers = true,
                allowsRevoting = false,
                canSeeResults = false,
                isQuiz = true,
                correctOptionIds = listOf(1),
                explanation = "Because"
            ),
            checklist = MessageChecklistInfo(
                title = "Todo",
                tasks = listOf(
                    MessageChecklistTaskInfo(
                        id = 1,
                        text = "First",
                        isDone = true,
                        completedById = 6,
                        completedByName = "Alice",
                        customEmojis = listOf(CustomEmojiSpan(0, 1, 102))
                    )
                ),
                canMarkTasksAsDone = true,
                canAddTasks = true,
                customEmojis = listOf(CustomEmojiSpan(0, 1, 103))
            ),
            gift = MessageGiftInfo(
                kind = MessageGiftKind.GiveawayWinners,
                title = "Gift",
                subtitle = "Subtitle",
                starCount = 50,
                isUpgraded = true,
                isRefunded = true
            ),
            invoice = MessageInvoiceInfo(
                title = "Invoice",
                description = "Description",
                currency = "XTR",
                totalAmount = 100,
                isTest = true
            ),
            customEmojis = listOf(CustomEmojiSpan(0, 2, 104)),
            formatting = listOf(
                MessageTextFormat(
                    start = 0,
                    end = 5,
                    bold = true,
                    italic = true,
                    monospace = true,
                    underline = true,
                    strikethrough = true,
                    spoiler = true,
                    block = MessageTextBlock.Code,
                    url = "https://example.com"
                )
            ),
            scheduling = MessageScheduling.At(123),
            richBlocks = listOf(
                MessageRichBlock.Text(
                    text = "title",
                    style = MessageRichTextStyle.Header,
                    spans = listOf(
                        RichTextSpan(
                            start = 0,
                            end = 5,
                            isBold = true,
                            isItalic = true,
                            isUnderlined = true,
                            isStrikethrough = true,
                            isMonospace = true,
                            isSpoiler = true,
                            url = "https://example.com"
                        )
                    ),
                    bullet = "-"
                ),
                MessageRichBlock.Media(media = media(MessageMediaKind.Photo, "rich"), caption = "cap"),
                MessageRichBlock.Divider
            ),
            linkPreview = MessageLinkPreview(
                url = "https://example.com",
                displayUrl = "example.com",
                siteName = "Example",
                title = "Title",
                description = "Description",
                showAboveText = true
            ),
            location = MessageLocationInfo(1.5, 2.5, isLive = true, expiresInSeconds = 30),
            replyTo = MessageReply(
                messageId = 3,
                senderName = "Carol",
                text = "quoted",
                media = media(MessageMediaKind.Sticker, "reply")
            ),
            messageThreadId = 9,
            replyCount = 10,
            commentsCount = 11,
            canOpenComments = true,
            keyboard = listOf(
                listOf(
                    MessageButton(
                        text = "Open",
                        url = "https://example.com",
                        webAppUrl = "https://example.com/app",
                        botUserId = 1,
                        callbackData = "callback",
                        copyText = "copy",
                        userId = 2,
                        isDisabled = true
                    )
                )
            ),
            replyKeyboard = MessageReplyKeyboard(
                rows = listOf(
                    listOf(
                        ReplyKeyboardButton(
                            text = "Where",
                            kind = ReplyKeyboardButtonKind.RequestLocation,
                            webAppUrl = "https://example.com/web",
                            botUserId = 1
                        )
                    )
                ),
                placeholder = "Type",
                isPersistent = true,
                isOneTime = true
            ),
            reactions = listOf(
                MessageReactionInfo(
                    emoji = "👍",
                    count = 3,
                    isChosen = true,
                    reactorIds = listOf(1, 2),
                    reactorAvatars = listOf(Avatar("A", 1), Avatar("B", 2)),
                    reactors = listOf(
                        MessageReactionReactor(1, "Alice", Avatar("A", 1)),
                        MessageReactionReactor(2, "Bob", Avatar("B", 2))
                    ),
                    customEmojiId = 55
                )
            ),
            viewCount = 12,
            shareCount = 13,
            canBeDeleted = false,
            canBeDeletedForEveryone = false,
            canBeForwarded = false,
            sendState = com.mrboomdev.scrollix.data.model.MessageSendState.Sending,
            uploadProgress = 0.5f,
            isRead = true
        )

        val bundle = listOf(message).toMessagesBundle()
        val restored = messagesFromRows(
            rows = bundle.messages,
            messageIds = bundle.messageIds,
            media = bundle.media,
            qualities = bundle.mediaQualities,
            emojis = bundle.customEmojis,
            formats = bundle.textFormats,
            polls = bundle.polls,
            pollOptions = bundle.pollOptions,
            correctOptions = bundle.pollCorrectOptions,
            checklists = bundle.checklists,
            tasks = bundle.checklistTasks,
            gifts = bundle.gifts,
            invoices = bundle.invoices,
            schedulings = bundle.schedulings,
            blocks = bundle.richBlocks,
            spans = bundle.richSpans,
            previews = bundle.linkPreviews,
            locations = bundle.locations,
            replies = bundle.replies,
            buttons = bundle.buttons,
            replyKeyboards = bundle.replyKeyboards,
            replyKeyboardButtons = bundle.replyKeyboardButtons,
            reactions = bundle.reactions,
            reactionIds = bundle.reactionIds,
            reactionAvatars = bundle.reactionAvatars,
            reactionReactors = bundle.reactionReactors
        )

        assertEquals(listOf(message), restored)
    }

    private fun media(kind: MessageMediaKind, suffix: String): MessageMedia {
        return MessageMedia(
            kind = kind,
            previewFileId = 1,
            previewUniqueId = "preview-$suffix",
            fileId = 2,
            fileUniqueId = "file-$suffix",
            stickerUniqueId = "sticker-$suffix",
            fileName = "file-$suffix.jpg",
            mimeType = "image/jpeg",
            size = 100,
            width = 200,
            height = 100,
            durationSeconds = 5,
            stickerFileId = 3,
            stickerFormat = MessageStickerFormat.Tgs,
            stickerSetId = 4,
            stickerId = 5,
            stickerEmoji = "😀",
            needsRepainting = true,
            lottieUrl = "https://example.com/sticker.json",
            videoQualities = listOf(
                MessageVideoQuality(1280, 720, "h264", 6, "quality-$suffix", 1000)
            ),
            isSpoiler = true
        )
    }
}
