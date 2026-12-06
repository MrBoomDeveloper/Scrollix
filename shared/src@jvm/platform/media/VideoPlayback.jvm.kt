package com.mrboomdev.scrollix.platform.media

import com.mrboomdev.scrollix.data.media.silenceFfmpegLogs
import com.mrboomdev.scrollix.platform.audio.createVoicePlayer

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_RGBA
import org.bytedeco.ffmpeg.global.avutil.AV_SAMPLE_FMT_S16
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.Frame
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine

actual fun createVideoPlayer(): VideoPlayback = JvmVideoPlayer()

/**
 * FFmpeg frame-grabber playback for desktop. Frames are decoded one at a time
 * into Compose bitmaps and a downloaded file plays its audio through the shared
 * voice player.
 *
 * A stream is opened by URL instead: a Reddit manifest directly, or a provider
 * file through [StreamingHttpSource], which answers FFmpeg's range requests as
 * the decoder asks for them. Seeking reopens the same URL, so a large video
 * starts before it has arrived and a jump into the middle is one range read.
 * A stream's audio comes out of the same grabber and goes to the sound card,
 * whose buffer is also what paces the frames.
 */
internal class JvmVideoPlayer : VideoPlayback {
    private val _state = MutableStateFlow(VideoPlaybackState())
    override val state: StateFlow<VideoPlaybackState> = _state.asStateFlow()

    private val audio = createVoicePlayer()

    @Volatile
    private var bytes: ByteArray? = null

    /** Set for a stream: the URL the grabber is reopened at when seeking. */
    @Volatile
    private var streamUrl: String? = null

    /** The loopback server behind [streamUrl], when the source is a provider. */
    private var source: StreamingHttpSource? = null

    /** A stream's decoded PCM is written here instead of through [audio]. */
    private var line: SourceDataLine? = null

    private var grabber: FFmpegFrameGrabber? = null
    private var thread: Thread? = null
    private var session: Any? = null

    /** Closing a grabber or opening the sound card must never run on Main. */
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** A source opened by a stopped player must not start afterwards. */
    @Volatile
    private var generation = 0L

    @Volatile
    private var paused = true

    @Volatile
    private var muted = false

    private var durationMs = 0L

    override suspend fun load(
        bytes: ByteArray,
        startPositionMs: Long,
        autoPlay: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        stopBlocking()
        val token = generation
        this@JvmVideoPlayer.bytes = bytes

        try {
            openGrabber(bytes, startPositionMs)

            // The screen may have been left while the file was opening.
            if (generation != token) {
                runCatching { grabber?.close() }
                grabber = null
                return@withContext false
            }

            _state.value = VideoPlaybackState(
                positionMs = startPositionMs,
                durationMs = durationMs,
                isBuffering = false
            )

            decodeCurrentFrame()

            if (autoPlay) {
                play()
            } else {
                paused = true
                _state.value = _state.value.copy(isPlaying = false)
            }

            true
        } catch (_: Exception) {
            _state.value = VideoPlaybackState(error = "Can't play this video")
            false
        } catch (_: LinkageError) {
            _state.value = VideoPlaybackState(error = "Video decoding is unavailable")
            false
        }
    }

    /**
     * Plays a manifest or a plain URL straight from the network. The grabber is
     * opened here rather than lazily, so a source FFmpeg cannot demux answers
     * false and the caller downloads the file as before.
     */
    override suspend fun loadUrl(
        url: String,
        startPositionMs: Long,
        autoPlay: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        stopBlocking()
        startStream(url, startPositionMs, autoPlay, generation)
    }

    override suspend fun loadStream(
        media: StreamingMedia,
        startPositionMs: Long,
        autoPlay: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        stopBlocking()
        val token = generation

        // A window that takes a while to arrive is what the viewer is waiting
        // on, so the server is the one that reports it, together with how much
        // of the file it has already handed out.
        val server = runCatching {
            StreamingHttpSource(
                media = media,
                onBuffering = ::reportBuffering,
                onProgress = ::reportProgress
            )
        }.getOrNull() ?: return@withContext false

        if (!startStream(server.url, startPositionMs, autoPlay, token)) {
            server.close()
            return@withContext false
        }

        source = server
        true
    }

