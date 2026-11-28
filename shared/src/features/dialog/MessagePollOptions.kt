package com.mrboomdev.scrollix.features.dialog

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mrboomdev.scrollix.data.model.DialogFolderEmoji
import com.mrboomdev.scrollix.data.model.DialogFolderEmojiFormat
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.MessagePollInfo
import com.mrboomdev.scrollix.data.model.MessagePollOptionInfo
import com.mrboomdev.scrollix.data.model.MessageStickerFormat
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.features.dialog.message.CustomEmojiMessageText
import com.mrboomdev.scrollix.features.home.FolderEmojiImage
import com.mrboomdev.scrollix.ui.components.BytesImage
import com.mrboomdev.scrollix.ui.components.MediaImage
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun PollOptionRow(
    option: MessagePollOptionInfo,
    showResults: Boolean,
    isCorrect: Boolean,
    customEmojiData: Map<Long, ByteArray>,
    customEmojiAdaptive: Set<Long> = emptySet(),
    session: AccountSession?,
    accent: Color,
    contentColor: Color,
    secondaryColor: Color,
    onClick: (() -> Unit)? = null
) {
    val fraction = (option.votePercentage / 100f).coerceIn(0f, 1f)
    val isHighlighted = option.isChosen || isCorrect

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.06f))
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .then(
                if (showResults && fraction > 0f) {
                    Modifier.drawBehind {
                        drawRect(
                            color = accent.copy(
                                alpha = if (option.isChosen) 0.28f else 0.16f
                            ),
                            size = Size(size.width * fraction, size.height)
                        )
                    }
                } else {
                    Modifier
                }
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            option.media?.let { optionMedia ->
                PollOptionMedia(media = optionMedia, session = session)
            }

            CompositionLocalProvider(
                LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isHighlighted) FontWeight.SemiBold else FontWeight.Normal
                ),
                LocalContentColor provides if (option.isChosen) accent else contentColor
            ) {
                CustomEmojiMessageText(
                    modifier = Modifier.weight(1f),
                    text = option.text,
                    emojis = option.customEmojis,
                    data = customEmojiData,
                    adaptiveEmojis = customEmojiAdaptive
                )
            }

            if (showResults) {
                Text(
                    text = "${option.votePercentage}%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isHighlighted) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (option.isChosen) accent else secondaryColor
                )
            }

            if (isCorrect) {
                Text(
                    text = "✓",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent
                )
            }
        }
    }
}


@Composable
internal fun PollOptionMedia(
    media: MessageMedia,
    session: AccountSession?
) {
    if (media.kind == MessageMediaKind.Sticker) {
        var data by remember(media.fileId, session) { mutableStateOf<ByteArray?>(null) }

        LaunchedEffect(media.fileId, session) {
            data = session?.loadMediaBytes(
                fileId = media.fileId,
                uniqueId = media.stickerUniqueId ?: media.fileUniqueId
            )
        }

        val emoji = remember(
            media.fileId,
            data,
            media.stickerFormat,
            media.needsRepainting
        ) {
            DialogFolderEmoji(
                customEmojiId = (media.fileId ?: 0).toLong(),
                offset = 0,
                length = 0,
                fallback = "",
                needsRepainting = media.needsRepainting,
                format = when (media.stickerFormat) {
                    MessageStickerFormat.Tgs -> DialogFolderEmojiFormat.Tgs
                    MessageStickerFormat.Webm -> DialogFolderEmojiFormat.Webm
                    MessageStickerFormat.Webp -> DialogFolderEmojiFormat.Webp
                },
                data = data
            )
        }

        FolderEmojiImage(
            emoji = emoji,
            animate = true,
            size = 28.dp,
            color = Color.Unspecified,
            contentModifier = Modifier.size(28.dp)
        )

        return
    }

    var failed by remember(media.previewFileId, media.minithumbnail) { mutableStateOf(false) }
    val minithumbnail = media.minithumbnail

    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        MediaImage(
            session = session,
            fileId = media.previewFileId ?: media.fileId,
            uniqueId = media.previewUniqueId ?: media.fileUniqueId,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            onError = { failed = true }
        )

        if (failed && minithumbnail != null) {
            BytesImage(
                bytes = minithumbnail,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}


internal fun pollTypeLabel(poll: MessagePollInfo): String {
    val parts = mutableListOf<String>()

    parts += when {
        poll.isQuiz -> "Quiz"
        poll.isAnonymous -> "Anonymous poll"
        else -> "Public poll"
    }

    if (poll.allowsMultipleAnswers) parts += "Multiple answers"
    if (poll.allowsRevoting) parts += "Revoting"
    if (poll.isClosed) parts += "Final results"

    return parts.joinToString(" · ")
}
