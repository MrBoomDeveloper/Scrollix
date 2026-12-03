package com.mrboomdev.scrollix.features.dialog.message

import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.openFileWith
import com.mrboomdev.scrollix.data.storage.readFileBytes
import com.mrboomdev.scrollix.data.storage.saveFileToDevice
import com.mrboomdev.scrollix.data.storage.shareFile
import com.mrboomdev.scrollix.features.dialog.FileTextPreviewDialog
import com.mrboomdev.scrollix.features.dialog.isTextPreviewable
import com.mrboomdev.scrollix.features.dialog.previewText
import com.mrboomdev.scrollix.features.search.formatFileSize
import com.mrboomdev.scrollix.isDesktopPlatform
import com.mrboomdev.scrollix.ui.components.savedMediaFileName
import com.mrboomdev.scrollix.ui.icons.check_icon
import com.mrboomdev.scrollix.ui.icons.description_icon
import com.mrboomdev.scrollix.ui.icons.download_icon
import com.mrboomdev.scrollix.ui.icons.share_icon

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The document row of a message, drawn the way Telegram draws one: a type badge,
 * the name above its size, and a single round action that downloads the file.
 *
 * The row is a pill of its own, lighter than the bubble it sits on, so a file
 * message reads as one file instead of a card inside another card. Tapping the
 * row opens the file, or shows a text preview when the file is a text one; the
 * round action only downloads (and then opens) it.
 */
@Composable
internal fun MessageFileCard(
    media: MessageMedia,
    session: AccountSession?,
    isOutgoing: Boolean
) {
    val scope = rememberCoroutineScope()
    var isDownloading by remember(media.fileId) { mutableStateOf(false) }
    var savedPath by remember(media.fileId) { mutableStateOf<String?>(null) }
    var isPreviewing by remember(media.fileId) { mutableStateOf(false) }
    var previewText by remember(media.fileId) { mutableStateOf<String?>(null) }
    var openFailed by remember(media.fileId) { mutableStateOf(false) }
    var downloadFraction by remember(media.fileId) { mutableStateOf<Float?>(null) }
    var downloadJob by remember(media.fileId) { mutableStateOf<Job?>(null) }

    // Only the download this card started is watched, so a file downloaded
    // elsewhere never makes the bar jump on its own.
    LaunchedEffect(isDownloading, media.fileId) {
        val fileId = media.fileId ?: return@LaunchedEffect
        if (!isDownloading) return@LaunchedEffect

        while (true) {
            downloadFraction = session?.mediaDownloadProgress(fileId)
            delay(150)
        }
    }

    val contentColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.secondary
    }
    val badgeColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.primary
    }

    suspend fun download(): String? {
        savedPath?.let { path -> return path }

        val fileId = media.fileId ?: return null
        val bytes = session?.loadMediaBytes(fileId, media.fileUniqueId) ?: return null

        return withContext(Dispatchers.IO) {
            saveFileToDevice(savedMediaFileName(media), bytes)
        }.also { path -> savedPath = path }
    }

    fun startDownload() {
        if (downloadJob != null) return

        downloadJob = scope.launch {
            isDownloading = true
            download()
            isDownloading = false
            downloadFraction = null
            downloadJob = null
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        isDownloading = false
        downloadFraction = null

        media.fileId?.let { fileId ->
            scope.launch { session?.cancelMediaDownload(fileId) }
        }
    }

    // The whole row is one target, like a document bubble in Telegram.
    suspend fun open() {
        if (isTextPreviewable(media)) {
            isPreviewing = true

            val fileId = media.fileId
            val bytes = savedPath
                ?.let { path -> withContext(Dispatchers.IO) { readFileBytes(path) } }
                ?: fileId?.let { id -> session?.loadMediaBytes(id, media.fileUniqueId) }

            if (bytes != null) {
                previewText = previewText(bytes)
            }

            isPreviewing = false
            return
        }

        val path = download() ?: return
        openFailed = !openFileWith(path, media.mimeType)
    }

    Row(
        modifier = Modifier
            // Telegram sizes a document pill by its name and stops at the
            // bubble width; an unbounded row used to spill past the chat.
            .widthIn(min = 200.dp, max = 300.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                if (isOutgoing) {
                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            )
            .clickable(enabled = media.fileId != null || savedPath != null) {
                if (isDownloading) cancelDownload() else scope.launch { open() }
            }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The name can be long, so the badge stays round and the name takes
        // the free room; the extension label used to eat it instead.
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(badgeColor.copy(alpha = if (isOutgoing) 0.18f else 0.20f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                modifier = Modifier.size(24.dp),
                imageVector = description_icon,
                contentDescription = null,
                tint = badgeColor
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = media.fileName?.takeIf { it.isNotBlank() } ?: "File",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis
            )

            Text(
                text = when {
                    isPreviewing -> "Opening…"
                    downloadFraction != null -> "${(downloadFraction!! * 100).toInt()}%"
                    else -> formatFileSize(media.size).ifBlank { "File" }
                },
                style = MaterialTheme.typography.labelSmall,
                color = secondaryColor
            )
        }

        // A saved file can be handed to another application on Android; the
        // media cache itself is not readable by them.
        if (savedPath != null && !isDesktopPlatform()) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable { savedPath?.let { path -> shareFile(path, media.mimeType) } },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    modifier = Modifier.size(16.dp),
                    imageVector = share_icon,
                    contentDescription = "Share",
                    tint = secondaryColor
                )
            }
        }

        FileActionButton(
            isOutgoing = isOutgoing,
            isDownloading = isDownloading,
            fraction = downloadFraction,
            isDownloaded = savedPath != null,
            onClick = {
                when {
                    isDownloading -> cancelDownload()
                    savedPath != null -> savedPath?.let { path ->
                        openFailed = !openFileWith(path, media.mimeType)
                    }
                    else -> startDownload()
                }
            }
        )
    }

    if (openFailed) {
        Text(
            modifier = Modifier.padding(top = 2.dp),
            text = "No app on this device can open this file.",
            style = MaterialTheme.typography.labelSmall,
            color = secondaryColor
        )
    }

    previewText?.let { text ->
        FileTextPreviewDialog(
            fileName = media.fileName?.takeIf { it.isNotBlank() } ?: "File",
            text = text,
            onDismiss = { previewText = null }
        )
    }
}