    private fun startStream(
        url: String,
        startPositionMs: Long,
        autoPlay: Boolean,
        token: Long
    ): Boolean {
        streamUrl = url

        return try {
            openStreamGrabber(url, startPositionMs)

            if (generation != token) {
                // The screen is gone; close quietly instead of publishing an
                // error nobody can see any more.
                runCatching { grabber?.close() }
                grabber = null
                closeLine()
                closeStream()
                durationMs = 0L
                return false
            }

            _state.value = VideoPlaybackState(
                positionMs = startPositionMs,
                durationMs = durationMs,
                isBuffering = false
            )

            decodeCurrentFrame()

            if (autoPlay) {
                play()
            } else {
                paused = true
                _state.value = _state.value.copy(isPlaying = false)
            }

            true
        } catch (_: Exception) {
            abandonStream("Can't play this video")
            false
        } catch (_: LinkageError) {
            abandonStream("Video decoding is unavailable")
            false
        }
    }

    /**
     * Reports that the source is waiting for a window of bytes.
     *
     * A late report from a server that is already being stopped must not bring
     * the spinner back, so a stream that is no longer open is ignored.
     */
    private fun reportBuffering(active: Boolean) {
        if (streamUrl == null) return
        if (_state.value.isBuffering == active) return

        _state.value = _state.value.copy(isBuffering = active)
    }

    /** Publishes how much of the stream arrived, for the waiting indicator. */
    private fun reportProgress(snapshot: StreamProgress) {
        if (streamUrl == null) return

        val current = _state.value
        if (current.bufferedBytes == snapshot.bufferedBytes &&
            current.remainingSeconds == snapshot.remainingSeconds
        ) {
            return
        }

        _state.value = current.copy(
            bufferedBytes = snapshot.bufferedBytes,
            totalBytes = snapshot.totalBytes,
            remainingSeconds = snapshot.remainingSeconds
        )
    }

    /** Drops a stream that never started, so nothing is left serving it. */
    private fun abandonStream(error: String) {
        runCatching { grabber?.close() }
        grabber = null
        closeLine()
        closeStream()
        durationMs = 0L
        _state.value = VideoPlaybackState(error = error)
    }

    override fun play() {
        if (bytes == null && streamUrl == null) return

        // Reopening the source is decode work; the caller only asked to play.
        if (durationMs > 0L && _state.value.positionMs >= durationMs) {
            io.launch {
                seekBlocking(0L)
                play()
            }
            return
        }

        paused = false
        ensureThread()
        startAudio()
        line?.let { target -> runCatching { target.start() } }

        // Buffering is owned by the source, so pressing play while a window is
        // still on its way must not hide the spinner that was just raised.
        _state.value = _state.value.copy(isPlaying = true)
    }

    override fun pause() {
        paused = true
        audio.stop()

        // The buffered samples stay on the line, so resuming picks up where it
        // stopped instead of replaying the window that was already decoded.
        line?.let { target -> runCatching { target.stop() } }
        _state.value = _state.value.copy(isPlaying = false)
    }

    override suspend fun seekTo(positionMs: Long) = withContext(Dispatchers.IO) {
        seekBlocking(positionMs)
    }

    private fun seekBlocking(positionMs: Long) {
        val data = bytes
        val stream = streamUrl
        if (data == null && stream == null) return

        val wasPlaying = !paused
        val target = positionMs.coerceIn(0L, durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)

        paused = true
        audio.stop()
        stopThread()
        closeLine()

        try {
            // A stream seeks by reopening its URL: FFmpeg then asks the source
            // for the window around the new timestamp instead of replaying it.
            if (stream != null) {
                openStreamGrabber(stream, target)
            } else {
                openGrabber(data!!, target)
            }
            _state.value = _state.value.copy(
                positionMs = target,
                frame = null,
                isPlaying = false,
                isBuffering = false
            )
            decodeCurrentFrame()

            if (wasPlaying) {
                play()
            }
        } catch (_: Exception) {
            _state.value = _state.value.copy(error = "Couldn't seek in this video")
        }
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        audio.setVolume(if (muted) 0f else 1f)
    }

    override fun stop() {
        val currentGrabber = grabber
        val currentSource = source

        generation++
        paused = true
        session = null
        stopThread()
        audio.stop()

        // Closing the line is what unblocks a decode thread parked in write().
        closeLine()
        grabber = null
        source = null
        bytes = null
        streamUrl = null
        durationMs = 0L
        _state.value = VideoPlaybackState()

        // FFmpeg's close can wait on the read it is aborting, so the UI thread
        // only hands it to the decoder thread that owns it.
        io.launch {
            runCatching { currentGrabber?.close() }
            currentSource?.close()
        }
    }

