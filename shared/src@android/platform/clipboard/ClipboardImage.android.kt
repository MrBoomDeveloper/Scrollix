package com.mrboomdev.scrollix.platform.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.core.content.FileProvider
import com.mrboomdev.scrollix.data.storage.AndroidAppContext
import java.io.File
import java.util.UUID

actual fun copyImageToClipboard(bytes: ByteArray): Boolean {
    if (bytes.isEmpty()) return false

    return runCatching {
        val context = AndroidAppContext.context
        val (mimeType, extension) = imageFormat(bytes)

        // FileProvider exposes context.cacheDir through scrollix_file_paths.xml.
        // The clipboard service grants the pasting app read access to the URI.
        val directory = File(context.cacheDir, "clipboard-images").apply { mkdirs() }

        // A copied image stays readable until the pasting app consumes the
        // URI. Keep a short recent set instead of growing the cache forever.
        directory.listFiles()
            ?.sortedByDescending { file -> file.lastModified() }
            ?.drop(7)
            ?.forEach { file -> file.delete() }

        val file = File(directory, "image-${UUID.randomUUID()}.$extension")
        file.writeBytes(bytes)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )

        val clip = ClipData(
            ClipDescription("Image", arrayOf(mimeType)),
            ClipData.Item(uri)
        )

        val manager = context.getSystemService(ClipboardManager::class.java)
            ?: return@runCatching false

        manager.setPrimaryClip(clip)
        true
    }.getOrDefault(false)
}

/** Sniffs the common clipboard formats instead of trusting a file name. */
private fun imageFormat(bytes: ByteArray): Pair<String, String> {
    fun startsWith(vararg values: Int): Boolean {
        if (bytes.size < values.size) return false
        return values.indices.all { index ->
            bytes[index].toInt() and 0xFF == values[index]
        }
    }

    return when {
        startsWith(0x89, 0x50, 0x4E, 0x47) -> "image/png" to "png"
        startsWith(0xFF, 0xD8, 0xFF) -> "image/jpeg" to "jpg"
        startsWith(0x47, 0x49, 0x46, 0x38) -> "image/gif" to "gif"
        bytes.size >= 12 &&
            bytes.copyOfRange(0, 4).contentEquals("RIFF".encodeToByteArray()) &&
            bytes.copyOfRange(8, 12).contentEquals("WEBP".encodeToByteArray()) ->
            "image/webp" to "webp"

        else -> "image/png" to "png"
    }
}
