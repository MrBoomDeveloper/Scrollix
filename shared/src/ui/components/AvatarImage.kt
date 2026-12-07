package com.mrboomdev.scrollix.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The one avatar outline of the app, chosen as a percentage of the size. */
@Composable
internal fun avatarShape(): Shape {
    val settings by AppSettingsStore.state.collectAsState()
    val percent = settings.avatarCornerPercent.coerceIn(0, 50)

    return remember(percent) { RoundedCornerShape(percent) }
}

@Composable
fun AvatarImage(
	modifier: Modifier,
    avatar: Avatar?
) {
    val shape = avatarShape()
    val bytes = avatar?.image
    val url = avatar?.url
    var loaded by remember(bytes) { mutableStateOf(false) }

    // Keyed on the picture itself, not on the row: a decoded avatar draws in
    // the very frame it is composed, so it never flashes back to initials.
    val cacheKey = remember(bytes) {
        bytes?.let { data -> data.size * 31 + data.contentHashCode() }
    }
    var bitmap by remember(cacheKey) {
        mutableStateOf(cacheKey?.let(AvatarBitmapCache::get))
    }

    LaunchedEffect(cacheKey, bytes) {
        if (bitmap != null || bytes == null || cacheKey == null) return@LaunchedEffect

        val decoded = withContext(Dispatchers.Default) {
			decodeImageBitmap(bytes)
		}

        if (decoded != null) {
            AvatarBitmapCache.put(cacheKey, decoded)
            bitmap = decoded
        }
    }

    Box(
        modifier = modifier
			.defaultMinSize(48.dp, 48.dp)
            .clip(shape)
            .background(avatarColor(avatar?.colorSeed ?: 0)),
        contentAlignment = Alignment.Center
    ) {
        val image = bitmap

        if (image == null && !loaded) {
            Text(
                text = avatar?.initials ?: "?",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1
            )
        }

        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else if (bytes != null) {
            BytesImage(
                bytes = bytes,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
                onError = { loaded = false }
            )
        } else if (!url.isNullOrBlank()) {
            // Providers that hand over a link instead of bytes (Reddit, MAX,
            // VK) have nothing to decode here: the initials stay behind the
            // picture while it downloads, and remain if the host refuses it.
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

private fun avatarColor(seed: Int): Color {
    val palette = listOf(
        Color(0xFF5C6BC0),
        Color(0xFF26A69A),
        Color(0xFFEF5350),
        Color(0xFFAB47BC),
        Color(0xFF42A5F5),
        Color(0xFFFF7043)
    )

    val index = ((seed % palette.size) + palette.size) % palette.size
    return palette[index]
}