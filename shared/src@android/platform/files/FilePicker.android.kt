package com.mrboomdev.scrollix.platform.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

actual fun readClipboardImages(): List<PickedFile> {
    // Android exposes clipboard images only through a context-bound reader.
    // The compose picker path is used there instead of a global clipboard call.
    return emptyList()
}

@Composable
actual fun rememberFilePicker(
    onImagesPicked: (List<PickedFile>) -> Unit,
    onFilesPicked: (List<PickedFile>) -> Unit
): FilePicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val imageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val files = buildList {
                    for (uri in uris) {
                        copyToCache(context, uri)?.let(::add)
                    }
                }

                if (files.isNotEmpty()) onImagesPicked(files)
            }
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val files = buildList {
                    for (uri in uris) {
                        copyToCache(context, uri)?.let(::add)
                    }
                }

                if (files.isNotEmpty()) onFilesPicked(files)
            }
        }
    }

    return remember(imageLauncher, fileLauncher, onImagesPicked, onFilesPicked) {
        object : FilePicker {
            override fun pickImages() {
                imageLauncher.launch("image/*")
            }

            override fun pickFiles() {
                fileLauncher.launch("*/*")
            }
        }
    }
}

private val UnsafeFileNameCharacters = Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]")

private suspend fun copyToCache(context: Context, uri: Uri): PickedFile? {
    return withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val name = resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            } ?: uri.lastPathSegment ?: "file"

            val mimeType = resolver.getType(uri)

            // TDLib takes a document's file name from the local path, so the
            // cached copy keeps the picked name instead of a generated one;
            // the chat used to show the random copy name. A directory per pick
            // keeps two files with the same name apart.
            val safeName = name
                .replace(UnsafeFileNameCharacters, "_")
                .take(120)
                .trim()
                .ifBlank { "file" }

            val directory = File(context.cacheDir, "uploads/${UUID.randomUUID()}")
            directory.mkdirs()

            val target = File(directory, safeName)

            val input = resolver.openInputStream(uri) ?: return@runCatching null
            input.use { source ->
                target.outputStream().use { output ->
                    source.copyTo(output)
                }
            }

            PickedFile(
                path = target.absolutePath,
                name = name,
                mimeType = mimeType
            )
        }.getOrNull()
    }
}
