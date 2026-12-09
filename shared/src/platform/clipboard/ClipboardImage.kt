package com.mrboomdev.scrollix.platform.clipboard

/**
 * Puts an encoded image on the system clipboard. Returns false when the
 * platform cannot decode the bytes or the clipboard is unavailable.
 *
 * Android publishes a content URI exposed by the app's FileProvider, so the
 * original format (PNG, JPEG, GIF, WebP) survives the copy. Desktop publishes
 * an AWT image, which is what its clipboard and the composer's paste path read.
 */
expect fun copyImageToClipboard(bytes: ByteArray): Boolean
