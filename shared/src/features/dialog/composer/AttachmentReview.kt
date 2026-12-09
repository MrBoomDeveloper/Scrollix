package com.mrboomdev.scrollix.features.dialog.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mrboomdev.scrollix.data.model.CustomEmojiSpan
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.readFileBytes
import com.mrboomdev.scrollix.features.dialog.MaxAlbumAttachments
import com.mrboomdev.scrollix.features.dialog.message.CustomEmojiMessageText
import com.mrboomdev.scrollix.isDesktopPlatform
import com.mrboomdev.scrollix.platform.files.PickedFile
import com.mrboomdev.scrollix.ui.components.AnchoredPickerPopup
import com.mrboomdev.scrollix.ui.components.BytesImage
import com.mrboomdev.scrollix.ui.components.EmojiPicker
import com.mrboomdev.scrollix.ui.components.EmojiPickerDialog
import com.mrboomdev.scrollix.ui.icons.close_icon
import com.mrboomdev.scrollix.ui.icons.edit_icon
import com.mrboomdev.scrollix.ui.icons.mood_icon
import com.mrboomdev.scrollix.ui.icons.view_list_icon
import com.mrboomdev.scrollix.ui.icons.visibility_icon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentReviewDialog(
    attachments: List<PendingAttachment>,
    caption: String,
    captionCustomEmojis: List<CustomEmojiSpan> = emptyList(),
    captionEmojiData: Map<Long, ByteArray> = emptyMap(),
    captionEmojiAdaptive: Set<Long> = emptySet(),
    isSending: Boolean,
    /** Live upload fraction per attachment path. */
    uploadProgress: Map<String, Float> = emptyMap(),
    /** The send of these rows was paused from this sheet. */
    sendPaused: Boolean = false,
    /** A permanent failure of this send; the rows stay for a retry. */
    sendError: String? = null,
    /** Whether photos of this send are compressed by the provider. */
    compressPhotos: Boolean = true,
    onCompressPhotosChange: ((Boolean) -> Unit)? = null,
    /** Whether this provider can hide an attachment behind a spoiler. */
    supportsSpoilers: Boolean = false,
    /** Flips the spoiler of one row; null hides the action. */
    onToggleSpoiler: ((Int) -> Unit)? = null,
    isMobile: Boolean,
    session: AccountSession?,
    onCaptionChange: (String) -> Unit,
    onInsertEmoji: (fallback: String, emojiId: Long?) -> Unit,
    onAddImages: () -> Unit,
    onAddFiles: () -> Unit,
    /** Moves an attachment in the album; the order is the order it is sent. */
    onMove: (from: Int, to: Int) -> Unit,
    /** Opens the photo editor for a row; null hides the action. */
    onEditImage: ((Int) -> Unit)? = null,
    /** Opens the video trimmer for a row; null hides the action. */
    onTrimVideo: ((Int) -> Unit)? = null,
    /** Pauses the in-flight send; null hides the action. */
    onPauseSend: (() -> Unit)? = null,
    /** Continues a paused send; null hides the action. */
    onResumeSend: (() -> Unit)? = null,
    onRemove: (Int) -> Unit,
    onDiscard: () -> Unit,
    onSend: () -> Unit,
    /** Opens the schedule picker; null hides the option. */
    onSchedule: (() -> Unit)? = null,
    /** Sends without a notification; null hides the option. */
    onSendSilently: (() -> Unit)? = null
) {
    var showEmojiPicker by remember { mutableStateOf(false) }

    // Desktop opens the picker on hover as a panel above the button; a phone
    // keeps the sheet that takes the keyboard's place.
    val isDesktop = isDesktopPlatform()
    var emojiAnchor by remember { mutableStateOf<Rect?>(null) }
    val emojiButtonInteraction = remember { MutableInteractionSource() }
    val emojiPickerInteraction = remember { MutableInteractionSource() }
    val isEmojiButtonHovered by emojiButtonInteraction.collectIsHoveredAsState()
    val isEmojiPickerHovered by emojiPickerInteraction.collectIsHoveredAsState()
    val showAnchoredPicker = isDesktop &&
        (showEmojiPicker || isEmojiButtonHovered || isEmojiPickerHovered)

    LaunchedEffect(isEmojiButtonHovered) {
        if (isDesktop && isEmojiButtonHovered) showEmojiPicker = true
    }

    LaunchedEffect(isEmojiButtonHovered, isEmojiPickerHovered) {
        if (!isDesktop || isEmojiButtonHovered || isEmojiPickerHovered) return@LaunchedEffect
        if (!showEmojiPicker) return@LaunchedEffect

        delay(180)
        showEmojiPicker = false
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
                    Text(
                        text = "Send ${attachments.size} " +
                            if (attachments.size == 1) "attachment" else "attachments",
                        style = MaterialTheme.typography.titleMedium
                    )

                    if (sendError != null) {
                        Text(
                            text = sendError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    // The rows belong to an outbox entry once sending starts,
                    // so reordering or removing them would desync the album.
                    val isBusy = isSending || sendPaused || sendError != null

                    // Compression is a device-wide preference (Settings → Data
                    // and network), so the review no longer repeats the switch.

                    // The album order is fixed by dragging, which is also the
                    // order the attachments are sent in. Photos picked as
                    // photos reorder in a grid; files keep the row list.
                    val isPhotoMode = attachments.isNotEmpty() &&
                        attachments.all { row -> row.asPhoto }

                    if (isPhotoMode) {
                        val gridState = rememberLazyGridState()
                        val gridReorderState = rememberReorderableLazyGridState(gridState) { from, to ->
                            if (!isBusy) {
                                onMove(from.index, to.index)
                            }
                        }

                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(minSize = 96.dp),
                            modifier = Modifier.heightIn(max = 320.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(
                                items = attachments,
                                key = { _, attachment -> attachment.file.path }
                            ) { index, attachment ->
                                ReorderableItem(
                                    state = gridReorderState,
                                    key = attachment.file.path
                                ) { isDragging ->
                                    PhotoGridCell(
                                        modifier = Modifier
                                            .longPressDraggableHandle(enabled = !isBusy)
                                            .background(
                                                if (isDragging) {
                                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                                } else {
                                                    Color.Transparent
                                                }
                                            ),
                                        index = index,
                                        attachment = attachment,
                                        isSending = isSending,
                                        onEditImage = onEditImage?.let { edit ->
                                            { edit(index) }
                                        },
                                        supportsSpoilers = supportsSpoilers && compressPhotos,
                                        onToggleSpoiler = onToggleSpoiler?.let { toggle ->
                                            { toggle(index) }
                                        },
                                        onRemove = { onRemove(index) }
                                    )
                                }
                            }
                        }
                    } else {
                        // The library owns the drag gesture and auto-scroll;
                        // the arrows that used to move rows are gone.
                        val listState = rememberLazyListState()
                        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
                            if (!isBusy) {
                                onMove(from.index, to.index)
                            }
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(
                                items = attachments,
                                key = { _, attachment -> attachment.file.path }
                            ) { index, attachment ->
                                ReorderableItem(
                                    state = reorderState,
                                    key = attachment.file.path
                                ) { isDragging ->
                                    AttachmentReviewRow(
                                        modifier = Modifier.background(
                                            if (isDragging) {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            } else {
                                                Color.Transparent
                                            }
                                        ),
                                        index = index,
                                        attachment = attachment,
                                        isSending = isSending,
                                        uploadProgress = uploadProgress[attachment.file.path],
                                        isPaused = sendPaused,
                                        isFailed = sendError != null,
                                        compressPhotos = compressPhotos,
                                        dragHandleModifier = Modifier.longPressDraggableHandle(
                                            enabled = !isBusy
                                        ),
                                        onEditImage = onEditImage?.let { edit ->
                                            { edit(index) }
                                        },
                                        onTrimVideo = onTrimVideo?.let { trim ->
                                            { trim(index) }
                                        },
                                        supportsSpoilers = supportsSpoilers,
                                        onToggleSpoiler = onToggleSpoiler?.let { toggle ->
                                            { toggle(index) }
                                        },
                                        onRemove = { onRemove(index) }
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CaptionField(
                            modifier = Modifier.weight(1f),
                            caption = caption,
                            customEmojis = captionCustomEmojis,
                            emojiData = captionEmojiData,
                            adaptiveEmojis = captionEmojiAdaptive,
                            onCaptionChange = onCaptionChange
                        )

                        IconButton(
                            modifier = Modifier
                                .onGloballyPositioned { coordinates ->
                                    emojiAnchor = coordinates.boundsInWindow()
                                }
                                .hoverable(emojiButtonInteraction),
                            enabled = session != null,
                            onClick = {
                                // The picker replaces the keyboard instead of
                                // sharing the screen with it.
                                keyboardController?.hide()
                                focusManager.clearFocus()
                                showEmojiPicker = true
                            }
                        ) {
                            Icon(
                                imageVector = mood_icon,
                                contentDescription = "Insert emoji"
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = !isBusy &&
                                    attachments.size < MaxAlbumAttachments,
                                onClick = onAddImages
                            ) {
                                Text("Add photos")
                            }

                            TextButton(
                                enabled = !isBusy &&
                                    attachments.size < MaxAlbumAttachments,
                                onClick = onAddFiles
                            ) {
                                Text("Add files")
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = !isSending,
                                onClick = onDiscard
                            ) {
                                Text("Discard")
                            }

                            if (isSending && onPauseSend != null) {
                                TextButton(onClick = onPauseSend) {
                                    Text("Pause")
                                }
                            } else if (sendPaused && onResumeSend != null) {
                                TextButton(onClick = onResumeSend) {
                                    Text("Resume")
                                }
                            }

                            SendButton(
                                enabled = !isSending,
                                isSending = isSending,
                                onSend = onSend,
                                onSchedule = onSchedule,
                                onSendSilently = onSendSilently
                            )
                        }
                    }
        }
    }

    if (isMobile) {
        val sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { value -> value != SheetValue.Hidden }
        )

        // The review sheet blocks back/drag dismissal: the only ways out are
        // Send and Discard, matching the desktop modal.
        ModalBottomSheet(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            onDismissRequest = {},
            sheetState = sheetState
        ) {
            content()
        }
    } else {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    // Taps outside the card are swallowed, not treated as dismiss.
                    .clickable {},
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    content()
                }
            }
        }
    }

    if (!isDesktop) {
        if (showEmojiPicker && session != null) {
            EmojiPickerDialog(
                session = session,
                // An attachment caption is plain text: stickers and GIFs cannot
                // be inserted into it, so only the emoji tab belongs here.
                emojiOnly = true,
                onDismiss = { showEmojiPicker = false },
                onEmojiSelected = { emoji ->
                    onInsertEmoji(emoji, null)
                    showEmojiPicker = false
                },
                onCustomEmojiSelected = { emojiId, fallback ->
                    onInsertEmoji(fallback, emojiId)
                    showEmojiPicker = false
                }
            )
        }
    } else if (session != null) {
        // Composed even while folded so the panel animates away instead of
        // disappearing the frame the pointer leaves it.
        AnchoredPickerPopup(
            anchor = emojiAnchor,
            visible = showAnchoredPicker,
            onDismiss = { showEmojiPicker = false }
        ) {
            EmojiPicker(
                modifier = Modifier
                    .width(360.dp)
                    .heightIn(max = 360.dp)
                    .hoverable(emojiPickerInteraction),
                session = session,
                emojiOnly = true,
                onEmojiSelected = { emoji ->
                    onInsertEmoji(emoji, null)
                    showEmojiPicker = false
                },
                onCustomEmojiSelected = { emojiId, fallback ->
                    onInsertEmoji(fallback, emojiId)
                    showEmojiPicker = false
                },
                onStickerSelected = {},
                onAnimationSelected = {}
            )
        }
    }
}

