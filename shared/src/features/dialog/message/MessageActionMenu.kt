package com.mrboomdev.scrollix.features.dialog.message

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrboomdev.scrollix.data.model.*
import com.mrboomdev.scrollix.data.outbox.OutboxManager
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.AppSettings
import com.mrboomdev.scrollix.data.storage.DefaultReactionBar
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import com.mrboomdev.scrollix.features.dialog.applyMessageReaction
import com.mrboomdev.scrollix.features.dialog.canBeEdited
import com.mrboomdev.scrollix.features.dialog.rememberMessageMediaContent
import com.mrboomdev.scrollix.features.dialog.viewmodel.*
import com.mrboomdev.scrollix.platform.LocalSelectionQuoteAction
import com.mrboomdev.scrollix.ui.icons.*
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Instant

/**
 * Full-screen context menu for one message.
 *
 * The chat is blurred by [DialogScreen][com.mrboomdev.scrollix.features.dialog.DialogScreen]
 * while this host is visible. Everything this overlay draws is sharp: the
 * selected bubble, the quick-reaction capsule above it and the metadata plus
 * action card below it. Tapping the dimmed background dismisses the menu.
 *
 * The host keeps the last message and anchor while [AnimatedVisibility] plays
 * its exit animation, so a dismissal does not blank the overlay mid-fade.
 */
@Composable
internal fun MessageActionOverlayHost(
    ui: DialogScreenViewModel,
    message: ChatMessage?,
    anchor: Rect?,
    dialog: Dialog?,
    session: AccountSession?,
    settings: AppSettings
) {
    var lastMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var lastAnchor by remember { mutableStateOf(Rect.Zero) }

    LaunchedEffect(message, anchor) {
        if (message != null) {
            lastMessage = message
            if (anchor != null) lastAnchor = anchor
        }
    }

    val shown = message ?: lastMessage
    val shownAnchor = if (message != null) anchor ?: lastAnchor else lastAnchor

    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.97f, animationSpec = tween(180)),
        exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.97f, animationSpec = tween(140))
    ) {
        if (shown != null) {
            MessageActionOverlay(
                ui = ui,
                message = shown,
                anchor = shownAnchor,
                dialog = dialog,
                session = session,
                settings = settings,
                onDismiss = { ui.actionMenuMessage = null }
            )
        }
    }
}

