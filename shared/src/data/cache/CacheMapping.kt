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
import com.mrboomdev.scrollix.data.model.MessageSendState
import com.mrboomdev.scrollix.data.model.MessageStickerFormat
import com.mrboomdev.scrollix.data.model.MessageTextBlock
import com.mrboomdev.scrollix.data.model.MessageTextFormat
import com.mrboomdev.scrollix.data.model.MessageVideoQuality
import com.mrboomdev.scrollix.data.model.ReplyKeyboardButton
import com.mrboomdev.scrollix.data.model.ReplyKeyboardButtonKind
import com.mrboomdev.scrollix.data.model.RichTextSpan

/** Roles of the media slots inside one message row. */
internal object CachedMediaRole {
    const val Primary = "primary"
    const val Album = "album"
    const val Reply = "reply"
    const val PollOption = "pollOption"
    const val RichBlock = "richBlock"
}

/** Owners of custom emoji spans; [ownerPosition] is the option/task index. */
internal object CachedEmojiOwner {
    const val Message = "message"
    const val Poll = "poll"
    const val PollOption = "pollOption"
    const val Checklist = "checklist"
    const val ChecklistTask = "checklistTask"
}

internal data class CachedDialogsBundle(
    val dialogs: List<CachedDialogsEntity>,
    val folderIds: List<CachedDialogFolderIdEntity>,
    val folderPositions: List<CachedDialogFolderPositionEntity>,
    val wallpaperColors: List<CachedDialogWallpaperColorEntity>
)

internal data class CachedMessagesBundle(
    val messages: List<CachedMessagesEntity>,
    val messageIds: List<CachedMessageIdEntity>,
    val media: List<CachedMediaEntity>,
    val mediaQualities: List<CachedMediaQualityEntity>,
    val customEmojis: List<CachedCustomEmojiEntity>,
    val textFormats: List<CachedTextFormatEntity>,
    val polls: List<CachedPollEntity>,
    val pollOptions: List<CachedPollOptionEntity>,
    val pollCorrectOptions: List<CachedPollCorrectOptionEntity>,
    val checklists: List<CachedChecklistEntity>,
    val checklistTasks: List<CachedChecklistTaskEntity>,
    val gifts: List<CachedGiftEntity>,
    val invoices: List<CachedInvoiceEntity>,
    val schedulings: List<CachedSchedulingEntity>,
    val richBlocks: List<CachedRichBlockEntity>,
    val richSpans: List<CachedRichSpanEntity>,
    val linkPreviews: List<CachedLinkPreviewEntity>,
    val locations: List<CachedLocationEntity>,
    val replies: List<CachedReplyEntity>,
    val buttons: List<CachedMessageButtonEntity>,
    val replyKeyboards: List<CachedReplyKeyboardEntity>,
    val replyKeyboardButtons: List<CachedReplyKeyboardButtonEntity>,
    val reactions: List<CachedReactionEntity>,
    val reactionIds: List<CachedReactionIdEntity>,
    val reactionAvatars: List<CachedReactionAvatarEntity>,
    val reactionReactors: List<CachedReactionReactorEntity>
)

// ---------------------------------------------------------------- dialogs

internal fun List<Dialog>.toDialogsBundle(): CachedDialogsBundle {
    val dialogs = map { dialog -> dialog.toEntity() }
    val folderIds = flatMap { dialog ->
        dialog.folderIds.map { folderId ->
            CachedDialogFolderIdEntity(dialog.accountId, dialog.providerDialogId, folderId)
        }
    }
    val folderPositions = flatMap { dialog ->
        dialog.folderPositions.map { position ->
            CachedDialogFolderPositionEntity(
                accountId = dialog.accountId,
                providerDialogId = dialog.providerDialogId,
                folderId = position.folderId,
                sortOrder = position.order,
                isPinned = position.isPinned
            )
        }
    }
    val wallpaperColors = flatMap { dialog ->
        dialog.wallpaper?.colors.orEmpty().mapIndexed { position, color ->
            CachedDialogWallpaperColorEntity(
                accountId = dialog.accountId,
                providerDialogId = dialog.providerDialogId,
                position = position,
                color = color
            )
        }
    }

    return CachedDialogsBundle(dialogs, folderIds, folderPositions, wallpaperColors)
}

private fun Dialog.toEntity(): CachedDialogsEntity {
    val wallpaper = wallpaper

    return CachedDialogsEntity(
        accountId = accountId,
        providerDialogId = providerDialogId,
        providerId = providerId,
        identityProviderId = identity.providerId,
        identityRemoteId = identity.remoteId,
        kind = kind.name,
        title = title,
        isVerified = isVerified,
        hasMainWebApp = hasMainWebApp,
        isForum = isForum,
        statusText = statusText,
        phoneNumber = phoneNumber,
        emojiStatusId = emojiStatusId,
        preview = preview,
        draftText = draftText,
        lastMessageIsOutgoing = lastMessageIsOutgoing,
        lastMessageIsRead = lastMessageIsRead,
        timestamp = timestamp,
        unreadCount = unreadCount,
        unreadMentionCount = unreadMentionCount,
        unreadReactionCount = unreadReactionCount,
        memberCount = memberCount,
        role = role?.name,
        canManageChat = canManageChat,
        isPublic = isPublic,
        username = username,
        slowModeSeconds = slowModeSeconds,
        messageAutoDeleteTime = messageAutoDeleteTime,
        pendingJoinRequestCount = pendingJoinRequestCount,
        canBeDeletedForAllUsers = canBeDeletedForAllUsers,
        pinnedMessageId = pinnedMessageId,
        canSendMessages = canSendMessages,
        canPinMessages = canPinMessages,
        canDeleteMessages = canDeleteMessages,
        isPinned = isPinned,
        isMarkedAsUnread = isMarkedAsUnread,
        isSavedMessages = isSavedMessages,
        sortOrder = order,
        avatarInitials = avatar?.initials,
        avatarColorSeed = avatar?.colorSeed,
        avatarUrl = avatar?.url,
        avatarImage = avatar?.image,
        hasWallpaper = wallpaper != null,
        wallpaperFileId = wallpaper?.fileId,
        wallpaperFileUniqueId = wallpaper?.fileUniqueId,
        wallpaperThumbnailFileId = wallpaper?.thumbnailFileId,
        wallpaperThumbnailUniqueId = wallpaper?.thumbnailUniqueId,
        wallpaperGradientAngle = wallpaper?.gradientAngle ?: 0,
        wallpaperIsPattern = wallpaper?.isPattern ?: false,
        wallpaperIntensity = wallpaper?.intensity ?: 100,
        wallpaperDarkThemeDimming = wallpaper?.darkThemeDimming ?: 0
    )
}

