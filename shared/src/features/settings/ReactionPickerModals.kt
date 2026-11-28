package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageReactionInfo
import com.mrboomdev.scrollix.data.model.StickerPack
import com.mrboomdev.scrollix.data.model.StickerPackKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.DefaultReactionBar
import com.mrboomdev.scrollix.data.storage.ReactionCatalogEmojis
import com.mrboomdev.scrollix.data.storage.ReactionPreference
import com.mrboomdev.scrollix.features.dialog.message.ReactionGlyph

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

/** A custom-emoji pack together with the account that owns and can send it. */
internal data class ReactionPack(
    val pack: StickerPack,
    val owner: AccountSession,
    val items: List<MessageMedia>
)

/**
 * Every custom-emoji pack of every signed-in account. Reaction settings are
 * client-side, so a pack installed in one account must be usable while another
 * one is active.
 */
@Composable
internal fun rememberReactionPacks(): List<ReactionPack> {
    val sessionsState by ApiManager.sessions.collectAsState()
    val accountState by ApiManager.accountState.collectAsState()

    val sessions = remember(sessionsState, accountState) {
        accountState.accounts.mapNotNull { account -> sessionsState[account.id] }
    }

    var packs by remember { mutableStateOf<List<ReactionPack>>(emptyList()) }

    LaunchedEffect(sessions) {
        val owned = coroutineScope {
            sessions.map { session ->
                async {
                    session.loadStickerPacks(StickerPackKind.CustomEmoji)
                        .getOrDefault(emptyList())
                        .map { pack -> session to pack }
                }
            }.awaitAll().flatten()
        }.distinctBy { (_, pack) -> pack.id }

        packs = coroutineScope {
            owned.map { (session, pack) ->
                async {
                    val items = session.loadStickerSet(pack.id)
                        .getOrNull()
                        ?.stickers
                        .orEmpty()

                    if (items.isEmpty()) null else ReactionPack(pack, session, items)
                }
            }.awaitAll().filterNotNull()
        }
    }

    return packs
}

/** The account that owns a custom emoji, from the loaded packs. */
internal fun List<ReactionPack>.ownerOf(customEmojiId: Long?): AccountSession? {
    if (customEmojiId == null) return null

    return firstNotNullOfOrNull { pack ->
        pack.owner.takeIf {
            pack.items.any { item -> item.stickerId == customEmojiId }
        }
    }
}

/** Draws a stored reaction, using the account that owns a custom emoji. */
@Composable
internal fun ReactionPreferenceGlyph(
    preference: ReactionPreference,
    packs: List<ReactionPack>,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    val customEmojiId = preference.customEmojiId

    if (customEmojiId == null) {
        Text(text = preference.emoji, fontSize = 18.sp, color = tint)
        return
    }

    ReactionGlyph(
        reaction = MessageReactionInfo(
            emoji = preference.emoji,
            count = 0,
            customEmojiId = customEmojiId
        ),
        data = emptyMap(),
        color = tint,
        session = packs.ownerOf(customEmojiId)
    )
}

