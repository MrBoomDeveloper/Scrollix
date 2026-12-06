package com.mrboomdev.scrollix.features.profile

import com.mrboomdev.scrollix.DeepLinkHandler
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.SharedMediaKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.openFileWith
import com.mrboomdev.scrollix.data.storage.saveFileToDevice
import com.mrboomdev.scrollix.features.dialog.VoiceMessagePlayer
import com.mrboomdev.scrollix.features.dialog.formatFileSize
import com.mrboomdev.scrollix.features.dialog.media.SpoilerOverlay
import com.mrboomdev.scrollix.features.dialog.media.mediaSpoilerBlur
import com.mrboomdev.scrollix.features.dialog.message.fileTypeLabel
import com.mrboomdev.scrollix.ui.components.BytesImage
import com.mrboomdev.scrollix.ui.components.MediaImage
import com.mrboomdev.scrollix.ui.components.savedMediaFileName
import com.mrboomdev.scrollix.ui.icons.draft_icon
import com.mrboomdev.scrollix.ui.icons.draft_icon_filled
import com.mrboomdev.scrollix.ui.icons.gif_box_icon
import com.mrboomdev.scrollix.ui.icons.gif_box_icon_filled
import com.mrboomdev.scrollix.ui.icons.image_icon
import com.mrboomdev.scrollix.ui.icons.image_icon_filled
import com.mrboomdev.scrollix.ui.icons.link_icon
import com.mrboomdev.scrollix.ui.icons.microphone_icon
import com.mrboomdev.scrollix.ui.icons.microphone_icon_filled
import com.mrboomdev.scrollix.ui.icons.videocam_icon
import com.mrboomdev.scrollix.ui.icons.videocam_icon_filled

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

private const val SharedMediaPageSize = 30

/** Tabs of the shared media section shown on chat profiles. */
internal enum class SharedMediaTab(
    val label: String,
    val icon: ImageVector,
    val activeIcon: ImageVector = icon,
    val kind: SharedMediaKind
) {
    Photos("Photos", image_icon, image_icon_filled, kind = SharedMediaKind.Photo),
    Videos("Videos", videocam_icon, videocam_icon_filled, kind = SharedMediaKind.Video),
    Gifs("GIFs", gif_box_icon, gif_box_icon_filled, kind = SharedMediaKind.Animation),
    Voices("Voice", microphone_icon, microphone_icon_filled, kind = SharedMediaKind.Voice),
    Links("Links", link_icon, kind = SharedMediaKind.Link),
    Files("Files", draft_icon, draft_icon_filled, kind = SharedMediaKind.File)
}

/**
 * The loaded pages of every shared-media tab plus the selected one.
 *
 * It lives outside the composable on purpose: switching a tab must keep the
 * pages of the other tabs, and their scroll anchors are saved by the screen
 * against the same tabs. Every load is keyed by the tab it started for, so a
 * slow page can never be appended to the tab the reader already switched to.
 */
internal class SharedMediaController(
    private val session: AccountSession?,
    private val providerDialogId: String
) {
    var selectedTab by mutableStateOf(SharedMediaTab.Photos)
        private set

    /** Failure of the selected tab, cleared as soon as another page loads. */
    var error by mutableStateOf<String?>(null)
        private set

    private var pages by mutableStateOf<Map<SharedMediaTab, List<ChatMessage>>>(emptyMap())
    private var moreAvailable by mutableStateOf<Map<SharedMediaTab, Boolean>>(emptyMap())
    private var loadingTabs by mutableStateOf<Set<SharedMediaTab>>(emptySet())

    fun messages(tab: SharedMediaTab = selectedTab): List<ChatMessage> = pages[tab].orEmpty()

    fun hasMore(tab: SharedMediaTab = selectedTab): Boolean = moreAvailable[tab] == true

    fun isLoading(tab: SharedMediaTab = selectedTab): Boolean = tab in loadingTabs

    fun select(tab: SharedMediaTab) {
        if (tab == selectedTab) return

        selectedTab = tab
        error = null
    }

    /** Loads the first page of the selected tab unless it is already loaded. */
    suspend fun ensureLoaded() {
        val tab = selectedTab
        if (pages.containsKey(tab) || tab in loadingTabs) return

        loadPage(tab, fromMessageId = 0, replace = true)
    }

    /** Appends the next page of the selected tab; ignored while one is loading. */
    suspend fun loadMore() {
        val tab = selectedTab
        if (moreAvailable[tab] != true || tab in loadingTabs) return

        val fromMessageId = pages[tab].orEmpty().lastOrNull()?.messageId ?: return
        loadPage(tab, fromMessageId = fromMessageId, replace = false)
    }

    private suspend fun loadPage(
        tab: SharedMediaTab,
        fromMessageId: Long,
        replace: Boolean
    ) {
        val currentSession = session ?: return

        loadingTabs = loadingTabs + tab

        try {
            currentSession.loadSharedMedia(
                providerDialogId = providerDialogId,
                kind = tab.kind,
                fromMessageId = fromMessageId,
                limit = SharedMediaPageSize
            ).onSuccess { page ->
                val merged = if (replace) {
                    page
                } else {
                    (pages[tab].orEmpty() + page).distinctBy { message -> message.messageId }
                }

                pages = pages + (tab to merged)
                moreAvailable = moreAvailable + (tab to (page.size >= SharedMediaPageSize))

                if (tab == selectedTab) error = null
            }.onFailure { failure ->
                if (tab == selectedTab) {
                    error = failure.message ?: "Failed to load media"
                }
            }
        } finally {
            loadingTabs = loadingTabs - tab
        }
    }
}