internal fun dialogsFromRows(
    rows: List<CachedDialogsEntity>,
    folderIds: List<CachedDialogFolderIdEntity>,
    folderPositions: List<CachedDialogFolderPositionEntity>,
    wallpaperColors: List<CachedDialogWallpaperColorEntity>
): List<Dialog> {
    val foldersById = folderIds.groupBy { row -> row.accountId to row.providerDialogId }
    val positionsById = folderPositions.groupBy { row -> row.accountId to row.providerDialogId }
    val colorsById = wallpaperColors.groupBy { row -> row.accountId to row.providerDialogId }

    return rows.map { row ->
        val key = row.accountId to row.providerDialogId
        val wallpaper = if (row.hasWallpaper) {
            ChatWallpaper(
                fileId = row.wallpaperFileId,
                fileUniqueId = row.wallpaperFileUniqueId,
                thumbnailFileId = row.wallpaperThumbnailFileId,
                thumbnailUniqueId = row.wallpaperThumbnailUniqueId,
                colors = colorsById[key].orEmpty()
                    .sortedBy { entity -> entity.position }
                    .map { entity -> entity.color },
                gradientAngle = row.wallpaperGradientAngle,
                isPattern = row.wallpaperIsPattern,
                intensity = row.wallpaperIntensity,
                darkThemeDimming = row.wallpaperDarkThemeDimming
            )
        } else {
            null
        }

        Dialog(
            providerId = row.providerId,
            accountId = row.accountId,
            providerDialogId = row.providerDialogId,
            identity = DialogIdentity(row.identityProviderId, row.identityRemoteId),
            kind = runCatching { DialogKind.valueOf(row.kind) }.getOrDefault(DialogKind.Direct),
            title = row.title,
            isVerified = row.isVerified,
            hasMainWebApp = row.hasMainWebApp,
            isForum = row.isForum,
            statusText = row.statusText,
            phoneNumber = row.phoneNumber,
            emojiStatusId = row.emojiStatusId,
            preview = row.preview,
            draftText = row.draftText,
            lastMessageIsOutgoing = row.lastMessageIsOutgoing,
            lastMessageIsRead = row.lastMessageIsRead,
            timestamp = row.timestamp,
            unreadCount = row.unreadCount,
            unreadMentionCount = row.unreadMentionCount,
            unreadReactionCount = row.unreadReactionCount,
            memberCount = row.memberCount,
            role = row.role?.let { name -> runCatching { ChatRole.valueOf(name) }.getOrNull() },
            canManageChat = row.canManageChat,
            isPublic = row.isPublic,
            username = row.username,
            slowModeSeconds = row.slowModeSeconds,
            messageAutoDeleteTime = row.messageAutoDeleteTime,
            pendingJoinRequestCount = row.pendingJoinRequestCount,
            canBeDeletedForAllUsers = row.canBeDeletedForAllUsers,
            pinnedMessageId = row.pinnedMessageId,
            canSendMessages = row.canSendMessages,
            canPinMessages = row.canPinMessages,
            canDeleteMessages = row.canDeleteMessages,
            isPinned = row.isPinned,
            isMarkedAsUnread = row.isMarkedAsUnread,
            isSavedMessages = row.isSavedMessages,
            order = row.sortOrder,
            folderIds = foldersById[key].orEmpty().mapTo(mutableSetOf()) { entity -> entity.folderId },
            folderPositions = positionsById[key].orEmpty()
                .map { entity ->
                    DialogFolderPosition(
                        folderId = entity.folderId,
                        order = entity.sortOrder,
                        isPinned = entity.isPinned
                    )
                },
            wallpaper = wallpaper,
            avatar = row.avatarInitials?.let { initials ->
                Avatar(
                    initials = initials,
                    colorSeed = row.avatarColorSeed ?: 0,
                    image = row.avatarImage,
                    url = row.avatarUrl
                )
            }
        )
    }
}

// ---------------------------------------------------------------- messages

