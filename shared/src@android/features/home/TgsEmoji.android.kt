package com.mrboomdev.scrollix.features.home

import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.airbnb.lottie.LottieAnimationView
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable

/**
 * Telegram stickers are gzipped Lottie JSON. The renderer that works on every
 * Android version is the native Lottie view, so Compottie is not used here:
 * its common renderer could parse the composition but drew nothing for some
 * TGS files on Android.
 */
@Composable
internal actual fun TgsAnimatedImage(
    json: String,
    modifier: Modifier,
    tint: Color?
) {
    val composition = remember(json) {
        runCatching {
            LottieCompositionFactory.fromJsonStringSync(json, null).value
        }.getOrNull()
    }

    if (composition == null) {
        Box(modifier)
        return
    }

    val tintColor = tint?.toArgb()

    AndroidView(
        modifier = modifier,
        factory = { context ->
            LottieAnimationView(context).apply {
                setComposition(composition)
                repeatCount = LottieDrawable.INFINITE
                playAnimation()
            }
        },
        update = { view ->
            if (view.composition !== composition) {
                view.setComposition(composition)
                view.playAnimation()
            }

            view.setColorFilter(
                tintColor?.let { color ->
                    PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
                }
            )
        }
    )

    DisposableEffect(composition) {
        onDispose {
            // The view cancels its own animation when it leaves composition;
            // clearing the composition also releases its bitmaps.
        }
    }
}
