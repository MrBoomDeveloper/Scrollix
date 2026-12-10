package com.mrboomdev.scrollix.data.whatsapp.network

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.XECPrivateKey
import java.security.interfaces.XECPublicKey
import java.security.spec.NamedParameterSpec
import java.security.spec.XECPrivateKeySpec
import java.security.spec.XECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val X25519 = NamedParameterSpec("X25519")
private const val GcmTagBits = 128

/**
 * JCA-backed crypto. XDH (`X25519`) exists on Android from API 33 and in the
 * desktop JDK; the app's minSdk is 30, so a device below 33 cannot complete the
 * handshake yet. A pure-Kotlin Curve25519 fallback is the next step for those
 * devices.
 */
internal actual object WaPlatformCrypto {
    private val random = SecureRandom()

    actual fun randomBytes(size: Int): ByteArray {
        return ByteArray(size).also(random::nextBytes)
    }

    actual fun sha256(data: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(data)
    }

    actual fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    actual fun aesGcmEncrypt(
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        plaintext: ByteArray
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GcmTagBits, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    actual fun aesGcmDecrypt(
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        ciphertext: ByteArray
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GcmTagBits, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    actual fun generateX25519KeyPair(): WaKeyPair {
        val generator = KeyPairGenerator.getInstance("XDH")
        generator.initialize(X25519)
        val pair = generator.generateKeyPair()
        val privateKey = (pair.private as XECPrivateKey).scalar.get()
        // `getU()` is the coordinate as an integer; the wire form is its
        // little-endian 32-byte encoding.
        val publicKey = (pair.public as XECPublicKey).u.toFixedBigEndian(32).reversedArray()
        return WaKeyPair(privateKey = privateKey, publicKey = publicKey)
    }

    actual fun x25519(privateKey: ByteArray, publicKey: ByteArray): ByteArray {
        val factory = KeyFactory.getInstance("XDH")
        val private = factory.generatePrivate(XECPrivateKeySpec(X25519, privateKey))
        val public = factory.generatePublic(
            XECPublicKeySpec(X25519, BigInteger(1, publicKey.reversedArray()))
        )

        val agreement = KeyAgreement.getInstance("XDH")
        agreement.init(private)
        agreement.doPhase(public, true)
        val secret = agreement.generateSecret()

        require(secret.any { it.toInt() != 0 }) { "X25519 produced an all-zero shared secret" }
        return secret
    }
}

private fun BigInteger.toFixedBigEndian(size: Int): ByteArray {
    val bytes = toByteArray()
    val magnitude = if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
    require(magnitude.size <= size) { "Value does not fit into $size bytes" }
    return ByteArray(size).also { magnitude.copyInto(it, size - magnitude.size) }
}
