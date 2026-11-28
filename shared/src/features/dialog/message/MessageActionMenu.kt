package com.mrboomdev.scrollix.features.dialog.message

import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.MessageReactionOption
import com.mrboomdev.scrollix.data.model.MessageSendState
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.ui.AdaptiveLayoutSize
import com.mrboomdev.scrollix.ui.icons.close_icon
import com.mrboomdev.scrollix.ui.icons.content_copy_icon
import com.mrboomdev.scrollix.ui.icons.delete_icon
import com.mrboomdev.scrollix.ui.icons.done_all_icon
import com.mrboomdev.scrollix.ui.icons.edit_icon
import com.mrboomdev.scrollix.ui.icons.forward_icon
import com.mrboomdev.scrollix.ui.icons.info_icon
import com.mrboomdev.scrollix.ui.icons.keep_icon
import com.mrboomdev.scrollix.ui.icons.keep_off_icon
import com.mrboomdev.scrollix.ui.icons.reply_icon
import com.mrboomdev.scrollix.ui.icons.select_check_box_icon
import com.mrboomdev.scrollix.ui.icons.translate_icon

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalFlexBoxApi

/**
 * The message action menu. It lives apart from the bubble so the bubble file
 * only lays a message out; every action is a callback the caller supplies, and
 * an action the client cannot perform is simply absent.
 */
