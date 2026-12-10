package com.mrboomdev.scrollix.data.whatsapp.network

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class WhatsAppCryptoTest {
    @Test
    fun hkdfMatchesRfc5869TestCase1() {
        val okm = WhatsAppCrypto.hkdf(
            inputKeyMaterial = hex("0b".repeat(22)),
            salt = hex("000102030405060708090a0b0c"),
            info = hex("f0f1f2f3f4f5f6f7f8f9"),
            length = 42
        )

        assertEquals(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf" +
                "34007208d5b887185865",
            okm.toHex()
        )
    }

    /** RFC 7748 section 6.1, the Alice/Bob key exchange vector. */
    @Test
    fun x25519MatchesRfc7748() {
        val alicePrivate = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
        val bobPublic = hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f")

        val shared = WaPlatformCrypto.x25519(alicePrivate, bobPublic)

        assertContentEquals(
            hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742"),
            shared
        )
    }

    @Test
    fun generatedKeyPairAgreesWithItself() {
        val alice = WaPlatformCrypto.generateX25519KeyPair()
        val bob = WaPlatformCrypto.generateX25519KeyPair()

        val aliceShared = WaPlatformCrypto.x25519(alice.privateKey, bob.publicKey)
        val bobShared = WaPlatformCrypto.x25519(bob.privateKey, alice.publicKey)

        assertEquals(32, alice.publicKey.size)
        assertContentEquals(aliceShared, bobShared)
    }
}

internal fun hex(value: String): ByteArray {
    require(value.length % 2 == 0) { "Hex string has an odd length" }
    return ByteArray(value.length / 2) { index ->
        value.substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }
}

internal fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    return buildString(size * 2) {
        for (byte in this@toHex) {
            val value = byte.toInt() and 0xff
            append(digits[value ushr 4])
            append(digits[value and 0x0f])
        }
    }
}