/**
 * The one reaction-bar editor. The bar itself is a grid that reorders by
 * dragging; below it the system reactions come first, then every custom-emoji
 * pack under a sticky header. Stickers and GIFs are never reactions, so they
 * are absent here.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReactionBarScreen() {
    val settings by AppSettingsStore.state.collectAsState()
    val packs = rememberReactionPacks()
    val bar = settings.reactionBar
    val keys = remember(bar) { bar.mapTo(mutableSetOf()) { preference -> preference.key } }

    fun toggle(preference: ReactionPreference) {
        AppSettingsStore.update { current ->
            current.copy(
                reactionBar = if (current.reactionBar.any { it.key == preference.key }) {
                    current.reactionBar.filterNot { it.key == preference.key }
                } else {
                    current.reactionBar + preference
                }
            )
        }
    }

    val gridState = rememberLazyGridState()
    val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
        val current = AppSettingsStore.state.value.reactionBar
        val fromIndex = from.index
        val toIndex = to.index

        if (fromIndex !in current.indices || toIndex !in current.indices) {
            return@rememberReorderableLazyGridState
        }

        AppSettingsStore.update { settingsNow ->
            settingsNow.copy(
                reactionBar = settingsNow.reactionBar.toMutableList().apply {
                    add(toIndex, removeAt(fromIndex))
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "Shown above a message's action menu, in this order. Drag to " +
                "reorder, tap to remove. A channel with its own reactions always " +
                "shows those first.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        if (bar.isEmpty()) {
            Text(
                modifier = Modifier.padding(vertical = 12.dp),
                text = "The bar is empty. Add a reaction below.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        } else {
            LazyVerticalGrid(
                state = gridState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .padding(top = 8.dp),
                columns = GridCells.Adaptive(44.dp)
            ) {
                itemsIndexed(
                    items = bar,
                    key = { _, preference -> "bar:${preference.key}" }
                ) { _, preference ->
                    ReorderableItem(
                        state = reorderState,
                        key = "bar:${preference.key}"
                    ) { isDragging ->
                        ReactionCell(
                            modifier = Modifier
                                .longPressDraggableHandle()
                                .background(
                                    if (isDragging) {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .clickable { toggle(preference) },
                            highlighted = true
                        ) {
                            ReactionPreferenceGlyph(preference = preference, packs = packs)
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)

        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
            stickyHeader(key = "system-header") {
                SectionHeader("System emoji")
            }

            items(
                items = ReactionCatalogEmojis.chunked(8),
                key = { row -> "system:${row.first()}" }
            ) { row ->
                EmojiRow {
                    row.forEach { emoji ->
                        val preference = ReactionPreference(emoji = emoji)

                        ReactionCell(
                            modifier = Modifier.clickable { toggle(preference) },
                            highlighted = preference.key in keys
                        ) {
                            Text(text = emoji, fontSize = 20.sp)
                        }
                    }
                }
            }

            packs.forEach { pack ->
                stickyHeader(key = "pack:${pack.pack.id}") {
                    SectionHeader(pack.pack.title)
                }

                listItemsIndexed(
                    items = pack.items.chunked(8),
                    key = { index, _ -> "pack:${pack.pack.id}:$index" }
                ) { _, row ->
                    EmojiRow {
                        row.forEach { item ->
                            val preference = ReactionPreference(
                                emoji = item.stickerEmoji.orEmpty(),
                                customEmojiId = item.stickerId
                            )

                            if (preference.customEmojiId == null) return@forEach

                            ReactionCell(
                                modifier = Modifier.clickable { toggle(preference) },
                                highlighted = preference.key in keys
                            ) {
                                ReactionPreferenceGlyph(preference = preference, packs = packs)
                            }
                        }
                    }
                }
            }
        }

        if (bar.map { it.key } != DefaultReactionBar.map { it.key }) {
            TextButton(
                modifier = Modifier.align(Alignment.End),
                onClick = {
                    AppSettingsStore.update { current ->
                        current.copy(reactionBar = DefaultReactionBar)
                    }
                }
            ) {
                Text("Reset")
            }
        }
    }
}

/**
 * The double-tap editor. It is separate from the bar: its own list starts with
 * the system reactions, then the custom-emoji packs, and the fallbacks sent
 * when the choice is not sendable in a chat stay at the top. Custom emoji are
 * rendered as custom emoji, never as their fallback glyph.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DoubleTapReactionScreen() {
    val settings by AppSettingsStore.state.collectAsState()
    val packs = rememberReactionPacks()
    val chosen = settings.doubleTapReaction
    val fallbacks = settings.doubleTapFallbacks

    fun choose(preference: ReactionPreference) {
        AppSettingsStore.update { current ->
            current.copy(
                doubleTapReaction = if (current.doubleTapReaction?.key == preference.key) {
                    null
                } else {
                    preference
                }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "Sent when a message is double-tapped. Without a choice the " +
                "first reaction of the bar is used; the fallbacks are tried in " +
                "order when the choice is not available in a chat.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
            stickyHeader(key = "fallbacks-header") {
                SectionHeader("Fallbacks")
            }

            // The fallback order is the order they are tried in, so it is a
            // draggable grid exactly like the reaction bar. A tap removes an
            // entry, but the last one stays: a double tap always sends.
            item(key = "fallbacks-grid") {
                ReorderableFallbackGrid()
            }

            stickyHeader(key = "add-fallbacks-header") {
                SectionHeader("Add fallback")
            }

            items(
                items = ReactionCatalogEmojis.chunked(8),
                key = { row -> "fallback:${row.first()}" }
            ) { row ->
                EmojiRow {
                    row.forEach { emoji ->
                        ReactionCell(
                            modifier = Modifier.clickable {
                                AppSettingsStore.update { current ->
                                    if (emoji in current.doubleTapFallbacks) current else {
                                        current.copy(
                                            doubleTapFallbacks = current.doubleTapFallbacks + emoji
                                        )
                                    }
                                }
                            },
                            highlighted = emoji in fallbacks
                        ) {
                            Text(text = emoji, fontSize = 20.sp)
                        }
                    }
                }
            }

            stickyHeader(key = "reaction-header") {
                SectionHeader("Reaction")
            }

            items(
                items = ReactionCatalogEmojis.chunked(8),
                key = { row -> "choice:${row.first()}" }
            ) { row ->
                EmojiRow {
                    row.forEach { emoji ->
                        val preference = ReactionPreference(emoji = emoji)

                        ReactionCell(
                            modifier = Modifier.clickable { choose(preference) },
                            highlighted = chosen?.key == preference.key
                        ) {
                            Text(text = emoji, fontSize = 20.sp)
                        }
                    }
                }
            }

            packs.forEach { pack ->
                stickyHeader(key = "pack:${pack.pack.id}") {
                    SectionHeader(pack.pack.title)
                }

                listItemsIndexed(
                    items = pack.items.chunked(8),
                    key = { index, _ -> "pack:${pack.pack.id}:$index" }
                ) { _, row ->
                    EmojiRow {
                        row.forEach { item ->
                            val preference = ReactionPreference(
                                emoji = item.stickerEmoji.orEmpty(),
                                customEmojiId = item.stickerId
                            )

                            if (preference.customEmojiId == null) return@forEach

                            ReactionCell(
                                modifier = Modifier.clickable { choose(preference) },
                                highlighted = chosen?.key == preference.key
                            ) {
                                ReactionPreferenceGlyph(preference = preference, packs = packs)
                            }
                        }
                    }
                }
            }
        }

    }
}

/**
 * The chosen fallbacks in the order they are tried. Dragging reorders them,
 * tapping removes one; the bar never becomes empty.
 */
