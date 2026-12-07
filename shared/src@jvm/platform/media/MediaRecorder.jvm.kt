package com.mrboomdev.scrollix.platform.media

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.flow.MutableStateFlow
import com.mrboomdev.scrollix.data.media.silenceFfmpegLogs
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FFmpegFrameRecorder
import org.bytedeco.javacv.Java2DFrameConverter
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.TargetDataLine
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.max

@Composable
actual fun rememberMediaRecorder(): MediaRecordingController {
    return remember { JvmMediaRecordingController() }
}

@Composable
actual fun VideoNotePreview(controller: MediaRecordingController, modifier: Modifier) {
    val frame = (controller as? JvmMediaRecordingController)
        ?.previewFrame
        ?.collectAsState()
        ?.value

    Box(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        if (frame != null) {
            Image(
                bitmap = frame,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                text = "Waiting for the camera…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

private class JvmMediaRecordingController : MediaRecordingController {
    override val supportsVideo: Boolean = true

    private val format = AudioFormat(44_100f, 16, 1, true, false)
    private var line: TargetDataLine? = null
    private var thread: Thread? = null
    private var buffer: ByteArrayOutputStream? = null
    private var file: File? = null
    private var startedAt = 0L

    private var videoGrabber: FFmpegFrameGrabber? = null
    private var videoRecorder: FFmpegFrameRecorder? = null
    private var videoThread: Thread? = null
    private var videoFile: File? = null
    private var videoStartedAt = 0L
    private var desktopCameraIndex = 0
    internal val previewFrame = MutableStateFlow<ImageBitmap?>(null)

    @Volatile
    private var amplitude = 0f

    override fun start(kind: MediaRecordingKind): Boolean {
        cancel()

        if (kind == MediaRecordingKind.VideoNote) {
            return startVideoNote()
        }

        return runCatching {
            val dataLine = AudioSystem.getTargetDataLine(format)
            dataLine.open(format)
            dataLine.start()

            val output = ByteArrayOutputStream()
            val target = File.createTempFile("scrollix-voice-", ".wav")

            line = dataLine
            buffer = output
            file = target
            startedAt = System.currentTimeMillis()

            thread = Thread {
                val chunk = ByteArray(4096)

                try {
                    while (line === dataLine) {
                        val read = dataLine.read(chunk, 0, chunk.size)

                        if (read > 0) {
                            output.write(chunk, 0, read)
                            amplitude = peakAmplitude(chunk, read)
                        }
                    }
                } catch (_: Exception) {
                }
            }.apply {
                isDaemon = true
                start()
            }

            true
        }.getOrDefault(false)
    }

    override fun currentAmplitude(): Float = amplitude

    override fun stop(): RecordedMedia? {
        videoRecorder?.let { return finishVideoNote() }

        val dataLine = line ?: return null
        val output = buffer
        val target = file
        val duration = System.currentTimeMillis() - startedAt

        line = null
        buffer = null
        file = null
        amplitude = 0f
        thread?.interrupt()
        thread = null

        return runCatching {
            dataLine.stop()
            dataLine.close()
        }.let {
            if (output == null || target == null) return null

            val pcm = output.toByteArray()
            val wav = pcm.toWav(format)
            target.writeBytes(wav)

            RecordedMedia(
                kind = MediaRecordingKind.Voice,
                path = target.absolutePath,
                bytes = wav,
                durationMs = duration.coerceAtLeast(1L)
            )
        }
    }

    private fun startVideoNote(): Boolean = runCatching {
        desktopCameraIndex = 0
        val grabber = openDesktopCamera(desktopCameraIndex) ?: return false
        val target = File.createTempFile("scrollix-video-note-", ".mp4")
        val width = 480
        val height = 480
        val recorder = FFmpegFrameRecorder(target, width, height, 0)

        recorder.format = "mp4"
        recorder.videoCodec = avcodec.AV_CODEC_ID_MPEG4
        recorder.frameRate = grabber.frameRate.takeIf { it > 0.0 } ?: 30.0
        recorder.videoBitrate = 2_000_000

        recorder.start()

        videoGrabber = grabber
        videoRecorder = recorder
        videoFile = target
        videoStartedAt = System.currentTimeMillis()

        videoThread = Thread {
            val converter = Java2DFrameConverter()
            var previewCounter = 0

            try {
                while (videoRecorder === recorder) {
                    val current = videoGrabber ?: break
                    val frame = current.grabImage() ?: continue
                    recorder.record(frame)

                    if (++previewCounter % 2 == 0) {
                        converter.convert(frame)
                            ?.toComposeImageBitmap()
                            ?.let { previewFrame.value = it }
                    }
                }
            } catch (_: Throwable) {
            }
        }.apply {
            isDaemon = true
            start()
        }

        true
    }.getOrDefault(false)

    private fun finishVideoNote(): RecordedMedia? {
        val recorder = videoRecorder
        val grabber = videoGrabber
        val target = videoFile
        val duration = (System.currentTimeMillis() - videoStartedAt).coerceAtLeast(1L)

        videoRecorder = null
        videoGrabber = null
        videoFile = null
        videoThread?.interrupt()
        videoThread = null
        previewFrame.value = null

        return runCatching {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { grabber?.stop() }
            runCatching { grabber?.release() }

            if (target == null || !target.exists()) return null
            val bytes = target.readBytes()

            RecordedMedia(
                kind = MediaRecordingKind.VideoNote,
                path = target.absolutePath,
                bytes = bytes,
                durationMs = duration
            )
        }.getOrNull()
    }

    override val canSwitchCamera: Boolean = true

    override fun switchCamera(): Boolean {
        if (videoGrabber == null) return false

        synchronized(this) {
            runCatching { videoGrabber?.stop() }
            runCatching { videoGrabber?.release() }
            videoGrabber = null
            desktopCameraIndex++

            val next = openDesktopCamera(desktopCameraIndex) ?: return false
            videoGrabber = next
            return true
        }
    }

    override fun cancel() {
        previewFrame.value = null
        videoRecorder?.let { recorder ->
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
        videoRecorder = null
        runCatching { videoGrabber?.stop() }
        runCatching { videoGrabber?.release() }
        videoGrabber = null
        videoThread?.interrupt()
        videoThread = null
        videoFile?.delete()
        videoFile = null

        line?.let { dataLine ->
            runCatching { dataLine.stop() }
            runCatching { dataLine.close() }
        }
        line = null
        thread?.interrupt()
        thread = null
        buffer = null
        amplitude = 0f
        file?.delete()
        file = null
    }

    override fun release(recording: RecordedMedia) {
        runCatching { File(recording.path).delete() }
    }

    override fun requestPermissions() = Unit
}

/** Webcam at [index], or the first one FFmpeg can open. */
private fun openDesktopCamera(index: Int = 0): FFmpegFrameGrabber? {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    val allAttempts = when {
        os.contains("win") -> listOf(
            "dshow" to "video=Integrated Camera",
            "dshow" to "video=USB Video Device",
            "dshow" to "video=HD Webcam"
        )

        os.contains("mac") || os.contains("darwin") -> listOf(
            "avfoundation" to "0",
            "avfoundation" to "1",
            "avfoundation" to "default"
        )

        else -> listOf(
            "video4linux2" to "/dev/video0",
            "video4linux2" to "/dev/video1",
            "video4linux2" to "/dev/video2"
        )
    }

    // A switch starts from the next device, so the second call does not try
    // the webcam that is already open (and busy).
    val attempts = allAttempts.indices.map { offset ->
        allAttempts[(index + offset) % allAttempts.size]
    }

    for ((format, source) in attempts) {
        silenceFfmpegLogs()
        val grabber = FFmpegFrameGrabber(source).apply {
            this.format = format
            imageWidth = 480
            imageHeight = 480
            frameRate = 30.0
        }

        try {
            grabber.start()
            return grabber
        } catch (_: Throwable) {
            runCatching { grabber.stop() }
            runCatching { grabber.release() }
        }
    }

    return null
}

/** Peak of 16-bit little-endian samples in the first [length] bytes, 0..1. */
private fun peakAmplitude(buffer: ByteArray, length: Int): Float {
    var peak = 0

    var index = 0
    while (index + 1 < length) {
        val sample = ((buffer[index].toInt() and 0xFF) or
            (buffer[index + 1].toInt() shl 8)).toShort().toInt()

        peak = max(peak, abs(sample))
        index += 2
    }

    return (peak / 32768f).coerceIn(0f, 1f)
}

private fun ByteArray.toWav(format: AudioFormat): ByteArray {
    val sampleRate = format.sampleRate.toInt()
    val channels = format.channels
    val bitsPerSample = format.sampleSizeInBits
    val byteRate = sampleRate * channels * bitsPerSample / 8
    val blockAlign = channels * bitsPerSample / 8
    val dataSize = size
    val output = ByteArrayOutputStream(44 + dataSize)

    fun writeInt(value: Int) {
        output.write(value and 0xFF)
        output.write((value shr 8) and 0xFF)
        output.write((value shr 16) and 0xFF)
        output.write((value shr 24) and 0xFF)
    }

    fun writeShort(value: Int) {
        output.write(value and 0xFF)
        output.write((value shr 8) and 0xFF)
    }

    output.write("RIFF".encodeToByteArray())
    writeInt(36 + dataSize)
    output.write("WAVE".encodeToByteArray())
    output.write("fmt ".encodeToByteArray())
    writeInt(16)
    writeShort(1)
    writeShort(channels)
    writeInt(sampleRate)
    writeInt(byteRate)
    writeShort(blockAlign)
    writeShort(bitsPerSample)
    output.write("data".encodeToByteArray())
    writeInt(dataSize)
    output.write(this)

    return output.toByteArray()
}
