package com.mrboomdev.scrollix.data.whatsapp.network

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WaXEdDsaTest {
    /**
     * Vector produced by the reference implementation and cross-checked
     * against JCA Ed25519 key derivation (the same scalar multiplication and
     * encoding, fed through the standard SHA-512 seed path).
     */
    @Test
    fun signatureMatchesReferenceVector() {
        val privateKey = hex(
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e5f"
        )
        val publicKey = hex(
            "8f40c5adb68f25624ae5b214ea767a6ec94d829d3d7b5e1ad1ba6f3e2138285f"
        )
        val expected = hex(
            "5487867c98f8b4ee36acc4c544859d6bd708b7576113b288bbe0361a0202b8ce" +
                "6ee3b7806e1f87a005daa9fdb16a7669a33f9eeef4e9c523e05ccc991331ce0f"
        )

        assertContentEquals(publicKey, WaXEdDsa.publicKey(privateKey))

        val signature = WaXEdDsa.sign(privateKey, "scrollix".encodeToByteArray(), ByteArray(32))
        assertContentEquals(expected, signature)
        assertTrue(WaXEdDsa.verify(publicKey, "scrollix".encodeToByteArray(), signature))
    }

    @Test
    fun verificationRejectsTampering() {
        val keys = WaIdentityKeys.generate()
        val message = "signed pre-key".encodeToByteArray()

        assertTrue(WaXEdDsa.verify(keys.identityPublicKey, keys.signedPreKey, keys.signedPreKeySignature))
        assertFalse(
            WaXEdDsa.verify(
                keys.identityPublicKey,
                "signed pre-keY".encodeToByteArray(),
                keys.signedPreKeySignature
            )
        )

        val tampered = keys.signedPreKeySignature.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertFalse(WaXEdDsa.verify(keys.identityPublicKey, keys.signedPreKey, tampered))
    }

    @Test
    fun generatedPairingDataIsSelfConsistent() {
        val keys = WaIdentityKeys.generate()
        val data = keys.toDevicePairingData(
            registrationId = 42,
            buildHash = byteArrayOf(2, 26, 48, 75)
        )

        assertContentEquals(keys.identityPublicKey, data.identityKey)
        assertTrue(WaXEdDsa.verify(data.identityKey, data.signedPreKey, data.signedPreKeySignature))
    }
}
