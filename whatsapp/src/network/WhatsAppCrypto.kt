package com.mrboomdev.scrollix.data.whatsapp.network

/** A Curve25519 key pair, public and private keys are 32-byte raw values. */
internal class WaKeyPair(
    val privateKey: ByteArray,
    val publicKey: ByteArray
)

/**
 * The primitives the WhatsApp handshake needs. Both targets are JVM-based, so
 * the implementation uses JCA; it is kept behind this interface because the
 * common source set cannot reference `java.*`.
 */
internal expect object WaPlatformCrypto {
    fun randomBytes(size: Int): ByteArray
    fun sha256(data: ByteArray): ByteArray
    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray
    fun aesGcmEncrypt(key: ByteArray, nonce: ByteArray, aad: ByteArray, plaintext: ByteArray): ByteArray
    fun aesGcmDecrypt(key: ByteArray, nonce: ByteArray, aad: ByteArray, ciphertext: ByteArray): ByteArray
    fun generateX25519KeyPair(): WaKeyPair
    fun x25519(privateKey: ByteArray, publicKey: ByteArray): ByteArray
}

/** HKDF-SHA256 exactly as the WhatsApp client derives the Noise keys. */
internal object WhatsAppCrypto {
    fun hkdf(
        inputKeyMaterial: ByteArray,
        salt: ByteArray,
        info: ByteArray = ByteArray(0),
        length: Int
    ): ByteArray {
        val pseudoRandomKey = WaPlatformCrypto.hmacSha256(salt, inputKeyMaterial)
        val output = ByteArray(length)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1

        while (offset < length) {
            val block = WaPlatformCrypto.hmacSha256(
                pseudoRandomKey,
                previous + info + byteArrayOf(counter.toByte())
            )
            val copied = minOf(block.size, length - offset)
            block.copyInto(output, offset, 0, copied)
            offset += copied
            previous = block
            counter++
        }

        return output
    }
}