    /** The blocking half of [stop], used when the caller already runs on IO. */
    private fun stopBlocking() {
        generation++
        paused = true
        session = null
        stopThread()
        audio.stop()
        closeLine()
        runCatching { grabber?.close() }
        grabber = null
        bytes = null
        durationMs = 0L
        closeStream()
    }

    private fun openGrabber(data: ByteArray, startPositionMs: Long) {
        runCatching { grabber?.close() }
        silenceFfmpegLogs()

        val current = FFmpegFrameGrabber(ByteArrayInputStream(data))
        current.pixelFormat = AV_PIX_FMT_RGBA
        current.start()

        finishOpening(current, startPositionMs)
    }

    /**
     * Opens a stream by URL. FFmpeg's own protocol stack fetches the bytes and
     * seeks with `Range`, so nothing is buffered whole here.
     */
    private fun openStreamGrabber(url: String, startPositionMs: Long) {
        runCatching { grabber?.close() }
        silenceFfmpegLogs()

        val current = FFmpegFrameGrabber(url).apply {
            pixelFormat = AV_PIX_FMT_RGBA

            // Samples are taken as short PCM so the sound card can be written
            // without a second conversion pass.
            sampleFormat = AV_SAMPLE_FMT_S16

            // A loopback or direct stream must not be routed through a proxy
            // that happens to be in the environment.
            runCatching { setOption("http_proxy", "") }
        }

        current.start()
        finishOpening(current, startPositionMs)
    }

    private fun finishOpening(current: FFmpegFrameGrabber, startPositionMs: Long) {
        durationMs = (current.lengthInTime / 1000L).coerceAtLeast(0L)

        if (startPositionMs > 0L) {
            runCatching { current.timestamp = startPositionMs * 1000L }
        }

        grabber = current
    }

    private fun decodeCurrentFrame() {
        val current = grabber ?: return
        val frame = current.grabImage() ?: return
        val bitmap = frame.toImageBitmap() ?: return
        val position = (current.timestamp / 1000L).coerceAtLeast(0L)

        _state.value = _state.value.copy(
            frame = bitmap,
            positionMs = position,
            durationMs = durationMs
        )
    }

