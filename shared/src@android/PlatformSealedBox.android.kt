package com.mrboomdev.scrollix.data.storage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android keeps the device key in the Android Keystore: the key material is
 * held by the system, never written to app storage, and removed when the app is
 * uninstalled. A backup restored onto another device therefore cannot open the
 * old session files, which is what we want: the token is gone, the user signs
 * in again.
 */
internal actual object PlatformSealedBox {
    private const val KeyAlias = "scrollix-device-key-v1"
    private const val Transformation = "AES/GCM/NoPadding"
    private const val IvLength = 12
    private const val TagBits = 128

    private val keyStore: KeyStore by lazy {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    }

    private fun deviceKey(): SecretKey {
        val existing = keyStore.getEntry(KeyAlias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )

        generator.init(
            KeyGenParameterSpec.Builder(
                KeyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )

        return generator.generateKey()
    }

    actual fun seal(plain: ByteArray): ByteArray? = runCatching {
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.ENCRYPT_MODE, deviceKey())
        cipher.iv + cipher.doFinal(plain)
    }.getOrNull()

    actual fun open(sealed: ByteArray): ByteArray? = runCatching {
        require(sealed.size > IvLength)

        val cipher = Cipher.getInstance(Transformation)
        cipher.init(
            Cipher.DECRYPT_MODE,
            deviceKey(),
            GCMParameterSpec(TagBits, sealed, 0, IvLength)
        )

        cipher.doFinal(sealed, IvLength, sealed.size - IvLength)
    }.getOrNull()
}