@Composable
private fun MessageActionOverlay(
    ui: DialogScreenViewModel,
    message: ChatMessage,
    anchor: Rect,
    dialog: Dialog?,
    session: AccountSession?,
    settings: AppSettings,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var bubbleSize by remember(message.messageId) { mutableStateOf(IntSize.Zero) }
    var reactionsSize by remember(message.messageId) { mutableStateOf(IntSize.Zero) }
    var bottomSize by remember(message.messageId) { mutableStateOf(IntSize.Zero) }
    var showAllReactions by remember(message.messageId) { mutableStateOf(false) }

    // Text is selectable the moment the menu opens: the focused bubble is a
    // read-only field, so a drag starts a selection without a mode switch.
    // A separate dialog hid the message the selection belonged to and made
    // the reader quote words they could no longer see.

    // Bubble bounds arrive in window coordinates, but this overlay may itself
    // sit in a pane (two-pane layout). Subtract the pane origin once measured.
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }

    // Driving one value keeps the three layers entering together: the bubble
    // rises and scales, reactions drop in from above, the card rises from
    // below and all of them fade with the scrim.
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(220)) }

    val dialogKind = dialog?.kind ?: DialogKind.Direct
    val isChannel = dialogKind == DialogKind.Channel
    val isSending = message.sendState == MessageSendState.Sending
    val isFailed = message.sendState == MessageSendState.Failed
    val isPinned = dialog?.pinnedMessageId?.let { id -> id in message.allMessageIds } == true
    val canEdit = message.canBeEdited(
        supportsCaptionEditing = session?.supportsCaptionEditing == true
    )

    // The user's own bar, in their order. Custom reactions are rendered by
    // ReactionPickerButton itself, which loads the sticker when needed.
    val quickReactions = remember(settings.reactionBar) {
        settings.reactionBar
            .mapNotNull { preference ->
                when {
                    preference.customEmojiId != null -> MessageReactionOption(
                        emoji = preference.emoji,
                        customEmojiId = preference.customEmojiId
                    )

                    preference.emoji.isNotBlank() -> MessageReactionOption(preference.emoji)
                    else -> null
                }
            }
            .takeIf { options -> options.isNotEmpty() }
            ?: DefaultReactionBar.map { preference ->
                MessageReactionOption(preference.emoji)
            }
    }.take(5)

    fun isChosen(option: MessageReactionOption): Boolean {
        return message.reactions.any { reaction ->
            reaction.isChosen && if (option.customEmojiId != null) {
                reaction.customEmojiId == option.customEmojiId
            } else {
                reaction.customEmojiId == null &&
                    MessageReactionOption(reaction.emoji).key == option.key
            }
        }
    }

    fun dismissThen(action: () -> Unit) {
        onDismiss()
        action()
    }

    fun applyReaction(option: MessageReactionOption) {
        dismissThen { ui.applyMessageReaction(message, option) }
    }

    // The same media slot the chat draws: a sticker keeps its proportions and
    // a photo keeps its frame instead of degrading into a text label.
    val focusedMedia = rememberMessageMediaContent(
        message = message,
        session = session,
        scope = scope,
        customEmojiData = ui.customEmojiData,
        customEmojiAdaptive = ui.customEmojiAdaptive,
        onOpenStickerSet = {},
        onAddChecklistTasks = {},
        onError = { text -> ui.error = text }
    )

    val actions = buildList {
        if (isSending) {
            add(
                OverlayAction(
                    label = "Cancel",
                    icon = close_icon,
                    destructive = true,
                    onClick = { dismissThen { ui.cancelPendingMessage(message.messageId) } }
                )
            )
        } else {
            if (isFailed && message.messageId < 0) {
                add(
                    OverlayAction(
                        label = "Retry",
                        icon = forward_icon,
                        onClick = {
                            dismissThen {
                                OutboxManager.retryByLocalMessageId(message.messageId)
                            }
                        }
                    )
                )
            }

            if (dialog?.canSendMessages != false) {
                add(
                    OverlayAction("Reply", reply_icon, inline = true) {
                        dismissThen {
                            ui.replyQuote = null
                            ui.replyingTo = message
                        }
                    }
                )
            }

            if (message.canBeForwarded) {
                add(
                    OverlayAction("Forward", forward_icon, inline = true) {
                        dismissThen {
                            // The picker gets its targets when it opens; a bare
                            // id list left it with "No chats to forward to".
                            ui.openForwardPicker(message.allMessageIds.toLongArray())
                        }
                    }
                )
            }

            if (dialog?.canPinMessages != false && !message.isService) {
                add(
                    OverlayAction(
                        label = if (isPinned) "Unpin" else "Pin",
                        icon = push_pin_icon,
                        onClick = { dismissThen { ui.pinMessage(message, !isPinned) } }
                    )
                )
            }

            if (canEdit) {
                add(
                    OverlayAction("Edit", edit_icon) {
                        dismissThen { ui.startEditing(message) }
                    }
                )
            }

            if (
                message.messageId < 0 ||
                message.canBeDeleted ||
                dialog?.canDeleteMessages == true
            ) {
                add(
                    OverlayAction(
                        label = "Delete",
                        icon = delete_icon,
                        destructive = true,
                        onClick = {
                            dismissThen {
                                if (message.messageId < 0) {
                                    ui.cancelPendingMessage(message.messageId)
                                } else {
                                    ui.requestDelete(message.allMessageIds.toLongArray())
                                }
                            }
                        }
                    )
                )
            }

			if (message.text.isNotBlank() && !message.isService) {
				if (session?.supportsTranslation == true) {
					add(
						OverlayAction("Translate", translate_icon) {
							dismissThen { ui.toggleTranslation(message) }
						}
					)
				}

				add(
					OverlayAction("Copy", content_copy_icon, inline = true) {
						clipboard.setText(AnnotatedString(message.text))
						onDismiss()
					}
				)

			}

            add(
                OverlayAction("Select", select_check_box_icon) {
                    dismissThen {
                        ui.selectedMessageIds = message.allMessageIds.toSet()
                    }
                }
            )

//            add(
//                OverlayAction("Message details", info_icon) {
//                    dismissThen { ui.detailsMessage = message }
//                }
//            )

            if (session?.supportsMessageLinks == true && message.messageId > 0) {
                add(
                    OverlayAction("Copy link", link_icon, inline = true) {
                        dismissThen {
                            scope.launch {
                                val link = ui.messageLink(message.messageId)

                                if (link != null) {
                                    clipboard.setText(AnnotatedString(link))
                                } else {
                                    ui.error = "This message has no link"
                                }
                            }
                        }
                    }
                )
            }

            if (message.canOpenComments || message.replyCount > 0) {
                add(
                    OverlayAction("Thread", reply_icon) {
                        dismissThen { ui.threadRoot = message }
                    }
                )
            }

//            if (
//                !message.isService &&
//                canReportMessages(
//                    dialog = dialog,
//                    supportsReporting = session?.supportsReporting == true
//                )
//            ) {
//                add(
//                    OverlayAction("Report", info_icon) {
//                        dismissThen { ui.reportMessage = message }
//                    }
//                )
//            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                overlayOrigin = coordinates.boundsInWindow().topLeft
            }
    ) {
        val localAnchor = anchor.translate(-overlayOrigin.x, -overlayOrigin.y)
        val safePadding = WindowInsets.safeDrawing.asPaddingValues()
        val screenWidthPx = constraints.maxWidth.toFloat()
        val screenHeightPx = constraints.maxHeight.toFloat()
        val marginPx = with(density) { 12.dp.toPx() }
        val gapPx = with(density) { 8.dp.toPx() }
        val topLimitPx = with(density) { safePadding.calculateTopPadding().toPx() } + marginPx
        val bottomLimitPx =
            screenHeightPx - with(density) { safePadding.calculateBottomPadding().toPx() } - marginPx

        // Measurements arrive one frame after the overlay is composed. The
        // fallbacks keep the first frame sensible instead of placing the bubble
        // at the screen origin.
        val bubbleWidthPx = bubbleSize.width.takeIf { it > 0 }?.toFloat()
            ?: (screenWidthPx * 0.6f)
        val bubbleHeightPx = bubbleSize.height.takeIf { it > 0 }?.toFloat()
            ?: with(density) { 64.dp.toPx() }
        val reactionHeightPx = reactionsSize.height.takeIf { it > 0 }?.toFloat()
            ?: with(density) { 48.dp.toPx() }
        val reactionWidthPx = reactionsSize.width.takeIf { it > 0 }?.toFloat()
            ?: with(density) { 220.dp.toPx() }
        val bottomHeightPx = bottomSize.height.takeIf { it > 0 }?.toFloat()
            ?: with(density) { 300.dp.toPx() }

        val bubbleMaxWidth = maxWidth * 0.82f
        val panelWidth = (maxWidth - 24.dp).coerceAtMost(320.dp).coerceAtLeast(180.dp)
        val panelWidthPx = with(density) { panelWidth.toPx() }

        // Every layer is clamped to the safe width: a narrow window or a
        // capsule wider than the bubble must not push anything past the
        // margin, and short messages must not pull the blocks apart.
        fun clampX(x: Float, widthPx: Float): Float {
            val maxX = (screenWidthPx - marginPx - widthPx).coerceAtLeast(marginPx)
            return x.coerceIn(marginPx, maxX)
        }

        val bubbleX = clampX(
            if (message.isOutgoing) screenWidthPx - marginPx - bubbleWidthPx else marginPx,
            bubbleWidthPx
        )
        val panelX = clampX(
            if (message.isOutgoing) screenWidthPx - marginPx - panelWidthPx else marginPx,
            panelWidthPx
        )
        val reactionX = clampX(
            if (message.isOutgoing) bubbleX + bubbleWidthPx - reactionWidthPx else bubbleX,
            reactionWidthPx
        )

        // The bubble is the middle row of one block: reactions above it and
        // metadata + actions below. Clamping the block keeps the reaction
        // capsule below the safe area and the card above the navigation bar.
        val minBubbleTop = topLimitPx + reactionHeightPx + gapPx
        val maxBubbleTop = (bottomLimitPx - bubbleHeightPx).coerceAtLeast(minBubbleTop)
        val desiredBubbleTop = if (localAnchor == Rect.Zero) {
            (screenHeightPx - bubbleHeightPx) / 2f
        } else {
            localAnchor.top
        }
        var bubbleTarget = desiredBubbleTop.coerceIn(minBubbleTop, maxBubbleTop)

        // A card that no longer fits under the bubble pulls the bubble up a
        // little, so both stay reachable.
        val roomBelow = bottomLimitPx - (bubbleTarget + bubbleHeightPx + gapPx)

        if (roomBelow < bottomHeightPx) {
            bubbleTarget = (bubbleTarget - (bottomHeightPx - roomBelow))
                .coerceAtLeast(minBubbleTop)
        }

        // Start at the message's real place and animate into the clamped one:
        // the menu visibly makes room instead of hopping.
        val bubbleStart = if (localAnchor == Rect.Zero) {
            bubbleTarget
        } else {
            localAnchor.top.coerceIn(
                topLimitPx,
                (screenHeightPx - bubbleHeightPx).coerceAtLeast(topLimitPx)
            )
        }
        val animatedBubbleTop = remember(message.messageId) {
            Animatable(bubbleStart)
        }

        LaunchedEffect(bubbleTarget, bubbleSize, bottomSize) {
            if (bubbleSize.height > 0 && bottomSize.height > 0) {
                animatedBubbleTop.animateTo(bubbleTarget, tween(durationMillis = 220))
            }
        }

        val bubbleY = animatedBubbleTop.value
        val reactionY = bubbleY - gapPx - reactionHeightPx

        // The card's bottom sticks to the safe edge when the message pushes it
        // past the screen. Whatever does not fit is reached by scrolling the
        // card itself, never by cutting its last rows off.
        val preferredCardTop = bubbleY + bubbleHeightPx + gapPx
        val cardTop = if (preferredCardTop + bottomHeightPx <= bottomLimitPx) {
            preferredCardTop
        } else {
            (bottomLimitPx - bottomHeightPx).coerceAtLeast(topLimitPx)
        }
        val cardMaxHeight = with(density) {
            (bottomLimitPx - cardTop).coerceAtLeast(0f).toDp()
        }
        val bottomY = cardTop

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .pointerInput(message.messageId) {
                    detectTapGestures { onDismiss() }
                }
        )

        Box(
            modifier = Modifier
                .offset { IntOffset(reactionX.roundToInt(), reactionY.roundToInt()) }
                .graphicsLayer {
                    alpha = appear.value
                    translationY = (1f - appear.value) * -8.dp.toPx()
                }
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            QuickReactionCapsule(
                modifier = Modifier.onSizeChanged { size -> reactionsSize = size },
                // Channels can restrict reactions; the full picker below
                // shows only the set the server actually allows there.
                quickReactions = if (isChannel) emptyList() else quickReactions,
                message = message,
                isChosen = ::isChosen,
                data = ui.customEmojiData,
                adaptiveEmojis = ui.customEmojiAdaptive,
                session = session,
                onReaction = ::applyReaction,
                onExpand = { showAllReactions = true }
            )
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(bubbleX.roundToInt(), bubbleY.roundToInt()) }
                .graphicsLayer {
                    alpha = appear.value
                    translationY = (1f - appear.value) * 10.dp.toPx()
                    val scale = 0.98f + 0.02f * appear.value
                    scaleX = scale
                    scaleY = scale
                }
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            FocusedMessageBubble(
                modifier = Modifier
                    .widthIn(max = bubbleMaxWidth)
                    .onSizeChanged { size -> bubbleSize = size },
                message = message,
                dialogKind = dialogKind,
                customEmojiData = ui.customEmojiData,
                customEmojiAdaptive = ui.customEmojiAdaptive,
                mediaContent = focusedMedia,
                onCopySelection = { passage ->
                    clipboard.setText(AnnotatedString(passage))
                },
                onQuoteSelection = { passage, position ->
                    dismissThen {
                        ui.replyingTo = message
                        ui.replyQuote = MessageReplyQuote(text = passage, position = position)
                    }
                }
            )
        }

        Column(
            modifier = Modifier
                .offset { IntOffset(panelX.roundToInt(), bottomY.roundToInt()) }
                .graphicsLayer {
                    alpha = appear.value
                    translationY = (1f - appear.value) * 12.dp.toPx()
                }
                .width(panelWidth)
                .heightIn(max = cardMaxHeight)
                .verticalScroll(rememberScrollState())
                .pointerInput(Unit) { detectTapGestures { } }
                .onSizeChanged { size -> bottomSize = size }
        ) {
//            if (message.editDate > 0) {
//                Row(
//                    verticalAlignment = Alignment.CenterVertically,
//                    horizontalArrangement = if (message.isOutgoing) {
//                        Arrangement.End
//                    } else {
//                        Arrangement.Start
//                    },
//                    modifier = Modifier
//                        .fillMaxWidth()
//                        .padding(horizontal = 4.dp, vertical = 2.dp)
//                ) {
//                    Icon(
//                        modifier = Modifier.size(14.dp),
//                        imageVector = edit_icon,
//                        contentDescription = null,
//                        tint = MaterialTheme.colorScheme.secondary.copy(alpha = 0.85f)
//                    )
//
//                    Spacer(Modifier.width(6.dp))
//
//                    Text(
//                        text = formatEditedLabel(message.editDate),
//                        style = MaterialTheme.typography.labelMedium,
//                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.85f)
//                    )
//                }
//            }

            ActionCard(actions = actions)
        }

        if (showAllReactions) {
            ReactionPickerOverlay(
                message = message,
                data = ui.customEmojiData,
                adaptiveEmojis = ui.customEmojiAdaptive,
                session = session,
                isChannel = isChannel,
                onReaction = ::applyReaction,
                onDismiss = { showAllReactions = false }
            )
        }
    }
}

