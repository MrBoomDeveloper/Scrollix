package com.mrboomdev.scrollix.data.storage

import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.StickerPack
import com.mrboomdev.scrollix.data.model.StickerPackKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class CachedStickerPack(
    val id: Long,
    val title: String,
    val isInstalled: Boolean = true,
    val thumbnailFileId: Int? = null
)

@Serializable
private data class StickerCacheState(
    val version: Int = 1,
    val packs: Map<String, List<CachedStickerPack>> = emptyMap(),
    val sets: Map<String, List<MessageMedia>> = emptyMap(),
    val recents: Map<String, List<MessageMedia>> = emptyMap(),
    val gifs: Map<String, List<MessageMedia>> = emptyMap()
)

/**
 * Last known sticker pack lists, pack items, recent stickers and saved GIFs,
 * per account.
 *
 * The provider calls behind these lists are slow and fail on a bad network;
 * without this the picker showed a spinner and then "no stickers" even though
 * everything had already been seen. The picker renders this cache first and
 * refreshes it in the background.
 *
 * Only the lists live here. The media bytes are cached by [CacheStore], keyed
 * by their durable unique ids.
 */
object StickerCacheStore {
    private const val FILE_NAME = "sticker_cache.json"
    private const val CURRENT_VERSION = 1

    /** Caps the pack-item cache so it cannot grow without bound. */
    private const val MAX_SETS = 128

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val storage by lazy { createPlatformStorage() }
    private var loaded: StickerCacheState? = null

    fun packs(accountId: String, kind: StickerPackKind): List<StickerPack> = synchronized(this) {
        state().packs[key(accountId, kind)].orEmpty().map { pack ->
            StickerPack(
                id = pack.id,
                title = pack.title,
                isInstalled = pack.isInstalled,
                thumbnailFileId = pack.thumbnailFileId
            )
        }
    }

    fun rememberPacks(accountId: String, kind: StickerPackKind, packs: List<StickerPack>) {
        if (packs.isEmpty()) return

        update { current ->
            current.copy(
                packs = current.packs + (key(accountId, kind) to packs.map { pack ->
                    CachedStickerPack(
                        id = pack.id,
                        title = pack.title,
                        isInstalled = pack.isInstalled,
                        thumbnailFileId = pack.thumbnailFileId
                    )
                })
            )
        }
    }

    fun setItems(accountId: String, setId: Long): List<MessageMedia> = synchronized(this) {
        state().sets[setKey(accountId, setId)].orEmpty()
    }

    fun rememberSetItems(accountId: String, setId: Long, items: List<MessageMedia>) {
        if (items.isEmpty()) return

        update { current ->
            val trimmed = if (current.sets.size >= MAX_SETS) {
                current.sets.entries.drop(1).associate { it.key to it.value }
            } else {
                current.sets
            }

            current.copy(
                sets = trimmed + (setKey(accountId, setId) to items.map(::cacheable))
            )
        }
    }

    fun recents(accountId: String, kind: StickerPackKind): List<MessageMedia> = synchronized(this) {
        state().recents[key(accountId, kind)].orEmpty()
    }

    fun rememberRecents(accountId: String, kind: StickerPackKind, items: List<MessageMedia>) {
        update { current ->
            current.copy(recents = current.recents + (key(accountId, kind) to items.map(::cacheable)))
        }
    }

    fun gifs(accountId: String): List<MessageMedia> = synchronized(this) {
        state().gifs[accountId].orEmpty()
    }

    fun rememberGifs(accountId: String, items: List<MessageMedia>) {
        update { current ->
            current.copy(gifs = current.gifs + (accountId to items.map(::cacheable)))
        }
    }

    /** Drops everything of an account, called when the account is removed. */
    fun clearAccount(accountId: String) {
        update { current ->
            current.copy(
                packs = current.packs.filterKeys { !it.startsWith("$accountId:") },
                sets = current.sets.filterKeys { !it.startsWith("$accountId:") },
                recents = current.recents.filterKeys { !it.startsWith("$accountId:") },
                gifs = current.gifs.filterKeys { it != accountId }
            )
        }
    }

    private fun update(transform: (StickerCacheState) -> StickerCacheState) {
        synchronized(this) {
            val next = transform(state())
            loaded = next
            write(next)
        }
    }

    /**
     * Strips payloads that only make sense for a downloaded message: sticker
     * and GIF lists are re-rendered from the media cache.
     */
    private fun cacheable(media: MessageMedia): MessageMedia {
        return media.copy(minithumbnail = null, waveform = null)
    }

    private fun state(): StickerCacheState {
        return loaded ?: read().also { loaded = it }
    }

    private fun key(accountId: String, kind: StickerPackKind): String {
        return "$accountId:${kind.name}"
    }

    private fun setKey(accountId: String, setId: Long): String {
        return "$accountId:$setId"
    }

    private fun write(state: StickerCacheState) {
        runCatching {
            storage.writeText(
                FILE_NAME,
                json.encodeToString(StickerCacheState.serializer(), state)
            )
        }
    }

    private fun read(): StickerCacheState {
        return runCatching {
            val text = storage.readText(FILE_NAME) ?: return@runCatching StickerCacheState()

            json.decodeFromString(StickerCacheState.serializer(), text).let { state ->
                if (state.version == CURRENT_VERSION) state else StickerCacheState()
            }
        }.getOrDefault(StickerCacheState())
    }
}
