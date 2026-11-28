package com.mrboomdev.scrollix.features.dialog

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.features.dialog.media.ChatAnimationPreview
import com.mrboomdev.scrollix.features.dialog.media.ChatSticker
import com.mrboomdev.scrollix.features.dialog.media.ChatVideoPreview
import com.mrboomdev.scrollix.features.dialog.media.SpoilerOverlay
import com.mrboomdev.scrollix.features.dialog.media.loadingBlur
import com.mrboomdev.scrollix.features.dialog.media.mediaSpoilerBlur
import com.mrboomdev.scrollix.ui.components.BytesImage
import com.mrboomdev.scrollix.ui.components.MediaImage
import com.mrboomdev.scrollix.ui.components.MediaLoadingIndicator
import com.mrboomdev.scrollix.ui.components.MediaViewer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

/** Corner radius of photos, videos and GIFs, matching Telegram's bubble. */
internal val MediaCornerRadius = 16.dp


@Composable
internal fun MessageImagePreview(
    media: MessageMedia,
    session: AccountSession?,
    onClick: () -> Unit
) {
    var isLoading by remember(media.previewFileId, media.minithumbnail) {
        mutableStateOf(true)
    }
    var failed by remember(media.previewFileId, media.minithumbnail) { mutableStateOf(false) }
    var revealed by remember(media.fileId, media.fileUniqueId) {
        mutableStateOf(!media.isSpoiler)
    }
    val minithumbnail = media.minithumbnail
    val hasPreview = minithumbnail != null || !failed

    // The preview bitmap can be cropped, so its own ratio must never resize
    // the bubble after it decodes. The dimensions that come with the message
    // are stable, which keeps the list from shifting under the user.
    val aspectRatio = if (media.width > 0 && media.height > 0) {
        (media.width.toFloat() / media.height).coerceIn(0.6f, 2.5f)
    } else {
        // A decoded preview can be cropped, so its ratio is not a stable
        // layout input. Keep one fixed fallback for this message forever.
        4f / 3f
    }

    Box(
        modifier = Modifier
            // Telegram sizes a photo from the bubble width, caps the height
            // at about a third of the screen and crops what does not fit
            // (`ChatMessageCell` caps the photo at `displaySize.y / 3` and
            // keeps the width), so no photo is ever letterboxed.
            .fillMaxWidth()
            .heightIn(min = 60.dp, max = 320.dp)
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(MediaCornerRadius))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(enabled = hasPreview) {
                if (!revealed) revealed = true else onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        if (minithumbnail != null) {
            BytesImage(
                bytes = minithumbnail,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .loadingBlur(isLoading)
                    .mediaSpoilerBlur(!revealed, radius = 26.dp),
                contentScale = ContentScale.Crop
            )
        }

        MediaImage(
            session = session,
            fileId = media.previewFileId,
            uniqueId = media.previewUniqueId,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .mediaSpoilerBlur(!revealed, radius = 26.dp),
            contentScale = ContentScale.Crop,
            onSuccess = {
                isLoading = false
                failed = false
            },
            onError = {
                isLoading = false
                failed = true
            }
        )

        if (!revealed && (minithumbnail != null || !isLoading)) {
            SpoilerOverlay(onReveal = { revealed = true })
        }

        if (failed && minithumbnail == null) {
            Text(
                text = "Image",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        if (isLoading) {
            MediaLoadingIndicator()
        }
    }
}


@Composable
internal fun RichBlockMediaPreview(
    media: MessageMedia,
    session: AccountSession?
) {
    when (media.kind) {
        MessageMediaKind.Photo -> MessageImagePreview(
            media = media,
            session = session
        ) {
            MediaViewer.showImage(media, session)
        }

        MessageMediaKind.Video -> ChatVideoPreview(media, session) {
            MediaViewer.showVideo(media, session)
        }

        MessageMediaKind.Animation -> ChatAnimationPreview(media, session) {
            MediaViewer.showVideo(media, session)
        }

        MessageMediaKind.Sticker -> ChatSticker(media, session)

        else -> Unit
    }
}


internal fun MessageMedia.isGalleryMedia(): Boolean {
    return when (kind) {
        MessageMediaKind.Photo,
        MessageMediaKind.Video,
        MessageMediaKind.Animation,
        MessageMediaKind.VideoNote -> true

        else -> false
    }
}
