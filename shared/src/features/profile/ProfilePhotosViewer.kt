package com.mrboomdev.scrollix.features.profile

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.fetchUrlBytes
import com.mrboomdev.scrollix.ui.components.BytesImage
import com.mrboomdev.scrollix.ui.components.FullscreenMediaEntry
import com.mrboomdev.scrollix.ui.components.FullscreenMediaViewer
import com.mrboomdev.scrollix.ui.components.MediaImage

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale

/**
 * Opens the profile photo straight in the app's fullscreen viewer. The old
 * intermediate gallery made the reader tap twice and kept its own pager, so
 * the viewer is the only surface now: it loads the photo list, shows it, and
 * falls back to the profile's current avatar when the provider exposes no
 * list (MAX).
 *
 * Groups and channels have no enumerable photo history in the provider API,
 * so [userId] is null for them and the current chat avatar is the one page.
 */
@Composable
internal fun ProfilePhotosViewer(
    userId: Long?,
    session: AccountSession?,
    fallbackAvatar: Avatar?,
    onFinished: () -> Unit
) {
    LaunchedEffect(userId, session, fallbackAvatar) {
        val photos = userId?.let { id ->
            session?.loadProfilePhotos(id)
                ?.getOrDefault(emptyList())
                .orEmpty()
        }.orEmpty()

        if (photos.isNotEmpty()) {
            FullscreenMediaViewer.show(
                entries = photos.map { photo -> photo.profilePhotoEntry(session) },
                index = 0
            )

            onFinished()
            return@LaunchedEffect
        }

        val bytes = fallbackAvatar?.image
            ?: fallbackAvatar?.url?.let { url -> fetchUrlBytes(url) }

        if (bytes != null) {
            FullscreenMediaViewer.show(
                entries = listOf(
                    FullscreenMediaEntry(
                        content = { modifier, _ ->
                            BytesImage(
                                bytes = bytes,
                                contentDescription = "Profile photo",
                                modifier = modifier,
                                contentScale = ContentScale.Fit
                            )
                        },
                        saveBytes = { bytes },
                        saveName = "profile-photo.jpg"
                    )
                ),
                index = 0
            )
        }

        onFinished()
    }
}

/** One profile photo as a page of the shared fullscreen viewer. */
private fun MessageMedia.profilePhotoEntry(
    session: AccountSession?
): FullscreenMediaEntry {
    val uniqueId = fileUniqueId ?: previewUniqueId

    return FullscreenMediaEntry(
        content = { modifier, _ ->
            MediaImage(
                session = session,
                fileId = fileId,
                uniqueId = uniqueId,
                contentDescription = null,
                modifier = modifier,
                contentScale = ContentScale.Fit
            )
        },
        thumbnail = { modifier ->
            Box(modifier) {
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
                        uniqueId = previewUniqueId ?: uniqueId,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        },
        saveBytes = fileId?.let { id ->
            suspend { session?.loadMediaBytes(fileId = id, uniqueId = uniqueId) }
        },
        saveName = "profile-photo.jpg"
    )
}
