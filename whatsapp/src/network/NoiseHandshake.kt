package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * `Noise_XX_25519_AESGCM_SHA256` as WhatsApp implements it.
 *
 * Differences from the textbook Noise spec that the APK makes:
 *  - the handshake messages are protobuf envelopes ([HandshakeMessage]);
 *  - the AEAD associated data is the current handshake hash (the APK passes
 *    its hash state as the GCM AAD), not empty;
 *  - the prologue is the four-byte preamble `WA\x06\x03`, which is also written
 *    to the socket before the first frame.
 *
 * The transport keys are derived with HKDF over the final chaining key.
 */
internal class NoiseHandshake(
    val ephemeralKeyPair: WaKeyPair = WaPlatformCrypto.generateX25519KeyPair(),
    val staticKeyPair: WaKeyPair = WaPlatformCrypto.generateX25519KeyPair()
) {
    private var hash = WaPlatformCrypto.sha256(NoisePattern + NoisePrologue)
    private var chainingKey = NoisePattern
    private var cipher: NoiseCipherState? = null

    private var serverEphemeral: ByteArray? = null
    private var serverStaticKey: ByteArray? = null
    private var staticSent = false
    private var finishSent = false

    /** Builds the `ClientHello` protobuf. The caller frames and sends it. */
    fun createClientHello(): ByteArray {
        check(hash.size == 32)
        mixHash(ephemeralKeyPair.publicKey)
        return HandshakeMessage(
            clientHello = ClientHello(ephemeral = ephemeralKeyPair.publicKey)
        ).encode()
    }

    /**
     * Decrypts the server's static key and certificate chain. The returned
     * chain is parsed but not trusted until signature verification exists.
     */
    fun acceptServerHello(serverHello: ServerHello): ServerHandshake {
        require(serverHello.ephemeral.size == 32) { "Unexpected server ephemeral key size" }
        check(serverStaticKey == null) { "Server hello was already processed" }

        serverEphemeral = serverHello.ephemeral
        mixHash(serverHello.ephemeral)
        mixKey(dh(ephemeralKeyPair.privateKey, serverHello.ephemeral))

        val staticKey = decrypt(serverHello.static)
        require(staticKey.size == 32) { "Unexpected server static key size" }
        serverStaticKey = staticKey
        mixKey(dh(ephemeralKeyPair.privateKey, staticKey))

        val payload = decrypt(serverHello.payload)
        val chain = runCatching { CertChain.decode(payload) }.getOrNull()

        return ServerHandshake(
            staticKey = staticKey,
            certificateChain = chain,
            certificateBytes = payload
        )
    }

    /**
     * Builds the `ClientFinish` protobuf. [loginPayload] is the `ClientPayload`
     * protobuf; an empty array is a valid handshake that the server closes
     * right after because no login was attempted.
     */
    fun createClientFinish(loginPayload: ByteArray = ByteArray(0)): ByteArray {
        val serverEphemeral = requireNotNull(serverEphemeral) {
            "The server hello must be accepted first"
        }
        check(!finishSent) { "Client finish was already sent" }

        val encryptedStatic = encrypt(staticKeyPair.publicKey)
        staticSent = true

        mixKey(dh(staticKeyPair.privateKey, serverEphemeral))
        val encryptedPayload = encrypt(loginPayload)
        finishSent = true

        return HandshakeMessage(
            clientFinish = ClientFinish(
                static = encryptedStatic,
                payload = encryptedPayload
            )
        ).encode()
    }

    /** Returns the (client to server, server to client) transport keys. */
    fun transportKeys(): NoiseTransportKeys {
        check(finishSent) { "The handshake has not finished" }
        val output = WhatsAppCrypto.hkdf(
            inputKeyMaterial = ByteArray(0),
            salt = chainingKey,
            length = 64
        )
        return NoiseTransportKeys(
            sendKey = output.copyOfRange(0, 32),
            receiveKey = output.copyOfRange(32, 64)
        )
    }

    /** Set once the client static key has been written into the transcript. */
    val hasSentStaticKey: Boolean get() = staticSent

    private fun mixHash(data: ByteArray) {
        hash = WaPlatformCrypto.sha256(hash + data)
    }

    private fun mixKey(sharedSecret: ByteArray) {
        val output = WhatsAppCrypto.hkdf(sharedSecret, chainingKey, length = 64)
        chainingKey = output.copyOfRange(0, 32)
        cipher = NoiseCipherState(output.copyOfRange(32, 64))
    }

    private fun encrypt(plaintext: ByteArray): ByteArray {
        val state = cipher ?: return plaintext
        val ciphertext = state.encrypt(plaintext, hash)
        mixHash(ciphertext)
        return ciphertext
    }

    private fun decrypt(ciphertext: ByteArray): ByteArray {
        val state = cipher ?: return ciphertext
        val plaintext = state.decrypt(ciphertext, hash)
        mixHash(ciphertext)
        return plaintext
    }

    private fun dh(privateKey: ByteArray, publicKey: ByteArray): ByteArray {
        return WaPlatformCrypto.x25519(privateKey, publicKey)
    }
}