internal fun List<ChatMessage>.toMessagesBundle(): CachedMessagesBundle {
    val messages = map { message -> message.toEntity() }
    val messageIds = mutableListOf<CachedMessageIdEntity>()
    val media = mutableListOf<CachedMediaEntity>()
    val qualities = mutableListOf<CachedMediaQualityEntity>()
    val emojis = mutableListOf<CachedCustomEmojiEntity>()
    val formats = mutableListOf<CachedTextFormatEntity>()
    val polls = mutableListOf<CachedPollEntity>()
    val pollOptions = mutableListOf<CachedPollOptionEntity>()
    val correctOptions = mutableListOf<CachedPollCorrectOptionEntity>()
    val checklists = mutableListOf<CachedChecklistEntity>()
    val tasks = mutableListOf<CachedChecklistTaskEntity>()
    val gifts = mutableListOf<CachedGiftEntity>()
    val invoices = mutableListOf<CachedInvoiceEntity>()
    val schedulings = mutableListOf<CachedSchedulingEntity>()
    val blocks = mutableListOf<CachedRichBlockEntity>()
    val spans = mutableListOf<CachedRichSpanEntity>()
    val previews = mutableListOf<CachedLinkPreviewEntity>()
    val locations = mutableListOf<CachedLocationEntity>()
    val replies = mutableListOf<CachedReplyEntity>()
    val buttons = mutableListOf<CachedMessageButtonEntity>()
    val replyKeyboards = mutableListOf<CachedReplyKeyboardEntity>()
    val replyKeyboardButtons = mutableListOf<CachedReplyKeyboardButtonEntity>()
    val reactions = mutableListOf<CachedReactionEntity>()
    val reactionIds = mutableListOf<CachedReactionIdEntity>()
    val reactionAvatars = mutableListOf<CachedReactionAvatarEntity>()
    val reactionReactors = mutableListOf<CachedReactionReactorEntity>()

    this@toMessagesBundle.forEach { message ->
        val keys = CacheKeys(message.accountId, message.providerDialogId, message.messageId)

        fun addMedia(value: MessageMedia, role: String, ownerPosition: Int, position: Int) {
            media += value.toEntity(keys, role, ownerPosition, position)
            qualities += value.qualityEntities(keys, role, ownerPosition, position)
        }

        message.messageIds.forEachIndexed { position, value ->
            messageIds += CachedMessageIdEntity(
                keys.accountId, keys.dialogId, keys.messageId, position, value
            )
        }

        message.media?.let { addMedia(it, CachedMediaRole.Primary, 0, 0) }
        message.mediaItems.forEachIndexed { position, item ->
            addMedia(item, CachedMediaRole.Album, 0, position)
        }

        message.customEmojis.forEachIndexed { position, emoji ->
            emojis += emoji.toEntity(keys, CachedEmojiOwner.Message, 0, position)
        }

        message.formatting.forEachIndexed { position, format ->
            formats += CachedTextFormatEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                position = position,
                start = format.start,
                end = format.end,
                bold = format.bold,
                italic = format.italic,
                monospace = format.monospace,
                underline = format.underline,
                strikethrough = format.strikethrough,
                spoiler = format.spoiler,
                block = format.block?.name,
                url = format.url
            )
        }

        message.poll?.let { poll ->
            polls += CachedPollEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                pollId = poll.id,
                question = poll.question,
                totalVoterCount = poll.totalVoterCount,
                isClosed = poll.isClosed,
                isAnonymous = poll.isAnonymous,
                allowsMultipleAnswers = poll.allowsMultipleAnswers,
                allowsRevoting = poll.allowsRevoting,
                canSeeResults = poll.canSeeResults,
                isQuiz = poll.isQuiz,
                explanation = poll.explanation
            )

            poll.customEmojis.forEachIndexed { position, emoji ->
                emojis += emoji.toEntity(keys, CachedEmojiOwner.Poll, 0, position)
            }

            poll.options.forEachIndexed { optionPosition, option ->
                pollOptions += CachedPollOptionEntity(
                    accountId = keys.accountId,
                    providerDialogId = keys.dialogId,
                    messageId = keys.messageId,
                    position = optionPosition,
                    optionId = option.id,
                    text = option.text,
                    voterCount = option.voterCount,
                    votePercentage = option.votePercentage,
                    isChosen = option.isChosen,
                    isBeingChosen = option.isBeingChosen
                )

                option.media?.let { addMedia(it, CachedMediaRole.PollOption, optionPosition, 0) }

                option.customEmojis.forEachIndexed { position, emoji ->
                    emojis += emoji.toEntity(keys, CachedEmojiOwner.PollOption, optionPosition, position)
                }
            }

            poll.correctOptionIds.forEachIndexed { position, value ->
                correctOptions += CachedPollCorrectOptionEntity(
                    keys.accountId, keys.dialogId, keys.messageId, position, value
                )
            }
        }

        message.checklist?.let { checklist ->
            checklists += CachedChecklistEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                title = checklist.title,
                canMarkTasksAsDone = checklist.canMarkTasksAsDone,
                canAddTasks = checklist.canAddTasks
            )

            checklist.customEmojis.forEachIndexed { position, emoji ->
                emojis += emoji.toEntity(keys, CachedEmojiOwner.Checklist, 0, position)
            }

            checklist.tasks.forEachIndexed { taskPosition, task ->
                tasks += CachedChecklistTaskEntity(
                    accountId = keys.accountId,
                    providerDialogId = keys.dialogId,
                    messageId = keys.messageId,
                    position = taskPosition,
                    taskId = task.id,
                    text = task.text,
                    isDone = task.isDone,
                    completedById = task.completedById,
                    completedByName = task.completedByName
                )

                task.customEmojis.forEachIndexed { position, emoji ->
                    emojis += emoji.toEntity(keys, CachedEmojiOwner.ChecklistTask, taskPosition, position)
                }
            }
        }

        message.gift?.let { gift ->
            gifts += CachedGiftEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                kind = gift.kind.name,
                title = gift.title,
                subtitle = gift.subtitle,
                starCount = gift.starCount,
                isUpgraded = gift.isUpgraded,
                isRefunded = gift.isRefunded
            )
        }

        message.invoice?.let { invoice ->
            invoices += CachedInvoiceEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                title = invoice.title,
                description = invoice.description,
                currency = invoice.currency,
                totalAmount = invoice.totalAmount,
                isTest = invoice.isTest
            )
        }

        when (val scheduling = message.scheduling) {
            is MessageScheduling.At -> schedulings += CachedSchedulingEntity(
                keys.accountId, keys.dialogId, keys.messageId, "at", scheduling.sendDateMillis
            )

            MessageScheduling.WhenOnline -> schedulings += CachedSchedulingEntity(
                keys.accountId, keys.dialogId, keys.messageId, "online", null
            )

            null -> Unit
        }

        message.richBlocks.forEachIndexed { blockPosition, block ->
            when (block) {
                is MessageRichBlock.Text -> {
                    blocks += CachedRichBlockEntity(
                        accountId = keys.accountId,
                        providerDialogId = keys.dialogId,
                        messageId = keys.messageId,
                        position = blockPosition,
                        type = "text",
                        text = block.text,
                        style = block.style.name,
                        bullet = block.bullet,
                        caption = null
                    )

                    block.spans.forEachIndexed { position, span ->
                        spans += CachedRichSpanEntity(
                            accountId = keys.accountId,
                            providerDialogId = keys.dialogId,
                            messageId = keys.messageId,
                            blockPosition = blockPosition,
                            position = position,
                            start = span.start,
                            end = span.end,
                            isBold = span.isBold,
                            isItalic = span.isItalic,
                            isUnderlined = span.isUnderlined,
                            isStrikethrough = span.isStrikethrough,
                            isMonospace = span.isMonospace,
                            isSpoiler = span.isSpoiler,
                            url = span.url
                        )
                    }
                }

                is MessageRichBlock.Media -> {
                    blocks += CachedRichBlockEntity(
                        accountId = keys.accountId,
                        providerDialogId = keys.dialogId,
                        messageId = keys.messageId,
                        position = blockPosition,
                        type = "media",
                        text = null,
                        style = null,
                        bullet = null,
                        caption = block.caption
                    )

                    addMedia(block.media, CachedMediaRole.RichBlock, blockPosition, 0)
                }

                MessageRichBlock.Divider -> blocks += CachedRichBlockEntity(
                    accountId = keys.accountId,
                    providerDialogId = keys.dialogId,
                    messageId = keys.messageId,
                    position = blockPosition,
                    type = "divider",
                    text = null,
                    style = null,
                    bullet = null,
                    caption = null
                )
            }
        }

        message.linkPreview?.let { preview ->
            previews += CachedLinkPreviewEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                url = preview.url,
                displayUrl = preview.displayUrl,
                siteName = preview.siteName,
                title = preview.title,
                description = preview.description,
                showAboveText = preview.showAboveText
            )
        }

        message.location?.let { location ->
            locations += CachedLocationEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                latitude = location.latitude,
                longitude = location.longitude,
                isLive = location.isLive,
                expiresInSeconds = location.expiresInSeconds
            )
        }

        message.replyTo?.let { reply ->
            replies += CachedReplyEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                replyMessageId = reply.messageId,
                senderName = reply.senderName,
                text = reply.text
            )

            reply.media?.let { addMedia(it, CachedMediaRole.Reply, 0, 0) }
        }

        message.keyboard.forEachIndexed { rowIndex, row ->
            row.forEachIndexed { position, button ->
                buttons += CachedMessageButtonEntity(
                    accountId = keys.accountId,
                    providerDialogId = keys.dialogId,
                    messageId = keys.messageId,
                    row = rowIndex,
                    position = position,
                    text = button.text,
                    url = button.url,
                    webAppUrl = button.webAppUrl,
                    botUserId = button.botUserId,
                    callbackData = button.callbackData,
                    copyText = button.copyText,
                    userId = button.userId,
                    isDisabled = button.isDisabled
                )
            }
        }

        message.replyKeyboard?.let { keyboard ->
            replyKeyboards += CachedReplyKeyboardEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                placeholder = keyboard.placeholder,
                isPersistent = keyboard.isPersistent,
                isOneTime = keyboard.isOneTime
            )

            keyboard.rows.forEachIndexed { rowIndex, row ->
                row.forEachIndexed { position, button ->
                    replyKeyboardButtons += CachedReplyKeyboardButtonEntity(
                        accountId = keys.accountId,
                        providerDialogId = keys.dialogId,
                        messageId = keys.messageId,
                        row = rowIndex,
                        position = position,
                        text = button.text,
                        kind = button.kind.name,
                        webAppUrl = button.webAppUrl,
                        botUserId = button.botUserId
                    )
                }
            }
        }

        message.reactions.forEachIndexed { reactionPosition, reaction ->
            reactions += CachedReactionEntity(
                accountId = keys.accountId,
                providerDialogId = keys.dialogId,
                messageId = keys.messageId,
                position = reactionPosition,
                emoji = reaction.emoji,
                count = reaction.count,
                isChosen = reaction.isChosen,
                customEmojiId = reaction.customEmojiId
            )

            reaction.reactorIds.forEachIndexed { position, value ->
                reactionIds += CachedReactionIdEntity(
                    keys.accountId, keys.dialogId, keys.messageId, reactionPosition, position, value
                )
            }

            reaction.reactorAvatars.forEachIndexed { position, avatar ->
                reactionAvatars += CachedReactionAvatarEntity(
                    accountId = keys.accountId,
                    providerDialogId = keys.dialogId,
                    messageId = keys.messageId,
                    reactionPosition = reactionPosition,
                    position = position,
                    initials = avatar.initials,
                    colorSeed = avatar.colorSeed,
                    image = avatar.image,
                    url = avatar.url
                )
            }

            reaction.reactors.forEachIndexed { position, reactor ->
                reactionReactors += CachedReactionReactorEntity(
                    accountId = keys.accountId,
                    providerDialogId = keys.dialogId,
                    messageId = keys.messageId,
                    reactionPosition = reactionPosition,
                    position = position,
                    reactorId = reactor.id,
                    name = reactor.name,
                    initials = reactor.avatar?.initials,
                    colorSeed = reactor.avatar?.colorSeed,
                    image = reactor.avatar?.image,
                    url = reactor.avatar?.url
                )
            }
        }
    }

    return CachedMessagesBundle(
        messages = messages,
        messageIds = messageIds,
        media = media,
        mediaQualities = qualities,
        customEmojis = emojis,
        textFormats = formats,
        polls = polls,
        pollOptions = pollOptions,
        pollCorrectOptions = correctOptions,
        checklists = checklists,
        checklistTasks = tasks,
        gifts = gifts,
        invoices = invoices,
        schedulings = schedulings,
        richBlocks = blocks,
        richSpans = spans,
        linkPreviews = previews,
        locations = locations,
        replies = replies,
        buttons = buttons,
        replyKeyboards = replyKeyboards,
        replyKeyboardButtons = replyKeyboardButtons,
        reactions = reactions,
        reactionIds = reactionIds,
        reactionAvatars = reactionAvatars,
        reactionReactors = reactionReactors
    )
}

