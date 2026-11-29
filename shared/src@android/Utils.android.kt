package com.mrboomdev.scrollix

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp

actual fun Modifier.onSecondaryClick(action: () -> Unit): Modifier = this

actual fun Modifier.screenBlur(radius: Dp): Modifier {
    // RenderEffect-based blur arrived in Android 12. Older devices keep the
    // readable scrim the menu draws over the dimmed screen.
    if (radius.value <= 0f || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return this

    return graphicsLayer {
        renderEffect = RenderEffect.createBlurEffect(
            radius.toPx(),
            radius.toPx(),
            Shader.TileMode.CLAMP
        ).asComposeRenderEffect()
    }
}
