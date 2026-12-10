package com.mrboomdev.scrollix.data.whatsapp.network

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WaProtoTest {
    @Test
    fun handshakeMessageRoundTrips() {
        val ephemeral = ByteArray(32) { it.toByte() }
        val static = ByteArray(32) { (it + 32).toByte() }
        val payload = byteArrayOf(1, 2, 3, 4, 5)

        val encoded = HandshakeMessage(
            clientFinish = ClientFinish(static = static, payload = payload)
        ).encode()

        val decoded = HandshakeMessage.decode(encoded)
        assertNull(decoded.clientHello)
        assertNull(decoded.serverHello)
        assertContentEquals(static, decoded.clientFinish?.static)
        assertContentEquals(payload, decoded.clientFinish?.payload)
    }

    @Test
    fun clientHelloCarriesEphemeralKey() {
        val ephemeral = ByteArray(32) { (0xff - it).toByte() }
        val decoded = HandshakeMessage.decode(
            HandshakeMessage(clientHello = ClientHello(ephemeral = ephemeral)).encode()
        )

        assertContentEquals(ephemeral, decoded.clientHello?.ephemeral)
    }

    @Test
    fun serverHelloSkipsUnknownFields() {
        val bytes = WaProtoWriter()
            .bytes(1, ByteArray(32) { 7 })
            .bytes(2, ByteArray(48) { 8 })
            .bytes(3, byteArrayOf(9))
            .varint(99, 123)
            .toByteArray()

        val decoded = ServerHello.decode(bytes)
        assertEquals(32, decoded.ephemeral.size)
        assertEquals(48, decoded.static.size)
        assertContentEquals(byteArrayOf(9), decoded.payload)
    }

    @Test
    fun varintsCoverMultiByteValues() {
        val writer = WaProtoWriter()
        writer.varint(1, 0)
        writer.varint(2, 127)
        writer.varint(3, 128)
        writer.varint(4, 1_000_000)

        val reader = WaProtoReader(writer.toByteArray())
        val values = mutableMapOf<Int, Long>()
        while (true) {
            val field = reader.nextField()
            if (field < 0) break
            values[field] = reader.readVarint()
        }

        assertEquals(mapOf(1 to 0L, 2 to 127L, 3 to 128L, 4 to 1_000_000L), values)
        assertTrue(values.isNotEmpty())
    }
}
