package com.mrboomdev.scrollix.data.storage

import com.mrboomdev.scrollix.data.AppMode

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLConnection
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

object AndroidAppContext {
    lateinit var context: Context
}

private class AndroidPlatformStorage : PlatformStorage {
    // The test-server profile gets its own root, so settings, accounts, cache
    // databases and TDLib directories never clash with a regular install.
    private val root = File(
        AndroidAppContext.context.noBackupFilesDir,
        AppMode.storageProfileName
    )

    override val rootDirectory: String = root.absolutePath

    private fun file(relativePath: String): File = File(root, relativePath)

    override fun readText(relativePath: String): String? {
        val file = file(relativePath)
        return if (file.isFile) file.readText() else null
    }

    override fun writeText(relativePath: String, text: String) {
        val file = file(relativePath)
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(text)
        if (!temporary.renameTo(file)) {
            file.writeText(text)
            temporary.delete()
        }
    }

    override fun appendText(relativePath: String, text: String) {
        val file = file(relativePath)
        file.parentFile?.mkdirs()
        file.appendText(text)
    }

    override fun readBytes(relativePath: String): ByteArray? {
        val file = file(relativePath)
        return if (file.isFile) file.readBytes() else null
    }

    override fun writeBytes(relativePath: String, bytes: ByteArray) {
        val file = file(relativePath)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    override fun delete(relativePath: String) {
        file(relativePath).deleteRecursively()
    }

    override fun ensureDirectory(relativePath: String): String {
        return file(relativePath).apply { mkdirs() }.absolutePath
    }

    override fun absolutePath(relativePath: String): String = file(relativePath).absolutePath

    override fun exists(relativePath: String): Boolean = file(relativePath).exists()

    override fun listFiles(relativePath: String): List<String> {
        val directory = file(relativePath)
        if (!directory.isDirectory) return emptyList()

        return directory.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(directory).path }
            .toList()
    }

    override fun size(relativePath: String): Long {
        val directory = file(relativePath)
        if (!directory.exists()) return 0

        return directory.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    override fun listEntries(relativePath: String): List<StorageFileEntry> {
        val directory = file(relativePath)
        if (!directory.isDirectory) return emptyList()

        return directory.walkTopDown()
            .filter { it.isFile }
            .map { entry ->
                StorageFileEntry(
                    relativePath = entry.relativeTo(directory).path.replace(File.separatorChar, '/'),
                    sizeBytes = entry.length(),
                    lastModifiedAt = entry.lastModified()
                )
            }
            .toList()
    }
}

actual fun createPlatformStorage(): PlatformStorage = AndroidPlatformStorage()

actual fun readFileBytes(path: String): ByteArray? {
    return runCatching {
        File(path).takeIf { it.isFile }?.readBytes()
    }.getOrNull()
}

private fun downloadsDirectory(): File {
    return File(
        AndroidAppContext.context.getExternalFilesDir(null),
        "Downloads/Scrollix"
    ).apply { mkdirs() }
}

actual fun deviceDownloadsDirectory(): String = downloadsDirectory().absolutePath

actual suspend fun listDeviceDownloads(): List<DeviceDownloadedFile> {
    return withContext(Dispatchers.IO) {
        downloadsDirectory().listFiles()
            ?.filter(File::isFile)
            ?.sortedByDescending(File::lastModified)
            ?.map { file ->
                DeviceDownloadedFile(
                    name = file.name,
                    path = file.absolutePath,
                    size = file.length(),
                    modifiedAt = file.lastModified()
                )
            }
            .orEmpty()
    }
}

actual suspend fun saveFileToDevice(fileName: String, bytes: ByteArray): String? {
    return runCatching {
        val safeName = fileName.ifBlank { "file" }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val directory = downloadsDirectory()

        var target = File(directory, safeName)
        var index = 1
        val dot = safeName.lastIndexOf('.')

        while (target.exists()) {
            val candidate = if (dot > 0) {
                "${safeName.substring(0, dot)} ($index)${safeName.substring(dot)}"
            } else {
                "$safeName ($index)"
            }

            target = File(directory, candidate)
            index++
        }

        target.writeBytes(bytes)
        target.absolutePath
    }.getOrNull()
}

private fun contentUriFor(path: String): Uri? {
    val file = File(path)
    if (!file.isFile) return null

    // Only the folders declared in res/xml/scrollix_file_paths.xml may be
    // exposed; anything else is a programming error, not a crash.
    return runCatching {
        FileProvider.getUriForFile(
            AndroidAppContext.context,
            "${AndroidAppContext.context.packageName}.fileprovider",
            file
        )
    }.getOrNull()
}

private fun mimeTypeFor(path: String, mimeType: String?): String {
    if (!mimeType.isNullOrBlank()) return mimeType

    return URLConnection.guessContentTypeFromName(path) ?: "application/octet-stream"
}

actual fun openFileWith(path: String, mimeType: String?): Boolean {
    val uri = contentUriFor(path) ?: return false

    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mimeTypeFor(path, mimeType))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    return runCatching {
        AndroidAppContext.context.startActivity(intent)
        true
    }.getOrDefault(false)
}

actual fun shareFile(path: String, mimeType: String?): Boolean {
    val uri = contentUriFor(path) ?: return false

    val send = Intent(Intent.ACTION_SEND)
        .setType(mimeTypeFor(path, mimeType))
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    val chooser = Intent.createChooser(send, null)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    return runCatching {
        AndroidAppContext.context.startActivity(chooser)
        true
    }.getOrDefault(false)
}

// Both cache directories hold only files this app created: recordings waiting
// for review, temporary audio and video for playback. Nothing else to protect.
private fun temporaryDirectories(): List<File> {
    val context = AndroidAppContext.context
    return listOfNotNull(context.cacheDir, context.externalCacheDir)
}

actual suspend fun temporaryFilesBytes(): Long = withContext(Dispatchers.IO) {
    temporaryDirectories().sumOf { directory ->
        directory.walkTopDown()
            .filter { entry -> entry.isFile }
            .sumOf { entry -> entry.length() }
    }
}

actual suspend fun clearTemporaryFiles(): Long = withContext(Dispatchers.IO) {
    var freed = 0L

    temporaryDirectories().forEach { directory ->
        directory.listFiles()?.forEach { child ->
            freed += child.walkTopDown()
                .filter { entry -> entry.isFile }
                .sumOf { entry -> entry.length() }

            child.deleteRecursively()
        }
    }

    freed
}

actual fun randomId(): String = UUID.randomUUID().toString()

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun formatTime(timestamp: Long): String {
    if (timestamp <= 0) return ""

    val zone = ZoneId.systemDefault()
    val dateTime = Instant.ofEpochMilli(timestamp).atZone(zone)
    // A chat whose last message is older than this year must say which year:
    // "Dec 9" alone reads as this week, not as last winter.
    val pattern = when {
        dateTime.toLocalDate() == LocalDate.now(zone) -> "HH:mm"
        dateTime.year == LocalDate.now(zone).year -> "MMM d"
        else -> "MMM d, yyyy"
    }
    return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(dateTime)
}
