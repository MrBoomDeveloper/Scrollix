package com.mrboomdev.scrollix.data.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Upload progress of outgoing files, keyed by the local path they are sent
 * from. Providers report it while the bytes are still on their way; the
 * pending message row reads the fraction so a large file shows how far it got
 * instead of an endless "sending" mark.
 */
object UploadProgressStore {
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())

    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    fun report(path: String, fraction: Float) {
        if (path.isBlank()) return

        val value = fraction.coerceIn(0f, 1f)

        _progress.update { current ->
            current + uploadPathAliases(path).associateWith { value }
        }
    }

    fun clear(path: String) {
        if (path.isBlank()) return

        _progress.update { current -> current - uploadPathAliases(path).toSet() }
    }
}

/**
 * Android exposes the same app directory as `/data/user/0/...` and
 * `/data/data/...`. TDLib reports one spelling while the outbox kept the
 * other, which used to leave the notification stuck at 0%. Keep both keys so
 * either side finds the fraction.
 */
internal fun uploadPathAliases(path: String): List<String> {
    val aliases = mutableListOf(path)

    when {
        path.startsWith("/data/user/0/") -> aliases += "/data/data/" +
            path.removePrefix("/data/user/0/")

        path.startsWith("/data/data/") -> aliases += "/data/user/0/" +
            path.removePrefix("/data/data/")
    }

    return aliases
}