/**
 * The tab row of the shared media section. The profile keeps it as a sticky
 * header, so it needs an opaque background: the rows scroll underneath it.
 */
@Composable
internal fun ProfileSharedMediaTabs(
    selected: SharedMediaTab,
    onSelectTab: (SharedMediaTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
    ) {
        HorizontalDivider(
            modifier = Modifier.padding(top = 12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SharedMediaTab.entries.forEach { entry ->
                FilterChip(
                    selected = entry == selected,
                    onClick = { onSelectTab(entry) },
                    leadingIcon = {
                        Icon(
                            modifier = Modifier.size(FilterChipDefaults.IconSize),
                            imageVector = if (entry == selected) entry.activeIcon else entry.icon,
                            contentDescription = null
                        )
                    },
                    label = { Text(entry.label) }
                )
            }
        }
    }
}

/**
 * The rows of the selected tab, emitted straight into the profile's single
 * list. Nothing here scrolls on its own: nested vertical scroll containers
 * are what made the profile stick and jump before.
 */
internal fun LazyListScope.profileSharedMediaItems(
    controller: SharedMediaController,
    session: AccountSession?,
    contentWidth: Dp,
    onOpenMessage: (Long) -> Unit
) {
    val tab = controller.selectedTab
    val messages = controller.messages(tab)

    when {
        messages.isEmpty() && controller.isLoading(tab) -> item(key = "shared-media-loading:$tab") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }
        }

        messages.isEmpty() && controller.error != null -> item(key = "shared-media-failed:$tab") {
            val scope = rememberCoroutineScope()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = controller.error.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )

                TextButton(onClick = { scope.launch { controller.ensureLoaded() } }) {
                    Text("Retry")
                }
            }
        }

        messages.isEmpty() -> item(key = "shared-media-empty:$tab") {
            Text(
                modifier = Modifier.padding(vertical = 12.dp),
                text = when (tab) {
                    SharedMediaTab.Photos -> "No photos yet"
                    SharedMediaTab.Videos -> "No videos yet"
                    SharedMediaTab.Gifs -> "No GIFs yet"
                    SharedMediaTab.Voices -> "No voice messages yet"
                    SharedMediaTab.Links -> "No links yet"
                    SharedMediaTab.Files -> "No files yet"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        tab.isVisual -> sharedMediaGrid(
            messages = messages,
            tab = tab,
            session = session,
            contentWidth = contentWidth,
            onOpenMessage = onOpenMessage
        )

        else -> messages.forEach { message ->
            item(key = "shared-media:$tab:${message.messageId}") {
                when (tab) {
                    SharedMediaTab.Voices -> SharedVoiceRow(
                        message = message,
                        session = session,
                        onOpenMessage = onOpenMessage
                    )

                    SharedMediaTab.Links -> SharedLinkRow(message = message)

                    else -> SharedFileRow(
                        message = message,
                        session = session,
                        onOpenMessage = onOpenMessage
                    )
                }
            }
        }
    }

    if (controller.hasMore(tab)) {
        item(key = "shared-media-more:$tab") {
            SharedMediaLoadMore(
                failure = controller.error,
                effectKey = Triple(tab, messages.size, controller.error),
                onLoadMore = { controller.loadMore() }
            )
        }
    }
}

/**
 * A uniform square grid: every tile has the same size whatever the aspect
 * ratio of its media, so the rows never develop holes or ragged edges. The
 * short last row is padded with empty slots of the same size instead of
 * stretching its tiles.
 */
private fun LazyListScope.sharedMediaGrid(
    messages: List<ChatMessage>,
    tab: SharedMediaTab,
    session: AccountSession?,
    contentWidth: Dp,
    onOpenMessage: (Long) -> Unit
) {
    val gap = 4.dp
    val columns = ((contentWidth + gap) / (96.dp + gap))
        .toInt()
        .coerceIn(2, 6)

    messages.chunked(columns).forEach { row ->
        item(key = "shared-grid:$tab:${row.first().messageId}") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = gap),
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                row.forEach { message ->
                    key(message.messageId) {
                        SharedMediaTile(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f),
                            message = message,
                            tab = tab,
                            session = session,
                            onOpenMessage = onOpenMessage
                        )
                    }
                }

                repeat(columns - row.size) {
                    Spacer(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                    )
                }
            }
        }
    }
}

