package com.mrboomdev.scrollix.data.whatsapp.network

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WaPairingTest {
    @Test
    fun writerUsesDictionaryTokens() {
        val encoded = WaBinaryWriter.encode(
            WaNode(
                tag = "iq",
                attributes = mapOf("type" to "get", "id" to "1"),
                children = listOf(WaNode(tag = "ping"))
            )
        )

        // 248 (list8), 6 (two attributes and one child), then the "iq" token.
        assertEquals(248.toByte(), encoded[0])
        assertEquals(6.toByte(), encoded[1])
        assertEquals(25.toByte(), encoded[2])

        val decoded = assertNotNull(WaBinaryReader(encoded).readNode())
        assertEquals("iq", decoded.tag)
        assertEquals("get", decoded["type"])
        assertEquals("ping", decoded.children.single().tag)
    }

    @Test
    fun writerRoundTripsBinaryContent() {
        val content = ByteArray(300) { (it % 251).toByte() }
        val node = WaNode("registration", content = content)

        val decoded = assertNotNull(
            WaBinaryReader(WaBinaryWriter.encode(node)).readNode()
        )

        assertEquals("registration", decoded.tag)
        assertContentEquals(content, decoded.content)
    }

    @Test
    fun pairingNodeCarriesRegistrationAndRefs() {
        val refs = WaPairing.createRefs(count = 2)
        val payload = WaClientPayload(
            passive = true,
            userAgent = WaUserAgent(
                platform = WaPlatform.WEB,
                appVersion = WaAppVersion(2, 26, 48, 75),
                osVersion = "Chrome",
                manufacturer = "Google",
                device = "Chrome"
            ),
            webInfo = WaWebInfo(browser = "Chrome", browserVersion = "131.0.6778.86"),
            devicePairingData = WaDevicePairingData(
                registrationId = 1234,
                identityKey = ByteArray(32) { 1 },
                signedPreKeyId = 1,
                signedPreKey = ByteArray(32) { 2 },
                signedPreKeySignature = ByteArray(64) { 3 },
                buildHash = byteArrayOf(2, 26, 48, 75),
                deviceProps = WaDeviceProps(os = "Scrollix")
            )
        )

        val node = WaPairing.registrationNode(
            messageId = "0123456789abcdef0123",
            payload = payload,
            refs = refs
        )

        val decoded = assertNotNull(WaBinaryReader(WaBinaryWriter.encode(node)).readNode())
        assertEquals("iq", decoded.tag)
        assertEquals("encrypt", decoded["xmlns"])
        assertEquals(2, decoded.children.size)

        val registration = decoded.children[0]
        assertEquals("registration", registration.tag)
        assertTrue((registration.content?.size ?: 0) > 0)

        val pairDevice = decoded.children[1]
        assertEquals("pair-device", pairDevice.tag)
        assertEquals(2, pairDevice.children.size)
        pairDevice.children.forEachIndexed { index, ref ->
            assertEquals("ref", ref.tag)
            assertContentEquals(refs[index], ref.content)
        }
    }

    @Test
    fun devicePairingDataUsesApkFieldNumbers() {
        val data = WaDevicePairingData(
            registrationId = 0x01020304,
            identityKey = ByteArray(32),
            signedPreKeyId = 0x000102,
            signedPreKey = ByteArray(32),
            signedPreKeySignature = ByteArray(64),
            buildHash = byteArrayOf(2, 26, 48, 75),
            deviceProps = WaDeviceProps(os = "Scrollix")
        )

        val fields = mutableMapOf<Int, ByteArray>()
        val reader = WaProtoReader(data.encode())
        while (true) {
            val field = reader.nextField()
            if (field < 0) break
            if (reader.currentWireType() == WireLengthDelimited) {
                fields[field] = reader.readBytes()
            } else {
                reader.skip(reader.currentWireType())
            }
        }

        assertContentEquals(byteArrayOf(1, 2, 3, 4), fields[1])
        assertContentEquals(byteArrayOf(0x05), fields[2])
        assertEquals(32, fields[3]?.size)
        assertContentEquals(byteArrayOf(0, 1, 2), fields[4])
        assertEquals(32, fields[5]?.size)
        assertEquals(64, fields[6]?.size)
        assertContentEquals(byteArrayOf(2, 26, 48, 75), fields[7])
        assertTrue((fields[8]?.size ?: 0) > 0)
    }
}
