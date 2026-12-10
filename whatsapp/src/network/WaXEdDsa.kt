package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * XEdDSA over Curve25519, the signature scheme WhatsApp uses for identity and
 * signed-pre-key signatures.
 *
 * It is Ed25519 signing with a Montgomery private scalar: the nonce hash is
 * `SHA-512(random || clampedScalar || message)` and the Edwards public key's
 * sign bit is stored in the top bit of `s`. Implemented over `BigInteger` in
 * the platform source sets because the JCA has no XEdDSA.
 */
internal expect object WaXEdDsa {
    /**
     * Converts a Montgomery private scalar into its Montgomery public key
     * (`u = (1 + y) / (1 - y)` on the Edwards curve).
     */
    fun publicKey(privateKey: ByteArray): ByteArray

    fun sign(privateKey: ByteArray, message: ByteArray, random: ByteArray): ByteArray

    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean
}

/**
 * The key set a companion device presents while pairing: an identity key, a
 * signed pre-key and its signature.
 */
internal class WaIdentityKeys(
    val identityPrivateKey: ByteArray,
    val identityPublicKey: ByteArray,
    val signedPreKeyId: Int,
    val signedPreKey: ByteArray,
    val signedPreKeySignature: ByteArray
) {
    companion object {
        const val DefaultSignedPreKeyId = 1

        fun generate(): WaIdentityKeys {
            val identityPrivate = WaPlatformCrypto.randomBytes(32)
            val signedPreKeyPrivate = WaPlatformCrypto.randomBytes(32)
            val signedPreKey = WaXEdDsa.publicKey(signedPreKeyPrivate)
            val signature = WaXEdDsa.sign(
                privateKey = identityPrivate,
                message = signedPreKey,
                random = WaPlatformCrypto.randomBytes(32)
            )

            return WaIdentityKeys(
                identityPrivateKey = identityPrivate,
                identityPublicKey = WaXEdDsa.publicKey(identityPrivate),
                signedPreKeyId = DefaultSignedPreKeyId,
                signedPreKey = signedPreKey,
                signedPreKeySignature = signature
            )
        }
    }
}

/** Builds [WaDevicePairingData] from a generated identity key set. */
internal fun WaIdentityKeys.toDevicePairingData(
    registrationId: Int,
    buildHash: ByteArray,
    deviceProps: WaDeviceProps = WaDeviceProps(os = "Scrollix")
): WaDevicePairingData {
    return WaDevicePairingData(
        registrationId = registrationId,
        identityKey = identityPublicKey,
        signedPreKeyId = signedPreKeyId,
        signedPreKey = signedPreKey,
        signedPreKeySignature = signedPreKeySignature,
        buildHash = buildHash,
        deviceProps = deviceProps
    )
}
