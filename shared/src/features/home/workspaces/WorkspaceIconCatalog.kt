package com.mrboomdev.scrollix.features.home.workspaces

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.media.gunzip
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.CacheStore
import com.mrboomdev.scrollix.data.storage.createPlatformStorage
import com.mrboomdev.scrollix.resources.Res
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One searchable Material Symbols entry. */
@Serializable
internal data class WorkspaceIcon(
    val name: String,
    val path: String,
    val tags: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val popularity: Int = 0
)

@Serializable
internal data class WorkspaceIconCatalogPayload(
    val version: Int = 1,
    val snapshot: String = "",
    val icons: List<WorkspaceIcon> = emptyList()
)

internal sealed interface WorkspaceIconCatalogState {
    data object Loading : WorkspaceIconCatalogState
    data class Ready(val icons: List<WorkspaceIcon>) : WorkspaceIconCatalogState
    data class Error(val message: String) : WorkspaceIconCatalogState
}

/**
 * Loads the bundled Material Symbols catalog. The asset ships with the app, so
 * the picker works without a network; the compressed copy read from resources
 * is also written under the media cache, where it counts toward the cache limit
 * and can be evicted. Eviction is harmless: the asset can be read again.
 */
internal object WorkspaceIconCatalog {
    private const val ResourcePath = "files/workspace_icons.json.gz"
    private const val CachePath = "cache/media/workspace-icons/catalog.json.gz"

    private val json = Json { ignoreUnknownKeys = true }
    private val storage by lazy { createPlatformStorage() }
    private val mutex = Mutex()

    private val _state = MutableStateFlow<WorkspaceIconCatalogState>(
        WorkspaceIconCatalogState.Loading
    )
    val state: StateFlow<WorkspaceIconCatalogState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private val vectorCache = mutableMapOf<String, ImageVector>()

    fun ensureLoaded(scope: CoroutineScope) {
        // Error is deliberately not retried automatically: every visible icon
        // calls this and would otherwise hammer the broken resource.
        if (_state.value is WorkspaceIconCatalogState.Ready) return
        if (_state.value is WorkspaceIconCatalogState.Error) return
        if (loadJob?.isActive == true) return

        loadJob = scope.launch {
            load()
        }
    }

    fun retry(scope: CoroutineScope) {
        loadJob?.cancel()
        _state.value = WorkspaceIconCatalogState.Loading
        loadJob = scope.launch { load() }
    }

    private suspend fun load() {
        mutex.withLock {
            runCatching {
                val cached = runCatching { storage.readBytes(CachePath) }
                    .getOrNull()
                    ?.takeIf { bytes -> bytes.isNotEmpty() }

                val decoded = if (cached != null) {
                    runCatching { decode(cached) }.getOrElse {
                        // A torn or stale media-cache file must not brick the
                        // picker; drop it and use the bundled asset again.
                        runCatching { storage.delete(CachePath) }
                        decode(readBundledCatalog())
                    }
                } else {
                    decode(readBundledCatalog())
                }

                decoded.icons
                    .filter { icon -> icon.name.isNotBlank() && icon.path.isNotBlank() }
                    .sortedWith(
                        compareByDescending<WorkspaceIcon> { icon -> icon.popularity }
                            .thenBy { icon -> icon.name }
                    )
            }.onSuccess { icons ->
                if (icons.isEmpty()) {
                    _state.value = WorkspaceIconCatalogState.Error("The icon catalog is empty.")
                } else {
                    _state.value = WorkspaceIconCatalogState.Ready(icons)
                }
            }.onFailure { error ->
                _state.value = WorkspaceIconCatalogState.Error(
                    error.message ?: "Could not load the icon catalog."
                )
            }
        }
    }

    private suspend fun decode(bytes: ByteArray): WorkspaceIconCatalogPayload {
        return withContext(Dispatchers.Default) {
            val raw = gunzip(bytes)
                ?: error("The workspace icon catalog is not gzip-compressed.")

            json.decodeFromString(
                WorkspaceIconCatalogPayload.serializer(),
                raw.decodeToString()
            )
        }
    }

    /**
     * Reads the bundled asset and refreshes the media-cache copy. The cache
     * lives under `cache/media`, so the existing accounting sees and evicts it
     * like any other cached file; eviction only costs one resource read.
     */
    private suspend fun readBundledCatalog(): ByteArray {
        val bundled = Res.readBytes(ResourcePath)

        runCatching {
            storage.writeBytes(CachePath, bundled)
            CacheStore.enforceMediaLimit(
                AppSettingsStore.state.value.mediaCacheLimitBytes
            )
        }

        return bundled
    }

    /** Resolves a stored symbol name into a Compose vector, cached by name. */
    fun imageVector(name: String): ImageVector? {
        vectorCache[name]?.let { vector -> return vector }

        val icon = (_state.value as? WorkspaceIconCatalogState.Ready)
            ?.icons
            ?.firstOrNull { candidate -> candidate.name == name }
            ?: return null

        return runCatching {
            ImageVector.Builder(
                name = icon.name,
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 960f,
                viewportHeight = 960f
            ).apply {
                addGroup(translationY = 960f)
                addPath(
                    pathData = addPathNodes(icon.path),
                    fill = SolidColor(Color.Black)
                )
                clearGroup()
            }.build()
        }.getOrNull()?.also { vector ->
            vectorCache[name] = vector
        }
    }
}

/** Case-insensitive token search over name, tags and categories. */
internal fun searchWorkspaceIcons(
    icons: List<WorkspaceIcon>,
    query: String
): List<WorkspaceIcon> {
    val tokens = query
        .lowercase()
        .split(Regex("\\s+"))
        .filter { token -> token.isNotBlank() }

    if (tokens.isEmpty()) return icons

    return icons.filter { icon ->
        val haystack = buildString {
            append(icon.name.lowercase().replace('_', ' '))
            append(' ')
            append(icon.name.lowercase())
            icon.tags.forEach { tag ->
                append(' ')
                append(tag.lowercase())
            }
            icon.categories.forEach { category ->
                append(' ')
                append(category.lowercase())
            }
        }

        tokens.all { token -> token in haystack }
    }
}
