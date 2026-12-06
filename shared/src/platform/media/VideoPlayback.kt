package com.mrboomdev.scrollix.platform.media

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow

/**
 * Playback state shared by the Android MediaPlayer and the desktop FFmpeg
 * decoder. [frame] is only populated on desktop, where frames are rendered
 * into Compose; Android renders through a TextureView.
 */
data class VideoPlaybackState(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val frame: ImageBitmap? = null,
    val error: String? = null,

    /**
     * Bytes of a stream already read from the provider, and the whole size of
     * it. Both stay 0 when nothing is streamed, which is what tells the player
     * to show a plain spinner instead of a percentage.
     */
    val bufferedBytes: Long = 0L,
    val totalBytes: Long = 0L,

    /** Estimated seconds until a stream is fully fetched, or 0 when unknown. */
    val remainingSeconds: Long = 0L
)

/**
 * A video a provider can read in pieces, so playback starts before the file is
 * downloaded. [read] answers with the bytes at [offset]; a provider that keeps
 * its own block size may return a larger window, and the caller consumes the
 * leading bytes it asked for.
 */
class StreamingMedia(
    val fileId: Int,
    /** Whole file size in bytes, or 0 when the provider did not report it. */
    val size: Long,
    val read: suspend (offset: Long, length: Long) -> ByteArray?
)

interface VideoPlayback {
    val state: StateFlow<VideoPlaybackState>

    /**
     * Loads a downloaded video and optionally starts playing it.
     *
     * Opening a file and decoding its first frame block the thread that runs
     * them, so every platform runs this off the main thread. Callers are
     * coroutines: a `LaunchedEffect` already is one, and a click handler has to
     * start its own scope.
     */
    suspend fun load(
        bytes: ByteArray,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true
    ): Boolean

    /**
     * Plays a stream straight from a URL - DASH, HLS or a progressive file -
     * without downloading it first. A platform whose decoder cannot open a
     * stream returns false, and the caller falls back to [load].
     *
     * The network open happens inside this call, never on the caller's thread.
     * The result reports whether the player reached a playable state, not just
     * whether the source was accepted.
     */
    suspend fun loadUrl(
        url: String,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true
    ): Boolean = false

    /**
     * Plays a provider file through [StreamingMedia] instead of waiting for a
     * full download. A platform without range reads returns false and the
     * caller downloads the file as before.
     */
    suspend fun loadStream(
        media: StreamingMedia,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true
    ): Boolean = false

    fun play()
    fun pause()

    /** Seeks inside the opened source; reopening a stream may block. */
    suspend fun seekTo(positionMs: Long)
    fun setMuted(muted: Boolean) {}

    /** Releases the player. Must never wait on the decoder it interrupts. */
    fun stop()
}

expect fun createVideoPlayer(): VideoPlayback