internal data class ServerHandshake(
    val staticKey: ByteArray,
    val certificateChain: CertChain?,
    val certificateBytes: ByteArray
)

internal data class NoiseTransportKeys(
    val sendKey: ByteArray,
    val receiveKey: ByteArray
)

/** AES-256-GCM with the Noise nonce: four zero bytes and a big-endian counter. */
internal class NoiseCipherState(private val key: ByteArray) {
    private var counter = 0L

    fun encrypt(plaintext: ByteArray, aad: ByteArray): ByteArray {
        val ciphertext = WaPlatformCrypto.aesGcmEncrypt(key, nonce(), aad, plaintext)
        counter++
        return ciphertext
    }

    fun decrypt(ciphertext: ByteArray, aad: ByteArray): ByteArray {
        val plaintext = WaPlatformCrypto.aesGcmDecrypt(key, nonce(), aad, ciphertext)
        counter++
        return plaintext
    }

    private fun nonce(): ByteArray {
        val nonce = ByteArray(12)
        var value = counter
        for (index in 11 downTo 4) {
            nonce[index] = (value and 0xff).toByte()
            value = value ushr 8
        }
        return nonce
    }
}

/** Encrypted, length-prefixed frames after the handshake has completed. */
internal class NoiseTransport(keys: NoiseTransportKeys) {
    private val sender = NoiseCipherState(keys.sendKey)
    private val receiver = NoiseCipherState(keys.receiveKey)

    fun encrypt(payload: ByteArray): ByteArray {
        val frame = sender.encrypt(payload, ByteArray(0))
        return int24(frame.size) + frame
    }

    fun decrypt(frame: ByteArray): ByteArray {
        return receiver.decrypt(frame, ByteArray(0))
    }
}

/** Four-byte preamble written before the client hello. */
internal val NoisePrologue: ByteArray = byteArrayOf('W'.code.toByte(), 'A'.code.toByte(), 0x06, 0x03)

/** The 32-byte handshake pattern, padded with zeros like the APK does. */
internal val NoisePattern: ByteArray =
    "Noise_XX_25519_AESGCM_SHA256".toByteArray(Charsets.UTF_8).copyOf(32)

internal fun int24(value: Int): ByteArray {
    require(value in 0..0xffffff) { "Frame is too large: $value" }
    return byteArrayOf(
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte()
    )
}

internal fun readInt24(bytes: ByteArray, offset: Int = 0): Int {
    require(bytes.size >= offset + 3) { "Truncated 24-bit integer" }
    return ((bytes[offset].toInt() and 0xff) shl 16) or
        ((bytes[offset + 1].toInt() and 0xff) shl 8) or
        (bytes[offset + 2].toInt() and 0xff)
}
