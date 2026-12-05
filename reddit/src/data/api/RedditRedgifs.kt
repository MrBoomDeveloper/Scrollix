package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.data.model.FeedMediaKind
import com.mrboomdev.scrollix.data.reddit.network.int
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.redditHttpRequest
import com.mrboomdev.scrollix.data.reddit.network.string
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

private const val RedgifsApiBase = "https://api.redgifs.com/v2/"

/**
 * Redgifs answers an unrecognized agent with a block page, so the request
 * identifies as a plain browser instead of the Reddit client.
 */
private const val RedgifsUserAgent =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

/** Temporary tokens live for a day; renew a little before they expire. */
private const val RedgifsTokenMarginMillis = 300_000L

/** A playable file of one Redgifs clip. */
internal data class RedgifsVideo(
    val url: String,
    val width: Int = 0,
    val height: Int = 0
)

/**
 * The clip id of a Redgifs link, or null when the URL is not one.
 *
 * Both `redgifs.com/watch/<id>` and the `v3.redgifs.com` mirror are accepted;
 * the id is also the tail of `redgifs.com/ifr/<id>` embeds.
 */
internal fun redgifsId(url: String): String? {
    val withoutScheme = url.substringAfter("://", missingDelimiterValue = url)
    val host = withoutScheme.substringBefore('/').lowercase()

    if (!host.endsWith("redgifs.com")) return null

    val path = withoutScheme.substringAfter('/', "").substringBefore('?')

    val id = when {
        "/watch/" in "/$path" -> path.substringAfter("watch/")
        "/ifr/" in "/$path" -> path.substringAfter("ifr/")
        else -> return null
    }.substringBefore('/')

    return id.takeIf { candidate -> candidate.isNotBlank() }
}

/**
 * Turns Redgifs pages into playable files.
 *
 * Reddit only stores the watch link, so a post is a dead end until the file
 * behind it is known. The API needs a temporary token, which is cached for the
 * session and fetched once.
 */
internal class RedgifsResolver {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val cache = mutableMapOf<String, RedgifsVideo?>()

    private var token: String? = null
    private var tokenExpiresAt = 0L

    suspend fun resolve(id: String): RedgifsVideo? {
        cache[id]?.let { known -> return known }

        return mutex.withLock {
            cache[id]?.let { known -> return@withLock known }

            val resolved = runCatching { fetch(id) }.getOrNull()
            cache[id] = resolved
            resolved
        }
    }

    private suspend fun fetch(id: String): RedgifsVideo? {
        val bearer = ensureToken() ?: return null

        val response = try {
            redditHttpRequest(
                url = "${RedgifsApiBase}gifs/$id",
                headers = mapOf(
                    "User-Agent" to RedgifsUserAgent,
                    "Accept" to "application/json",
                    "Authorization" to "Bearer $bearer"
                )
            )
        } catch (exception: CancellationException) {
            throw exception
        } ?: return null

        if (response.status !in 200..299) return null

        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }
            .getOrNull() ?: return null

        val gif = root.obj("gif") ?: root
        val urls = gif.obj("urls") ?: return null

        // The HD file is the one worth opening fullscreen; the SD copy is the
        // fallback for a clip that has no HD.
        val url = (urls.string("hd") ?: urls.string("sd") ?: urls.string("silent"))
            ?.takeIf { candidate -> candidate.startsWith("http") }
            ?: return null

        return RedgifsVideo(
            url = url,
            width = gif.int("width") ?: 0,
            height = gif.int("height") ?: 0
        )
    }

    private suspend fun ensureToken(): String? {
        token?.takeIf { tokenExpiresAt > currentTimeMillis() }?.let { known -> return known }

        val response = try {
            redditHttpRequest(
                url = "${RedgifsApiBase}auth/temporary",
                headers = mapOf(
                    "User-Agent" to RedgifsUserAgent,
                    "Accept" to "application/json"
                )
            )
        } catch (exception: CancellationException) {
            throw exception
        } ?: return null

        if (response.status !in 200..299) return null

        val fresh = runCatching { json.parseToJsonElement(response.body).jsonObject }
            .getOrNull()
            ?.string("token")
            ?.takeIf { value -> value.isNotBlank() }
            ?: return null

        token = fresh
        tokenExpiresAt = currentTimeMillis() + 86_400_000L - RedgifsTokenMarginMillis

        return fresh
    }
}

/**
 * Resolves every Redgifs attachment of a page before it reaches the feed, so a
 * card is either playable or clearly not a video at all.
 */
internal suspend fun RedditSession.resolveRedgifs(items: List<FeedItem>): List<FeedItem> {
    if (items.none { item -> item.media.any(::isUnresolvedRedgifs) }) return items

    return items.map feed@{ item ->
        if (item.media.none(::isUnresolvedRedgifs)) return@feed item

        val resolved = item.media.map attachment@{ media ->
            if (!isUnresolvedRedgifs(media)) return@attachment media

            val id = redgifsId(media.url)
                ?: return@attachment media.copy(kind = FeedMediaKind.Photo)

            val video = redgifs.resolve(id) ?: return@attachment media

            media.copy(
                url = video.url,
                streamUrl = video.url,
                width = video.width.takeIf { it > 0 } ?: media.width,
                height = video.height.takeIf { it > 0 } ?: media.height
            )
        }

        item.copy(media = resolved)
    }
}

private fun isUnresolvedRedgifs(media: FeedMedia): Boolean =
    media.kind == FeedMediaKind.Video && media.streamUrl == null && redgifsId(media.url) != null
