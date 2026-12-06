package com.mrboomdev.scrollix.platform.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Camera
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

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

    /**
     * The camera MediaRecorder records from. It has to be opened and handed to
     * the recorder before the video source is set: a recorder that only names
     * the camera source throws on start, which made a video note close the
     * moment it opened.
     */
    private var camera: Camera? = null

    override fun attachPreviewSurface(surface: Any?) {
        previewSurface = surface as? Surface
    }

    override fun start(kind: MediaRecordingKind): Boolean {
        cancel()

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

            val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)

            if (kind == MediaRecordingKind.VideoNote) {
                val opened = openCamera()
                    ?: throw IllegalStateException("No camera is available")

                camera = opened
                mediaRecorder.setCamera(opened)
                mediaRecorder.setVideoSource(MediaRecorder.VideoSource.CAMERA)
            }

            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mediaRecorder.setAudioSamplingRate(44_100)
            mediaRecorder.setAudioEncodingBitRate(64_000)

            if (kind == MediaRecordingKind.VideoNote) {
                val size = squareVideoSize(camera)

                mediaRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                mediaRecorder.setVideoSize(size.first, size.second)
                mediaRecorder.setVideoFrameRate(30)
                mediaRecorder.setVideoEncodingBitRate(1_500_000)
                mediaRecorder.setMaxDuration(MaxVideoNoteDurationMs.toInt())

                // The clip is played inside a circle, so it has to be stored
                // upright regardless of how the phone was held.
                mediaRecorder.setOrientationHint(cameraOrientationHint())

                // The preview surface has to be known before prepare(), which
                // is why the recorder is started only after the circle preview
                // is composed.
                previewSurface?.let { surface ->
                    runCatching { mediaRecorder.setPreviewDisplay(surface) }
                }
            }

            mediaRecorder.setOutputFile(output.absolutePath)
            mediaRecorder.prepare()
            mediaRecorder.start()

            recorder = mediaRecorder
            file = output
            this.kind = kind
            startedAt = System.currentTimeMillis()
            true
        }.onFailure {
            // A failed start has to leave neither the recorder nor the camera
            // open, or the next attempt finds the camera busy.
            releaseCamera()
        }.getOrDefault(false)
    }

    /** Front camera when the device has one, like every video message. */
    private fun openCamera(): Camera? {
        val info = Camera.CameraInfo()
        var front = -1

        for (id in 0 until Camera.getNumberOfCameras()) {
            Camera.getCameraInfo(id, info)

            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                front = id
                break
            }
        }

        val id = if (front >= 0) front else 0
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

    private fun cameraOrientationHint(): Int {
        val info = Camera.CameraInfo()

        val id = runCatching {
            var front = -1

            for (index in 0 until Camera.getNumberOfCameras()) {
                Camera.getCameraInfo(index, info)
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                    front = index
                    break
                }
            }

            if (front >= 0) front else 0
        }.getOrDefault(0)

        Camera.getCameraInfo(id, info)
        return if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) 270 else 90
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
        val current = recorder ?: return null
        val output = file
        val duration = System.currentTimeMillis() - startedAt

        recorder = null
        file = null

        val recording = runCatching {
            current.stop()
            current.release()

            if (output == null || !output.exists()) return null

            RecordedMedia(
                kind = kind,
                path = output.absolutePath,
                bytes = output.readBytes(),
                durationMs = duration.coerceAtLeast(1L)
            )
        }.getOrNull()

        // The camera is released only after the recorder stopped using it.
        releaseCamera()
        return recording
    }

    override fun cancel() {
        val current = recorder
        recorder = null

        current?.let { mediaRecorder ->
            runCatching { mediaRecorder.stop() }
            runCatching { mediaRecorder.release() }
        }

        releaseCamera()

        file?.delete()
        file = null
    }

    override fun release(recording: RecordedMedia) {
        runCatching { File(recording.path).delete() }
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
