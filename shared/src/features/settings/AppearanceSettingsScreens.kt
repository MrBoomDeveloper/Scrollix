package com.mrboomdev.scrollix.features.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.resources.Res
import com.mrboomdev.scrollix.resources.avatar
import com.mrboomdev.scrollix.resources.sticker
import com.mrboomdev.scrollix.ui.components.avatarShape
import org.jetbrains.compose.resources.painterResource
import kotlin.math.roundToInt

/**
 * Avatar outline as one relative value. Every avatar in the app uses the same
 * percentage, so a 40 dp row and a 96 dp profile picture share the same look.
 */
@Composable
internal fun AvatarShapeSettingsScreen() {
    val settings by AppSettingsStore.state.collectAsState()
    val percent = settings.avatarCornerPercent.coerceIn(0, 50)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "The corner is a percentage of the avatar's size, so the " +
                "same choice fits the small rows and the large profile picture.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // The sample picture lives in the app resources, so the
                // preview shows the real crop of a photo instead of three
                // sets of initials that hide how the corners look.
                listOf(96.dp, 64.dp, 48.dp).forEach { size ->
                    Image(
                        painter = painterResource(Res.drawable.avatar),
                        contentDescription = null,
                        modifier = Modifier
                            .size(size)
                            .clip(avatarShape()),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }

        Text(
            text = "Corner rounding: $percent%",
            style = MaterialTheme.typography.titleMedium
        )

        Slider(
            value = percent.toFloat(),
            onValueChange = { value ->
                AppSettingsStore.update { current ->
                    current.copy(avatarCornerPercent = value.roundToInt().coerceIn(0, 50))
                }
            },
            valueRange = 0f..50f,
            steps = 49
        )

        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Square",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )

            Spacer(Modifier.weight(1f))

            Text(
                text = "Circle",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

/**
 * Sticker and GIF size with a still sample conversation. Nothing here handles
 * taps: it is only a live preview of the chosen scale.
 */
@Composable
internal fun StickerSizeSettingsScreen() {
    val settings by AppSettingsStore.state.collectAsState()
    val scale = settings.stickerScale.coerceIn(0.5f, 1.5f)
    val stickerSize = (150f * scale).dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Controls how large stickers and animated GIFs appear in " +
                "chats. Their aspect ratio stays unchanged.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Image(
                            painter = painterResource(Res.drawable.sticker),
                            contentDescription = null,
                            modifier = Modifier
                                .padding(4.dp)
                                .size(stickerSize)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }

                    Spacer(Modifier.weight(1f))
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            text = "wow, so cute >_<",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }

        Text(
            text = "Sticker and GIF size: ${(scale * 100).roundToInt()}%",
            style = MaterialTheme.typography.titleMedium
        )

        Slider(
            value = scale,
            onValueChange = { value ->
                AppSettingsStore.update { current ->
                    current.copy(stickerScale = value.coerceIn(0.5f, 1.5f))
                }
            },
            valueRange = 0.5f..1.5f,
            steps = 19
        )

        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Smaller",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )

            Spacer(Modifier.weight(1f))

            Text(
                text = "Larger",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}
