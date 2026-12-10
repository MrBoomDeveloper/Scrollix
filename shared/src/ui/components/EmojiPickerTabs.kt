package com.mrboomdev.scrollix.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.StickerPack
import com.mrboomdev.scrollix.data.model.StickerPackKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.provider.StickerSession
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.StickerCacheStore
import com.mrboomdev.scrollix.onSecondaryClick
import com.mrboomdev.scrollix.ui.components.dialog.ConfirmDeleteDialog
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StickerTab(
    session: StickerSession,
    showRecents: Boolean,
    onStickerSelected: (MessageMedia) -> Unit,
    otherSessions: List<AccountSession>,
    onCrossProviderStickerSelected: ((StickerSession, MessageMedia) -> Unit)?,
    /** Reported once the tab is on screen, so the chat can show "choosing a sticker". */
    onOpened: (() -> Unit)? = null
) {
    val settings by AppSettingsStore.state.collectAsState()

    LaunchedEffect(session) {
        onOpened?.invoke()
    }
    // Everything below is painted from the last successful load first, so a
    // slow network shows the picker instead of a spinner and "no stickers".
    val cachedPacks = remember(session, settings.stickerPackOrder) {
        orderedStickerPacks(
            StickerCacheStore.packs(session.accountId, StickerPackKind.Sticker),
            settings.stickerPackOrder
        )
    }

    var recents by remember(session) {
        mutableStateOf(StickerCacheStore.recents(session.accountId, StickerPackKind.Sticker))
    }
    var packs by remember(session) { mutableStateOf(cachedPacks) }
    var packItems by remember(session) {
        mutableStateOf(
            cachedPacks.associate { pack ->
                pack.id to StickerCacheStore.setItems(session.accountId, pack.id)
            }
        )
    }
    var foreignPacks by remember(session) {
        mutableStateOf<List<ForeignStickerPack>>(emptyList())
    }
    var isLoading by remember(session) {
        mutableStateOf(cachedPacks.isEmpty() && recents.isEmpty())
    }
    var pendingRemoveSticker by remember(session) { mutableStateOf<MessageMedia?>(null) }
    var clearRecents by remember(session) { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    // The other accounts register asynchronously, so their packs must be
    // re-read when a session shows up; keying on the session alone loaded the
    // foreign list once, while it was still empty.
    val otherAccountIds = otherSessions.map { source -> source.accountId }

    LaunchedEffect(
        session,
        settings.stickerPackOrder,
        otherAccountIds
    ) {
        session.loadRecentStickers(StickerPackKind.Sticker).onSuccess { loaded ->
            recents = loaded
            StickerCacheStore.rememberRecents(session.accountId, StickerPackKind.Sticker, loaded)
        }

        val loadedPacks = orderedStickerPacks(
            session.loadStickerPacks(StickerPackKind.Sticker)
                .getOrDefault(emptyList()),
            settings.stickerPackOrder
        )

        if (loadedPacks.isNotEmpty()) {
            packs = loadedPacks
            StickerCacheStore.rememberPacks(session.accountId, StickerPackKind.Sticker, loadedPacks)

            packItems = coroutineScope {
                loadedPacks.map { pack ->
                    async {
                        val items = session.loadStickerSet(pack.id)
                            .getOrNull()
                            ?.stickers
                            .orEmpty()

                        if (items.isNotEmpty()) {
                            StickerCacheStore.rememberSetItems(session.accountId, pack.id, items)
                        }

                        pack.id to items
                    }
                }.awaitAll().toMap()
            }
        }

        foreignPacks = if (onCrossProviderStickerSelected == null) {
            emptyList()
        } else {
            coroutineScope {
                otherSessions
                    .filter { source -> source.accountId != session.accountId }
                    .map { source ->
                        async {
                            val sourcePacks = orderedStickerPacks(
                                source.loadStickerPacks(StickerPackKind.Sticker)
                                    .getOrDefault(emptyList()),
                                settings.stickerPackOrder
                            )

                            if (sourcePacks.isNotEmpty()) {
                                StickerCacheStore.rememberPacks(
                                    source.accountId,
                                    StickerPackKind.Sticker,
                                    sourcePacks
                                )
                            }

                            sourcePacks.mapNotNull { pack ->
                                val items = source.loadStickerSet(pack.id)
                                    .getOrNull()
                                    ?.stickers
                                    .orEmpty()

                                if (items.isEmpty()) {
                                    null
                                } else {
                                    StickerCacheStore.rememberSetItems(
                                        source.accountId,
                                        pack.id,
                                        items
                                    )
                                    ForeignStickerPack(source, pack, items)
                                }
                            }
                        }
                    }
                    .awaitAll()
                    .flatten()
            }
        }

        isLoading = false
    }

    val showForeignPacks = onCrossProviderStickerSelected != null

    val entries = remember(
        recents,
        packs,
        packItems,
        foreignPacks,
        showRecents,
        showForeignPacks
    ) {
        buildList {
            if (showRecents && recents.isNotEmpty()) {
                add(StickerEntry.RecentsHeader)
                recents.forEach { media -> add(StickerEntry.Recent(media)) }
            }

            packs.forEach { pack ->
                add(StickerEntry.PackHeader(pack))
                packItems[pack.id].orEmpty().forEach { media ->
                    add(StickerEntry.Sticker(packId = pack.id, media = media))
                }
            }

            if (showForeignPacks) {
                foreignPacks.forEach { foreign ->
                    add(StickerEntry.ForeignPackHeader(foreign))
                    foreign.items.forEach { media ->
                        add(StickerEntry.ForeignSticker(foreign, media))
                    }
                }
            }
        }
    }

    val packHeaderIndexes = remember(entries) {
        entries.mapIndexedNotNull { index, entry ->
            (entry as? StickerEntry.PackHeader)?.let { header -> header.pack.id to index }
        }.toMap()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        PackJumpRow(
            packs = packs,
            featured = { pack -> packItems[pack.id]?.firstOrNull() },
            session = session
        ) { pack ->
            packHeaderIndexes[pack.id]?.let { index ->
                scope.launch { gridState.scrollToItem(index) }
            }
        }

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }

            return@Column
        }

        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No stickers installed",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            return@Column
        }

        // The picker is a plain square grid: five equal columns with a 5 dp
        // gutter, so every sticker sits in the same cell regardless of its
        // own aspect ratio.
        LazyVerticalGrid(
            state = gridState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp),
            columns = GridCells.Fixed(5),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            items(
                count = entries.size,
                key = { index -> entries[index].key },
                span = { index ->
                    if (entries[index].isHeader) {
                        GridItemSpan(maxLineSpan)
                    } else {
                        GridItemSpan(1)
                    }
                }
            ) { index ->
                when (val entry = entries[index]) {
                    StickerEntry.RecentsHeader -> SectionHeader(
                        title = "Recent",
                        onClear = { clearRecents = true }
                    )

                    is StickerEntry.Recent -> {
                        // Removing a recent sticker is destructive, so it asks
                        // for confirmation instead of acting on the gesture.
                        val remove: () -> Unit = {
                            pendingRemoveSticker = entry.media
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .onSecondaryClick(remove)
                                .combinedClickable(
                                    onClick = { onStickerSelected(entry.media) },
                                    onLongClick = remove
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            PickerSticker(
                                media = entry.media,
                                session = session,
                                size = maxWidth,
                                contentPadding = 0.dp
                            )
                        }
                    }

                    is StickerEntry.PackHeader -> PackSectionHeader(
                        pack = entry.pack,
                        featured = packItems[entry.pack.id]?.firstOrNull(),
                        session = session
                    )

                    // The cell is the sticker: it fills the square the grid
                    // hands it, so the only gap between two stickers is the
                    // 5 dp the arrangement keeps.
                    is StickerEntry.Sticker -> BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        PickerSticker(
                            media = entry.media,
                            session = session,
                            size = maxWidth,
                            onClick = { onStickerSelected(entry.media) },
                            contentPadding = 0.dp
                        )
                    }

                    is StickerEntry.ForeignPackHeader -> PackSectionHeader(
                        pack = entry.pack.pack.copy(title = entry.pack.title),
                        featured = entry.pack.items.firstOrNull(),
                        session = entry.pack.source
                    )

                    is StickerEntry.ForeignSticker -> BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        PickerSticker(
                            media = entry.media,
                            session = entry.pack.source,
                            size = maxWidth,
                            onClick = {
                                onCrossProviderStickerSelected?.invoke(
                                    entry.pack.source,
                                    entry.media
                                )
                            },
                            contentPadding = 0.dp
                        )
                    }
                }
            }
        }
    }

    if (clearRecents) {
		ConfirmDeleteDialog(
			title = "Clear recent stickers?",
			message = "The recent sticker list is emptied on the server, so other " +
					"clients see it empty too. Installed packs stay.",
			confirmLabel = "Clear",
			onConfirm = {
				scope.launch {
					                    session.clearRecentStickers().onSuccess {
                        recents = emptyList()
                        StickerCacheStore.rememberRecents(
                            session.accountId,
                            StickerPackKind.Sticker,
                            emptyList()
                        )
                    }
				}
			},
			onDismiss = { clearRecents = false }
		)
    }

    pendingRemoveSticker?.let { sticker ->
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            onDismissRequest = { pendingRemoveSticker = null },
            title = { Text("Remove sticker?") },
            text = { Text("Remove this sticker from the recent stickers?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRemoveSticker = null

                        scope.launch {
                            session.removeRecentSticker(sticker).onSuccess {
                                recents = recents.filterNot { media ->
                                    media.fileId == sticker.fileId
                                }
                                StickerCacheStore.rememberRecents(
                                    session.accountId,
                                    StickerPackKind.Sticker,
                                    recents
                                )
                            }
                        }
                    }
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoveSticker = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
internal fun GifTab(
    session: StickerSession,
    otherSessions: List<AccountSession>,
    onAnimationSelected: (MessageMedia) -> Unit,
    onCrossProviderAnimationSelected: ((StickerSession, MessageMedia) -> Unit)?
) {
    val sources = remember(session, otherSessions) {
        (listOf<StickerSession>(session) + otherSessions).distinctBy { it.accountId }
    }

    // Saved GIFs come from the local cache first: the list is one provider
    // call per account and used to leave the tab empty on a slow network.
    var gifs by remember(sources) {
        mutableStateOf(
            sources.flatMap { source ->
                StickerCacheStore.gifs(source.accountId)
                    .map { media -> SavedGif(source, media) }
            }
        )
    }
    var isLoading by remember(sources) { mutableStateOf(gifs.isEmpty()) }
    var pendingRemoveGif by remember(sources) { mutableStateOf<SavedGif?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(sources) {
        // A MAX account has no saved GIFs of its own, so the tab would be
        // empty in a MAX chat even though the Telegram accounts have GIFs.
        // A failing account keeps its cached rows instead of blanking them.
        gifs = sources.flatMap { source ->
            val media = source.loadSavedAnimations().getOrNull()

            if (media == null) {
                gifs.filter { gif -> gif.source.accountId == source.accountId }
            } else {
                StickerCacheStore.rememberGifs(source.accountId, media)
                media.map { item -> SavedGif(source, item) }
            }
        }

        isLoading = false
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // No header or "Clear" action: the grid is the whole tab, and a saved
        // GIF is removed by long-pressing it.
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }

            return@Column
        }

        if (gifs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No saved GIFs",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            return@Column
        }

        LazyVerticalGrid(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp),
            columns = GridCells.Adaptive(96.dp)
        ) {
            items(gifs, key = { gif -> "${gif.source.accountId}:${gif.media.fileId}" }) { gif ->
                PickerAnimation(
                    media = gif.media,
                    session = gif.source,
                    onClick = {
                        if (gif.source.accountId == session.accountId) {
                            onAnimationSelected(gif.media)
                        } else {
                            onCrossProviderAnimationSelected?.invoke(gif.source, gif.media)
                                ?: onAnimationSelected(gif.media)
                        }
                    },
                    onRemove = {
                        if (gif.source.accountId != session.accountId) return@PickerAnimation
                        pendingRemoveGif = gif
                    }
                )
            }
        }
    }

    pendingRemoveGif?.let { gif ->
		ConfirmDeleteDialog(
			title = "Delete this GIF?",
			message = "It is removed from the saved GIFs on the server, so other " +
					"clients lose it too.",
			onConfirm = {
				scope.launch {
					gif.source.removeSavedAnimation(gif.media).onSuccess {
						gifs = gifs.filterNot { entry -> entry === gif }
						StickerCacheStore.rememberGifs(
							gif.source.accountId,
							gifs
								.filter { entry -> entry.source.accountId == gif.source.accountId }
								.map { entry -> entry.media }
						)
					}
				}
			},
			onDismiss = { pendingRemoveGif = null }
		)
    }
}

