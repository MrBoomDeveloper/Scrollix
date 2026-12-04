package com.mrboomdev.scrollix.ui.components

import androidx.compose.ui.graphics.ImageBitmap

/**
 * Decoded avatars of the session, kept in memory. A chat list composes the
 * same avatar over and over while scrolling, and decoding it again on every
 * pass made the initials flash in front of a picture that was already cached.
 */
internal object AvatarBitmapCache {
    private const val MAX_ENTRIES = 96

    private val entries = LinkedHashMap<Int, ImageBitmap>()

    fun get(key: Int): ImageBitmap? = synchronized(entries) { entries[key] }

    fun put(key: Int, bitmap: ImageBitmap) = synchronized(entries) {
        if (entries.size >= MAX_ENTRIES) {
            entries.remove(entries.keys.first())
        }

        entries[key] = bitmap
    }
}