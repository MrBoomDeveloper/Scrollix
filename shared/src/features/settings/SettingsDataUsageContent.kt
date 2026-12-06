package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.DataUsageStore
import com.mrboomdev.scrollix.data.storage.LocalDataUsage
import com.mrboomdev.scrollix.ui.icons.data_usage_icon
import com.mrboomdev.scrollix.ui.icons.mood_icon
import com.mrboomdev.scrollix.ui.icons.send_icon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Traffic counted on this device and the local data-saver policy. Neither the
 * statistics nor the auto-play switches are read from or written to the
 * provider: an install decides on its own what it loads without a tap. The
 * counters are device-wide, so there is nothing to split by account.
 */
@Composable
fun SettingsDataUsageContent() {
    val usage by DataUsageStore.state.collectAsState()
    val settings by AppSettingsStore.state.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSectionTitle(icon = data_usage_icon, title = "Traffic")

        Text(
            text = "Counted on this device for the last 30 days: media Scrollix " +
                "downloads and text it sends. Traffic of other apps and files " +
                "fetched elsewhere is not included.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                UsageRow("Sent", formatDataSize(usage.sentBytes))
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                UsageRow("Received", formatDataSize(usage.receivedBytes))
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                UsageRow("Total", formatDataSize(usage.totalBytes))
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                UsageRow("Period", "Last 30 days")
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

        SettingsSectionTitle(icon = data_usage_icon, title = "Data saver")

        Text(
            text = "Animated stickers, GIFs and round video notes are downloaded " +
                "and played as soon as they appear. Turn them off to save data; " +
                "they can still be opened by tapping them. The switches are " +
                "independent and apply to this device only.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        val dataSaving = settings.dataSaving

        SettingsSwitch(
            icon = mood_icon,
            title = "Auto-play GIFs and animated stickers",
            description = "Load and play them without a tap.",
            checked = dataSaving.animations,
            onCheckedChange = { enabled ->
                AppSettingsStore.update { current ->
                    current.copy(
                        dataSaving = current.dataSaving.copy(animations = enabled)
                    )
                }
            }
        )

        SettingsSwitch(
            icon = send_icon,
            title = "Auto-play round video notes",
            description = "Load and play round video messages without a tap.",
            checked = dataSaving.videoNotes,
            onCheckedChange = { enabled ->
                AppSettingsStore.update { current ->
                    current.copy(
                        dataSaving = current.dataSaving.copy(videoNotes = enabled)
                    )
                }
            }
        )

        SettingsSwitch(
            icon = send_icon,
            title = "Auto-play videos and GIFs in Explore",
            description = "Play an Explore card's video or GIF without opening " +
                "the viewer. Turn it off to save data and battery.",
            checked = settings.autoplayFeedMedia,
            onCheckedChange = { enabled ->
                AppSettingsStore.update { current ->
                    current.copy(autoplayFeedMedia = enabled)
                }
            }
        )

        SettingsSwitch(
            icon = data_usage_icon,
            title = "Blur adult media in Explore",
            description = "Opt in to keeping NSFW posts blurred until they are " +
                "tapped. Off by default, so they are drawn like any other post.",
            checked = settings.blurNsfwMedia,
            onCheckedChange = { enabled ->
                AppSettingsStore.update { current ->
                    current.copy(blurNsfwMedia = enabled)
                }
            }
        )

        SettingsSwitch(
            icon = send_icon,
            title = "Compress photos",
            description = "The provider compresses a photo when it is sent as a " +
                "photo. Turn this off to send photos as files and keep the " +
                "original quality.",
            checked = settings.compressPhotos,
            onCheckedChange = { enabled ->
                AppSettingsStore.update { current ->
                    current.copy(compressPhotos = enabled)
                }
            }
        )
    }
}

@Composable
private fun UsageRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            modifier = Modifier.weight(1f),
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )

        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}