@Composable
internal fun PackJumpRow(
    packs: List<StickerPack>,
    featured: (StickerPack) -> MessageMedia?,
    session: StickerSession,
    onPackClick: (StickerPack) -> Unit
) {
    if (packs.isEmpty()) return

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(vertical = 4.dp)
    ) {
        items(packs, key = { pack -> pack.id }) { pack ->
            Surface(
                modifier = Modifier.size(40.dp),
                shape = MaterialTheme.shapes.large,
                color = Color.Transparent,
                onClick = { onPackClick(pack) }
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    PackFeaturedSticker(
                        pack = pack,
                        featured = featured(pack),
                        session = session,
                        size = 32.dp
                    )
                }
            }
        }
    }
}

/** A pack section title: its featured sticker followed by the pack's name. */
@Composable
internal fun PackSectionHeader(
    pack: StickerPack,
    featured: MessageMedia?,
    session: StickerSession
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        PackFeaturedSticker(
            pack = pack,
            featured = featured,
            session = session,
            size = 32.dp
        )

        Text(
            modifier = Modifier.weight(1f),
            text = pack.title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun PackFeaturedSticker(
    pack: StickerPack,
    featured: MessageMedia?,
    session: StickerSession,
    size: Dp
) {
    val thumbnailFileId = pack.thumbnailFileId

    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Crossfade(
            targetState = thumbnailFileId,
            animationSpec = tween(160),
            label = "pack-featured"
        ) { fileId ->
            when {
                fileId != null -> MediaImage(
                    session = session,
                    fileId = fileId,
                    uniqueId = null,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )

                featured != null -> PickerSticker(
                    media = featured,
                    session = session,
                    size = size
                )
            }
        }
    }
}

@Composable
internal fun SectionHeader(
    title: String,
    onClear: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            modifier = Modifier.weight(1f),
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary
        )

        if (onClear != null) {
            TextButton(
                modifier = Modifier.height(28.dp),
                contentPadding = PaddingValues(horizontal = 8.dp),
                onClick = onClear
            ) {
                Text(
                    text = "Clear",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}