/**
 * The caption field. Custom emoji are drawn by an overlay, exactly like the
 * composer, so a caption shows the same stickers before it is sent.
 */
@Composable
private fun CaptionField(
    caption: String,
    customEmojis: List<CustomEmojiSpan>,
    emojiData: Map<Long, ByteArray>,
    adaptiveEmojis: Set<Long>,
    onCaptionChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // The caret and selection are local: the caption itself lives in the
    // shared composer state, which the emoji picker also appends to.
    var value by remember {
        mutableStateOf(TextFieldValue(caption, TextRange(caption.length)))
    }

    LaunchedEffect(caption) {
        if (value.text != caption) {
            value = TextFieldValue(caption, TextRange(caption.length))
        }
    }

    BasicTextField(
        modifier = modifier,
        value = value,
        onValueChange = { updated ->
            value = updated
            onCaptionChange(updated.text)
        },
        maxLines = 4,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        // With custom emoji present the overlay draws the caption, so the
        // field keeps only the caret and selection.
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = if (customEmojis.isEmpty()) {
                MaterialTheme.colorScheme.onSurface
            } else {
                Color.Transparent
            }
        ),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                if (customEmojis.isNotEmpty()) {
                    CustomEmojiMessageText(
                        modifier = Modifier.fillMaxWidth(),
                        text = caption,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        emojis = customEmojis,
                        data = emojiData,
                        adaptiveEmojis = adaptiveEmojis
                    )
                }

                innerTextField()

                if (caption.isEmpty()) {
                    Text(
                        text = "Caption (optional)",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
    )
}

/**
 * One attachment in the review list: its thumbnail (or file type), the album
 * position and a drag handle. Dragging the handle moves the row along the
 * single vertical axis, which is the album order.
 */
@Composable
private fun AttachmentReviewRow(
    index: Int,
    attachment: PendingAttachment,
    isSending: Boolean,
    uploadProgress: Float? = null,
    isPaused: Boolean = false,
    isFailed: Boolean = false,
    compressPhotos: Boolean = true,
    dragHandleModifier: Modifier,
    modifier: Modifier = Modifier,
    supportsSpoilers: Boolean = false,
    onToggleSpoiler: (() -> Unit)? = null,
    onEditImage: (() -> Unit)? = null,
    onTrimVideo: (() -> Unit)? = null,
    onRemove: () -> Unit
) {
    val isImage = attachment.asPhoto ||
        attachment.file.mimeType?.startsWith("image/") == true
    val isVideo = attachment.file.mimeType?.startsWith("video/") == true
    var preview by remember(attachment.file.path) { mutableStateOf<ByteArray?>(null) }

    LaunchedEffect(attachment.file.path, isImage) {
        if (!isImage) {
            preview = null
            return@LaunchedEffect
        }

        preview = withContext(Dispatchers.IO) {
            readFileBytes(attachment.file.path)
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            val image = preview

            if (image != null) {
                BytesImage(
                    bytes = image,
                    contentDescription = attachment.file.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = attachment.file.extensionLabel(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            // The number is the position in the album, which is also the
            // order the attachments are sent.
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(2.dp)
                    .size(16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = attachment.file.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val status = when {
                isFailed -> "Not sent"
                isPaused -> "Paused"
                uploadProgress != null -> "Uploading ${(uploadProgress * 100).toInt()}%"
                isSending -> "Uploading"
                else -> null
            }

            val kindLabel = when {
                !attachment.asPhoto -> "File"
                compressPhotos -> "Photo"
                else -> "Photo · sent as file"
            }

            Text(
                text = listOfNotNull(kindLabel, status).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = if (isFailed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.secondary
                }
            )
        }

        val isLocked = isSending || isPaused || isFailed

        // A spoiler is a per-photo choice on the server, so it is only offered
        // for pictures and only where the provider can store it.
        if (isImage && attachment.asPhoto && compressPhotos && !isLocked &&
            supportsSpoilers && onToggleSpoiler != null
        ) {
            TextButton(onClick = onToggleSpoiler) {
                Text(
                    text = if (attachment.isSpoiler) "Spoiler ✓" else "Spoiler",
                    color = if (attachment.isSpoiler) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            }
        }

        if (isImage && !isLocked && onEditImage != null) {
            TextButton(onClick = onEditImage) {
                Text("Edit")
            }
        }

        if (isVideo && !isLocked && onTrimVideo != null) {
            TextButton(onClick = onTrimVideo) {
                Text("Trim")
            }
        }

        // Holding the handle drags the row; the rest of it stays tappable.
        Icon(
            modifier = Modifier
                .size(20.dp)
                .then(dragHandleModifier),
            imageVector = view_list_icon,
            tint = MaterialTheme.colorScheme.secondary,
            contentDescription = "Drag to reorder"
        )

        IconButton(
            enabled = !isSending && !isPaused && !isFailed,
            onClick = onRemove
        ) {
            Icon(
                imageVector = close_icon,
                contentDescription = "Remove attachment"
            )
        }
    }
}

internal fun PickedFile.extensionLabel(): String {
    val extension = name.substringAfterLast('.', "")
        .takeIf { it.isNotBlank() && it.length <= 5 }
        ?: return "FILE"

    return extension.uppercase()
}

internal data class PendingAttachment(
    val file: PickedFile,
    val asPhoto: Boolean,
    /** The reader sees a spoiler cover until tapping the picture. */
    val isSpoiler: Boolean = false
)

/**
 * One photo of the album grid: the picture, its position and the actions that
 * belong to that single row. A long press drags it to another position.
 */
@Composable
private fun PhotoGridCell(
    index: Int,
    attachment: PendingAttachment,
    isSending: Boolean,
    modifier: Modifier = Modifier,
    supportsSpoilers: Boolean = false,
    onToggleSpoiler: (() -> Unit)? = null,
    onEditImage: (() -> Unit)? = null,
    onRemove: () -> Unit
) {
    var preview by remember(attachment.file.path) { mutableStateOf<ByteArray?>(null) }

    LaunchedEffect(attachment.file.path) {
        preview = withContext(Dispatchers.IO) {
            readFileBytes(attachment.file.path)
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        val image = preview

        if (image != null) {
            BytesImage(
                bytes = image,
                contentDescription = attachment.file.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = attachment.file.extensionLabel(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // The review shows the same cover the readers get, so a spoiler is
        // visible before the message is sent. Drawn before the controls so
        // they stay tappable above it.
        if (attachment.isSpoiler) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Spoiler",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
            }
        }

        Text(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(4.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 5.dp),
            text = "${index + 1}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White
        )

        if (!isSending) {
            IconButton(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                onClick = onRemove
            ) {
                Icon(
                    modifier = Modifier.size(16.dp),
                    imageVector = close_icon,
                    contentDescription = "Remove",
                    tint = Color.White
                )
            }
        }

        if (!isSending && onEditImage != null) {
            IconButton(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(2.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                onClick = onEditImage
            ) {
                Icon(
                    modifier = Modifier.size(16.dp),
                    imageVector = edit_icon,
                    contentDescription = "Edit photo",
                    tint = Color.White
                )
            }
        }

        if (!isSending && supportsSpoilers && onToggleSpoiler != null) {
            IconButton(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                onClick = onToggleSpoiler
            ) {
                Icon(
                    modifier = Modifier.size(16.dp),
                    imageVector = visibility_icon,
                    contentDescription = if (attachment.isSpoiler) {
                        "Remove spoiler"
                    } else {
                        "Mark as spoiler"
                    },
                    tint = if (attachment.isSpoiler) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.White
                    }
                )
            }
        }

    }
}