@OptIn(ExperimentalFlexBoxApi::class)
@Composable
internal fun MessageActionMenu(
    expanded: Boolean,
    offset: DpOffset,
    onDismiss: () -> Unit,
    onReport: () -> Unit,
    message: ChatMessage,
    dialogKind: DialogKind,
    session: AccountSession?,
    customEmojiData: Map<Long, ByteArray>,
    customEmojiAdaptive: Set<Long>,
    isPinned: Boolean,
    isSending: Boolean,
    isTranslating: Boolean,
    translatedText: String?,
    isTranslationHidden: Boolean,
    readTimestamp: Long?,
    usedEmojiPacks: List<EmojiPackEntry>,
    onReaction: ((MessageReactionOption) -> Unit)?,
    onCancelSend: (() -> Unit)?,
    onRetrySend: (() -> Unit)?,
    onReply: (() -> Unit)?,
    onOpenThread: (() -> Unit)?,
    onForward: (() -> Unit)?,
    onCopyLink: (() -> Unit)?,
    onSelectText: (() -> Unit)?,
    onTranslate: (() -> Unit)?,
    onShowDetails: (() -> Unit)?,
    onPin: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onSelect: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onOpenStickerSet: ((Long) -> Unit)?
) {
    val clipboard = LocalClipboardManager.current

    DropdownMenu(
        offset = offset,
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp)
    ) {
        if (onReaction != null && !isSending) {
            ReactionPickerRow(
                message = message,
                data = customEmojiData,
                adaptiveEmojis = customEmojiAdaptive,
                session = session,
                isChannel = dialogKind == DialogKind.Channel,
                onReaction = { option ->
                    onDismiss()
                    onReaction(option)
                }
            )

            HorizontalDivider()
        }

        FlexBox(
                modifier = Modifier.fillMaxWidth()
            ) {
                @Composable
                fun action(
                    text: String, 
                    icon: ImageVector, 
                    onClick: () -> Unit
                ) {
                    TextButton(
                        shape = RectangleShape,

                        modifier = Modifier.flex { 
                            grow(1f)
                        },

                        onClick = {
                            onDismiss()
                            onClick()
                        }
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                modifier = Modifier.size(24.dp),
                                imageVector = icon,
                                contentDescription = null
                            )

                            Text(
                                style = MaterialTheme.typography.labelMedium,
                                text = text
                            )
                        }
                    }
                }

                if (isSending) {
                    if (onCancelSend != null) {
                        action(
                            text = "Cancel",
                            icon = close_icon,
                            onClick = onCancelSend
                        )
                    }
                } else {
                    if (
                        message.sendState == MessageSendState.Failed &&
                        onRetrySend != null
                    ) {
                        action(
                            text = "Retry",
                            icon = done_all_icon,
                            onClick = onRetrySend
                        )
                    }

                    if(onReply != null) {
                        action(
                            text = "Reply",
                            icon = reply_icon,
                            onClick = onReply
                        )
                    }

                    if (onOpenThread != null) {
                        action(
                            text = "Thread",
                            icon = reply_icon,
                            onClick = onOpenThread
                        )
                    }

                    if(onForward != null) {
                        action(
                            text = "Forward",
                            icon = forward_icon,
                            onClick = onForward
                        )
                    }

                    if (message.text.isNotBlank() && !message.isService) {
                        action(
                            text = "Copy",
                            icon = content_copy_icon,
                            onClick = {
                                clipboard.setText(AnnotatedString(message.text))
                            }
                        )
                    }

                    if (onCopyLink != null) {
                        action(
                            text = "Copy link",
                            icon = content_copy_icon,
                            onClick = onCopyLink
                        )
                    }

                    if (onSelectText != null) {
                        action(
                            text = "Select text",
                            icon = content_copy_icon,
                            onClick = onSelectText
                        )
                    }

                    if (
                        onTranslate != null &&
                        message.text.isNotBlank() &&
                        !message.isService
                    ) {
                        action(
                            text = when {
                                isTranslating -> "Translating…"
                                translatedText == null -> "Translate"
                                isTranslationHidden -> "Show translation"
                                else -> "Show original"
                            },
                            icon = translate_icon,
                            onClick = onTranslate
                        )
                    }

                    if (onShowDetails != null) {
                        action(
                            text = "Message details",
                            icon = info_icon,
                            onClick = onShowDetails
                        )
                    }
                }
            }

            @Composable
            fun action(
                text: String,
                icon: ImageVector,
                onClick: () -> Unit
            ) {
                DropdownMenuItem(
                    colors = MenuDefaults.itemColors(
                        leadingIconColor = MaterialTheme.colorScheme.primary,
                        textColor = MaterialTheme.colorScheme.primary
                    ),

                    leadingIcon = {
                        Icon(
                            imageVector = icon,
                            contentDescription = null
                        )
                    },

                    text = {
                        Text(
                            text = text
                        )
                    },

                    onClick = {
                        onDismiss()
                        onClick()
                    }
                )
            }

            if (!isSending) {
                if (onPin != null) {
                    action(
                        text = if (isPinned) "Unpin" else "Pin",
                        icon = if(isPinned) keep_off_icon else keep_icon,
                        onClick = onPin
                    )
                }

                if (onEdit != null) {
                    action(
                        text = "Edit",
                        icon = edit_icon,
                        onClick = onEdit
                    )
                }

                if (onSelect != null) {
                    action(
                        text = "Select",
                        icon = select_check_box_icon,
                        onClick = onSelect
                    )
                }

                if (onDelete != null) {
                    action(
                        text = "Delete",
                        icon = delete_icon,
                        onClick = onDelete
                    )
                }

                if (
                    session?.supportsReporting == true &&
                    !message.isService &&
                    !isSending
                ) {
                    action(
                        text = "Report",
                        icon = info_icon,
                        onClick = { onReport() }
                    )
                }
            }

            // A sticker already names its own pack in the bubble, so
            // this block would only repeat it.
            val isStickerMessage = message.allMedia.any { media ->
                media.kind == MessageMediaKind.Sticker
            }

            if (
                usedEmojiPacks.isNotEmpty() &&
                onOpenStickerSet != null &&
                !isStickerMessage
            ) {
                EmojiPacksMenuSection(
                    entries = usedEmojiPacks,
                    session = session,
                    onOpen = { setId -> onOpenStickerSet.invoke(setId) }
                )
            }

            if(readTimestamp != null) {
                HorizontalDivider()

                MessageMenuTimestamps(
                    readTimestamp = readTimestamp
                )   
            }
    }
}