private data class CacheKeys(
    val accountId: String,
    val dialogId: String,
    val messageId: Long
)

private fun ChatMessage.toEntity(): CachedMessagesEntity {
    return CachedMessagesEntity(
        accountId = accountId,
        providerDialogId = providerDialogId,
        messageId = messageId,
        providerId = providerId,
        senderName = senderName,
        senderEmojiStatusId = senderEmojiStatusId,
        senderId = senderId,
        senderAvatarInitials = senderAvatar?.initials,
        senderAvatarColorSeed = senderAvatar?.colorSeed,
        senderAvatarUrl = senderAvatar?.url,
        senderAvatarImage = senderAvatar?.image,
        forwardedFromName = forwardedFromName,
        forwardedFromDialogId = forwardedFromDialogId,
        forwardedAvatarInitials = forwardedFromAvatar?.initials,
        forwardedAvatarColorSeed = forwardedFromAvatar?.colorSeed,
        forwardedAvatarUrl = forwardedFromAvatar?.url,
        forwardedAvatarImage = forwardedFromAvatar?.image,
        text = text,
        timestamp = timestamp,
        editDate = editDate,
        autoDeleteAt = autoDeleteAt,
        isOutgoing = isOutgoing,
        isService = isService,
        mediaAlbumId = mediaAlbumId,
        messageThreadId = messageThreadId,
        replyCount = replyCount,
        commentsCount = commentsCount,
        canOpenComments = canOpenComments,
        viewCount = viewCount,
        shareCount = shareCount,
        canBeDeleted = canBeDeleted,
        canBeDeletedForEveryone = canBeDeletedForEveryone,
        canBeForwarded = canBeForwarded,
        sendState = sendState.name,
        uploadProgress = uploadProgress,
        isRead = isRead
    )
}

