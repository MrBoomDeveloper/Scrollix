package com.mrboomdev.scrollix.features.dialog.composer

import kotlinx.coroutines.delay
import com.mrboomdev.scrollix.isDesktopPlatform
import com.mrboomdev.scrollix.data.model.CustomEmojiSpan
import com.mrboomdev.scrollix.data.model.MessageTextFormat
import com.mrboomdev.scrollix.features.dialog.message.CustomEmojiMessageText
import com.mrboomdev.scrollix.platform.media.MediaRecordingKind
import com.mrboomdev.scrollix.ui.icons.add_icon
import com.mrboomdev.scrollix.ui.icons.microphone_icon
import com.mrboomdev.scrollix.ui.icons.mood_icon
import com.mrboomdev.scrollix.ui.icons.send_icon
import com.mrboomdev.scrollix.ui.icons.videocam_icon

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.mrboomdev.scrollix.ui.icons.draft_icon
import com.mrboomdev.scrollix.ui.icons.image_icon
import com.mrboomdev.scrollix.ui.icons.location_on_icon
import com.mrboomdev.scrollix.ui.icons.poll_icon
import com.mrboomdev.scrollix.ui.icons.reply_icon
import com.mrboomdev.scrollix.ui.icons.task_alt_icon
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The input row of the chat composer: attachment menu, text field, emoji
 * button, voice/video-note button and send button.
 *
 * Recording controls, reply/edit banners and pickers stay in the dialog screen;
 * this component owns only the row itself so it can be rendered without a
 * session.
 */
