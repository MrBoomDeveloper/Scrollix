package com.mrboomdev.scrollix.features.dialog.message

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrboomdev.scrollix.data.model.*
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.features.dialog.formatAutoDeleteRemaining
import com.mrboomdev.scrollix.features.home.FolderEmojiImage
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.icons.*
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

internal fun formatMessageDateTime(timestamp: Long): String {
    val time = Instant.fromEpochSeconds(timestamp / 1000)
        .toLocalDateTime(TimeZone.currentSystemDefault())

    val day = time.dayOfMonth.toString().padStart(2, '0')
    val month = time.monthNumber.toString().padStart(2, '0')
    val hour = time.hour.toString().padStart(2, '0')
    val minute = time.minute.toString().padStart(2, '0')

    return "$day.$month.${time.year}, $hour:$minute"
}

@Composable
internal fun MessageFooter(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    onMedia: Boolean = false,
    isChannel: Boolean = false,
    customEmojiData: Map<Long, ByteArray> = emptyMap(),
    customEmojiAdaptive: Set<Long> = emptySet(),
    session: AccountSession? = null,
    onReaction: ((MessageReactionOption) -> Unit)? = null,
    /** Opens the list of accounts behind a reaction; long-press on a chip. */
    onShowReactions: ((MessageReactionInfo) -> Unit)? = null,
    onRetrySend: (() -> Unit)? = null,
    /** False when the reactions are drawn separately, under the artwork. */
    showReactions: Boolean = true
) {
    var paidReactionOpen by remember(message.messageId) { mutableStateOf(false) }
    val paidReactionsEnabled = showReactions && isChannel &&
        session?.supportsPaidReactions == true
    val hasReactions = showReactions &&
        (message.reactions.isNotEmpty() || paidReactionsEnabled)

    Row(
        modifier = modifier,
        // The reaction field takes every pixel the timestamp does not need,
        // so the time always sits against the trailing edge of the bubble.
        // Chips wrap inside that field instead of pushing the time out.
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        if (hasReactions) {
            MessageReactionsRow(
                modifier = Modifier
					.weight(1f)
					.padding(top = 4.dp),
                reactions = message.reactions,
                isOutgoing = message.isOutgoing,
                onMedia = onMedia,
                showAvatars = !isChannel && message.reactions.sumOf { it.count } < 4,
                customEmojiData = customEmojiData,
                customEmojiAdaptive = customEmojiAdaptive,
                session = session,
                onReaction = onReaction,
                onShowReactions = onShowReactions,
                showPaidReaction = paidReactionsEnabled,
                onPaidReaction = { paidReactionOpen = true }
            )
        }
        
        MessageStatusRow(
            message = message,
            onMedia = onMedia,
            isChannel = isChannel,
            onRetrySend = onRetrySend
        )
    }

    if (paidReactionOpen && session != null) {
        PaidReactionDialog(
            message = message,
            session = session,
            onDismiss = { paidReactionOpen = false }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalFlexBoxApi::class)
@Composable
internal fun MessageReactionsRow(
    modifier: Modifier = Modifier,
    reactions: List<MessageReactionInfo>,
    isOutgoing: Boolean,
    onMedia: Boolean,
    showAvatars: Boolean = false,
    customEmojiData: Map<Long, ByteArray> = emptyMap(),
    customEmojiAdaptive: Set<Long> = emptySet(),
    session: AccountSession? = null,
    onReaction: ((MessageReactionOption) -> Unit)? = null,
    onShowReactions: ((MessageReactionInfo) -> Unit)? = null,
    /** Adds the empty Star chip to a channel post that has no paid reaction yet. */
    showPaidReaction: Boolean = false,
    onPaidReaction: (() -> Unit)? = null
) {
    // An incoming chip that this account has not chosen is a neutral
    // surface, not the accent color. Only a chosen reaction (and any chip on
    // an outgoing bubble) is tinted.
    val neutralChip = MaterialTheme.colorScheme.surfaceContainerHigh
    val chosenChip = MaterialTheme.colorScheme.primary
    val neutralText = MaterialTheme.colorScheme.onSurfaceVariant
    val chosenText = MaterialTheme.colorScheme.onPrimary

    FlexBox(
        modifier = modifier.then(if(onMedia) Modifier else {
            Modifier.padding(end = 8.dp)
        }),
        config = {
            gap(4.dp)
            wrap(FlexWrap.Wrap)
        }
    ) {
        val visibleReactions = if (
            showPaidReaction && reactions.none { reaction -> reaction.isPaid }
        ) {
            listOf(MessageReactionInfo(emoji = "⭐", count = 0, isPaid = true)) + reactions
        } else {
            reactions
        }

        visibleReactions.forEach { reaction ->
            val chipColor = when {
                onMedia -> Color.Black.copy(alpha = if (reaction.isChosen) 0.55f else 0.35f)
                isOutgoing -> MaterialTheme.colorScheme.onPrimary.copy(
                    alpha = if (reaction.isChosen) 0.28f else 0.12f
                )
                reaction.isChosen -> chosenChip
                else -> neutralChip
            }
            val textColor = when {
                onMedia -> Color.White
                isOutgoing -> MaterialTheme.colorScheme.onPrimary
                reaction.isChosen -> chosenText
                else -> neutralText
            }

            Surface(
                modifier = when {
                    onReaction != null || onShowReactions != null ||
                        (reaction.isPaid && onPaidReaction != null) -> Modifier.combinedClickable(
                        onClick = {
                            if (reaction.isPaid) {
                                // A Star chip opens the amount dialog; it must
                                // never be sent as an ordinary emoji reaction.
                                onPaidReaction?.invoke()
                            } else {
                                onReaction?.invoke(
                                    MessageReactionOption(
                                        emoji = reaction.emoji,
                                        customEmojiId = reaction.customEmojiId
                                    )
                                )
                            }
                        },
                        onLongClick = { onShowReactions?.invoke(reaction) }
                    )

                    else -> Modifier
                },
                shape = RoundedCornerShape(12.dp),
                color = chipColor
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReactionGlyph(
                        reaction = reaction,
                        data = customEmojiData,
                        adaptiveEmojis = customEmojiAdaptive,
                        color = textColor,
                        session = session
                    )

                    if (reaction.isPaid && reaction.count <= 0) {
                        // An enabled-but-empty Star reaction: a star without
                        // a misleading zero.
                    } else if (showAvatars && reaction.reactorAvatars.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy((-4).dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            reaction.reactorAvatars
                                .take(reaction.count)
                                .forEach { avatar ->
                                    AvatarImage(
										modifier = Modifier.size(16.dp),
										avatar = avatar
									)
                                }
                        }
                    } else {
                        Text(
                            text = reaction.count.toString(),
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReactionGlyph(
    reaction: MessageReactionInfo,
    data: Map<Long, ByteArray>,
    adaptiveEmojis: Set<Long> = emptySet(),
    color: Color,
    session: AccountSession?,
	size: Dp = 20.dp
) {
    val emojiId = reaction.customEmojiId
    val cached = emojiId?.let(data::get)
    var loaded by remember(emojiId) { mutableStateOf<CustomEmojiAsset?>(null) }
    var loadFinished by remember(emojiId) { mutableStateOf(false) }

    // The dialog preloads emoji for every message, but a reaction can arrive on its own,
    // so the glyph also fetches its asset when nothing has been provided yet.
    LaunchedEffect(emojiId, session) {
        if (emojiId != null && cached == null && loaded == null) {
            loadFinished = false
            loaded = session?.loadCustomEmoji(emojiId)
            loadFinished = true
        }
    }

    val bytes = cached ?: loaded?.data
    val needsRepainting = if (cached != null) {
        emojiId != null && emojiId in adaptiveEmojis
    } else {
        loaded?.needsRepainting == true
    }

    if (emojiId != null) {
        if (bytes != null) {
            FolderEmojiImage(
                emoji = remember(emojiId, bytes, needsRepainting) {
                    customEmojiModel(emojiId, bytes, needsRepainting)
                },
                animate = true,
                size = size,
                color = Color.Unspecified,
                contentModifier = Modifier.size(size)
            )
        } else if (!loadFinished) {
            // Keep the chip size stable while the custom emoji sticker is being fetched.
            Box(
                modifier = Modifier.size(size),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.5.dp,
                    color = color.copy(alpha = 0.6f)
                )
            }
        } else {
            Text(
                text = "•",
                color = color,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    } else {
		val fontSize = with(LocalDensity.current) { size.toSp() } * 0.8f

        Text(
			fontSize = fontSize,
			lineHeight = fontSize,
            text = reaction.emoji,
            color = color,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

@Composable
internal fun MessageStatusRow(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    onMedia: Boolean = false,
    isChannel: Boolean = false,
    onRetrySend: (() -> Unit)? = null,
	isInline: Boolean = false
) {
    val contentColor = if((isInline || !onMedia) && !message.isOutgoing) {
	    MaterialTheme.colorScheme.secondary
    } else if (onMedia) {
	    Color.White
    } else Color.Unspecified

    Row(
        modifier = modifier
			.then(
				if(onMedia) {
					Modifier
						.clip(RoundedCornerShape(16.dp))
						.background(Color.Black.copy(alpha = 0.5f))
						.padding(horizontal = 6.dp, vertical = 2.dp)
				} else {
					Modifier
				}
			)
			.heightIn(min = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isChannel) {
            if (message.viewCount > 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        modifier = Modifier.size(16.dp),
                        imageVector = visibility_icon,
                        contentDescription = null
                    )

                    Text(
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                        text = message.viewCount.toString()
                    )
                }
            }
        }

        if (message.shareCount > 0) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    modifier = Modifier.size(16.dp),
                    imageVector = share_icon,
                    contentDescription = null
                )

                Text(
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                    text = message.shareCount.toString()
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
                text = Instant.fromEpochSeconds(message.timestamp / 1000)
                    .toLocalDateTime(TimeZone.currentSystemDefault())
                    .let { time ->
                        "${if(time.hour > 9) time.hour else "0" + time.hour}:" +
                                "${if(time.minute > 9) time.minute else "0" + time.minute}"
                    }
            )

            if(message.isOutgoing) {
                when (message.sendState) {
                    MessageSendState.Sending -> {
                        val upload = message.uploadProgress

                        if (upload != null) {
                            Text(
                                style = MaterialTheme.typography.bodySmall,
                                color = if (onMedia) {
                                    Color.White
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                },
                                text = "${(upload * 100).toInt()}%"
                            )
                        } else {
                            Icon(
                                modifier = Modifier.size(14.dp),
                                tint = if (onMedia) {
                                    Color.White
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                },
                                imageVector = schedule_icon,
                                contentDescription = "Sending"
                            )
                        }
                    }

                    MessageSendState.Failed -> Text(
                        modifier = if (onRetrySend != null) {
                            Modifier.clickable(onClick = onRetrySend)
                        } else {
                            Modifier
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        text = "Not sent"
                    )

                    MessageSendState.Sent -> Icon(
                        modifier = Modifier.size(14.dp),
                        tint = when {
                            onMedia -> Color.White.copy(alpha = if(message.isRead) 1f else 0.6f)
                            message.isRead -> MaterialTheme.colorScheme.onPrimary
                            else -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.6f)
                        },
                        imageVector = if(message.isRead) done_all_icon else check_icon,
                        contentDescription = if(message.isRead) "Read" else "Sent"
                    )
                }
            }
        }
    }
}

/** Link preview card shown inside the message bubble. */
@Composable
internal fun LinkPreviewCard(
    preview: MessageLinkPreview,
    modifier: Modifier = Modifier,
    isOutgoing: Boolean = false
) {
    val uriHandler = LocalUriHandler.current
    val contentColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.secondary
    }

    Surface(
        // A preview is part of the bubble, so it spans the bubble's width
        // instead of shrinking to a small card beside short text. The bubble
        // itself is still sized by its widest child.
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                if (com.mrboomdev.scrollix.DeepLinkHandler.isTelegramLink(preview.url)) {
                    com.mrboomdev.scrollix.DeepLinkHandler.publish(preview.url)
                } else {
                    runCatching { uriHandler.openUri(preview.url) }
                }
            },
        shape = RoundedCornerShape(12.dp),
        // The card sits inside the bubble, so it is a tint of that bubble
        // rather than a separate high-contrast panel.
        color = if (isOutgoing) {
            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.07f)
        }
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            val source = preview.siteName.ifBlank { preview.displayUrl }

            if (source.isNotBlank()) {
                Text(
                    text = source,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (preview.title.isNotBlank()) {
                Text(
                    modifier = Modifier.padding(top = 2.dp),
                    text = preview.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (preview.description.isNotBlank()) {
                Text(
                    modifier = Modifier.padding(top = 2.dp),
                    text = preview.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryColor,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun MessageMenuTimestamps(
    readTimestamp: Long?
) {
    Column(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        readTimestamp?.let { timestamp ->
            Text(
                text = "Read ${formatMessageDateTime(timestamp)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
internal fun ReplyQuote(
    modifier: Modifier = Modifier,
    reply: MessageReply,
    thumbnail: (@Composable () -> Unit)? = null,
    isOutgoing: Boolean,
    onClick: (() -> Unit)? = null
) {
    val accent = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.primary
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.12f))
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            // The quote keeps one size from its first frame. The sender name,
            // the snippet and the media thumbnail arrive one after another
            // while the history loads, and a quote that grew a line at a time
            // pushed the rows around it a moment after they were drawn - that
            // is what made the list twitch under a scrolling finger.
            .height(QuoteHeight)
    ) {
        Spacer(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(accent)
        )

        if (thumbnail != null) {
            Box(
                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
            ) {
                thumbnail()
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center
        ) {
            // The name line is drawn even before the name is known: the quote
            // then has the same height whether or not its original message
            // has loaded, and the name only fills the line it already owns.
            Text(
                text = reply.senderName.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = accent,
                lineHeight = QuoteLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = reply.text.ifBlank { "Message" },
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = QuoteLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Height of a reply quote, the same with and without its media thumbnail:
 * the thumbnail is 40dp and adds 4dp on each side, the two text lines are
 * 18sp each plus 4dp of vertical padding. A size that depends on what has
 * loaded so far is a size that changes while the list scrolls.
 */
private val QuoteHeight = 48.dp

private val QuoteLineHeight = 18.sp

/**
 * Countdown of a message that deletes itself. The label is recomputed every
 * second from the absolute deadline, not decremented, so a paused app or a
 * clock change never leaves a wrong number on screen. When the deadline is
 * reached the row disappears; the provider then removes the message itself
 * and the history update drops the bubble.
 */
@Composable
internal fun AutoDeleteCountdown(
    autoDeleteAt: Long,
    isOutgoing: Boolean,
    modifier: Modifier = Modifier
) {
    val now = remember(autoDeleteAt) {
        mutableStateOf(com.mrboomdev.scrollix.data.storage.currentTimeMillis())
    }

    LaunchedEffect(autoDeleteAt) {
        while (true) {
            val current = com.mrboomdev.scrollix.data.storage.currentTimeMillis()
            now.value = current
            if (current >= autoDeleteAt) break
            kotlinx.coroutines.delay(1000)
        }
    }

    val label = formatAutoDeleteRemaining(autoDeleteAt - now.value) ?: return

    Text(
        modifier = modifier,
        text = "Deletes in $label",
        style = MaterialTheme.typography.labelSmall,
        color = if (isOutgoing) {
            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
        } else {
            MaterialTheme.colorScheme.secondary
        }
    )
}
/**
 * Asks for the amount before a Star reaction is sent. The reaction is charged
 * immediately, so the dialog is the confirmation step and cannot be skipped by
 * tapping the chip twice.
 */
@Composable
private fun PaidReactionDialog(
    message: ChatMessage,
    session: AccountSession,
    onDismiss: () -> Unit
) {
    val balance by session.starBalance.collectAsState()
    val scope = rememberCoroutineScope()
    var amountText by remember { mutableStateOf("1") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val amount = amountText.filter(Char::isDigit).toLongOrNull()
    val canSend = amount != null && amount > 0 && !sending

    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text("Send Stars") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "How many Stars do you want to send to this post? " +
                        "Your balance: $balance ★."
                )

                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = amountText,
                    onValueChange = { value ->
                        amountText = value.filter(Char::isDigit).take(9)
                        error = null
                    },
                    label = { Text("Stars") },
                    singleLine = true,
                    enabled = !sending,
                    isError = error != null
                )

                error?.let { message -> Text(message) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSend,
                onClick = {
                    val stars = amount ?: return@TextButton
                    sending = true
                    error = null

                    scope.launch {
                        session.sendPaidReaction(
                            providerDialogId = message.providerDialogId,
                            messageId = message.messageId,
                            starCount = stars
                        ).onSuccess {
                            onDismiss()
                        }.onFailure { failure ->
                            error = failure.message ?: "Could not send the reaction"
                            sending = false
                        }
                    }
                }
            ) {
                Text(
                    when {
                        sending -> "Sending…"
                        amount != null -> "Send $amount ★"
                        else -> "Send"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !sending, onClick = onDismiss) { Text("Cancel") }
        }
    )
}