private fun MessageMedia.toEntity(
    keys: CacheKeys,
    role: String,
    ownerPosition: Int,
    position: Int
): CachedMediaEntity {
    return CachedMediaEntity(
        accountId = keys.accountId,
        providerDialogId = keys.dialogId,
        messageId = keys.messageId,
        role = role,
        ownerPosition = ownerPosition,
        position = position,
        kind = kind.name,
        previewFileId = previewFileId,
        previewUniqueId = previewUniqueId,
        fileId = fileId,
        fileUniqueId = fileUniqueId,
        stickerUniqueId = stickerUniqueId,
        fileName = fileName,
        mimeType = mimeType,
        size = size,
        width = width,
        height = height,
        minithumbnail = minithumbnail,
        durationSeconds = durationSeconds,
        waveform = waveform,
        stickerFileId = stickerFileId,
        stickerFormat = stickerFormat.name,
        stickerSetId = stickerSetId,
        stickerId = stickerId,
        stickerEmoji = stickerEmoji,
        needsRepainting = needsRepainting,
        lottieUrl = lottieUrl,
        isSpoiler = isSpoiler
    )
}

private fun MessageMedia.qualityEntities(
    keys: CacheKeys,
    role: String,
    ownerPosition: Int,
    mediaPosition: Int
): List<CachedMediaQualityEntity> {
    return videoQualities.mapIndexed { position, quality ->
        CachedMediaQualityEntity(
            accountId = keys.accountId,
            providerDialogId = keys.dialogId,
            messageId = keys.messageId,
            role = role,
            ownerPosition = ownerPosition,
            mediaPosition = mediaPosition,
            position = position,
            width = quality.width,
            height = quality.height,
            codec = quality.codec,
            fileId = quality.fileId,
            fileUniqueId = quality.fileUniqueId,
            size = quality.size
        )
    }
}

private fun CustomEmojiSpan.toEntity(
    keys: CacheKeys,
    ownerKind: String,
    ownerPosition: Int,
    position: Int
): CachedCustomEmojiEntity {
    return CachedCustomEmojiEntity(
        accountId = keys.accountId,
        providerDialogId = keys.dialogId,
        messageId = keys.messageId,
        ownerKind = ownerKind,
        ownerPosition = ownerPosition,
        position = position,
        start = start,
        end = end,
        emojiId = emojiId
    )
}

