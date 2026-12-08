package com.mrboomdev.scrollix.features.dialog.message

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrboomdev.scrollix.data.model.*
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.features.dialog.MediaBubbleMaxSize
import com.mrboomdev.scrollix.features.dialog.media.LocationMessageCard
import com.mrboomdev.scrollix.features.dialog.messageTranslationToShow
import com.mrboomdev.scrollix.features.home.EmojiStatusIcon
import com.mrboomdev.scrollix.onSecondaryClick
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.currentAdaptiveLayoutInfo

enum class MessageBubbleConnection {
    NONE,
    BOTH,
    TOP,
    BOTTOM
}

/**
 * True when a caption-less media message is drawn bare, without a bubble:
 * Telegram shows a photo, a video, a GIF or a sticker on its own and puts the
 * time into a badge over the artwork. A document keeps its bubble - Telegram's
 * file message is a bubble with a document row inside it - so it is not part
 * of this set. A forward keeps its header and a reply keeps its quote, so both
 * still need the bubble; a reply to a sticker or a video note leaves the media
 * bare because its quote is drawn next to it.
 */
internal fun ChatMessage.hasFrameFreeMedia(): Boolean {
    val media = allMedia
    val standalone = media.isNotEmpty() && media.all { item ->
        when (item.kind) {
            MessageMediaKind.Photo,
            MessageMediaKind.Video,
            MessageMediaKind.Animation,
            MessageMediaKind.VideoNote,
            MessageMediaKind.Sticker -> true

            else -> false
        }
    }

    // A blank origin is a provider placeholder, not a header, so it must not
    // bring back the frame around a bare photo. A real forward keeps its
    // header, but the artwork itself is still drawn without a card: the
    // header floats above it on the wallpaper, like Telegram's forwarded media.
    if (!standalone || text.isNotBlank()) {
        return false
    }

    return replyTo == null ||
        media.first().kind == MessageMediaKind.Sticker ||
        media.first().kind == MessageMediaKind.VideoNote
}

