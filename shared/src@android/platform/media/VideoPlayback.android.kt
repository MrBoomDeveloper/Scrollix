package com.mrboomdev.scrollix.platform.media

import com.mrboomdev.scrollix.data.storage.AndroidAppContext

import android.net.Uri
import android.view.TextureView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.io.IOException
import kotlin.math.min
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

actual fun createVideoPlayer(): VideoPlayback = AndroidVideoPlayer()

/**
 * Media3-backed playback.
 *
 * Media3 is what makes a Reddit video watchable with its sound: the card holds
 * a DASH or HLS manifest that carries the video and the audio as separate
 * tracks, while the progressive `fallback_url` Reddit also publishes is the
 * video alone. Video output goes to the [TextureView] the player view attaches,
 * so no frame is decoded into memory here.
 */
internal class AndroidVideoPlayer : VideoPlayback {
    private val _state = MutableStateFlow(VideoPlaybackState())
    override val state: StateFlow<VideoPlaybackState> = _state.asStateFlow()

    /** Survives [stop]: the surface is attached once and reused per video. */
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var player: ExoPlayer? = null
    private var textureView: TextureView? = null
    private var tempFile: File? = null
    private var pollJob: kotlinx.coroutines.Job? = null

    @Volatile
    private var muted = false

    internal fun attach(view: TextureView) {
        textureView = view
        player?.setVideoTextureView(view)
    }

    internal fun detach() {
        player?.setVideoTextureView(null)
        textureView = null
    }

    override fun load(bytes: ByteArray, startPositionMs: Long, autoPlay: Boolean): Boolean {
        stop()

        _state.value = VideoPlaybackState(isBuffering = true)

        val temp = runCatching {
            File.createTempFile("video", ".mp4", AndroidAppContext.context.cacheDir)
        }.getOrNull() ?: return false

        tempFile = temp

        // Writing the file is disk work; the player itself must be driven from
        // the main thread, which is where the cache directory write is left
        // behind.
        scope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching { temp.writeBytes(bytes) }.isSuccess
            }

            if (!written) {
                _state.value = VideoPlaybackState(error = "Can't play this video")
                return@launch
            }

            startSource(
                item = MediaItem.fromUri(android.net.Uri.fromFile(temp)),
                startPositionMs = startPositionMs,
                autoPlay = autoPlay
            )
        }

        return true
    }

    override fun loadUrl(url: String, startPositionMs: Long, autoPlay: Boolean): Boolean {
        if (url.isBlank()) return false

        stop()
        _state.value = VideoPlaybackState(isBuffering = true)

        // A manifest URL is opened by the matching media source factory: DASH
        // for a `.mpd`, HLS for a `.m3u8`, progressive otherwise.
        startSource(
            item = MediaItem.fromUri(url),
            startPositionMs = startPositionMs,
            autoPlay = autoPlay
        )

        return true
    }

    override fun loadStream(
        media: StreamingMedia,
        startPositionMs: Long,
        autoPlay: Boolean
    ): Boolean {
        stop()

        val source = ProgressiveMediaSource.Factory(DataSource.Factory { StreamingDataSource(media) })
            .createMediaSource(MediaItem.fromUri("scrollix-stream://media/${media.fileId}"))

        startSource(source, startPositionMs, autoPlay)
        return true
    }

    private fun startSource(item: MediaItem, startPositionMs: Long, autoPlay: Boolean) {
        val current = ensurePlayer()

        _state.value = VideoPlaybackState(isBuffering = true)
        current.setMediaItem(item)

        current.playWhenReady = autoPlay

        if (startPositionMs > 0L) {
            current.seekTo(startPositionMs)
        }

        current.prepare()
        startPolling(current)
    }

    private fun startSource(source: MediaSource, startPositionMs: Long, autoPlay: Boolean) {
        val current = ensurePlayer()

        _state.value = VideoPlaybackState(isBuffering = true)
        current.setMediaSource(source)
        current.playWhenReady = autoPlay

        if (startPositionMs > 0L) {
            current.seekTo(startPositionMs)
        }

        current.prepare()
        startPolling(current)
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { existing -> return existing }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Scrollix")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(20_000)

        val sourceFactory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(AndroidAppContext.context, httpFactory)
        )

        val created = ExoPlayer.Builder(AndroidAppContext.context)
            .setMediaSourceFactory(sourceFactory)
            .build()

        created.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                _state.value = _state.value.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    isPlaying = created.isPlaying,
                    durationMs = created.duration.msOrZero()
                )
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(isPlaying = isPlaying)
            }

            override fun onPlayerError(error: PlaybackException) {
                _state.value = _state.value.copy(
                    isPlaying = false,
                    isBuffering = false,
                    error = "Can't play this video"
                )
            }
        })

        textureView?.let { view -> created.setVideoTextureView(view) }
        player = created

        return created
    }

    override fun play() {
        val current = player ?: return

        runCatching { current.play() }
        _state.value = _state.value.copy(isPlaying = true)
    }

    override fun pause() {
        player?.let { current ->
            runCatching { current.pause() }
            _state.value = _state.value.copy(isPlaying = false)
        }
    }

    override fun seekTo(positionMs: Long) {
        player?.let { current ->
            runCatching { current.seekTo(positionMs) }
            _state.value = _state.value.copy(positionMs = positionMs)
        }
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        player?.volume = if (muted) 0f else 1f
    }

    override fun stop() {
        pollJob?.cancel()
        pollJob = null
        scope.coroutineContext.cancelChildren()

        player?.let { current ->
            runCatching { current.stop() }
            runCatching { current.release() }
        }

        player = null
        tempFile?.delete()
        tempFile = null
        _state.value = VideoPlaybackState()
    }

    private fun startPolling(current: ExoPlayer) {
        pollJob?.cancel()

        pollJob = scope.launch {
            while (true) {
                _state.value = _state.value.copy(
                    positionMs = current.currentPosition.coerceAtLeast(0L),
                    durationMs = current.duration.msOrZero(),
                    isPlaying = current.isPlaying,
                    isBuffering = current.playbackState == Player.STATE_BUFFERING &&
                        current.playWhenReady
                )

                delay(200L)
            }
        }
    }

    private fun Long.msOrZero(): Long = if (this == C.TIME_UNSET || this < 0L) 0L else this
}

/**
 * Reads a provider file in windows as the decoder asks for them.
 *
 * The player can seek and buffer ahead through this source, so a large video
 * starts playing after the first window instead of after the whole download.
 * Each read blocks the player's loading thread until the provider answers,
 * which is where that work belongs.
 */
private class StreamingDataSource(
    private val media: StreamingMedia
) : BaseDataSource(true) {
    private var position = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        position = dataSpec.position
        transferStarted(dataSpec)

        return if (media.size > 0L) media.size - position else C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (media.size > 0L && position >= media.size) return C.RESULT_END_OF_STREAM

        val wanted = if (media.size > 0L) {
            min(length.toLong(), media.size - position).toInt()
        } else {
            length
        }

        if (wanted <= 0) return C.RESULT_END_OF_STREAM

        val bytes = runBlocking { media.read(position, wanted.toLong()) }
            ?: throw IOException("The stream is no longer available")

        if (bytes.isEmpty()) return C.RESULT_END_OF_STREAM

        val copied = min(bytes.size, wanted)
        bytes.copyInto(buffer, offset, 0, copied)

        position += copied
        bytesTransferred(copied)

        return copied
    }

    override fun getUri(): Uri? = null

    override fun close() {
        transferEnded()
    }
}