internal fun MessageMedia.fileTypeLabel(): String {
    val fromName = fileName
        ?.substringAfterLast('.', "")
        ?.takeIf { extension ->
            extension.length in 1..4 && extension.all(Char::isLetterOrDigit)
        }

    val fromMime = mimeType
        ?.substringAfter('/', "")
        ?.substringBefore(';')
        ?.substringBefore('+')
        ?.takeIf { subtype ->
            subtype.length in 1..4 && subtype.all(Char::isLetterOrDigit)
        }

    return (fromName ?: fromMime ?: "FILE").uppercase()
}

/** The round download / progress / done control at the end of a document pill. */
@Composable
private fun FileActionButton(
    isOutgoing: Boolean,
    isDownloading: Boolean,
    fraction: Float?,
    isDownloaded: Boolean,
    onClick: () -> Unit
) {
    val contentColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(contentColor.copy(alpha = 0.10f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        when {
            isDownloading && fraction != null -> CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                progress = { fraction.coerceIn(0f, 1f) },
                strokeWidth = 2.dp,
                color = contentColor,
                trackColor = Color.Transparent
            )

            isDownloading -> CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
                color = contentColor
            )

            isDownloaded -> Icon(
                modifier = Modifier.size(24.dp),
                imageVector = check_icon,
                contentDescription = "Open",
                tint = contentColor
            )

            else -> Icon(
                modifier = Modifier.size(24.dp),
                imageVector = download_icon,
                contentDescription = "Download",
                tint = contentColor
            )
        }
    }
}