@Composable
fun ComposerInputRow(
    input: String,
    inputSelection: TextRange,
    inputCustomEmojis: List<CustomEmojiSpan>,
    inputFormatting: List<MessageTextFormat> = emptyList(),
    inputEmojiData: Map<Long, ByteArray>,
    inputEmojiAdaptive: Set<Long>,
    isSending: Boolean,
    canAttach: Boolean,
    hasAttachments: Boolean,
    showAttachmentMenu: Boolean,
    showEmojiPicker: Boolean,
    videoMessageMode: Boolean,
    /** Whether this platform can record a circle video message at all. */
    supportsVideoMessages: Boolean = true,
    isRecording: Boolean,
    emojiButtonInteraction: MutableInteractionSource,
    onAttachmentMenuChange: (Boolean) -> Unit,
    onPickImages: () -> Unit,
    onPickFiles: () -> Unit,
    onAddPoll: () -> Unit,
    /** Null hides the entry: the provider cannot compose checklists. */
    onAddChecklist: (() -> Unit)?,
    /** Null hides the entry: the account has no saved quick replies. */
    onQuickReply: (() -> Unit)? = null,
    /** Null hides the entry: the platform cannot produce a location. */
    onAddLocation: (() -> Unit)?,
    onEmojiAnchorChanged: (Rect) -> Unit,
    onToggleEmojiPicker: () -> Unit,
    /** Tapping the field closes the picker, so only the keyboard shows. */
    onEditorFocused: () -> Unit = {},
    onInputChange: (String, TextRange) -> Unit,
    onPasteImages: () -> Boolean,
    onToggleVideoMessageMode: () -> Unit,
    onBeginRecording: (MediaRecordingKind) -> Unit,
    onSend: () -> Unit,
    /**
     * Opens the schedule picker. It is offered from the send button's long
     * press and context menu; null disables both, for example while editing.
     */
    onSchedule: (() -> Unit)? = null,
    /** Sends without a notification; null hides that menu entry. */
    onSendSilently: (() -> Unit)? = null,
    /** Null disables the undo shortcut and its menu entry. */
    canUndo: Boolean = false,
    canRedo: Boolean = false,
    onUndo: (() -> Unit)? = null,
    onRedo: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    autoFocus: Boolean = false
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    // Desktop requests focus after the row exists, so a freshly opened chat
    // accepts typing without a click. Mobile waits for a tap instead.
    LaunchedEffect(autoFocus, focusRequester) {
        if (!autoFocus || focusRequester == null) return@LaunchedEffect

        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }

    // Desktop opens the attachment menu on hover and folds it once the pointer
    // leaves both the button and the menu itself.
    //
    // A hover-opened menu must not be focusable: a focusable popup took the
    // pointer focus away from the button, Compose reported the pointer as
    // having left, the menu folded itself and the still hovered button opened
    // it again. That loop is what made the menu flicker under a pointer that
    // never moved.
    val isDesktop = isDesktopPlatform()
    val plusInteraction = remember { MutableInteractionSource() }
    val menuInteraction = remember { MutableInteractionSource() }
    val isPlusHovered by plusInteraction.collectIsHoveredAsState()
    val isMenuHovered by menuInteraction.collectIsHoveredAsState()
    var openedByHover by remember { mutableStateOf(false) }

    LaunchedEffect(isPlusHovered, isMenuHovered, showAttachmentMenu) {
        if (isPlusHovered || isMenuHovered) {
            if (isDesktop && isPlusHovered && canAttach && !showAttachmentMenu) {
                openedByHover = true
                onAttachmentMenuChange(true)
            }

            return@LaunchedEffect
        }

        if (!isDesktop || !showAttachmentMenu) return@LaunchedEffect

        // The grace period lets the pointer travel from the button into the
        // menu without folding it on the way.
        delay(180)

        if (!isPlusHovered && !isMenuHovered) {
            openedByHover = false
            onAttachmentMenuChange(false)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(bottom = 4.dp)
                // The screen already applies imePadding(), so only the
                // navigation bar may add bottom inset here. The IME covers
                // the bar while it is open, so the bar's inset is excluded
                // there; otherwise the composer floats above the keyboard.
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .exclude(WindowInsets.ime)
                        .only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        )
                )
                .clip(RoundedCornerShape(32.dp))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(32.dp)
                )
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .weight(1f)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Box {
                IconButton(
                    modifier = Modifier.hoverable(plusInteraction),
                    enabled = canAttach,
                    onClick = { onAttachmentMenuChange(true) }
                ) {
                    Icon(
                        tint = MaterialTheme.colorScheme.secondary,
                        imageVector = add_icon,
                        contentDescription = "Attach photos or files"
                    )
                }

                DropdownMenu(
                    modifier = Modifier.hoverable(menuInteraction),
                    expanded = showAttachmentMenu,
                    onDismissRequest = {
                        openedByHover = false
                        onAttachmentMenuChange(false)
                    },
                    // Folding it from the pointer only works without a focus
                    // grab, see the hover effect above.
                    properties = PopupProperties(focusable = !openedByHover),
                    shape = MaterialTheme.shapes.extraLarge
                ) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(image_icon, null) },
                        text = { Text("Photos") },
                        onClick = {
                            onAttachmentMenuChange(false)
                            onPickImages()
                        }
                    )

                    DropdownMenuItem(
                        leadingIcon = { Icon(draft_icon, null) },
                        text = { Text("Files") },
                        onClick = {
                            onAttachmentMenuChange(false)
                            onPickFiles()
                        }
                    )

                    DropdownMenuItem(
                        leadingIcon = { Icon(poll_icon, null) },
                        text = { Text("Poll") },
                        onClick = {
                            onAttachmentMenuChange(false)
                            onAddPoll()
                        }
                    )

                    if (onAddChecklist != null) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(task_alt_icon, null) },
                            text = { Text("Checklist") },
                            onClick = {
                                onAttachmentMenuChange(false)
                                onAddChecklist()
                            }
                        )
                    }

                    if (onAddLocation != null) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(location_on_icon, null) },
                            text = { Text("Location") },
                            onClick = {
                                onAttachmentMenuChange(false)
                                onAddLocation()
                            }
                        )
                    }

                    if (onQuickReply != null) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(reply_icon, null) },
                            text = { Text("Quick reply") },
                            onClick = {
                                onAttachmentMenuChange(false)
                                onQuickReply()
                            }
                        )
                    }
                }
            }

            BasicTextField(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 35.dp)
                    .onFocusChanged { state ->
                        if (state.isFocused) onEditorFocused()
                    }
                    .then(
                        focusRequester?.let { requester ->
                            Modifier.focusRequester(requester)
                        } ?: Modifier
                    )
                    .onPreviewKeyEvent { event ->
                        val isUndo = event.type == KeyEventType.KeyDown &&
                            event.isCtrlPressed &&
                            event.key == Key.Z &&
                            !event.isShiftPressed

                        val isRedo = event.type == KeyEventType.KeyDown &&
                            event.isCtrlPressed &&
                            (event.key == Key.Y || (event.isShiftPressed && event.key == Key.Z))

                        if (isRedo && onRedo != null) {
                            onRedo()
                            return@onPreviewKeyEvent true
                        }

                        if (isUndo && onUndo != null) {
                            onUndo()
                            return@onPreviewKeyEvent true
                        }

                        val isPaste = event.type == KeyEventType.KeyDown &&
                            event.isCtrlPressed && event.key == Key.V

                        if (isPaste && canAttach && onPasteImages()) {
                            return@onPreviewKeyEvent true
                        }

                        if (
                            event.type == KeyEventType.KeyDown &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                            !event.isShiftPressed
                        ) {
                            onSend()
                            true
                        } else {
                            false
                        }
                    },
                value = TextFieldValue(
                    // Formatting is drawn by the field itself, unless custom
                    // emoji are present: those need the sticker overlay, which
                    // renders the formatting on its own.
                    annotatedString = if (inputCustomEmojis.isEmpty()) {
                        inputFormatting.toComposerText(
                            text = input,
                            linkColor = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        androidx.compose.ui.text.AnnotatedString(input)
                    },
                    selection = TextRange(
                        start = inputSelection.start.coerceIn(0, input.length),
                        end = inputSelection.end.coerceIn(0, input.length)
                    )
                ),
                onValueChange = { value ->
                    onInputChange(value.text, value.selection)
                },
                enabled = !isSending,
                maxLines = 10,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),

                // With custom emoji in the draft the field text is drawn by
                // the overlay below, which can render them as stickers; the
                // field keeps the caret and selection.
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = if (inputCustomEmojis.isEmpty()) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        Color.Transparent
                    }
                ),

                decorationBox = { innerTextField ->
                    Box {
                        if (inputCustomEmojis.isNotEmpty()) {
                            CustomEmojiMessageText(
                                modifier = Modifier.fillMaxWidth(),
                                text = input,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                emojis = inputCustomEmojis,
                                formatting = inputFormatting,
                                data = inputEmojiData,
                                adaptiveEmojis = inputEmojiAdaptive
                            )
                        }

                        innerTextField()

                        if (input.isEmpty()) {
                            Text(
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Normal,
                                color = MaterialTheme.colorScheme.secondary,
                                text = if (hasAttachments) {
                                    "Add a caption..."
                                } else {
                                    "Write a message..."
                                }
                            )
                        }
                    }
                }
            )

            IconButton(
                modifier = Modifier
                    .onGloballyPositioned { coordinates ->
                        onEmojiAnchorChanged(coordinates.boundsInWindow())
                    }
                    .hoverable(emojiButtonInteraction),
                onClick = {
                    // The picker takes the keyboard's place: showing both at
                    // once would squeeze the picker to a sliver.
                    if (!showEmojiPicker) {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    }

                    onToggleEmojiPicker()
                }
            ) {
                Icon(
                    tint = if (showEmojiPicker) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                    imageVector = mood_icon,
                    contentDescription = "Emoji and stickers"
                )
            }

            AnimatedVisibility(input.isEmpty() && !hasAttachments) {
                val recordInteraction = remember { MutableInteractionSource() }
                // The gesture scope is restricted, so the ripple interactions
                // are emitted from the composable's own scope.
                val recordScope = rememberCoroutineScope()

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        // The gesture is hand-rolled, so the ripple is driven
                        // by the press interactions emitted below.
                        .indication(
                            interactionSource = recordInteraction,
                            indication = LocalIndication.current
                        )
                        .pointerInput(videoMessageMode, isRecording) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val press = PressInteraction.Press(down.position)
                                recordScope.launch { recordInteraction.emit(press) }

                                // A tap switches the button between voice notes
                                // and circle video notes; holding it starts a
                                // recording in the selected mode that keeps
                                // running after the finger is lifted.
                                val releasedEarly = withTimeoutOrNull(350L) {
                                    waitForUpOrCancellation()
                                }

                                if (releasedEarly != null) {
                                    recordScope.launch {
                                        recordInteraction.emit(PressInteraction.Release(press))
                                    }

                                    // A platform without video notes keeps
                                    // the button on voice instead of switching
                                    // to a mode that cannot record.
                                    if (!isRecording && supportsVideoMessages) {
                                        onToggleVideoMessageMode()
                                    }

                                    return@awaitEachGesture
                                }

                                onBeginRecording(
                                    if (videoMessageMode && supportsVideoMessages) {
                                        MediaRecordingKind.VideoNote
                                    } else {
                                        MediaRecordingKind.Voice
                                    }
                                )

                                val up = waitForUpOrCancellation()

                                recordScope.launch {
                                    recordInteraction.emit(
                                        if (up != null) {
                                            PressInteraction.Release(press)
                                        } else {
                                            PressInteraction.Cancel(press)
                                        }
                                    )
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        tint = MaterialTheme.colorScheme.secondary,
                        imageVector = if (videoMessageMode && supportsVideoMessages) {
                            videocam_icon
                        } else {
                            microphone_icon
                        },
                        contentDescription = when {
                            !supportsVideoMessages -> "Hold to record a voice message"
                            videoMessageMode ->
                                "Tap to switch to voice messages, hold to record a video message"
                            else ->
                                "Tap to switch to video messages, hold to record a voice message"
                        }
                    )
                }
            }
        }

        AnimatedVisibility(input.isNotEmpty() || hasAttachments) {
            SendButton(
                enabled = (input.isNotBlank() || hasAttachments) && !isSending,
                isSending = isSending,
                onSend = onSend,
                onSchedule = onSchedule,
                onSendSilently = onSendSilently
            )
        }
    }
}