/** One row of the action card. Null callbacks are simply absent from the card. */
private data class OverlayAction(
    val label: String,
    val icon: ImageVector,
    val destructive: Boolean = false,
	val inline: Boolean = false,
    val onClick: () -> Unit
)

@Composable
private fun QuickReactionCapsule(
    modifier: Modifier = Modifier,
    quickReactions: List<MessageReactionOption>,
    message: ChatMessage,
    isChosen: (MessageReactionOption) -> Boolean,
    data: Map<Long, ByteArray>,
    adaptiveEmojis: Set<Long>,
    session: AccountSession?,
    onReaction: (MessageReactionOption) -> Unit,
    onExpand: () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            quickReactions.forEach { option ->
                ReactionPickerButton(
                    option = option,
                    chosen = isChosen(option),
                    data = data,
                    adaptiveEmojis = adaptiveEmojis,
                    session = session,
                    onClick = { onReaction(option) }
                )
            }

            // A down chevron without adding another glyph: the back arrow
            // rotated a quarter turn reads as "expand".
            IconButton(
                modifier = Modifier.size(40.dp),
                onClick = onExpand
            ) {
                Icon(
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = -90f },
                    imageVector = arrow_back_icon,
                    contentDescription = "All reactions",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FocusedMessageBubble(
    modifier: Modifier = Modifier,
    message: ChatMessage,
    dialogKind: DialogKind,
    customEmojiData: Map<Long, ByteArray>,
    customEmojiAdaptive: Set<Long>,
    mediaContent: (@Composable () -> Unit)? = null,
    onCopySelection: (text: String) -> Unit = {},
    onQuoteSelection: (text: String, position: Int) -> Unit = { _, _ -> }
) {
    val isOutgoing = message.isOutgoing
    val isChannel = dialogKind == DialogKind.Channel

    // Media without a caption is drawn on its own, exactly like in the chat:
    // no second bubble around a sticker or a photo, and the time plus ticks
    // sit in a small badge in the bottom corner of the artwork.
    if (mediaContent != null && message.text.isBlank()) {
        Box(modifier = modifier) {
            mediaContent()

            // The focused copy is a preview: its own buttons must not act
            // while the menu is open, and a tap must not reach the backdrop.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(Unit) { detectTapGestures { } }
            )

            MessageStatusRow(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp),
                message = message,
                onMedia = true,
                isChannel = isChannel
            )
        }
        return
    }

    // The whole bubble scrolls in the menu, background included: a long post
    // used to cut off its own intro or footer with no way to reach them.
    val maxHeight = with(LocalDensity.current) {
        (LocalWindowInfo.current.containerSize.height * 0.72f).toDp()
    }.coerceAtLeast(200.dp)
    val bubbleScroll = rememberScrollState()

    Box(
        modifier = modifier
            .heightIn(max = maxHeight)
            .verticalScroll(bubbleScroll)
    ) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (message.allMedia.isEmpty()) 24.dp else 16.dp),
        color = if (isOutgoing) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        shadowElevation = 16.dp
    ) {
        Column {
            mediaContent?.let { content ->
                Box {
                    content()

                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .pointerInput(Unit) { detectTapGestures { } }
                    )
                }
            }

            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (message.text.isNotBlank()) {
                    Column {
                        SelectableMessageText(
                            text = message.text,
                            isOutgoing = isOutgoing,
                            onCopy = onCopySelection,
                            onQuote = onQuoteSelection
                        )

                        MessageStatusRow(
                            modifier = Modifier
                                .align(Alignment.End)
                                .padding(top = 2.dp),
                            message = message,
                            isChannel = isChannel
                        )
                    }
                } else {
                    if (message.allMedia.isNotEmpty()) {
                        Text(
                            text = mediaOnlyLabel(message),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isOutgoing) {
                                MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                    }

                    Spacer(Modifier.height(2.dp))

                    MessageStatusRow(
                        modifier = Modifier.align(Alignment.End),
                        message = message,
                        isChannel = isChannel
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun ActionCard(actions: List<OverlayAction>) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
			Row(
				modifier = Modifier.fillMaxWidth()
			) {
				actions.forEach { action ->
					if(!action.inline) return@forEach

					Column(
						modifier = Modifier
							.clickable(onClick = action.onClick)
							.width(0.dp)
							.weight(1f)
							.fillMaxHeight()
							.padding(vertical = 11.dp),
						verticalArrangement = Arrangement.Center,
						horizontalAlignment = Alignment.CenterHorizontally
					) {
						Icon(
							modifier = Modifier.size(21.dp),
							imageVector = action.icon,
							contentDescription = null,
							tint = if (action.destructive) {
								MaterialTheme.colorScheme.error
							} else MaterialTheme.colorScheme.secondary
						)

						Spacer(Modifier.width(14.dp))

						Text(
							text = action.label,
							style = MaterialTheme.typography.bodySmall,
							textAlign = TextAlign.Center,
							color = if (action.destructive) {
								MaterialTheme.colorScheme.error
							} else MaterialTheme.colorScheme.secondary
						)
					}
				}
			}

            actions.forEach { action ->
				if(action.inline) return@forEach

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = action.onClick)
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        modifier = Modifier.size(21.dp),
                        imageVector = action.icon,
                        contentDescription = null,
                        tint = if (action.destructive) {
                            MaterialTheme.colorScheme.error
                        } else MaterialTheme.colorScheme.secondary
                    )

                    Spacer(Modifier.width(14.dp))

                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (action.destructive) {
                            MaterialTheme.colorScheme.error
                        } else MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
    }
}

/** The full reaction picker, opened by the chevron on the quick capsule. */
@Composable
private fun ReactionPickerOverlay(
    message: ChatMessage,
    data: Map<Long, ByteArray>,
    adaptiveEmojis: Set<Long>,
    session: AccountSession?,
    isChannel: Boolean,
    onReaction: (MessageReactionOption) -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .heightIn(max = 520.dp)
                .pointerInput(Unit) { detectTapGestures { } },
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 16.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = "Reactions",
                        style = MaterialTheme.typography.titleMedium
                    )

                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = close_icon,
                            contentDescription = "Close reactions"
                        )
                    }
                }

                ReactionPickerRow(
                    message = message,
                    data = data,
                    adaptiveEmojis = adaptiveEmojis,
                    session = session,
                    isChannel = isChannel,
                    startExpanded = true,
                    onReaction = onReaction
                )
            }
        }
    }
}

