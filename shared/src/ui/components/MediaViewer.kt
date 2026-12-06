package com.mrboomdev.scrollix.ui.components

import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.provider.MediaSession

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale

/**
 * The chat's way into the fullscreen viewer: a message photo, one video, or a
 * whole album. Everything it shows is rendered by
 * [com.mrboomdev.scrollix.ui.components.FullscreenMediaViewer], so a chat photo
 * pages and zooms exactly like a feed picture or a profile avatar.
 */
object MediaViewer {
    fun showImage(
        media: MessageMedia,
        session: MediaSession?,
        caption: String = ""
    ) {
        show(listOf(media), 0, session, caption)
    }

    fun showVideo(
        media: MessageMedia,
        session: MediaSession?,
        caption: String = ""
    ) {
        show(listOf(media), 0, session, caption)
    }

    fun showGallery(
        media: List<MessageMedia>,
        initialIndex: Int,
        session: MediaSession?,
        caption: String = ""
    ) {
        show(media, initialIndex, session, caption)
    }

    fun close() = FullscreenMediaViewer.close()

    val isShowing: Boolean
        get() = FullscreenMediaViewer.isShowing

    private fun show(
        media: List<MessageMedia>,
        index: Int,
        session: MediaSession?,
        caption: String
    ) {
        FullscreenMediaViewer.show(
            entries = media.map { item -> item.fullscreenEntry(session, caption) },
            index = index
        )
    }
}

private fun MessageMedia.fullscreenEntry(
    session: MediaSession?,
    caption: String
): FullscreenMediaEntry {
    val imageFileId = fileId ?: previewFileId
    val imageUniqueId = fileUniqueId ?: previewUniqueId

    return FullscreenMediaEntry(
        isVideo = isVideoMedia,
        caption = caption,
        content = { modifier, active ->
            if (isVideoMedia) {
                VideoPlayer(
                    media = this,
                    session = session,
                    modifier = modifier,
                    isActive = active
                )
            } else {
                MediaImage(
                    session = session,
                    fileId = imageFileId,
                    uniqueId = imageUniqueId,
                    contentDescription = null,
                    modifier = modifier,
                    contentScale = ContentScale.Fit
                )
            }
        },
        thumbnail = { modifier ->
            Box(modifier) {
                // The mini preview stays underneath, so a tile that has not
                // loaded yet still shows what it holds.
                minithumbnail?.let { bytes ->
                    BytesImage(
                        bytes = bytes,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                if (previewFileId != null || previewUniqueId != null) {
                    MediaImage(
                        session = session,
                        fileId = previewFileId ?: fileId,
                        uniqueId = previewUniqueId ?: imageUniqueId,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        },
        saveBytes = imageFileId?.let { file ->
            suspend {
                session?.loadMediaBytes(fileId = file, uniqueId = imageUniqueId)
            }
        },
        saveName = savedMediaFileName(this)
    )
}

private val MessageMedia.isVideoMedia: Boolean
    get() = kind == MessageMediaKind.Video ||
        kind == MessageMediaKind.Animation ||
        kind == MessageMediaKind.VideoNote
