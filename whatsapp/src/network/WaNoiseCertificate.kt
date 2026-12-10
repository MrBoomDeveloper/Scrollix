package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * The certificate chain the server sends inside the encrypted handshake
 * payload.
 *
 * Layout (from the APK's `CertChain`/`NoiseCertificate`/`NoiseCertificateDetails`
 * protos): `CertChain { leaf = 1, intermediate = 2 }`, each entry is
 * `NoiseCertificate { details = 1, signature = 2 }`, and the details are
 * `NoiseCertificateDetails { serial = 1, issuerSerial = 2, key = 3,
 * notBefore = 4, notAfter = 5 }`.
 *
 * [verify] is intentionally not implemented yet: WhatsApp signs these with
 * XEdDSA over Curve25519, which needs the pinned `WhatsAppLongTerm1` key and a
 * curve25519 signature implementation. Until then callers must not treat a
 * parsed chain as trusted.
 */
internal data class CertChain(
    val leaf: NoiseCertificate,
    val intermediate: NoiseCertificate
) {
    companion object {
        fun decode(bytes: ByteArray): CertChain {
            val reader = WaProtoReader(bytes)
            var leaf: NoiseCertificate? = null
            var intermediate: NoiseCertificate? = null

            while (true) {
                val field = reader.nextField()
                if (field < 0) break
                when (field) {
                    1 -> leaf = NoiseCertificate.decode(reader.readBytes())
                    2 -> intermediate = NoiseCertificate.decode(reader.readBytes())
                    else -> reader.skip(reader.currentWireType())
                }
            }

            return CertChain(
                leaf = requireNotNull(leaf) { "Certificate chain without a leaf" },
                intermediate = requireNotNull(intermediate) { "Certificate chain without an intermediate" }
            )
        }
    }
}

internal data class NoiseCertificate(
    val detailsBytes: ByteArray,
    val signature: ByteArray
) {
    val details: NoiseCertificateDetails by lazy { NoiseCertificateDetails.decode(detailsBytes) }

    companion object {
        fun decode(bytes: ByteArray): NoiseCertificate {
            val reader = WaProtoReader(bytes)
            var details: ByteArray? = null
            var signature: ByteArray? = null

            while (true) {
                val field = reader.nextField()
                if (field < 0) break
                when (field) {
                    1 -> details = reader.readBytes()
                    2 -> signature = reader.readBytes()
                    else -> reader.skip(reader.currentWireType())
                }
            }

            return NoiseCertificate(
                detailsBytes = requireNotNull(details) { "Certificate without details" },
                signature = requireNotNull(signature) { "Certificate without a signature" }
            )
        }
    }
}

internal data class NoiseCertificateDetails(
    val serial: Long,
    val issuerSerial: Long,
    val key: ByteArray,
    val notBefore: Long,
    val notAfter: Long
) {
    companion object {
        fun decode(bytes: ByteArray): NoiseCertificateDetails {
            val reader = WaProtoReader(bytes)
            var serial = 0L
            var issuerSerial = 0L
            var key: ByteArray? = null
            var notBefore = 0L
            var notAfter = 0L

            while (true) {
                val field = reader.nextField()
                if (field < 0) break
                when (field) {
                    1 -> serial = reader.readVarint()
                    2 -> issuerSerial = reader.readVarint()
                    3 -> key = reader.readBytes()
                    4 -> notBefore = reader.readVarint()
                    5 -> notAfter = reader.readVarint()
                    else -> reader.skip(reader.currentWireType())
                }
            }

            return NoiseCertificateDetails(
                serial = serial,
                issuerSerial = issuerSerial,
                key = requireNotNull(key) { "Certificate details without a key" },
                notBefore = notBefore,
                notAfter = notAfter
            )
        }
    }
}
