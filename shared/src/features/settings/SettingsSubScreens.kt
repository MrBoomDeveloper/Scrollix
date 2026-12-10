package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.StickerPack
import com.mrboomdev.scrollix.data.model.StickerPackKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.CircleVideoCamera
import com.mrboomdev.scrollix.features.dialog.DialogChatBackground
import com.mrboomdev.scrollix.ui.components.dialog.ConfirmDeleteDialog
import com.mrboomdev.scrollix.ui.components.PickerSticker
import com.mrboomdev.scrollix.ui.components.decodeImageBitmap
import com.mrboomdev.scrollix.ui.components.orderedStickerPacks
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * One screen pushed on top of a settings section. It keeps the section list on
 * the left in a two-pane window and owns the back arrow in both layouts.
 */
@Composable
internal fun SettingsSubScreenHost(
    screen: SettingsSubScreen,
    onBack: () -> Unit,
    onPickWallpaper: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = arrow_back_icon,
                    contentDescription = "Back"
                )
            }

            Text(
                modifier = Modifier.padding(start = 4.dp, end = 16.dp),
                text = screen.title,
                style = MaterialTheme.typography.titleLarge
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

        Box(Modifier.weight(1f)) {
            when (screen) {
                SettingsSubScreen.Wallpaper -> WallpaperSettingsScreen(onPickWallpaper)
                SettingsSubScreen.ReactionBar -> ReactionBarScreen()
                SettingsSubScreen.DoubleTapReaction -> DoubleTapReactionScreen()
                SettingsSubScreen.SystemEmoji -> SystemEmojiScreen()
                SettingsSubScreen.StickerPacks -> PackOrderScreen(StickerPackKind.Sticker)
                SettingsSubScreen.EmojiPacks -> PackOrderScreen(StickerPackKind.CustomEmoji)
                SettingsSubScreen.CircleCamera -> CircleCameraSettingsScreen()
                SettingsSubScreen.AvatarShape -> AvatarShapeSettingsScreen()
                SettingsSubScreen.AccentColor -> AccentColorSettingsScreen()
                SettingsSubScreen.StickerSize -> StickerSizeSettingsScreen()
            }
        }
    }
}

/**
 * The app wallpaper with a sample conversation on top, so the user sees how a
 * chat actually looks before replacing or removing it.
 */
