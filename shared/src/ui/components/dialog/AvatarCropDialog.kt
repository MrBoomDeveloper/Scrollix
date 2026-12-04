package com.mrboomdev.scrollix.ui.components.dialog

import com.mrboomdev.scrollix.platform.media.EditableSource
import com.mrboomdev.scrollix.platform.media.deleteEditorFile
import com.mrboomdev.scrollix.platform.media.editorOutputPath
import com.mrboomdev.scrollix.platform.media.encodeEditedImage
import com.mrboomdev.scrollix.platform.media.loadEditableSource
import com.mrboomdev.scrollix.platform.media.pixelImageToImageBitmap
import com.mrboomdev.scrollix.ui.components.photoeditor.CropRect
import com.mrboomdev.scrollix.ui.components.photoeditor.cropped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Longest side decoded for the preview; the bake decodes the full photo. */
private const val AvatarPreviewEdge = 1024

/** How much the photo can be zoomed into before the square gets tiny. */
private const val MaxAvatarZoom = 4f

/** Side of the square preview on screen. */
private val AvatarPreviewSide = 260.dp

/**
 * Crops a picked photo into the square every provider shows as a profile
 * photo. The window is always a square: it covers a square block of pixels of
 * the source, so the result cannot be stretched into an avatar.
 *
 * Dragging moves the window, the slider zooms into it and the square itself
 * is what gets uploaded.
 */
@Composable
internal fun AvatarCropDialog(
    path: String,
    onDismiss: () -> Unit,
    /** Receives the baked square JPEG ready to be uploaded. */
    onCropped: (String) -> Unit
) {
    var source by remember(path) { mutableStateOf<EditableSource?>(null) }
    var preview by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    var zoom by remember(path) { mutableFloatStateOf(1f) }
    var center by remember(path) { mutableStateOf(Offset.Zero) }
    var isBaking by remember(path) { mutableStateOf(false) }
    var error by remember(path) { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    val image = source?.image
    val rect = image?.let { photo ->
        squareCrop(
            width = photo.width,
            height = photo.height,
            zoom = zoom,
            center = center
        )
    }

    LaunchedEffect(path) {
        val loaded = loadEditableSource(path, AvatarPreviewEdge)

        if (loaded == null) {
            error = "Couldn't open this image"
            return@LaunchedEffect
        }

        source = loaded
        preview = pixelImageToImageBitmap(loaded.image)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .heightIn(max = 620.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Crop the profile photo",
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = "Avatars are always square. Drag the photo to move it " +
                        "and zoom in until the face fits.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(AvatarPreviewSide)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .pointerInput(image?.width, image?.height, rect) {
                            val current = image ?: return@pointerInput
                            val window = rect ?: return@pointerInput

                            detectDragGestures { change, drag ->
                                change.consume()

                                // Screen pixels of the preview are a fraction
                                // of the source pixels inside the window.
                                val perScreenPixel =
                                    (window.right - window.left) * current.width / size.width

                                center += Offset(
                                    -drag.x * perScreenPixel,
                                    -drag.y * perScreenPixel
                                )
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bitmap = preview

                    if (bitmap == null || rect == null || image == null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        val left = (rect.left * image.width).roundToInt().coerceIn(0, image.width - 1)
                        val top = (rect.top * image.height).roundToInt().coerceIn(0, image.height - 1)
                        val side = min(
                            (rect.right - rect.left) * image.width,
                            (rect.bottom - rect.top) * image.height
                        ).roundToInt()
                            .coerceIn(1, min(image.width - left, image.height - top))

                        Canvas(Modifier.fillMaxSize()) {
                            drawImage(
                                image = bitmap,
                                srcOffset = IntOffset(left, top),
                                srcSize = IntSize(side, side),
                                dstSize = IntSize(
                                    size.width.roundToInt(),
                                    size.height.roundToInt()
                                )
                            )
                        }
                    }
                }

                Slider(
                    value = zoom,
                    onValueChange = { value -> zoom = value },
                    valueRange = 1f..MaxAvatarZoom
                )

                Text(
                    text = "Zoom",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )

                error?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(
                    modifier = Modifier.align(Alignment.End),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }

                    Button(
                        enabled = source != null && rect != null && !isBaking,
                        onClick = {
                            val current = source ?: return@Button
                            val window = rect ?: return@Button

                            isBaking = true
                            error = null

                            scope.launch {
                                val output = editorOutputPath("jpg")

                                val saved = withContext(Dispatchers.Default) {
                                    encodeEditedImage(
                                        image = current.image.cropped(window),
                                        path = output,
                                        hasAlpha = false
                                    )
                                }

                                isBaking = false

                                if (saved) {
                                    onCropped(output)
                                } else {
                                    deleteEditorFile(output)
                                    error = "Couldn't save the cropped photo"
                                }
                            }
                        }
                    ) {
                        if (isBaking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text("Crop")
                        }
                    }
                }
            }
        }
    }
}

/**
 * The square window around [center] of an image, in normalized coordinates.
 * The window side is `min(width, height) / zoom`, so it is always a square
 * block of pixels — never a stretched rectangle.
 */
internal fun squareCrop(width: Int, height: Int, zoom: Float, center: Offset): CropRect {
    val side = min(width, height) / zoom.coerceAtLeast(1f)
    val half = side / 2f

    val centerX = (width / 2f + center.x).coerceIn(half, width - half)
    val centerY = (height / 2f + center.y).coerceIn(half, height - half)

    return CropRect(
        left = (centerX - half) / width,
        top = (centerY - half) / height,
        right = (centerX + half) / width,
        bottom = (centerY + half) / height
    )
}
