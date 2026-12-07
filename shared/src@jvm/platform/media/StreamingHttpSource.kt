package com.mrboomdev.scrollix.platform.media

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.min

/** How much is asked from the provider per read. */
private const val ChunkSize = 256L * 1024L

/** How long a read may take before the player is told it is buffering. */
private const val BufferingDelayMs = 250L

/** How often a progress update may reach the player, at most. */
private const val ProgressReportMs = 500L

/** The single path a source is served under. */
private const val MediaPath = "/media"

/** What a source knows about how much of the file it has handed out. */
internal data class StreamProgress(
    val bufferedBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
    val remainingSeconds: Long
)

/**
 * Turns completed reads into a download estimate.
 *
 * The rate is a moving average, because a single window says little about the
 * connection. [totalBytes] is 0 for a source that never reported its size, and
 * then no estimate is made at all.
 *
 * After a forward seek [bufferedBytes] jumps to the new window: the bytes are
 * not necessarily all here, but they are all behind the read cursor.
 */
internal class StreamProgressTracker(private val totalBytes: Long) {
    private var buffered = 0L
    private var rate = 0.0

    @Synchronized
    fun record(endOffset: Long, readBytes: Int, elapsedNanos: Long): StreamProgress {
        if (endOffset > buffered) buffered = endOffset

        if (readBytes > 0 && elapsedNanos > 0L) {
            val instant = readBytes * 1_000_000_000.0 / elapsedNanos
            rate = if (rate <= 0.0) instant else rate * 0.7 + instant * 0.3
        }

        val remaining = if (totalBytes > 0L && rate > 0.0) {
            ((totalBytes - buffered).coerceAtLeast(0L) / rate).toLong()
        } else {
            0L
        }

        return StreamProgress(
            bufferedBytes = buffered.coerceIn(0L, totalBytes.takeIf { it > 0L } ?: buffered),
            totalBytes = totalBytes,
            bytesPerSecond = rate.toLong(),
            remainingSeconds = remaining
        )
    }
}

/**
 * Reports when a read is slow enough to be visible to the viewer.
 *
 * A read that answers in a few milliseconds must not blink a spinner, so the
 * report is scheduled and dropped again when the data arrives in time. Only one
 * window is reported at a time: overlapping reads share the same state.
 */
internal class BufferingReporter(
    private val delayMs: Long = BufferingDelayMs,
    private val notify: (Boolean) -> Unit
) {
    private val timer = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "scrollix-media-buffering").apply { isDaemon = true }
    }

    private var shown = false
    private var pending: ScheduledFuture<*>? = null

    /** Marks a read as started; the spinner appears only if it outlasts [delayMs]. */
    @Synchronized
    fun begin() {
        if (shown || pending != null) return

        pending = timer.schedule({ show() }, delayMs, TimeUnit.MILLISECONDS)
    }

    /** Marks the read as answered, hiding the spinner when it did appear. */
    fun end() {
        val report = synchronized(this) {
            pending?.cancel(false)
            pending = null
            val wasShown = shown
            shown = false
            wasShown
        }

        if (report) notify(false)
    }

    fun close() {
        end()
        timer.shutdownNow()
    }

    private fun show() {
        val report = synchronized(this) {
            pending = null
            val wasShown = shown
            shown = true
            !wasShown
        }

        if (report) notify(true)
    }
}

/** Outcome of reading a `Range` header against a known file size. */
internal sealed interface RangeResult {
    /** The client asked for the whole file, or sent no usable header. */
    data object None : RangeResult

    /** The header asked for bytes this file does not reach. */
    data object Unsatisfiable : RangeResult

    /** The request maps to these inclusive byte bounds. */
    data class Satisfiable(val start: Long, val end: Long) : RangeResult
}

/**
 * Reads a `Range` header for a file of [size] bytes.
 *
 * Only the first range of a multi-range header is answered: a media player
 * asks for one window at a time, and ffmpeg falls back to the full file when a
 * server refuses to combine ranges anyway.
 */
internal fun parseRange(header: String?, size: Long): RangeResult {
    if (size <= 0L) return RangeResult.None

    val value = header?.trim().orEmpty()
    if (!value.startsWith("bytes=", ignoreCase = true)) return RangeResult.None

    val spec = value.substringAfter('=').substringBefore(',').trim()
    if (spec.isEmpty()) return RangeResult.None

    val dash = spec.indexOf('-')
    if (dash < 0) return RangeResult.None

    val rawStart = spec.substring(0, dash).trim()
    val rawEnd = spec.substring(dash + 1).trim()

    // "bytes=-500" asks for the last 500 bytes of the file.
    if (rawStart.isEmpty()) {
        val suffix = rawEnd.toLongOrNull() ?: return RangeResult.None
        if (suffix <= 0L) return RangeResult.Unsatisfiable

        return RangeResult.Satisfiable((size - suffix).coerceAtLeast(0L), size - 1L)
    }

    val start = rawStart.toLongOrNull() ?: return RangeResult.None
    if (start < 0L) return RangeResult.None
    if (start >= size) return RangeResult.Unsatisfiable

    val end = if (rawEnd.isEmpty()) size - 1L
    else rawEnd.toLongOrNull() ?: return RangeResult.None

    if (end < start) return RangeResult.Unsatisfiable

    return RangeResult.Satisfiable(start, min(end, size - 1L))
}

