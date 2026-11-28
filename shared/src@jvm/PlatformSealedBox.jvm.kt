package com.mrboomdev.scrollix.data.storage

import com.mrboomdev.scrollix.data.AppMode
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The desktop has no OS keystore to borrow, so the device key is a file of its
 * own, kept outside the profile it protects and readable only by this user.
 * That is honest about what it buys: a stolen profile directory (a synced
 * folder, a copied backup) no longer carries usable tokens, while code already
 * running as this user can still read the key.
 */
internal actual object PlatformSealedBox {
    private const val Transformation = "AES/GCM/NoPadding"
    private const val KeyBits = 256
    private const val IvLength = 12
    private const val TagBits = 128

    // Tests point this at a temporary directory so a test run never leaves a
    // real key behind in the runner's home.
    private val keyFile = File(
        System.getProperty("scrollix.keystore.dir")?.let(::File)
            ?: File(System.getProperty("user.home"), ".scrollix-keystore"),
        "${AppMode.storageProfileName}.key"
    )

    private val deviceKey: SecretKeySpec by lazy { loadOrCreateKey() }

    private fun loadOrCreateKey(): SecretKeySpec {
        val existing = runCatching { keyFile.readBytes() }.getOrNull()
        if (existing != null && existing.size == KeyBits / 8) {
            return SecretKeySpec(existing, "AES")
        }

        val generated = ByteArray(KeyBits / 8).also(SecureRandom()::nextBytes)

        keyFile.parentFile?.mkdirs()
        keyFile.writeBytes(generated)
        restrictToOwner(keyFile)

        return SecretKeySpec(generated, "AES")
    }

    private fun restrictToOwner(file: File) {
        runCatching {
            Files.setPosixFilePermissions(
                file.toPath(),
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
            )
        }
    }

    actual fun seal(plain: ByteArray): ByteArray? = runCatching {
        val iv = ByteArray(IvLength).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.ENCRYPT_MODE, deviceKey, GCMParameterSpec(TagBits, iv))

        iv + cipher.doFinal(plain)
    }.getOrNull()

    actual fun open(sealed: ByteArray): ByteArray? = runCatching {
        require(sealed.size > IvLength)

        val cipher = Cipher.getInstance(Transformation)
        cipher.init(
            Cipher.DECRYPT_MODE,
            deviceKey,
            GCMParameterSpec(TagBits, sealed, 0, IvLength)
        )

        cipher.doFinal(sealed, IvLength, sealed.size - IvLength)
    }.getOrNull()
}
