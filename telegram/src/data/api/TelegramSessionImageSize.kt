package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.storage.readFileBytes

/**
 * Pixel size of a PNG, read from its header. Albums are rejected by the server
 * when the photo dimensions are unknown, while a single photo is measured on
 * upload.
 */
internal fun imageDimensions(path: String): Pair<Int, Int>? {
    val bytes = readFileBytes(path) ?: return null

    if (bytes.size >= 24 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 'P'.code.toByte() &&
        bytes[2] == 'N'.code.toByte() &&
        bytes[3] == 'G'.code.toByte()
    ) {
        fun int(at: Int): Int {
            return ((bytes[at].toInt() and 0xFF) shl 24) or
                ((bytes[at + 1].toInt() and 0xFF) shl 16) or
                ((bytes[at + 2].toInt() and 0xFF) shl 8) or
                (bytes[at + 3].toInt() and 0xFF)
        }

        return int(16) to int(20)
    }

    return null
}