/**
 * Serves a provider file over loopback HTTP so FFmpeg can stream it.
 *
 * FFmpeg seeks by reopening the source at a byte offset, which a
 * [java.io.InputStream] cannot answer - the built-in `pipe` protocol is not
 * seekable and JavaCV exposes no way to install a seek callback. Handing the
 * decoder a URL instead makes every seek a plain `Range` request, and this
 * server answers it from [StreamingMedia.read] without ever holding the file.
 *
 * Bound to the loopback address on a free port and stopped with the player, so
 * no other process on the machine can reach it and nothing outlives the video.
 */
internal class StreamingHttpSource(
    private val media: StreamingMedia,
    onBuffering: (Boolean) -> Unit = {},
    private val onProgress: (StreamProgress) -> Unit = {}
) : AutoCloseable {
    private val server: HttpServer
    private val buffering = BufferingReporter(notify = onBuffering)
    private val progress = StreamProgressTracker(media.size)
    private var closed = false

    /** Last percentage and time sent, so a report is not repeated needlessly. */
    private var lastPercent = Long.MIN_VALUE
    private var lastReportAt = 0L

    /** The URL to hand to FFmpeg. */
    val url: String

    init {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

        // Two threads: a player keeps one request open for the current window
        // and may open a second one to probe or to answer a seek.
        server.executor = Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "scrollix-media-stream").apply { isDaemon = true }
        }

        server.createContext(MediaPath) { exchange -> serve(exchange) }
        server.start()

        url = "http://127.0.0.1:${server.address.port}$MediaPath"
    }

    override fun close() {
        if (closed) return
        closed = true

        // A stopped server may still be inside a read; clearing the spinner
        // here keeps the viewer from waiting on a video that is already gone.
        buffering.close()
        runCatching { server.stop(0) }
    }

    private fun serve(exchange: HttpExchange) {
        try {
            answer(exchange)
        } catch (_: IOException) {
            // The player closed the connection, usually right after a seek.
        } catch (_: Exception) {
            // A failed read must end the response, not the process.
        } finally {
            runCatching { exchange.close() }
        }
    }

    private fun answer(exchange: HttpExchange) {
        val size = media.size
        val range = if (size > 0L) {
            parseRange(exchange.requestHeaders.getFirst("Range"), size)
        } else {
            RangeResult.None
        }

        if (size > 0L) exchange.responseHeaders.add("Accept-Ranges", "bytes")

        // Without a type FFmpeg has to probe the stream before it can demux;
        // on a slow loopback read that probe can time out and leave the player
        // on a spinner. Telegram files served through this source are MP4.
        exchange.responseHeaders.add("Content-Type", "video/mp4")

        if (range is RangeResult.Unsatisfiable) {
            exchange.responseHeaders.add("Content-Range", "bytes */$size")
            exchange.sendResponseHeaders(416, -1)
            return
        }

        val start = (range as? RangeResult.Satisfiable)?.start ?: 0L
        val end = (range as? RangeResult.Satisfiable)?.end ?: (size - 1L)

        if (range is RangeResult.Satisfiable) {
            exchange.responseHeaders.add("Content-Range", "bytes $start-$end/$size")
        }

        if (exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
            if (size > 0L) {
                exchange.responseHeaders.add("Content-Length", size.toString())
            }

            exchange.sendResponseHeaders(200, -1)
            return
        }

        // The whole file is announced as a chunked body: the size of a
        // provider file is a hint, and a short read must not break the reply.
        val status = if (range is RangeResult.Satisfiable) 206 else 200
        val length = if (range is RangeResult.Satisfiable) end - start + 1L else 0L

        exchange.sendResponseHeaders(status, length)

        exchange.responseBody.use { out ->
            var offset = start

            while (end < 0L || offset <= end) {
                val want = if (end >= 0L) min(ChunkSize, end - offset + 1L) else ChunkSize

                // The player is told a window is being fetched; a provider that
                // answers at once never reaches that state.
                buffering.begin()

                val startedAt = System.nanoTime()
                val chunk = try {
                    runBlocking(Dispatchers.IO) { media.read(offset, want) }
                } finally {
                    buffering.end()
                } ?: break

                val elapsed = System.nanoTime() - startedAt
                if (chunk.isEmpty()) break

                // A provider aligned to its own block size may answer with a
                // wider window than asked for; only the announced bytes go out.
                val usable = if (end >= 0L) {
                    min(chunk.size.toLong(), end - offset + 1L).toInt()
                } else {
                    chunk.size
                }

                out.write(chunk, 0, usable)

                report(progress.record(offset + usable, usable, elapsed))

                // Without this the decoder waits for the whole window, which
                // is exactly the delay a stream is supposed to remove.
                out.flush()

                offset += usable
            }
        }
    }

    /**
     * Sends a progress snapshot, skipping reports that would only repaint the
     * same percentage. Time passes on its own, so a stalled percentage is still
     * refreshed twice a second while the estimate changes.
     */
    private fun report(snapshot: StreamProgress) {
        val percent = if (snapshot.totalBytes > 0L) {
            snapshot.bufferedBytes * 100L / snapshot.totalBytes
        } else {
            -1L
        }

        val now = System.currentTimeMillis()

        if (percent == lastPercent && now - lastReportAt < ProgressReportMs) return

        lastPercent = percent
        lastReportAt = now
        onProgress(snapshot)
    }
}