@OptIn(ExperimentalFlexBoxApi::class)
@Composable
fun MessageBubble(
    modifier: Modifier = Modifier,
    dialogKind: DialogKind,
    /** Saved Messages shows the author's avatar on every incoming row. */
    isSavedMessages: Boolean = false,
    connection: MessageBubbleConnection,
    message: ChatMessage,
    mediaContent: (@Composable () -> Unit)? = null,
    richMedia: (@Composable (MessageMedia) -> Unit)? = null,
    customEmojiData: Map<Long, ByteArray> = emptyMap(),
    customEmojiAdaptive: Set<Long> = emptySet(),
    session: AccountSession? = null,
    reply: MessageReply? = null,
    replyThumbnail: (@Composable () -> Unit)? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    isPinned: Boolean = false,
    onOpenStickerSet: ((Long) -> Unit)? = null,
    onOpenWebApp: ((MessageButton) -> Unit)? = null,
    /** Callback, copy and profile buttons of a bot's inline keyboard. */
    onBotButton: ((MessageButton) -> Unit)? = null,
    /** Opens the payment sheet of a bot invoice. */
    onOpenInvoice: (() -> Unit)? = null,
    onDoubleTap: (() -> Unit)? = null,
    /** On compact layouts a single tap opens the message menu. */
    openMenuOnSingleTap: Boolean = false,
    /** Opens the full-screen context overlay for this message, at its bounds. */
    onOpenActionMenu: ((ChatMessage, Rect) -> Unit)? = null,
    onOpenSender: (() -> Unit)? = null,
    /** Opens the chat a forwarded message came from; null leaves it plain. */
    onOpenForwardedSource: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onToggleSelection: (() -> Unit)? = null,
    onReply: (() -> Unit)? = null,
    /** Opens the message's reply thread; null when it has no thread. */
    onOpenThread: (() -> Unit)? = null,
    onForward: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    /** Copies a shareable link to the message; null when the provider has none. */
    onCopyLink: (() -> Unit)? = null,
    /** Opens the text in a selectable block; null for non-text messages. */
    onSelectText: (() -> Unit)? = null,
    /** Opens the metadata sheet (timestamps, media, permalink). */
    onShowDetails: (() -> Unit)? = null,
    onPin: (() -> Unit)? = null,
    onReaction: ((MessageReactionOption) -> Unit)? = null,
    /** Opens the reactor list of a reaction; null when the menu has no room. */
    onShowReactions: ((MessageReactionInfo) -> Unit)? = null,
    onSelect: (() -> Unit)? = null,
    onCancelSend: (() -> Unit)? = null,
    /** Retries a queued message that the provider permanently rejected. */
    onRetrySend: (() -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    onHashtagClick: ((String) -> Unit)? = null,
    onReplyClick: ((Long) -> Unit)? = null,
    /** Translation of [message]'s text, when one has been requested. */
    translatedText: String? = null,
    /** True while the bubble shows the original text instead of [translatedText]. */
    isTranslationHidden: Boolean = false,
    isTranslating: Boolean = false,
    /** Requests a translation or switches between the original and translated text. */
    onTranslate: (() -> Unit)? = null,
    /** Query of the active in-chat search, marked inside the message text. */
    highlightQuery: String? = null
) {
    val layoutInfo = currentAdaptiveLayoutInfo()
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current

    /** Where this bubble sits in the window when its context overlay opens. */
    var bubbleBounds by remember(message.messageId) { mutableStateOf(Rect.Zero) }

    // A media-only bubble gets its width from the artwork. The footer below
    // it must use that same width: filling the row's constraints made a
    // narrow sticker grow a wide footer, which is what pushed reactions and
    // the time outside its edges.
    var artworkWidthPx by remember(message.messageId) { mutableIntStateOf(0) }
    val density = LocalDensity.current

    /** Origin of this row, so a press beside the bubble can be placed. */
    var rowOrigin by remember(message.messageId) { mutableStateOf(Offset.Zero) }

    // Mention avatars are resolved live through the session: cached message
    // avatars are bytes from the cache and would go stale.
    var mentionAvatars by remember(message.messageId) {
        mutableStateOf<Map<String, Avatar>>(emptyMap())
    }

    LaunchedEffect(session, message.messageId, message.text) {
        mentionAvatars = if (session == null || '@' !in message.text) {
            emptyMap()
        } else {
            session.loadMentionAvatars(message.text)
        }
    }

    val onPhoneClick: (String) -> Unit = { raw ->
        val number = raw.filter { character -> character.isDigit() || character == '+' }

        // Desktop systems may have no dialer registered for tel: links,
        // in that case at least make the number easy to copy.
        runCatching {
            uriHandler.openUri("tel:$number")
        }.onFailure {
            clipboard.setText(AnnotatedString(number))
        }
    }
    
    val primaryMedia = message.allMedia.firstOrNull()
    val isSending = message.sendState == MessageSendState.Sending
    val isMediaOnly = message.hasFrameFreeMedia()

    // Links are tinted in both directions; outgoing text is already colored by
    // the bubble, so its links simply inherit `onPrimary`.
    val linkColor = if (message.isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.primary
    }


    // The menu opens under the press instead of at the corner of the bubble.
    BoxWithConstraints(modifier = modifier) {
        // Telegram keeps every message, media included, inside about three
        // quarters of the chat width instead of letting a photo span the list.
        val maxBubbleWidth = maxWidth * 0.75f

        // A media bubble may not grow past the media itself: the caption then
        // wraps inside the picture's width instead of widening the bubble and
        // leaving the artwork with an empty strip on one side. 24dp is the
        // bubble's horizontal padding.
        val bubbleMaxWidth = if (mediaContent != null) {
            minOf(maxBubbleWidth, MediaBubbleMaxSize + 24.dp)
        } else {
            maxBubbleWidth
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    rowOrigin = coordinates.localToWindow(Offset.Zero)
                }
                // A tap on the empty part of this row opens the same menu as
                // the bubble: the bubble consumes presses on itself, so only
                // the space beside it reaches this detector.
                .pointerInput(message.messageId, isSelectionMode) {
                    detectTapGestures(
                        onTap = {
                            if (isSelectionMode) {
                                onToggleSelection?.invoke()
                            } else {
                                onOpenActionMenu?.invoke(message, bubbleBounds)
                            }
                        }
                    )
                }
                .pointerInput(message.messageId, isSelectionMode) {
                    awaitEachGesture {
                        val event = awaitPointerEvent()
                        val press = event.changes
                            .firstOrNull { change -> change.changedToDownIgnoreConsumed() }
                            ?: return@awaitEachGesture

                        if (!event.buttons.isSecondaryPressed) return@awaitEachGesture

                        // The bubble handles a secondary click without
                        // consuming it, so the press is placed against the
                        // bubble: what is left is the empty part of the row.
                        if (rowOrigin + press.position in bubbleBounds) {
                            return@awaitEachGesture
                        }

                        press.consume()

                        if (!isSelectionMode) {
                            onOpenActionMenu?.invoke(message, bubbleBounds)
                        }
                    }
                },
            // The alignment of the row itself places an outgoing bubble. A
            // weighted spacer used to do it, and whenever the row was measured
            // with a loose width that spacer collapsed and an outgoing sticker
            // or photo slid left, as if it had been sent by the other side.
            horizontalArrangement = Arrangement.spacedBy(
                8.dp,
                if (message.isOutgoing) Alignment.End else Alignment.Start
            ),
            verticalAlignment = Alignment.Bottom
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelection?.invoke() }
                )
            }

            if (
                !message.isOutgoing &&
                (!dialogKind.isPeer || isSavedMessages)
            ) {
                AvatarImage(
                    modifier = Modifier
                        .align(Alignment.Bottom)
                        .then(
                            if (onOpenSender != null) {
                                Modifier.clickable(onClick = onOpenSender)
                            } else {
                                Modifier
                            }
                        ).size(40.dp),
                    // In Saved Messages the sender is the owner, so the row
                    // still belongs to the forward source: the avatar must be
                    // the author's, never the reader's own picture.
                    avatar = run {
                        val savedAuthor = message.forwardedFromName
                            ?.takeIf { isSavedMessages && it.isNotBlank() }

                        when {
                            savedAuthor != null -> message.forwardedFromAvatar
                                ?: Avatar.fromName(savedAuthor)

                            else -> message.senderAvatar
                                ?: Avatar.fromName(message.senderName ?: "Group member")
                        }
                    }
                )
            }

            Box(
                modifier = Modifier
                    .widthIn(max = bubbleMaxWidth)
                    .onGloballyPositioned { coordinates ->
                        bubbleBounds = coordinates.boundsInWindow()
                    }
            ) {
                val connectedCornerRadius = 4.dp
                // Media messages use the tighter media radius of Telegram;
                // text bubbles keep the roomier one.
                val cornerRadius = if (primaryMedia != null) 16.dp else 24.dp
                
                Surface(
                    modifier = Modifier
                        .combinedClickable(
                            indication = null,
                            interactionSource = null,
                            onClick = {
                                when {
                                    isSelectionMode -> onToggleSelection?.invoke()
                                    openMenuOnSingleTap ->
                                        onOpenActionMenu?.invoke(message, bubbleBounds)
                                }
                            },
                            onLongClick = {
                                if (isSelectionMode) {
                                    onToggleSelection?.invoke()
                                } else {
                                    onOpenActionMenu?.invoke(message, bubbleBounds)
                                }
                            },
                            onDoubleClick = {
                                if (!isSelectionMode) {
                                    onDoubleTap?.invoke()
                                }
                            }
                        )
                        .onSecondaryClick {
                            if (!isSelectionMode) {
                                onOpenActionMenu?.invoke(message, bubbleBounds)
                            }
                        },

                    shape = when (connection) {
                        MessageBubbleConnection.NONE -> RoundedCornerShape(cornerRadius)

                        MessageBubbleConnection.BOTTOM -> RoundedCornerShape(
                            topStart = if (message.isOutgoing) cornerRadius else connectedCornerRadius,
                            topEnd = if (message.isOutgoing) connectedCornerRadius else cornerRadius,
                            bottomEnd = cornerRadius,
                            bottomStart = cornerRadius
                        )

                        MessageBubbleConnection.TOP -> RoundedCornerShape(
                            topStart = cornerRadius,
                            topEnd = cornerRadius,
                            bottomEnd = if (message.isOutgoing) connectedCornerRadius else cornerRadius,
                            bottomStart = if (message.isOutgoing) cornerRadius else connectedCornerRadius
                        )

                        MessageBubbleConnection.BOTH -> RoundedCornerShape(
                            topStart = if (message.isOutgoing) cornerRadius else connectedCornerRadius,
                            topEnd = if (message.isOutgoing) connectedCornerRadius else cornerRadius,
                            bottomEnd = if (message.isOutgoing) connectedCornerRadius else cornerRadius,
                            bottomStart = if (message.isOutgoing) cornerRadius else connectedCornerRadius
                        )
                    },

                    color = when {
                        isSelected -> MaterialTheme.colorScheme.secondaryContainer
                        isMediaOnly -> Color.Transparent
                        message.isOutgoing -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.surfaceContainer
                    }
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if(isMediaOnly && message.isOutgoing) {
                            reply?.let { data ->
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.TopEnd
                                ) {
                                    CompositionLocalProvider(
                                        LocalContentColor provides MaterialTheme.colorScheme.onPrimary
                                    ) {
                                        ReplyQuote(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.primary),
                                            reply = data,
                                            thumbnail = replyThumbnail,
                                            isOutgoing = true,
                                            onClick = onReplyClick?.let { click ->
                                                { click(data.messageId) }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        Column(
                            modifier = Modifier
                                .padding(
                                    if (isMediaOnly) {
                                        PaddingValues(0.dp)
                                    } else {
                                        PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                    }
                                )
                                // A media album asks for the bubble width while it
                                // measures and cannot answer intrinsic queries, so
                                // an intrinsic width here crashed the chat. Media
                                // bubbles fill the bubble width anyway, and so does
                                // a rich post that embeds attachments: an intrinsic
                                // width shrank its photo to a thumbnail.
                                .then(
                                    if (
                                        mediaContent == null &&
                                        message.richBlocks.none { block ->
                                            block is MessageRichBlock.Media
                                        }
                                    ) {
                                        Modifier.width(IntrinsicSize.Max)
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            var isSenderNameShown = false

                            message.forwardedFromName
                                ?.takeIf { it.isNotBlank() }
                                ?.let { name ->
                                    isSenderNameShown = true

                                    // Bare media has a transparent bubble, so
                                    // the plate keeps a surface of its own:
                                    // plain text on the wallpaper is
                                    // unreadable and looks like an artifact.
                                    val onArtwork = isMediaOnly
                                    val labelColor = if (message.isOutgoing && !onArtwork) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    }
                                    val nameColor = if (message.isOutgoing && !onArtwork) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }

                                    Row(
                                        modifier = Modifier
                                            // The plate spans the bubble
                                            // above the artwork and hugs the
                                            // side the message is aligned
                                            // to, instead of squeezing the
                                            // picture beside it.
                                            .align(
                                                if (message.isOutgoing) {
                                                    Alignment.End
                                                } else {
                                                    Alignment.Start
                                                }
                                            )
                                            .clip(RoundedCornerShape(10.dp))
                                            .then(
                                                if (onArtwork) {
                                                    Modifier.background(
                                                        MaterialTheme.colorScheme.surfaceContainer
                                                            .copy(alpha = 0.78f)
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .then(
                                                if (onOpenForwardedSource != null) {
                                                    Modifier.clickable(
                                                        onClick = onOpenForwardedSource
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .padding(
                                                horizontal = if (onArtwork) 6.dp else 0.dp,
                                                vertical = if (onArtwork) 4.dp else 0.dp
                                            )
                                            .padding(
                                                end = 4.dp,
                                                top = if (onArtwork) 6.dp else 0.dp
                                            ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        AvatarImage(
											modifier = Modifier.size(20.dp),
                                            avatar = message.forwardedFromAvatar ?: Avatar.fromName(name)
                                        )

                                        Text(
                                            style = MaterialTheme.typography.bodySmall,
                                            color = labelColor,
                                            text = "Forwarded from"
                                        )

                                        Text(
                                            modifier = Modifier.weight(1f, fill = false),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = nameColor,
                                            text = name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Spacer(Modifier.height(4.dp))
                                }

                            message.senderName?.also { name ->
                                if (message.isOutgoing || dialogKind.isPeer || isMediaOnly) return@also
                                isSenderNameShown = true

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        modifier = if (onOpenSender != null) {
                                            Modifier.clickable(onClick = onOpenSender)
                                        } else {
                                            Modifier
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        text = name
                                    )

                                    message.senderEmojiStatusId?.let { emojiId ->
                                        EmojiStatusIcon(
                                            emojiId = emojiId,
                                            session = session,
                                            size = 14.dp
                                        )
                                    }
                                }
                            }

                            if(!isMediaOnly) {
                                reply?.let { data ->
                                    if(isSenderNameShown) {
                                        Spacer(Modifier.height(4.dp))
                                    }

                                    ReplyQuote(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 4.dp),
                                        reply = data,
                                        thumbnail = replyThumbnail,
                                        isOutgoing = message.isOutgoing,
                                        onClick = onReplyClick?.let { click ->
                                            { click(data.messageId) }
                                        }
                                    )
                                }
                            }

                            if (isMediaOnly && mediaContent != null) {
                                // Reactions never sit on top of the artwork: as
                                // soon as the message has any, the whole footer
                                // (chips and time) moves under it, so nothing
                                // covers the picture and an incoming message
                                // keeps its chips on the leading edge.
                                val footerBelowArtwork = message.reactions.isNotEmpty()

                                Column(
                                    // The bubble shrinks to the artwork; a
                                    // stretched bubble used to pull the footer
                                    // and the reactions away from a sticker.
                                    horizontalAlignment = if (message.isOutgoing) {
                                        Alignment.End
                                    } else {
                                        Alignment.Start
                                    }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .mediaActionMenu(
                                                onOpenActionMenu?.let { open ->
                                                    { open(message, bubbleBounds) }
                                                }
                                            )
                                            .onSizeChanged { size ->
                                                artworkWidthPx = size.width
                                            }
                                    ) {
                                        mediaContent()

                                        // Telegram draws the time on the
                                        // artwork itself, stickers included,
                                        // so the badge carries only the time.
                                        if (!footerBelowArtwork) {
                                            MessageFooter(
                                                message = message,
                                                onMedia = true,
                                                showReactions = false,
                                                isChannel = dialogKind == DialogKind.Channel,
                                                customEmojiData = customEmojiData,
                                                customEmojiAdaptive = customEmojiAdaptive,
                                                session = session,
                                                onReaction = onReaction,
                                                onShowReactions = onShowReactions,
                                                onRetrySend = onRetrySend,
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(4.dp)
                                            )
                                        }
                                    }

                                    // The comment action belongs above the
                                    // reaction footer. For media Telegram draws
                                    // that footer itself, so the action cannot
                                    // come from the shared extras block.
                                    ChannelCommentsAction(
                                        message = message,
                                        dialogKind = dialogKind,
                                        onOpenThread = onOpenThread
                                    )

                                    if (footerBelowArtwork) {
                                        // Chips first, then the time, flush
                                        // with the artwork's leading edge for
                                        // an incoming message.
                                        MessageFooter(
                                            message = message,
                                            onMedia = true,
                                            showReactions = true,
                                            isChannel = dialogKind == DialogKind.Channel,
                                            customEmojiData = customEmojiData,
                                            customEmojiAdaptive = customEmojiAdaptive,
                                            session = session,
                                            onReaction = onReaction,
                                            onShowReactions = onShowReactions,
                                            onRetrySend = onRetrySend,
                                            modifier = Modifier
                                                .width(
                                                    with(density) {
                                                        artworkWidthPx.toDp()
                                                    }
                                                )
                                                .padding(top = 4.dp)
                                        )
                                    }
                                }
                            } else {
                                if(mediaContent != null && isSenderNameShown) {
                                    Spacer(Modifier.height(4.dp))
                                }

                                Box(
                                    modifier = Modifier
                                        .align(
                                            if (message.isOutgoing) {
                                                Alignment.End
                                            } else {
                                                Alignment.Start
                                            }
                                        )
                                        .mediaActionMenu(
                                            onOpenActionMenu?.let { open ->
                                                { open(message, bubbleBounds) }
                                            }
                                        )
                                ) {
                                    mediaContent?.invoke()
                                }

                                if(mediaContent != null) {
                                    Spacer(Modifier.height(8.dp))
                                }
                            }

                            message.location?.let { location ->
                                LocationMessageCard(
                                    modifier = Modifier.padding(bottom = 4.dp),
                                    location = location,
                                    isOutgoing = message.isOutgoing
                                )
                            }

                            message.gift?.let { gift ->
                                MessageGiftCard(
                                    modifier = Modifier.padding(bottom = 4.dp),
                                    gift = gift,
                                    isOutgoing = message.isOutgoing
                                )
                            }

                            message.linkPreview?.takeIf { it.showAboveText }?.let { preview ->
                                LinkPreviewCard(
                                    preview = preview,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                    isOutgoing = message.isOutgoing
                                )
                            }

                            val shownTranslation = messageTranslationToShow(
                                translation = translatedText,
                                isTranslationHidden = isTranslationHidden
                            )

                            // A plain text bubble keeps the time on the last
                            // line instead of spending a whole row below it,
                            // the same way the newer bubble does. Rich blocks
                            // still use the footer: their content cannot carry
                            // an inline placeholder, and reactions need the
                            // shared footer row in any case.
                            val hasContentBelowText =
                                message.linkPreview?.showAboveText == false ||
                                    message.invoice != null ||
                                    message.gift != null ||
                                    message.location != null ||
                                    message.poll != null ||
                                    message.checklist != null ||
                                    message.keyboard.isNotEmpty() ||
                                    message.paidMedia?.isPurchased == false ||
                                    message.autoDeleteAt > 0 ||
                                    (
                                        dialogKind == DialogKind.Channel &&
                                            (
                                                message.canOpenComments ||
                                                    (message.commentsCount
                                                        ?: message.replyCount) > 0
                                                )
                                        )

                            val inlineStatus = !isMediaOnly &&
                                !hasContentBelowText &&
                                message.reactions.isEmpty() &&
                                (message.richBlocks.isEmpty() || shownTranslation != null) &&
                                (shownTranslation != null || message.text.isNotBlank())

                            // A message taller than half the window scrolls
                            // inside its own bubble: the chat keeps its own
                            // scroll, and a long post is read without leaving
                            // the message. Text is no longer selectable here -
                            // the context menu opens the selectable copy.
                            val textScroll = remember(message.messageId) { ScrollState(0) }
                            val textMaxHeight = with(density) {
                                (LocalWindowInfo.current.containerSize.height / 2f).toDp()
                            }.coerceAtLeast(160.dp)

                            if (message.richBlocks.isNotEmpty() && shownTranslation == null) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(max = textMaxHeight)
                                        .verticalScroll(textScroll)
                                ) {
                                    RichMessageContent(
                                        modifier = Modifier.padding(bottom = 2.dp),
                                        blocks = message.richBlocks,
                                        isOutgoing = message.isOutgoing,
                                        onMentionClick = onMentionClick,
                                        onPhoneClick = onPhoneClick,
                                        onHashtagClick = onHashtagClick,
                                        media = richMedia,
                                        highlightQuery = highlightQuery
                                    )
                                }
                            } else if (shownTranslation != null || message.text.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(max = textMaxHeight)
                                        .verticalScroll(textScroll)
										.fillMaxWidth()
                                ) {
                                    CustomEmojiMessageText(
                                        modifier = Modifier.padding(bottom = 2.dp),
                                        lineHeight = 20.sp,
                                        text = shownTranslation ?: message.text,
                                        emojis = if (shownTranslation == null) {
                                            message.customEmojis
                                        } else {
                                            emptyList()
                                        },
                                        formatting = if (shownTranslation == null) {
                                            message.formatting
                                        } else {
                                            emptyList()
                                        },
                                        linkColor = linkColor,
                                        data = if (shownTranslation == null) {
                                            customEmojiData
                                        } else {
                                            emptyMap()
                                        },
                                        adaptiveEmojis = if (shownTranslation == null) {
                                            customEmojiAdaptive
                                        } else {
                                            emptySet()
                                        },
                                        onMentionClick = onMentionClick,
                                        onPhoneClick = onPhoneClick,
                                        onHashtagClick = onHashtagClick,
                                        mentionAvatars = mentionAvatars,
                                        highlightQuery = if (shownTranslation == null) {
                                            highlightQuery
                                        } else {
                                            null
                                        },
                                        // The placeholder reserves room at
                                        // the end of the last line; the status
                                        // is drawn there instead of on its own
                                        // row. Nothing is reserved when the
                                        // footer below keeps the status.
                                        trailingContent = if (inlineStatus) {
                                            {
                                                MessageStatusRow(
													modifier = Modifier
														.alpha(0f)
														.padding(start = 8.dp),
                                                    message = message,
                                                    isChannel = dialogKind == DialogKind.Channel,
                                                    onRetrySend = onRetrySend
                                                )
                                            }
                                        } else {
                                            null
                                        }
                                    )

									if(inlineStatus) {
										MessageStatusRow(
											modifier = Modifier
												.align(Alignment.BottomEnd)
												.offset(y = 2.dp),
											message = message,
											isChannel = dialogKind == DialogKind.Channel,
											onRetrySend = onRetrySend,
											isInline = true
										)
									}
                                }
                            }

                            message.linkPreview?.takeIf { !it.showAboveText }?.let { preview ->
                                LinkPreviewCard(
                                    preview = preview,
                                    modifier = Modifier.padding(top = 4.dp),
                                    isOutgoing = message.isOutgoing
                                )
                            }


                            MessageBubbleExtras(
                                message = message,
                                dialogKind = dialogKind,
                                onOpenWebApp = onOpenWebApp,
                                onBotButton = onBotButton,
                                onOpenThread = onOpenThread,
                                onOpenInvoice = onOpenInvoice,
                                session = session,
                                showChannelComments = !isMediaOnly
                            )

                            if (!isMediaOnly && !inlineStatus) {
                                MessageFooter(
                                    message = message,
                                    isChannel = dialogKind == DialogKind.Channel,
                                    customEmojiData = customEmojiData,
                                    customEmojiAdaptive = customEmojiAdaptive,
                                    session = session,
                                    onReaction = onReaction,
                                    onShowReactions = onShowReactions,
                                    onRetrySend = onRetrySend,
                                    modifier = Modifier
                                        .align(
                                            // Chips of an incoming message with
                                            // reactions hug its leading edge
                                            // instead of the trailing one.
                                            if (
                                                message.reactions.isNotEmpty() &&
                                                mediaContent != null &&
                                                !message.isOutgoing
                                            ) {
                                                Alignment.Start
                                            } else {
                                                Alignment.End
                                            }
                                        )
                                        .then(
                                            // A text footer with reactions spans
                                            // the bubble in both directions: the
                                            // reactions sit on the left and the
                                            // time on the right, never glued
                                            // together. A media bubble already
                                            // has its width from the artwork, and
                                            // stretching the footer would leave a
                                            // strip beside the picture.
                                            if (
                                                message.reactions.isNotEmpty() &&
                                                mediaContent == null
                                            ) {
                                                Modifier.fillMaxWidth()
                                            } else {
                                                Modifier
                                            }
                                        )
                                )
                            }
                        }

                        if(isMediaOnly && !message.isOutgoing) {
                            reply?.let { data ->
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.TopStart
                                ) {
                                    CompositionLocalProvider(
                                        LocalContentColor provides MaterialTheme.colorScheme.onSurface
                                    ) {
                                        ReplyQuote(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainer),
                                            reply = data,
                                            thumbnail = replyThumbnail,
                                            isOutgoing = false,
                                            onClick = onReplyClick?.let { click ->
                                                { click(data.messageId) }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // While selecting messages, the bubble is covered by this
                // transparent layer: taps and long presses toggle the
                // selection, and embeds (stickers, polls, photos, files,
                // links) no longer react to input.
                if (isSelectionMode) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .combinedClickable(
                                onClick = { onToggleSelection?.invoke() },
                                onLongClick = { onToggleSelection?.invoke() }
                            )
                    )
                }
            }

            if (!message.isOutgoing) {
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.widthIn(64.dp))
            }
        }
    }

}

/**
 * Opens the message actions from a long press on the artwork. A tap still
 * opens the viewer and a drag still seeks the waveform: the detector only
 * reads the initial pass, so it never takes those gestures away. Without it a
 * photo, an album, a sticker or a video had no way to be replied to, reacted
 * to, forwarded or deleted - the artwork swallowed every press.
 */
private fun Modifier.mediaActionMenu(onOpen: (() -> Unit)?): Modifier {
    if (onOpen == null) return this

    return pointerInput(onOpen) {
        awaitEachGesture {
            val down = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial
            )

            // The press is a long one only if the timer runs out while the
            // finger is still down and has not moved - a drag or a swipe
            // therefore cancels it.
            val releasedEarly = withTimeoutOrNull(
                viewConfiguration.longPressTimeoutMillis
            ) {
                var change = awaitPointerEvent(PointerEventPass.Initial)
                    .changes
                    .firstOrNull { it.id == down.id }

                while (change != null && change.pressed) {
                    if (
                        (change.position - down.position).getDistance() >
                        viewConfiguration.touchSlop
                    ) {
                        return@withTimeoutOrNull true
                    }

                    change = awaitPointerEvent(PointerEventPass.Initial)
                        .changes
                        .firstOrNull { it.id == down.id }
                }

                true
            }

            if (releasedEarly != null) return@awaitEachGesture

            onOpen()

            // The release after the long press is consumed, so the artwork
            // does not open behind the menu that just appeared.
            var change = awaitPointerEvent(PointerEventPass.Initial)
                .changes
                .firstOrNull { it.id == down.id }

            while (change != null && change.pressed) {
                change.consume()
                change = awaitPointerEvent(PointerEventPass.Initial)
                    .changes
                    .firstOrNull { it.id == down.id }
            }

            change?.consume()
        }
    }
}