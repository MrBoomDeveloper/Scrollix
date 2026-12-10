package com.mrboomdev.scrollix.data.whatsapp.network

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Replays a handshake recorded against the live WhatsApp server
 * (`g.whatsapp.net:5222`). The transcript pins the protocol details that are
 * easy to get subtly wrong: the prologue, the AES-GCM associated data and the
 * nonce layout.
 */
class NoiseHandshakeTranscriptTest {
    /** Recorded client keys. */
    private val ephemeral = WaKeyPair(
        privateKey = hex(
            "e0f3270985088f164d60ecb7317a1784d0eee7eb095da87c3fb41cad0709334d"
        ),
        publicKey = hex(
            "e439d61ab70bac3d388d07d5091c808ec5e16d4b3c40f5730f24d05864ea2753"
        )
    )

    private val localStatic = WaKeyPair(
        privateKey = hex(
            "306f6c5c10b02b38cca371d17a4e6333e8051134d84367eb7ef84da1e693b877"
        ),
        publicKey = hex(
            "2030e7b8efe7a25d6faf080814318a81bc9a965f3baec5c459e74ebad1ce3355"
        )
    )

    /** The exact `HandshakeMessage` bytes the server answered with. */
    private val serverHelloFrame = hex(
            "1ad8020a2058f56c391ffe4377ef8bf126cb754e4454306545387b767e0415b716edfdf0" +
            "1b1230d3c9e757922196ec9f31acdeff9a19b62449c5239f828d5b596661c3c1281cf3f5" +
            "bc79247cf9a9fb36082415b13875be1a81027e7e65b0b4c66df5a73b5b2e5b66237a5f45" +
            "b45e1fad38c03d8499879c796581f9767df7c44d06388031a4475f8d2fcf98477f680372" +
            "cead16b0eab667047f13b402572fe2547260907608afbc2599efe166e834d07b0d8145c8" +
            "be6dc2559d4ed204d63122ea7983f6c1458763a5a9cd4eebbf497c0fde72c0cb6048d1aa" +
            "23d457519fcab905523a5a09b0740ce45b9c556f600c3f4b0ec816d2192ca62d2cde3924" +
            "a98f5d44fb8acdeaba632cdefb384b2145081bdc1bb5250edbf347455bf2ab80be3a9de2" +
            "91cc2b7acc98a537e275e6fa93122c8d909a8653765eb465f38f4d024351af572e4e8e3f" +
            "54c6e4c4221666f1194ec25be744c82d87ebe86ad03de0"
    )

    @Test
    fun recordedServerHelloDecryptsToTheSameKeys() {
        val handshake = NoiseHandshake(ephemeralKeyPair = ephemeral, staticKeyPair = localStatic)
        handshake.createClientHello()

        val message = HandshakeMessage.decode(serverHelloFrame)
        val serverHello = assertNotNull(message.serverHello)
        val server = handshake.acceptServerHello(serverHello)

        assertContentEquals(
            hex("08fdfce65459a75c566f014ce0cd817ec7dde32cd82501335bd9595c6e8b5c55"),
            server.staticKey
        )

        val chain = assertNotNull(server.certificateChain)
        assertContentEquals(server.staticKey, chain.leaf.details.key)
        assertEquals(chain.intermediate.details.serial, chain.leaf.details.issuerSerial)
        assertEquals(0L, chain.intermediate.details.issuerSerial)

        handshake.createClientFinish()
        val keys = handshake.transportKeys()

        assertContentEquals(
            hex("cfc724c4e5f256f5113b346791d58e4fa38b456cdc547917904a355e3ce6bbe0"),
            keys.sendKey
        )
        assertContentEquals(
            hex("b39ea05ec7fcdf573744da1a954f8c8b5701b8723deedce0d83fbde2eaff851e"),
            keys.receiveKey
        )
    }
}
