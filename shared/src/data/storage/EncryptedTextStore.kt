package com.mrboomdev.scrollix.data.storage

/**
 * Text files that hold credentials, encrypted at rest.
 *
 * Provider sessions are the one place Scrollix stores a long-lived secret:
 * MAX keeps an access token and a device id, VK an access token. Left as JSON
 * they are readable by anything that can open the profile directory (a desktop
 * user's shell, a backup, a rooted Android install), so they are sealed with a
 * device key by [PlatformSealedBox].
 *
 * A file written by an older build is plain text. [read] recognises it, returns
 * the text and immediately rewrites the same file sealed: that is the migration,
 * the account keeps working and the token leaves the disk in the clear.
 */
object EncryptedTextStore {
    /** Sealed files start with these bytes, so plain text is never mistaken for one. */
    private val Magic = byteArrayOf(0x53, 0x4C, 0x58, 0x31) // "SLX1"

    /**
     * Returns the stored text, or null when the file is missing or cannot be
     * opened with this device's key. A missing file is a signed-out account,
     * not an error.
     */
    fun read(storage: PlatformStorage, path: String): String? {
        val bytes = storage.readBytes(path) ?: return null

        if (!bytes.hasMagic()) {
            // Written before encryption existed; hand it back and seal it now.
            val legacy = runCatching { bytes.decodeToString() }.getOrNull() ?: return null
            runCatching { write(storage, path, legacy) }
            return legacy
        }

        val opened = PlatformSealedBox.open(bytes.copyOfRange(Magic.size, bytes.size))
            ?: return null

        return runCatching { opened.decodeToString() }.getOrNull()
    }

    fun write(storage: PlatformStorage, path: String, text: String) {
        val sealed = PlatformSealedBox.seal(text.encodeToByteArray())
            ?: throw IllegalStateException("This device has no usable key to encrypt $path")

        storage.writeBytes(path, Magic + sealed)
    }

    fun delete(storage: PlatformStorage, path: String) {
        storage.delete(path)
    }

    private fun ByteArray.hasMagic(): Boolean {
        if (size <= Magic.size) return false

        return Magic.indices.all { index -> this[index] == Magic[index] }
    }
}
