package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * `DevicePairingData`, the companion keys a new device offers during QR
 * pairing. Field numbers from the APK (`X.C1mB`).
 *
 * The server validates these cryptographically: random [identityKey] and
 * [signedPreKeySignature] values are answered with a `<failure reason="405">`.
 * [WaIdentityKeys] and [WaXEdDsa] produce a valid bundle, but the server still
 * answers 405, so another part of the pairing payload or flow is still off.
 */
internal data class WaDevicePairingData(
    val registrationId: Int,
    val identityKey: ByteArray,
    val signedPreKeyId: Int,
    val signedPreKey: ByteArray,
    val signedPreKeySignature: ByteArray,
    val buildHash: ByteArray,
    val deviceProps: WaDeviceProps,
    val keyType: ByteArray = byteArrayOf(KeyTypeSignal)
) {
    init {
        require(identityKey.size == 32) { "Identity key must be 32 bytes" }
        require(signedPreKey.size == 32) { "Signed pre-key must be 32 bytes" }
        require(signedPreKeySignature.size == 64) { "Signed pre-key signature must be 64 bytes" }
    }

    fun encode(): ByteArray {
        val writer = WaProtoWriter(160)
        writer.bytes(RegistrationIdField, registrationId.toFixed(4))
        writer.bytes(KeyTypeField, keyType)
        writer.bytes(IdentityKeyField, identityKey)
        writer.bytes(SignedPreKeyIdField, signedPreKeyId.toFixed(3))
        writer.bytes(SignedPreKeyField, signedPreKey)
        writer.bytes(SignedPreKeySignatureField, signedPreKeySignature)
        writer.bytes(BuildHashField, buildHash)
        writer.message(DevicePropsField, deviceProps.encode())
        return writer.toByteArray()
    }

    private companion object {
        const val RegistrationIdField = 1
        const val KeyTypeField = 2
        const val IdentityKeyField = 3
        const val SignedPreKeyIdField = 4
        const val SignedPreKeyField = 5
        const val SignedPreKeySignatureField = 6
        const val BuildHashField = 7
        const val DevicePropsField = 8

        /** `KEY_BUNDLE_TYPE`, the only key type current clients use. */
        const val KeyTypeSignal = 0x05.toByte()
    }
}

/** `DeviceProps` (`X.C1vK`). */
internal data class WaDeviceProps(
    val os: String,
    val platformType: Int = PlatformChrome,
    val requireFullSync: Boolean = false
) {
    fun encode(): ByteArray {
        val writer = WaProtoWriter(48)
        writer.string(OsField, os)
        writer.varint(PlatformTypeField, platformType.toLong())
        if (requireFullSync) writer.bool(RequireFullSyncField, true)
        return writer.toByteArray()
    }

    companion object {
        /** `DeviceProps.PlatformType.CHROME`. */
        const val PlatformChrome = 1

        private const val OsField = 1
        private const val PlatformTypeField = 3
        private const val RequireFullSyncField = 4
    }
}

/**
 * Builds the companion-pairing request: an `iq` carrying the registration
 * `ClientPayload` and the rotating pair-device refs that the QR code encodes.
 */
internal object WaPairing {
    const val RefLength = 32

    fun registrationNode(
        messageId: String,
        payload: WaClientPayload,
        refs: List<ByteArray>
    ): WaNode {
        require(refs.isNotEmpty()) { "Pairing needs at least one ref" }
        require(refs.all { it.size == RefLength }) { "A pairing ref is 32 bytes" }

        return WaNode(
            tag = "iq",
            attributes = linkedMapOf(
                "id" to messageId,
                "to" to "s.whatsapp.net",
                "type" to "set",
                "xmlns" to "encrypt"
            ),
            children = listOf(
                WaNode(tag = "registration", content = payload.encode()),
                WaNode(
                    tag = "pair-device",
                    children = refs.map { WaNode(tag = "ref", content = it) }
                )
            )
        )
    }

    /** Random refs for the QR rotating codes, like the APK generates. */
    fun createRefs(count: Int = 2): List<ByteArray> {
        return List(count) { WaPlatformCrypto.randomBytes(RefLength) }
    }
}

private fun Int.toFixed(bytes: Int): ByteArray {
    return ByteArray(bytes) { index -> (this ushr ((bytes - 1 - index) * 8)).toByte() }
}