/**
 * "edited today at 23:55" / "edited yesterday at 23:55", falling back to the
 * full date for anything older. Dates are purely local; the message carries a
 * UTC instant and the device time zone decides which day it falls on.
 */
private fun formatEditedLabel(timestamp: Long): String {
    val zone = TimeZone.currentSystemDefault()
    val edited = Instant.fromEpochMilliseconds(timestamp).toLocalDateTime(zone)
    val now = Instant.fromEpochMilliseconds(currentTimeMillis()).toLocalDateTime(zone)
    val days = now.date.toEpochDays() - edited.date.toEpochDays()
    val clock = edited.hour.toString().padStart(2, '0') +
        ":" + edited.minute.toString().padStart(2, '0')

    return when (days) {
        0L -> "edited today at $clock"
        1L -> "edited yesterday at $clock"
        else -> {
            val date = edited.dayOfMonth.toString().padStart(2, '0') +
                "." + edited.monthNumber.toString().padStart(2, '0') +
                "." + edited.year
            "edited $date at $clock"
        }
    }
}

/**
 * The message text as a read-only selectable field inside the focused bubble.
 * Dragging selects the passage; the panel that appears over it offers Copy and
 * Quote. Quote turns those exact characters into a reply, so the composer's
 * reply panel shows the cited passage like any other reply.
 *
 * Custom emoji cannot live inside a text field, so this view shows the plain
 * characters. Selection is available as soon as the menu opens.
 */
