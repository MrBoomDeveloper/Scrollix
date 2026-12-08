package com.mrboomdev.scrollix.platform.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Camera
import android.hardware.Camera.CameraInfo
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.CircleVideoCamera
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.nio.ByteBuffer

@Composable
actual fun rememberMediaRecorder(): MediaRecordingController {
    val context = LocalContext.current
    val controller = remember(context) { AndroidMediaRecordingController(context) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    controller.permissionRequester = {
        launcher.launch(
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        )
    }

    return controller
}

@Composable
actual fun VideoNotePreview(controller: MediaRecordingController, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        controller.attachPreviewSurface(holder.surface)
                    }

                    override fun surfaceChanged(
                        holder: SurfaceHolder,
                        format: Int,
                        width: Int,
                        height: Int
                    ) {
                        controller.attachPreviewSurface(holder.surface)
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        controller.attachPreviewSurface(null)
                    }
                })
            }
        }
    )
}

private class AndroidMediaRecordingController(
    private val context: Context
) : MediaRecordingController {
    override val supportsVideo: Boolean = true

    var permissionRequester: (() -> Unit)? = null

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L
    private var kind = MediaRecordingKind.Voice
    private var previewSurface: Surface? = null
    private var recordingFacing = CameraFacing.Front
    private var requestedFacing: CameraFacing? = null
    private var videoWidth = 480
    private var videoHeight = 480
    private val finishedSegments = mutableListOf<File>()

    /**
     * The camera MediaRecorder records from. It has to be opened and handed to
     * the recorder before the video source is set: a recorder that only names
     * the camera source throws on start, which made a video note close the
     * moment it opened.
     */
    private var camera: Camera? = null

    override val canSwitchCamera: Boolean = true

    override fun setNextCamera(facing: CameraFacing) {
        requestedFacing = facing
    }

    override fun attachPreviewSurface(surface: Any?) {
        previewSurface = surface as? Surface
    }

    override fun start(kind: MediaRecordingKind): Boolean {
        cancel()
        pruneOldRecordings()

        if (!hasPermissions(kind)) {
            requestPermissions()
            return false
        }

        return runCatching {
            val output = File.createTempFile(
                if (kind == MediaRecordingKind.Voice) "voice-" else "video-note-",
                if (kind == MediaRecordingKind.Voice) ".m4a" else ".mp4",
                context.cacheDir
            )

            finishedSegments.clear()
            this.kind = kind

            if (kind == MediaRecordingKind.VideoNote) {
                val saved = requestedFacing
                    ?: AppSettingsStore.state.value.circleVideoCamera.toFacing()
                    ?: CameraFacing.Front

                requestedFacing = null
                recordingFacing = saved

                val opened = openCamera(recordingFacing)
                    ?: throw IllegalStateException("No camera is available")

                camera = opened
                val size = squareVideoSize(opened)
                videoWidth = size.first
                videoHeight = size.second

                recorder = createVideoRecorder(output, opened)
                file = output
            } else {
                recorder = createAudioRecorder(output)
                file = output
            }

            startedAt = System.currentTimeMillis()
            true
        }.onFailure {
            // A failed start has to leave neither the recorder nor the camera
            // open, or the next attempt finds the camera busy.
            releaseRecorder()
            releaseCamera()
        }.getOrDefault(false)
    }

    private fun createAudioRecorder(output: File): MediaRecorder {
        val mediaRecorder = newRecorder()
        mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
        mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        mediaRecorder.setAudioSamplingRate(44_100)
        mediaRecorder.setAudioEncodingBitRate(64_000)
        mediaRecorder.setOutputFile(output.absolutePath)
        mediaRecorder.prepare()
        mediaRecorder.start()
        return mediaRecorder
    }

    private fun createVideoRecorder(output: File, opened: Camera): MediaRecorder {
        camera = opened
        val mediaRecorder = newRecorder()
        mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
        mediaRecorder.setCamera(opened)
        mediaRecorder.setVideoSource(MediaRecorder.VideoSource.CAMERA)
        mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        mediaRecorder.setAudioSamplingRate(44_100)
        mediaRecorder.setAudioEncodingBitRate(64_000)
        mediaRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        mediaRecorder.setVideoSize(videoWidth, videoHeight)
        mediaRecorder.setVideoFrameRate(30)
        mediaRecorder.setVideoEncodingBitRate(1_500_000)
        mediaRecorder.setMaxDuration(MaxVideoNoteDurationMs.toInt())

        // The clip is played inside a circle, so it has to be stored upright
        // regardless of how the phone was held.
        mediaRecorder.setOrientationHint(if (recordingFacing == CameraFacing.Front) 270 else 90)

        // The preview surface has to be known before prepare(), which is why
        // the recorder is started only after the circle preview is composed.
        previewSurface?.let { surface ->
            runCatching { mediaRecorder.setPreviewDisplay(surface) }
        }

        mediaRecorder.setOutputFile(output.absolutePath)
        mediaRecorder.prepare()
        mediaRecorder.start()
        return mediaRecorder
    }

    private fun newRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
    }

    override fun switchCamera(): Boolean {
        if (kind != MediaRecordingKind.VideoNote || recorder == null) return false

        val previousFacing = recordingFacing
        endVideoSegment()
        recordingFacing = previousFacing.opposite

        return runCatching {
            val output = File.createTempFile("video-note-", ".mp4", context.cacheDir)
            val opened = openCamera(recordingFacing)
                ?: return false

            camera = opened
            recorder = createVideoRecorder(output, opened)
            file = output
            true
        }.onFailure {
            recordingFacing = previousFacing
            releaseCamera()
        }.getOrDefault(false)
    }

    private fun endVideoSegment() {
        val current = recorder ?: return
        recorder = null

        runCatching { current.stop() }
        runCatching { current.release() }
        file?.takeIf { it.exists() && it.length() > 0L }?.let(finishedSegments::add)
        file = null
        releaseCamera()
    }

    private fun releaseRecorder() {
        val current = recorder ?: return
        recorder = null
        runCatching { current.reset() }
        runCatching { current.release() }
    }

    /** Camera with [facing] when the device has one, otherwise any camera. */
    private fun openCamera(facing: CameraFacing): Camera? {
        val info = Camera.CameraInfo()
        var wanted = -1
        var fallback = -1

        for (id in 0 until Camera.getNumberOfCameras()) {
            Camera.getCameraInfo(id, info)

            if (fallback < 0) fallback = id
            if (info.facing == facing.toAndroidFacing()) {
                wanted = id
                break
            }
        }

        val id = if (wanted >= 0) wanted else fallback
        if (id < 0) return null

        return runCatching { Camera.open(id) }.getOrNull()
    }



    /**
     * The largest square the camera records, so the circle is not letterboxed.
     * Cameras without a square size fall back to the closest landscape size.
     */
    private fun squareVideoSize(camera: Camera?): Pair<Int, Int> {
        val sizes = runCatching { camera?.parameters?.supportedVideoSizes }
            .getOrNull()
            ?: return 640 to 480

        sizes.filter { size -> size.width == size.height }
            .maxByOrNull { size -> size.width }
            ?.let { size -> return size.width to size.height }

        sizes.filter { size -> size.width >= 480 && size.height >= 480 }
            .minByOrNull { size -> size.width * size.height }
            ?.let { size -> return size.width to size.height }

        return 640 to 480
    }

    private fun releaseCamera() {
        val current = camera
        camera = null
        runCatching { current?.release() }
    }

    override fun currentAmplitude(): Float {
        val current = recorder ?: return 0f

        // maxAmplitude reads the peak since the last call; it throws on a
        // recorder that was stopped between the check and the call.
        return runCatching {
            (current.maxAmplitude.coerceIn(0, 32767) / 32767f)
        }.getOrDefault(0f)
    }

    override fun stop(): RecordedMedia? {
        if (recorder == null) return null

        val duration = System.currentTimeMillis() - startedAt
        endVideoSegment()

        val parts = finishedSegments.toList()
        finishedSegments.clear()

        val output = when {
            parts.isEmpty() -> null
            parts.size == 1 -> parts.first()
            else -> mergeSegments(parts) ?: parts.first()
        }

        try {
            if (output == null || !output.exists()) return null

            return RecordedMedia(
                kind = kind,
                path = output.absolutePath,
                bytes = output.readBytes(),
                durationMs = duration.coerceAtLeast(1L)
            )
        } finally {
            parts.filter { part -> part != output }.forEach(File::delete)
            releaseCamera()
        }
    }

    /**
     * Joins the segments produced by a mid-recording camera switch. Both files
     * use the same encoder settings, so their samples are copied into one
     * container instead of being re-encoded.
     */
    private fun mergeSegments(parts: List<File>): File? {
        val output = File.createTempFile("video-note-joined-", ".mp4", context.cacheDir)
        var muxer: MediaMuxer? = null

        return runCatching {
            val joined = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = joined

            var outputVideoTrack = -1
            var outputAudioTrack = -1
            var started = false
            var offsetUs = 0L

            parts.forEachIndexed { index, part ->
                val extractor = MediaExtractor()

                try {
                    extractor.setDataSource(part.absolutePath)
                    var sourceVideoTrack = -1
                    var sourceAudioTrack = -1

                    for (track in 0 until extractor.trackCount) {
                        val mime = extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME)
                            .orEmpty()

                        when {
                            mime.startsWith("video/") && sourceVideoTrack < 0 -> sourceVideoTrack = track
                            mime.startsWith("audio/") && sourceAudioTrack < 0 -> sourceAudioTrack = track
                        }
                    }

                    if (index == 0) {
                        if (sourceVideoTrack >= 0) {
                            outputVideoTrack = joined.addTrack(
                                extractor.getTrackFormat(sourceVideoTrack)
                            )
                        }

                        if (sourceAudioTrack >= 0) {
                            outputAudioTrack = joined.addTrack(
                                extractor.getTrackFormat(sourceAudioTrack)
                            )
                        }

                        joined.start()
                        started = true
                    }

                    var partEndUs = 0L
                    val buffer = ByteBuffer.allocateDirect(1 shl 20)
                    val info = MediaCodec.BufferInfo()

                    listOf(
                        sourceVideoTrack to outputVideoTrack,
                        sourceAudioTrack to outputAudioTrack
                    ).forEach { (source, target) ->
                        if (source < 0 || target < 0) return@forEach

                        extractor.selectTrack(source)
                        extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

                        while (true) {
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) break

                            val time = extractor.sampleTime
                            partEndUs = maxOf(partEndUs, time)

                            info.set(
                                0,
                                size,
                                time + offsetUs,
                                extractor.sampleFlags
                            )

                            joined.writeSampleData(target, buffer, info)
                            extractor.advance()
                        }

                        extractor.unselectTrack(source)
                    }

                    offsetUs += partEndUs + 33_333L
                } finally {
                    extractor.release()
                }
            }

            if (started) joined.stop()
            joined.release()
            muxer = null

            output.takeIf { it.length() > 0L }
        }.getOrNull().also { result ->
            if (result == null) {
                runCatching { muxer?.release() }
                output.delete()
            }
        }
    }

    override fun cancel() {
        releaseRecorder()
        releaseCamera()

        file?.delete()
        file = null
        finishedSegments.forEach(File::delete)
        finishedSegments.clear()
    }

    override fun release(recording: RecordedMedia) {
        runCatching { File(recording.path).delete() }
    }

    /**
     * Removes recordings that were sent a day ago or longer. A sent note is
     * kept until TDLib has read its local file; deleting it on the send call
     * made the upload fail and the message disappear.
     */
    private fun pruneOldRecordings() {
        val cutoff = System.currentTimeMillis() - RecordingRetentionMillis

        context.cacheDir.listFiles { file ->
            (file.name.startsWith("voice-") ||
                file.name.startsWith("video-note-")) &&
                file.isFile &&
                file.lastModified() < cutoff
        }?.forEach { file -> runCatching { file.delete() } }
    }

    override fun requestPermissions() {
        permissionRequester?.invoke()
    }

    private fun hasPermissions(kind: MediaRecordingKind): Boolean {
        val microphone = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val camera = kind != MediaRecordingKind.VideoNote ||
            context.checkSelfPermission(Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

        return microphone && camera
    }
}

private const val MaxVideoNoteDurationMs = 60_000L

/** How long a sent recording is kept for TDLib to finish uploading it. */
private const val RecordingRetentionMillis = 24L * 60L * 60L * 1000L

private fun CircleVideoCamera.toFacing(): CameraFacing? = when (this) {
    CircleVideoCamera.Ask -> null
    CircleVideoCamera.Back -> CameraFacing.Back
    CircleVideoCamera.Front -> CameraFacing.Front
}

private fun CameraFacing.toAndroidFacing(): Int = when (this) {
    CameraFacing.Back -> CameraInfo.CAMERA_FACING_BACK
    CameraFacing.Front -> CameraInfo.CAMERA_FACING_FRONT
}
