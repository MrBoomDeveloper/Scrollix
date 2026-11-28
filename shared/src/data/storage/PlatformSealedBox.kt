package com.mrboomdev.scrollix.data.storage

/**
 * Encrypts a small payload with a key that never leaves the device and is not
 * part of the app's storage files.
 *
 * Android keeps an AES-GCM key in the Android Keystore; the desktop keeps one
 * in a private file next to the profile, readable by this user only. Returning
 * null instead of throwing keeps a broken key (a restored backup, a moved
 * profile) from crashing a screen that only wanted to restore a session.
 */
internal expect object PlatformSealedBox {
    /** AES-GCM with a random IV, returned in front of the ciphertext. */
    fun seal(plain: ByteArray): ByteArray?

    /** Returns null when the payload was made with another device key. */
    fun open(sealed: ByteArray): ByteArray?
}