@Composable
private fun ReorderableFallbackGrid() {
    val settings by AppSettingsStore.state.collectAsState()
    val fallbacks = settings.doubleTapFallbacks
    val gridState = rememberLazyGridState()
    val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
        val current = AppSettingsStore.state.value.doubleTapFallbacks

        if (from.index !in current.indices || to.index !in current.indices) {
            return@rememberReorderableLazyGridState
        }

        AppSettingsStore.update { settingsNow ->
            settingsNow.copy(
                doubleTapFallbacks = settingsNow.doubleTapFallbacks.toMutableList().apply {
                    add(to.index, removeAt(from.index))
                }
            )
        }
    }

    LazyVerticalGrid(
        state = gridState,
        modifier = Modifier
            .fillMaxWidth()
            .height(100.dp),
        columns = GridCells.Adaptive(44.dp)
    ) {
        itemsIndexed(
            items = fallbacks,
            key = { _, emoji -> "fallback:$emoji" }
        ) { _, emoji ->
            ReorderableItem(state = reorderState, key = "fallback:$emoji") { isDragging ->
                ReactionCell(
                    modifier = Modifier
                        .longPressDraggableHandle()
                        .background(
                            if (isDragging) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                Color.Transparent
                            }
                        )
                        .clickable {
                            val current = AppSettingsStore.state.value.doubleTapFallbacks

                            if (current.size > 1) {
                                AppSettingsStore.update { settingsNow ->
                                    settingsNow.copy(
                                        doubleTapFallbacks = settingsNow.doubleTapFallbacks - emoji
                                    )
                                }
                            }
                        },
                    highlighted = true
                ) {
                    Text(text = emoji, fontSize = 20.sp)
                }
            }
        }
    }
}

/** One line of up to eight reaction cells. */
@Composable
private fun EmojiRow(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        content()
    }
}

@Composable
private fun ReactionCell(
    modifier: Modifier = Modifier,
    highlighted: Boolean,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (highlighted) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                } else {
                    Color.Transparent
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun SectionHeader(title: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Text(
            modifier = Modifier.padding(vertical = 6.dp),
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
