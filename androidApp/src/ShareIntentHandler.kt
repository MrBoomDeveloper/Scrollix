package com.mrboomdev.scrollix

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap

import com.mrboomdev.scrollix.data.storage.AndroidAppContext
import com.mrboomdev.scrollix.features.share.ShareTargetHandler
import com.mrboomdev.scrollix.features.share.SharedFile

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

import java.io.File

/**
 * Turns an `ACTION_SEND` / `ACTION_SEND_MULTIPLE` intent into a payload the
 * Compose share sheet can render.
 *
 * The shared streams are copied into the app cache first: the sending app's
 * grant does not outlive the intent, while the outbox may retry the send for
 * minutes. Copying happens off the main thread, so a shared video never stalls
 * the launch that is already drawing the chat list.
 */
internal object ShareIntentHandler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun isShareIntent(intent: Intent?): Boolean = when (intent?.action) {
        Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> true
        else -> false
    }

    fun publish(intent: Intent?) {
        if (!isShareIntent(intent) || intent == null) return

        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val uris = intent.streamUris()

        if (uris.isEmpty()) {
            ShareTargetHandler.publish(text = text, files = emptyList())
            return
        }

        scope.launch {
            val files = uris.mapNotNull { uri -> importStream(uri) }
            ShareTargetHandler.publish(text = text, files = files)
        }
    }

    @Suppress("DEPRECATION")
    private fun Intent.streamUris(): List<Uri> {
        val multiple = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        }

        if (!multiple.isNullOrEmpty()) return multiple

        val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            getParcelableExtra(Intent.EXTRA_STREAM)
        }

        return listOfNotNull(single)
    }

    private fun importStream(uri: Uri): SharedFile? = runCatching {
        val context = AndroidAppContext.context
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri)

        val displayName = resolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }

        val directory = File(context.cacheDir, "shared").apply {
            mkdirs()
            pruneOlderThan(this, maxAgeMillis = 24L * 60 * 60 * 1000)
        }

        val extension = displayName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.takeIf { it.isNotEmpty() }
            ?: mimeType
                ?.let { mime -> MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) }

        val baseName = displayName
            ?.let { name -> File(name).name }
            .orEmpty()
            .substringBeforeLast('.', missingDelimiterValue = "")
            .takeIf { it.isNotBlank() }
            ?: "shared"

        // A unique prefix keeps two files with the same display name apart.
        val file = File(
            directory,
            "${System.currentTimeMillis()}-$baseName${if (extension != null) ".$extension" else ""}"
        )

        resolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
        } ?: return@runCatching null

        if (!file.exists() || file.length() == 0L) {
            file.delete()
            return@runCatching null
        }

        SharedFile(
            path = file.absolutePath,
            name = displayName ?: file.name,
            mimeType = mimeType,
            asPhoto = mimeType?.startsWith("image/") == true && mimeType != "image/gif"
        )
    }.getOrNull()

    private fun pruneOlderThan(directory: File, maxAgeMillis: Long) {
        val cutoff = System.currentTimeMillis() - maxAgeMillis

        directory.listFiles()
            ?.filter { file -> file.isFile && file.lastModified() < cutoff }
            ?.forEach { file -> file.delete() }
    }
}