/**
 * The end-of-page marker. Composing it means the next page is near, so it
 * loads without a button; a failure shows the message and a retry.
 */
@Composable
private fun SharedMediaLoadMore(
    failure: String?,
    effectKey: Any,
    onLoadMore: suspend () -> Unit
) {
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (failure != null) {
            Text(
                text = failure,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )

            TextButton(onClick = { scope.launch { onLoadMore() } }) {
                Text("Retry")
            }
        } else {
            CircularProgressIndicator(modifier = Modifier.size(20.dp))
        }

        LaunchedEffect(effectKey) {
            if (failure == null) onLoadMore()
        }
    }
}

@Composable
private fun SharedMediaTile(
    message: ChatMessage,
    tab: SharedMediaTab,
    session: AccountSession?,
    onOpenMessage: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val media = message.media ?: message.allMedia.firstOrNull()
    val isSpoiler = media?.isSpoiler == true
    var revealed by remember(message.rowId, isSpoiler) {
        mutableStateOf(!isSpoiler)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable {
                // A spoiler is revealed before the message opens, exactly like
                // the bubble in a chat.
                if (isSpoiler && !revealed) {
                    revealed = true
                } else {
                    onOpenMessage(message.messageId)
                }
            }
    ) {
        if (media != null) {
            SharedMediaThumbnail(
                media = media,
                session = session,
                modifier = Modifier
                    .fillMaxSize()
                    .mediaSpoilerBlur(!revealed)
            )

            if (!revealed) {
                SpoilerOverlay(onReveal = { revealed = true })
            }
        }

        mediaBadge(tab, media)?.let { badge ->
            Text(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

private fun mediaBadge(tab: SharedMediaTab, media: MessageMedia?): String? {
    return when (tab) {
        SharedMediaTab.Videos -> media?.durationSeconds
            ?.takeIf { seconds -> seconds > 0 }
            ?.let { seconds -> "▶ ${formatMediaDuration(seconds)}" }
            ?: "▶"

        SharedMediaTab.Gifs -> "GIF"
        else -> null
    }
}

/**
 * The thumbnail of a tile or a row. Videos, GIFs and voice notes show their
 * preview only: fetching the full file here would download (and decode) a
 * whole animation for a 100 dp square.
 */
@Composable
private fun SharedMediaThumbnail(
    media: MessageMedia,
    session: AccountSession?,
    modifier: Modifier = Modifier
) {
    val fileId = media.previewFileId
        ?: media.fileId.takeIf { media.kind == MessageMediaKind.Photo }
    val uniqueId = media.previewUniqueId
        ?: media.fileUniqueId.takeIf { media.kind == MessageMediaKind.Photo }

    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = when (media.kind) {
                MessageMediaKind.VoiceNote -> "🎤"
                MessageMediaKind.VideoNote -> "▶"
                MessageMediaKind.Video -> "▶"
                MessageMediaKind.Animation -> "GIF"
                else -> "📷"
            },
            style = MaterialTheme.typography.labelMedium
        )

        media.minithumbnail?.let { bytes ->
            BytesImage(
                bytes = bytes,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }

        if (fileId != null || uniqueId != null) {
            MediaImage(
                session = session,
                fileId = fileId,
                uniqueId = uniqueId,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

/** A voice note with its play button, waveform, seek bar and duration. */
@Composable
private fun SharedVoiceRow(
    message: ChatMessage,
    session: AccountSession?,
    onOpenMessage: (Long) -> Unit
) {
    val media = message.media ?: message.allMedia.firstOrNull()

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    modifier = Modifier.weight(1f),
                    text = sanitizeMediaText(message.text)
                        .ifBlank { if (media?.kind == MessageMediaKind.Audio) "Audio" else "Voice message" },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                TextButton(
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    onClick = { onOpenMessage(message.messageId) }
                ) {
                    Text("Open", style = MaterialTheme.typography.labelMedium)
                }
            }

            Text(
                text = sharedMediaDate(message.timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )

            if (media != null) {
                VoiceMessagePlayer(
                    media = media,
                    session = session,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/**
 * A link as a compact card: the domain, the preview title and description.
 * The raw URL is never printed whole, so a long maps link cannot overflow the
 * row or leave broken glyphs behind.
 */
@Composable
private fun SharedLinkRow(message: ChatMessage) {
    val preview = message.linkPreview
    val rawUrl = preview?.url ?: ProfileUrlPattern
        .find(message.text)
        ?.value
        ?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
        ?: return

    if (rawUrl.isBlank()) return

    val uriHandler = LocalUriHandler.current
    val target = if (rawUrl.startsWith("http", ignoreCase = true)) {
        rawUrl
    } else {
        "https://$rawUrl"
    }
    val site = preview?.siteName?.takeIf { it.isNotBlank() } ?: linkHost(target)
    val title = preview?.title?.takeIf { it.isNotBlank() }
    val description = preview?.description?.takeIf { it.isNotBlank() }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        onClick = {
            if (DeepLinkHandler.isTelegramLink(target)) {
                DeepLinkHandler.publish(target)
            } else {
                runCatching { uriHandler.openUri(target) }
            }
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    modifier = Modifier.weight(1f),
                    text = site,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    modifier = Modifier.padding(start = 8.dp),
                    text = sharedMediaDate(message.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Text(
                text = title ?: sanitizeMediaText(message.text)
                    .ifBlank { preview?.displayUrl?.takeIf { it.isNotBlank() } ?: linkHost(target) },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            description?.let { text ->
                Text(
                    text = sanitizeMediaText(text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** A file with its type, name, size, date and a one-tap download-and-open. */
@Composable
private fun SharedFileRow(
    message: ChatMessage,
    session: AccountSession?,
    onOpenMessage: (Long) -> Unit
) {
    val media = message.media ?: return
    val scope = rememberCoroutineScope()
    var isDownloading by remember(media.fileId) { mutableStateOf(false) }
    var failed by remember(media.fileId) { mutableStateOf(false) }

    val size = formatFileSize(media.size).takeIf { it.isNotBlank() }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clickable { onOpenMessage(message.messageId) },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = media.fileTypeLabel(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sanitizeMediaText(media.fileName.orEmpty())
                            .ifBlank { "File" },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = listOfNotNull(size, sharedMediaDate(message.timestamp))
                            .joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    TextButton(
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        onClick = {
                            val fileId = media.fileId ?: return@TextButton

                            scope.launch {
                                isDownloading = true
                                failed = false

                                try {
                                    val bytes = session?.loadMediaBytes(
                                        fileId = fileId,
                                        uniqueId = media.fileUniqueId
                                    )

                                    if (bytes == null) {
                                        failed = true
                                        return@launch
                                    }

                                    val path = withContext(Dispatchers.IO) {
                                        saveFileToDevice(savedMediaFileName(media), bytes)
                                    }

                                    if (path == null || !openFileWith(path, media.mimeType)) {
                                        failed = true
                                    }
                                } finally {
                                    isDownloading = false
                                }
                            }
                        }
                    ) {
                        Text(
                            text = if (failed) "Retry" else "Download",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            if (failed) {
                Text(
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                    text = "Couldn't open the file on this device",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private val SharedMediaTab.isVisual: Boolean
    get() = this == SharedMediaTab.Photos ||
        this == SharedMediaTab.Videos ||
        this == SharedMediaTab.Gifs

/** Strips control characters so provider text can never break the row layout. */
private fun sanitizeMediaText(text: String): String {
    return text
        .filterNot { character -> character.isISOControl() && character != '\n' }
        .replace('\n', ' ')
        .trim()
}

internal fun linkHost(url: String): String {
    val withoutScheme = url.substringAfter("://", url)
    val host = withoutScheme
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')

    return host.removePrefix("www.").takeIf { it.isNotBlank() } ?: url
}

private fun formatMediaDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val minutes = safe / 60
    val remaining = safe % 60

    return if (minutes > 0) {
        "$minutes:${remaining.toString().padStart(2, '0')}"
    } else {
        "0:${remaining.toString().padStart(2, '0')}"
    }
}

private fun sharedMediaDate(timestamp: Long): String {
    val time = Instant.fromEpochSeconds(timestamp / 1000)
        .toLocalDateTime(TimeZone.currentSystemDefault())

    val day = time.dayOfMonth.toString().padStart(2, '0')
    val month = time.monthNumber.toString().padStart(2, '0')

    return "$day.$month.${time.year}"
}