internal fun messagesFromRows(
    rows: List<CachedMessagesEntity>,
    messageIds: List<CachedMessageIdEntity>,
    media: List<CachedMediaEntity>,
    qualities: List<CachedMediaQualityEntity>,
    emojis: List<CachedCustomEmojiEntity>,
    formats: List<CachedTextFormatEntity>,
    polls: List<CachedPollEntity>,
    pollOptions: List<CachedPollOptionEntity>,
    correctOptions: List<CachedPollCorrectOptionEntity>,
    checklists: List<CachedChecklistEntity>,
    tasks: List<CachedChecklistTaskEntity>,
    gifts: List<CachedGiftEntity>,
    invoices: List<CachedInvoiceEntity>,
    schedulings: List<CachedSchedulingEntity>,
    blocks: List<CachedRichBlockEntity>,
    spans: List<CachedRichSpanEntity>,
    previews: List<CachedLinkPreviewEntity>,
    locations: List<CachedLocationEntity>,
    replies: List<CachedReplyEntity>,
    buttons: List<CachedMessageButtonEntity>,
    replyKeyboards: List<CachedReplyKeyboardEntity>,
    replyKeyboardButtons: List<CachedReplyKeyboardButtonEntity>,
    reactions: List<CachedReactionEntity>,
    reactionIds: List<CachedReactionIdEntity>,
    reactionAvatars: List<CachedReactionAvatarEntity>,
    reactionReactors: List<CachedReactionReactorEntity>
): List<ChatMessage> {
    val qualitiesByMedia = qualities.groupBy { row ->
        MediaKey(row.role, row.ownerPosition, row.mediaPosition)
    }
    val mediaByMessage = media.groupBy { row -> row.messageId }
    val idsByMessage = messageIds.groupBy { row -> row.messageId }
    val emojisByMessage = emojis.groupBy { row -> row.messageId }
    val formatsByMessage = formats.groupBy { row -> row.messageId }
    val pollsByMessage = polls.associateBy { row -> row.messageId }
    val pollOptionsByMessage = pollOptions.groupBy { row -> row.messageId }
    val correctOptionsByMessage = correctOptions.groupBy { row -> row.messageId }
    val checklistsByMessage = checklists.associateBy { row -> row.messageId }
    val tasksByMessage = tasks.groupBy { row -> row.messageId }
    val giftsByMessage = gifts.associateBy { row -> row.messageId }
    val invoicesByMessage = invoices.associateBy { row -> row.messageId }
    val schedulingsByMessage = schedulings.associateBy { row -> row.messageId }
    val blocksByMessage = blocks.groupBy { row -> row.messageId }
    val spansByBlock = spans.groupBy { row -> row.messageId to row.blockPosition }
    val previewsByMessage = previews.associateBy { row -> row.messageId }
    val locationsByMessage = locations.associateBy { row -> row.messageId }
    val repliesByMessage = replies.associateBy { row -> row.messageId }
    val buttonsByMessage = buttons.groupBy { row -> row.messageId }
    val replyKeyboardsByMessage = replyKeyboards.associateBy { row -> row.messageId }
    val replyKeyboardButtonsByMessage = replyKeyboardButtons.groupBy { row -> row.messageId }
    val reactionsByMessage = reactions.groupBy { row -> row.messageId }
    val reactionIdsByReaction = reactionIds.groupBy { row -> row.messageId to row.reactionPosition }
    val reactionAvatarsByReaction = reactionAvatars.groupBy { row -> row.messageId to row.reactionPosition }
    val reactionReactorsByReaction = reactionReactors.groupBy { row -> row.messageId to row.reactionPosition }

    return rows.map { row ->
        val messageMedia = mediaByMessage[row.messageId].orEmpty()

        fun mediaAt(role: String, ownerPosition: Int, position: Int): MessageMedia? {
            val entity = messageMedia.firstOrNull { mediaRow ->
                mediaRow.role == role &&
                    mediaRow.ownerPosition == ownerPosition &&
                    mediaRow.position == position
            } ?: return null

            return entity.toMedia(qualitiesByMedia[MediaKey(role, ownerPosition, position)].orEmpty())
        }

        fun emojiList(ownerKind: String, ownerPosition: Int): List<CustomEmojiSpan> {
            return emojisByMessage[row.messageId].orEmpty()
                .filter { emoji ->
                    emoji.ownerKind == ownerKind && emoji.ownerPosition == ownerPosition
                }
                .sortedBy { emoji -> emoji.position }
                .map { emoji -> CustomEmojiSpan(emoji.start, emoji.end, emoji.emojiId) }
        }

        val album = messageMedia
            .filter { mediaRow -> mediaRow.role == CachedMediaRole.Album }
            .sortedBy { mediaRow -> mediaRow.position }
            .map { mediaRow ->
                mediaRow.toMedia(
                    qualitiesByMedia[
                        MediaKey(CachedMediaRole.Album, mediaRow.ownerPosition, mediaRow.position)
                    ].orEmpty()
                )
            }

        val poll = pollsByMessage[row.messageId]?.let { pollRow ->
            MessagePollInfo(
                id = pollRow.pollId,
                question = pollRow.question,
                customEmojis = emojiList(CachedEmojiOwner.Poll, 0),
                options = pollOptionsByMessage[row.messageId].orEmpty()
                    .sortedBy { option -> option.position }
                    .map { option ->
                        MessagePollOptionInfo(
                            id = option.optionId,
                            text = option.text,
                            voterCount = option.voterCount,
                            votePercentage = option.votePercentage,
                            isChosen = option.isChosen,
                            isBeingChosen = option.isBeingChosen,
                            media = mediaAt(CachedMediaRole.PollOption, option.position, 0),
                            customEmojis = emojiList(CachedEmojiOwner.PollOption, option.position)
                        )
                    },
                totalVoterCount = pollRow.totalVoterCount,
                isClosed = pollRow.isClosed,
                isAnonymous = pollRow.isAnonymous,
                allowsMultipleAnswers = pollRow.allowsMultipleAnswers,
                allowsRevoting = pollRow.allowsRevoting,
                canSeeResults = pollRow.canSeeResults,
                isQuiz = pollRow.isQuiz,
                correctOptionIds = correctOptionsByMessage[row.messageId].orEmpty()
                    .sortedBy { option -> option.position }
                    .map { option -> option.value },
                explanation = pollRow.explanation
            )
        }

        val checklist = checklistsByMessage[row.messageId]?.let { checklistRow ->
            MessageChecklistInfo(
                title = checklistRow.title,
                tasks = tasksByMessage[row.messageId].orEmpty()
                    .sortedBy { task -> task.position }
                    .map { task ->
                        MessageChecklistTaskInfo(
                            id = task.taskId,
                            text = task.text,
                            isDone = task.isDone,
                            completedById = task.completedById,
                            completedByName = task.completedByName,
                            customEmojis = emojiList(CachedEmojiOwner.ChecklistTask, task.position)
                        )
                    },
                canMarkTasksAsDone = checklistRow.canMarkTasksAsDone,
                canAddTasks = checklistRow.canAddTasks,
                customEmojis = emojiList(CachedEmojiOwner.Checklist, 0)
            )
        }

        val richBlocks = blocksByMessage[row.messageId].orEmpty()
            .sortedBy { block -> block.position }
            .mapNotNull { block ->
                when (block.type) {
                    "text" -> MessageRichBlock.Text(
                        text = block.text.orEmpty(),
                        style = block.style?.let { name ->
                            runCatching { MessageRichTextStyle.valueOf(name) }
                                .getOrDefault(MessageRichTextStyle.Paragraph)
                        } ?: MessageRichTextStyle.Paragraph,
                        spans = spansByBlock[row.messageId to block.position].orEmpty()
                            .sortedBy { span -> span.position }
                            .map { span ->
                                RichTextSpan(
                                    start = span.start,
                                    end = span.end,
                                    isBold = span.isBold,
                                    isItalic = span.isItalic,
                                    isUnderlined = span.isUnderlined,
                                    isStrikethrough = span.isStrikethrough,
                                    isMonospace = span.isMonospace,
                                    isSpoiler = span.isSpoiler,
                                    url = span.url
                                )
                            },
                        bullet = block.bullet
                    )

                    "media" -> {
                        val blockMedia = mediaAt(CachedMediaRole.RichBlock, block.position, 0)
                            ?: return@mapNotNull null

                        MessageRichBlock.Media(media = blockMedia, caption = block.caption.orEmpty())
                    }

                    "divider" -> MessageRichBlock.Divider
                    else -> null
                }
            }

        val keyboard = buttonsByMessage[row.messageId].orEmpty()
            .groupBy { button -> button.row }
            .toSortedMap()
            .values
            .map { rowButtons ->
                rowButtons.sortedBy { button -> button.position }.map { button ->
                    MessageButton(
                        text = button.text,
                        url = button.url,
                        webAppUrl = button.webAppUrl,
                        botUserId = button.botUserId,
                        callbackData = button.callbackData,
                        copyText = button.copyText,
                        userId = button.userId,
                        isDisabled = button.isDisabled
                    )
                }
            }

        val replyKeyboard = replyKeyboardsByMessage[row.messageId]?.let { keyboardRow ->
            val keyboardRows = replyKeyboardButtonsByMessage[row.messageId].orEmpty()
                .groupBy { button -> button.row }
                .toSortedMap()
                .values
                .map { rowButtons ->
                    rowButtons.sortedBy { button -> button.position }.map { button ->
                        ReplyKeyboardButton(
                            text = button.text,
                            kind = runCatching { ReplyKeyboardButtonKind.valueOf(button.kind) }
                                .getOrDefault(ReplyKeyboardButtonKind.Text),
                            webAppUrl = button.webAppUrl,
                            botUserId = button.botUserId
                        )
                    }
                }

            MessageReplyKeyboard(
                rows = keyboardRows,
                placeholder = keyboardRow.placeholder,
                isPersistent = keyboardRow.isPersistent,
                isOneTime = keyboardRow.isOneTime
            )
        }

        val messageReactions = reactionsByMessage[row.messageId].orEmpty()
            .sortedBy { reaction -> reaction.position }
            .map { reaction ->
                val reactionKey = row.messageId to reaction.position

                MessageReactionInfo(
                    emoji = reaction.emoji,
                    count = reaction.count,
                    isChosen = reaction.isChosen,
                    reactorIds = reactionIdsByReaction[reactionKey].orEmpty()
                        .sortedBy { reactor -> reactor.position }
                        .map { reactor -> reactor.value },
                    reactorAvatars = reactionAvatarsByReaction[reactionKey].orEmpty()
                        .sortedBy { avatar -> avatar.position }
                        .map { avatar ->
                            Avatar(
                                initials = avatar.initials,
                                colorSeed = avatar.colorSeed,
                                image = avatar.image,
                                url = avatar.url
                            )
                        },
                    reactors = reactionReactorsByReaction[reactionKey].orEmpty()
                        .sortedBy { reactor -> reactor.position }
                        .map { reactor ->
                            MessageReactionReactor(
                                id = reactor.reactorId,
                                name = reactor.name,
                                avatar = reactor.initials?.let { initials ->
                                    Avatar(
                                        initials = initials,
                                        colorSeed = reactor.colorSeed ?: 0,
                                        image = reactor.image,
                                        url = reactor.url
                                    )
                                }
                            )
                        },
                    customEmojiId = reaction.customEmojiId
                )
            }

        val reply = repliesByMessage[row.messageId]?.let { replyRow ->
            MessageReply(
                messageId = replyRow.replyMessageId,
                senderName = replyRow.senderName,
                text = replyRow.text,
                media = mediaAt(CachedMediaRole.Reply, 0, 0)
            )
        }

        ChatMessage(
            providerId = row.providerId,
            accountId = row.accountId,
            providerDialogId = row.providerDialogId,
            messageId = row.messageId,
            senderName = row.senderName,
            senderAvatar = row.senderAvatarInitials?.let { initials ->
                Avatar(
                    initials = initials,
                    colorSeed = row.senderAvatarColorSeed ?: 0,
                    image = row.senderAvatarImage,
                    url = row.senderAvatarUrl
                )
            },
            senderEmojiStatusId = row.senderEmojiStatusId,
            senderId = row.senderId,
            forwardedFromName = row.forwardedFromName,
            forwardedFromAvatar = row.forwardedAvatarInitials?.let { initials ->
                Avatar(
                    initials = initials,
                    colorSeed = row.forwardedAvatarColorSeed ?: 0,
                    image = row.forwardedAvatarImage,
                    url = row.forwardedAvatarUrl
                )
            },
            forwardedFromDialogId = row.forwardedFromDialogId,
            text = row.text,
            timestamp = row.timestamp,
            editDate = row.editDate,
            autoDeleteAt = row.autoDeleteAt,
            isOutgoing = row.isOutgoing,
            isService = row.isService,
            media = mediaAt(CachedMediaRole.Primary, 0, 0),
            mediaAlbumId = row.mediaAlbumId,
            mediaItems = album,
            messageIds = idsByMessage[row.messageId].orEmpty()
                .sortedBy { id -> id.position }
                .map { id -> id.value },
            poll = poll,
            checklist = checklist,
            gift = giftsByMessage[row.messageId]?.let { gift ->
                MessageGiftInfo(
                    kind = runCatching { MessageGiftKind.valueOf(gift.kind) }
                        .getOrDefault(MessageGiftKind.Gift),
                    title = gift.title,
                    subtitle = gift.subtitle,
                    starCount = gift.starCount,
                    isUpgraded = gift.isUpgraded,
                    isRefunded = gift.isRefunded
                )
            },
            invoice = invoicesByMessage[row.messageId]?.let { invoice ->
                MessageInvoiceInfo(
                    title = invoice.title,
                    description = invoice.description,
                    currency = invoice.currency,
                    totalAmount = invoice.totalAmount,
                    isTest = invoice.isTest
                )
            },
            customEmojis = emojiList(CachedEmojiOwner.Message, 0),
            formatting = formatsByMessage[row.messageId].orEmpty()
                .sortedBy { format -> format.position }
                .map { format ->
                    MessageTextFormat(
                        start = format.start,
                        end = format.end,
                        bold = format.bold,
                        italic = format.italic,
                        monospace = format.monospace,
                        underline = format.underline,
                        strikethrough = format.strikethrough,
                        spoiler = format.spoiler,
                        block = format.block?.let { name ->
                            runCatching { MessageTextBlock.valueOf(name) }.getOrNull()
                        },
                        url = format.url
                    )
                },
            scheduling = schedulingsByMessage[row.messageId]?.let { scheduling ->
                when (scheduling.kind) {
                    "online" -> MessageScheduling.WhenOnline
                    "at" -> MessageScheduling.At(scheduling.sendDateMillis ?: 0)
                    else -> null
                }
            },
            richBlocks = richBlocks,
            linkPreview = previewsByMessage[row.messageId]?.let { preview ->
                MessageLinkPreview(
                    url = preview.url,
                    displayUrl = preview.displayUrl,
                    siteName = preview.siteName,
                    title = preview.title,
                    description = preview.description,
                    showAboveText = preview.showAboveText
                )
            },
            location = locationsByMessage[row.messageId]?.let { location ->
                MessageLocationInfo(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    isLive = location.isLive,
                    expiresInSeconds = location.expiresInSeconds
                )
            },
            replyTo = reply,
            messageThreadId = row.messageThreadId,
            replyCount = row.replyCount,
            commentsCount = row.commentsCount,
            canOpenComments = row.canOpenComments,
            keyboard = keyboard,
            replyKeyboard = replyKeyboard,
            reactions = messageReactions,
            viewCount = row.viewCount,
            shareCount = row.shareCount,
            canBeDeleted = row.canBeDeleted,
            canBeDeletedForEveryone = row.canBeDeletedForEveryone,
            canBeForwarded = row.canBeForwarded,
            sendState = runCatching { MessageSendState.valueOf(row.sendState) }
                .getOrDefault(MessageSendState.Sent),
            uploadProgress = row.uploadProgress,
            isRead = row.isRead
        )
    }
}