@Composable
internal fun WallpaperSettingsScreen(onPickWallpaper: () -> Unit) {
    val settings by AppSettingsStore.state.collectAsState()
    var image by remember(settings.hasCustomWallpaper) { mutableStateOf<ImageBitmap?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }

    LaunchedEffect(settings.hasCustomWallpaper, settings.wallpaperUpdatedAt) {
        image = if (!settings.hasCustomWallpaper) {
            null
        } else {
            withContext(Dispatchers.Default) {
                AppSettingsStore.readWallpaper()?.let { bytes ->
                    runCatching { decodeImageBitmap(bytes) }.getOrNull()
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = if (settings.hasCustomWallpaper) {
                "A custom wallpaper is used in chats without their own."
            } else {
                "The default wallpaper is used in chats without their own."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(RoundedCornerShape(20.dp))
        ) {
            DialogChatBackground(
                wallpaper = null,
                wallpaperImage = null,
                appWallpaper = image
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
            ) {
                SampleBubble(
                    text = "Hey! How do you like this wallpaper?",
                    isOutgoing = false
                )

                SampleBubble(
                    text = "Looks great 👍",
                    isOutgoing = true
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPickWallpaper) {
                Text("Change")
            }

            OutlinedButton(
                enabled = settings.hasCustomWallpaper,
                onClick = { confirmRemove = true }
            ) {
                Text("Reset")
            }
        }

        Text(
            text = "Scrollix keeps this image on this device; it is not uploaded. " +
                "A chat with its own wallpaper keeps that one.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }

    if (confirmRemove) {
        ConfirmDeleteDialog(
            title = "Remove the wallpaper?",
            message = "Chats without their own wallpaper go back to the default one. " +
                "The image file is deleted from this device.",
            confirmLabel = "Remove",
            onConfirm = { AppSettingsStore.removeWallpaper() },
            onDismiss = { confirmRemove = false }
        )
    }
}

@Composable
private fun SampleBubble(text: String, isOutgoing: Boolean) {
    Row(modifier = Modifier.fillMaxWidth()) {
        if (isOutgoing) {
            Spacer(Modifier.weight(1f))
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isOutgoing) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ) {
            Text(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isOutgoing) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }

        if (!isOutgoing) {
            Spacer(Modifier.weight(1f))
        }
    }
}

/**
 * The camera every circle video message starts with. "Ask" leaves the choice
 * to the recording overlay; the other two make it automatic.
 */
@Composable
internal fun CircleCameraSettingsScreen() {
    val settings by AppSettingsStore.state.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "This controls the camera used when a circle video message starts. " +
                "You can still switch cameras while recording.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )

        CircleVideoCamera.entries.forEach { option ->
            val selected = settings.circleVideoCamera == option

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
                onClick = {
                    AppSettingsStore.update { current ->
                        current.copy(circleVideoCamera = option)
                    }
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = selected, onClick = null)

                    Column(Modifier.weight(1f)) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyLarge
                        )

                        Text(
                            text = option.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }
    }
}

private data class OwnedPack(
    val session: AccountSession,
    val pack: StickerPack,
    val featured: MessageMedia?
)

/**
 * Reorders the packs of one kind across every account. The order is one
 * client-side list, so a move is written immediately and the back arrow only
 * leaves the screen.
 */
@Composable
internal fun PackOrderScreen(kind: StickerPackKind) {
    val sessionsState by ApiManager.sessions.collectAsState()
    val accountState by ApiManager.accountState.collectAsState()
    val settings by AppSettingsStore.state.collectAsState()

    val sessions = remember(sessionsState, accountState) {
        accountState.accounts.mapNotNull { account -> sessionsState[account.id] }
    }

    var packs by remember(kind, sessions) { mutableStateOf<List<OwnedPack>?>(null) }

    LaunchedEffect(kind, sessions) {
        val owned = coroutineScope {
            sessions.map { session ->
                async {
                    session.loadStickerPacks(kind)
                        .getOrDefault(emptyList())
                        .map { pack -> session to pack }
                }
            }.awaitAll().flatten()
        }.distinctBy { (_, pack) -> pack.id }

        packs = coroutineScope {
            owned.map { (session, pack) ->
                async {
                    val set = session.loadStickerSet(pack.id).getOrNull()

                    OwnedPack(
                        session = session,
                        pack = pack,
                        featured = set?.stickers?.firstOrNull()
                    )
                }
            }.awaitAll()
        }
    }

    val storedOrder = if (kind == StickerPackKind.Sticker) {
        settings.stickerPackOrder
    } else {
        settings.emojiPackOrder
    }

    val loaded = packs

    if (loaded == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        return
    }

    if (loaded.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "No packs installed",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        return
    }

    val ordered = orderedStickerPacks(loaded.map { it.pack }, storedOrder)
        .mapNotNull { pack -> loaded.firstOrNull { it.pack.id == pack.id } }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        if (from.index !in ordered.indices || to.index !in ordered.indices) {
            return@rememberReorderableLazyListState
        }

        val moved = ordered.toMutableList().apply {
            add(to.index, removeAt(from.index))
        }

        val ids = moved.map { owned -> owned.pack.id }

        AppSettingsStore.update { current ->
            if (kind == StickerPackKind.Sticker) {
                current.copy(stickerPackOrder = ids)
            } else {
                current.copy(emojiPackOrder = ids)
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState
    ) {
        item(key = "hint") {
            Text(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                text = "Long-press a pack and drag it to change the order. " +
                    "The list covers every account.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        itemsIndexed(
            items = ordered,
            key = { _, owned -> "pack:${owned.pack.id}" }
        ) { _, owned ->
            ReorderableItem(
                state = reorderState,
                key = "pack:${owned.pack.id}"
            ) { isDragging ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .longPressDraggableHandle(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isDragging) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.height(40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            owned.featured?.let { media ->
                                PickerSticker(
                                    media = media,
                                    session = owned.session,
                                    size = 36.dp
                                )
                            }
                        }

                        Text(
                            modifier = Modifier.weight(1f),
                            text = owned.pack.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge
                        )

                        Text(
                            text = "≡",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }
    }
}