@Composable
private fun SelectableMessageText(
    text: String,
    isOutgoing: Boolean,
    onCopy: (String) -> Unit,
    onQuote: (text: String, position: Int) -> Unit
) {
    val state = rememberTextFieldState(initialText = text)
    val selection = state.selection
    val selected = if (selection.collapsed) "" else {
        text.substring(
            selection.min.coerceIn(0, text.length),
            selection.max.coerceIn(0, text.length)
        )
    }

    // The shared toolbar takes a Quote entry on Android; where it cannot, the
    // bubble still offers Quote in a small panel of its own. Copy is never
    // duplicated here: the toolbar and the action card already have it.
    val quoteAction = LocalSelectionQuoteAction.current
    val textToolbar = LocalTextToolbar.current

    DisposableEffect(quoteAction, selected, selection) {
        quoteAction?.quote = selected.takeIf { it.isNotBlank() }?.let { passage ->
            { onQuote(passage, selection.min) }
        }

        onDispose { quoteAction?.quote = null }
    }

    CompositionLocalProvider(
        LocalTextToolbar provides if (quoteAction == null) NoSelectionToolbar else textToolbar
    ) {
        Column {
            if (quoteAction == null) {
                AnimatedVisibility(
                    visible = selected.isNotBlank(),
                    enter = fadeIn(tween(120)) + expandVertically(tween(120)),
                    exit = fadeOut(tween(90)) + shrinkVertically(tween(90))
                ) {
                    Surface(
                        modifier = Modifier.padding(bottom = 4.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 8.dp
                    ) {
                        Row {
                            TextButton(onClick = { onQuote(selected, selection.min) }) {
                                Text("Quote")
                            }
                        }
                    }
                }
            }

            // The bubble is scrolled as a whole by the menu, so the text has
            // no scroll of its own here.
            BasicTextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                readOnly = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = if (isOutgoing) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    lineHeight = 20.sp
                )
            )
        }
    }
}

/** Keeps the platform selection menu out of the focused bubble. */
private object NoSelectionToolbar : TextToolbar {
    override val status: TextToolbarStatus
        get() = TextToolbarStatus.Hidden

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) = Unit

    override fun hide() = Unit
}

private fun mediaOnlyLabel(message: ChatMessage): String {
    val kinds = message.allMedia.map { media -> media.kind }.distinct()

    return when {
        message.allMedia.size > 1 -> "${message.allMedia.size} attachments"
        kinds.singleOrNull() == MessageMediaKind.Photo -> "Photo"
        kinds.singleOrNull() == MessageMediaKind.Video -> "Video"
        kinds.singleOrNull() == MessageMediaKind.Animation -> "GIF"
        kinds.singleOrNull() == MessageMediaKind.VoiceNote -> "Voice message"
        kinds.singleOrNull() == MessageMediaKind.VideoNote -> "Video message"
        kinds.singleOrNull() == MessageMediaKind.Sticker -> "Sticker"
        kinds.singleOrNull() == MessageMediaKind.Audio -> "Audio"
        kinds.singleOrNull() == MessageMediaKind.File -> "File"
        else -> "Message"
    }
}