private data class MediaKey(
    val role: String,
    val ownerPosition: Int,
    val position: Int
)

private fun CachedMediaEntity.toMedia(qualities: List<CachedMediaQualityEntity>): MessageMedia {
    return MessageMedia(
        kind = runCatching { MessageMediaKind.valueOf(kind) }.getOrDefault(MessageMediaKind.Photo),
        previewFileId = previewFileId,
        previewUniqueId = previewUniqueId,
        fileId = fileId,
        fileUniqueId = fileUniqueId,
        stickerUniqueId = stickerUniqueId,
        fileName = fileName,
        mimeType = mimeType,
        size = size,
        width = width,
        height = height,
        minithumbnail = minithumbnail,
        durationSeconds = durationSeconds,
        waveform = waveform,
        stickerFileId = stickerFileId,
        stickerFormat = runCatching { MessageStickerFormat.valueOf(stickerFormat) }
            .getOrDefault(MessageStickerFormat.Webp),
        stickerSetId = stickerSetId,
        stickerId = stickerId,
        stickerEmoji = stickerEmoji,
        needsRepainting = needsRepainting,
        lottieUrl = lottieUrl,
        videoQualities = qualities.sortedBy { quality -> quality.position }.map { quality ->
            MessageVideoQuality(
                width = quality.width,
                height = quality.height,
                codec = quality.codec,
                fileId = quality.fileId,
                fileUniqueId = quality.fileUniqueId,
                size = quality.size
            )
        },
        isSpoiler = isSpoiler
    )
}