    private fun ensureThread() {
        if (thread != null) return

        val current = grabber ?: return
        val token = Any()
        session = token
        val streamed = streamUrl != null
        val frameDelayMs = (1000.0 / current.frameRate.coerceAtLeast(1.0))
            .toLong()
            .coerceIn(16L, 100L)

        thread = Thread {
            try {
                while (session === token) {
                    if (paused) {
                        Thread.sleep(20L)
                        continue
                    }

                    if (streamed) {
                        // One demuxer answers both streams: a frame carries
                        // its samples and its image, so audio stays in sync and
                        // the sound card's buffer paces the frames.
                        val next = current.grab() ?: break
                        val hasAudio = writeStreamSamples(next)

                        if (next.image != null) {
                            next.toImageBitmap()?.let { bitmap ->
                                val position = ((next.timestamp.takeIf { it > 0L }
                                    ?: current.timestamp) / 1000L).coerceAtLeast(0L)

                                _state.value = _state.value.copy(
                                    frame = bitmap,
                                    positionMs = position,
                                    durationMs = durationMs,
                                    isPlaying = true,
                                    isBuffering = false
                                )
                            }
                        }

                        // Without audio there is nothing to pace the loop but
                        // the frame rate itself.
                        if (!hasAudio) Thread.sleep(frameDelayMs)
                        continue
                    }

                    val frame = current.grabImage() ?: break
                    val bitmap = frame.toImageBitmap()
                    val position = ((frame.timestamp.takeIf { it > 0L }
                        ?: current.timestamp) / 1000L).coerceAtLeast(0L)

                    _state.value = _state.value.copy(
                        frame = bitmap,
                        positionMs = position,
                        durationMs = durationMs,
                        isPlaying = true,
                        isBuffering = false
                    )

                    Thread.sleep(frameDelayMs)
                }

                if (session === token) {
                    paused = true
                    audio.stop()
                    line?.let { target -> runCatching { target.drain() } }
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        positionMs = durationMs
                    )
                }
            } catch (_: InterruptedException) {
            } catch (exception: Exception) {
                _state.value = _state.value.copy(
                    isPlaying = false,
                    error = exception.message ?: "Playback failed"
                )
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    private fun startAudio() {
        // A stream's audio is pushed by the decode thread from the same
        // grabber, so the voice player never sees it.
        if (streamUrl != null) return

        val token = session ?: return
        io.launch { startAudioBlocking(token) }
    }

    /**
     * Opens the sound card off the main thread. The voice player decodes the
     * whole file before its own thread starts, which used to freeze the
     * window on every play.
     */
    private fun startAudioBlocking(token: Any) {
        if (session !== token) return

        val data = bytes ?: return
        audio.setVolume(if (muted) 0f else 1f)
        audio.play(data, _state.value.positionMs) {
            _state.value = _state.value.copy(isPlaying = false)
        }
    }

    private fun stopThread() {
        session = null
        thread?.interrupt()
        thread = null
    }

    private fun closeStream() {
        streamUrl = null
        source?.close()
        source = null
    }

    /**
     * Writes the samples of [frame] to the sound card.
     *
     * Returns true when audio was written, which is also what tells the decode
     * loop it does not need to sleep: the blocking write is the clock.
     */
    private fun writeStreamSamples(frame: Frame): Boolean {
        val buffer = frame.samples?.firstOrNull() ?: return false

        val pcm = when (buffer) {
            is ShortBuffer -> shortPcm16(buffer)
            is FloatBuffer -> floatPcm16(buffer)
            else -> return false
        }

        if (pcm.isEmpty()) return false

        val target = ensureLine() ?: return false

        // Muting replaces the samples with silence instead of skipping the
        // write, so the frame pacing stays the same either way.
        if (muted) pcm.fill(0)

        return runCatching { target.write(pcm, 0, pcm.size) }.isSuccess
    }

    private fun ensureLine(): SourceDataLine? {
        line?.let { return it }

        val current = grabber ?: return null
        val sampleRate = current.sampleRate
        val channels = current.audioChannels.coerceAtLeast(1)
        if (sampleRate <= 0) return null

        val opened = runCatching {
            val format = AudioFormat(sampleRate.toFloat(), 16, channels, true, false)
            val info = DataLine.Info(SourceDataLine::class.java, format)
            val target = AudioSystem.getLine(info) as SourceDataLine

            target.open(format)
            target.start()
            target
        }.getOrNull() ?: return null

        line = opened
        return opened
    }

    private fun closeLine() {
        val target = line ?: return
        line = null

        runCatching { target.stop() }
        runCatching { target.flush() }
        runCatching { target.close() }
    }

    private fun shortPcm16(buffer: ShortBuffer): ByteArray {
        val source = buffer.duplicate()
        val pcm = ByteArray(source.remaining() * 2)
        var index = 0

        while (source.hasRemaining()) {
            val value = source.get().toInt()
            pcm[index++] = (value and 0xFF).toByte()
            pcm[index++] = ((value shr 8) and 0xFF).toByte()
        }

        return pcm
    }

    private fun floatPcm16(buffer: FloatBuffer): ByteArray {
        val source = buffer.duplicate()
        val pcm = ByteArray(source.remaining() * 2)
        var index = 0

        while (source.hasRemaining()) {
            val value = (source.get() * 32767f).toInt().coerceIn(-32768, 32767)
            pcm[index++] = (value and 0xFF).toByte()
            pcm[index++] = ((value shr 8) and 0xFF).toByte()
        }

        return pcm
    }
}

private fun Frame.toImageBitmap(): ImageBitmap? {
    val width = imageWidth
    val height = imageHeight
    if (width <= 0 || height <= 0) return null

    val buffer = image?.getOrNull(0) as? ByteBuffer ?: return null
    val rowBytes = width * 4
    val stride = imageStride.takeIf { it >= rowBytes } ?: rowBytes
    val pixels = ByteArray(width * height * 4)

    for (y in 0 until height) {
        val source = buffer.duplicate()
        source.position(y * stride)
        source.get(pixels, y * rowBytes, rowBytes)
    }

    val info = ImageInfo(
        width = width,
        height = height,
        colorType = ColorType.RGBA_8888,
        alphaType = ColorAlphaType.PREMUL
    )

    return Image.makeRaster(info, pixels, rowBytes).toComposeImageBitmap()
}
