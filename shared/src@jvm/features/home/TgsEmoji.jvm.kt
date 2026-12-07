package com.mrboomdev.scrollix.features.home

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import io.github.alexzhirkevich.compottie.Compottie
import io.github.alexzhirkevich.compottie.LottieCompositionSpec
import io.github.alexzhirkevich.compottie.rememberLottieComposition
import io.github.alexzhirkevich.compottie.rememberLottiePainter

@Composable
internal actual fun TgsAnimatedImage(
    json: String,
    modifier: Modifier,
    tint: Color?
) {
    val composition = rememberLottieComposition(json) {
        LottieCompositionSpec.JsonString(json)
    }.value ?: return

    val painter = rememberLottiePainter(
        composition = composition,
        iterations = Compottie.IterateForever
    )

    Image(
        painter = painter,
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit,
        colorFilter = tint?.let(ColorFilter::tint)
    )
}
