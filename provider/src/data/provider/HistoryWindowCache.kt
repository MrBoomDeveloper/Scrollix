package com.mrboomdev.scrollix.data.provider

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Windows kept alive per account; the rest are rebuilt from the cache. */
const val MaxLiveHistoryWindows = 8

/**
 * Records that a dialog's window was used and keeps the number of live windows
 * bounded.
 *
 * The window moves to the end of the map, so iteration order is least recently
 * used first. Windows above [max] are dropped from that end, except the one
 * just used and any window a screen still collects: the session hands out the
 * very flow a screen collects, so a dropped window would silently stop
 * receiving live updates. A chat opened again after being dropped gets a fresh
 * window, seeded from the cache.
 */
fun MutableStateFlow<Map<String, MessageHistoryController>>.recordHistoryUse(
    providerDialogId: String,
    max: Int = MaxLiveHistoryWindows,
    onEvict: (String) -> Unit = {}
) {
    var evicted: Set<String> = emptySet()

    update { entries ->
        val window = entries[providerDialogId] ?: return@update entries
        val ordered = if (entries.keys.lastOrNull() == providerDialogId) {
            entries
        } else {
            entries - providerDialogId + (providerDialogId to window)
        }

        if (ordered.size <= max) return@update ordered

        val evictable = ordered.entries
            .asSequence()
            .filter { entry ->
                entry.key != providerDialogId && entry.value.observerCount == 0
            }
            .take(ordered.size - max)
            .map { entry -> entry.key }
            .toSet()

        evicted = evictable

        if (evictable.isEmpty()) ordered else ordered - evictable
    }

    // Called after the map is published, so a provider can drop the resources
    // it holds for a window that is no longer cached.
    evicted.forEach(onEvict)
}
