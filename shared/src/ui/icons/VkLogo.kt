package com.mrboomdev.scrollix.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * VK brand mark, from the single-color Simple Icons distribution. The 24x24
 * path is already in the viewport Compose expects, so no group offset is
 * needed.
 */
private const val VkLogoPath =
    "m9.489.004.729-.003h3.564l.73.003.914.01.433.007.418.011.403.014.388.016.374.021.36.025.345.03.333.033" +
        "c1.74.196 2.933.616 3.833 1.516.9.9 1.32 2.092 1.516 3.833l.034.333.029.346.025.36.02.373.025.588" +
        ".012.41.013.644.009.915.004.98-.001 3.313-.003.73-.01.914-.007.433-.011.418-.014.403-.016.388" +
        "-.021.374-.025.36-.03.345-.033.333c-.196 1.74-.616 2.933-1.516 3.833-.9.9-2.092 1.32-3.833 1.516" +
        "l-.333.034-.346.029-.36.025-.373.02-.588.025-.41.012-.644.013-.915.009-.98.004-3.313-.001-.73-.003" +
        "-.914-.01-.433-.007-.418-.011-.403-.014-.388-.016-.374-.021-.36-.025-.345-.03-.333-.033" +
        "c-1.74-.196-2.933-.616-3.833-1.516-.9-.9-1.32-2.092-1.516-3.833l-.034-.333-.029-.346-.025-.36" +
        "-.02-.373-.025-.588-.012-.41-.013-.644-.009-.915-.004-.98.001-3.313.003-.73.01-.914.007-.433" +
        ".011-.418.014-.403.016-.388.021-.374.025-.36.03-.345.033-.333c.196-1.74.616-2.933 1.516-3.833" +
        ".9-.9 2.092-1.32 3.833-1.516l.333-.034.346-.029.36-.025.373-.02.588-.025.41-.012.644-.013" +
        ".915-.009ZM6.79 7.3H4.05c.13 6.24 3.25 9.99 8.72 9.99h.31v-3.57c2.01.2 3.53 1.67 4.14 3.57h2.84" +
        "c-.78-2.84-2.83-4.41-4.11-5.01 1.28-.74 3.08-2.54 3.51-4.98h-2.58c-.56 1.98-2.22 3.78-3.8 3.95V7.3" +
        "H10.5v6.92c-1.6-.4-3.62-2.34-3.71-6.92Z"

@Composable
fun VkLogoIcon(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    val path = remember { PathParser().parsePathString(VkLogoPath).toPath() }

    Canvas(modifier = modifier.size(size)) {
        // The path is in a 24-unit viewport. Scale it to the actual canvas,
        // otherwise it overflows a small icon and covers the label beside it
        // on the desktop, where 12.dp is 12 px.
        val scale = this.size.minDimension / 24f

        withTransform({
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            drawPath(path = path, color = Color(0xFF0077FF))
        }
    }
}

/** VK mark as a reusable vector for non-Canvas call sites. */
internal val vk_logo: ImageVector by lazy {
    ImageVector.Builder(
        name = "vk",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        addPath(
            pathData = addPathNodes(VkLogoPath),
            fill = SolidColor(Color.Black)
        )
    }.build()
}
