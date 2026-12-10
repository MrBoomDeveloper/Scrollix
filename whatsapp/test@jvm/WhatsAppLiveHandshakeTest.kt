package com.mrboomdev.scrollix.data.whatsapp.network

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Opt-in checks against the real WhatsApp server. They open a TLS connection,
 * complete the Noise handshake and decode the server's first binary node.
 *
 * Disabled by default because they need the network and talk to production:
 * `SCROLLIX_WHATSAPP_LIVE=1 ./kotlin test -m whatsapp`.
 *
 * Do not put real credentials here: the login attempt uses a placeholder
 * number that WhatsApp answers with a `<failure>` node.
 */
class WhatsAppLiveHandshakeTest {
    @Test
    fun handshakeAgainstTheRealServer() = runBlocking {
        if (System.getenv("SCROLLIX_WHATSAPP_LIVE") != "1") return@runBlocking

        val socket = openWhatsAppSocket(WhatsAppHost, WhatsAppPort)
        try {
            val connection = WhatsAppHandshakeClient(socket).perform()
            val chain = assertNotNull(connection.server.certificateChain)
            assertContentEquals(connection.server.staticKey, chain.leaf.details.key)
        } finally {
            socket.close()
        }
    }

    /**
     * A companion registration with random keys is understood by the server
     * but rejected, which pins the shape of the pairing payload. Real pairing
     * needs valid Signal identity keys and XEdDSA signatures.
     */
    @Test
    fun pairingWithUnsignedKeysIsRejected() = runBlocking {
        if (System.getenv("SCROLLIX_WHATSAPP_LIVE") != "1") return@runBlocking

        val payload = WaClientPayload(
            passive = true,
            userAgent = WaUserAgent(
                platform = WaPlatform.WEB,
                appVersion = WaAppVersion(primary = 2, secondary = 26, tertiary = 48, quaternary = 75),
                osVersion = "Chrome",
                manufacturer = "Google",
                device = "Chrome"
            ),
            webInfo = WaWebInfo(browser = "Chrome", browserVersion = "131.0.6778.86"),
            devicePairingData = WaDevicePairingData(
                registrationId = 1,
                identityKey = WaPlatformCrypto.randomBytes(32),
                signedPreKeyId = 1,
                signedPreKey = WaPlatformCrypto.randomBytes(32),
                signedPreKeySignature = WaPlatformCrypto.randomBytes(64),
                buildHash = byteArrayOf(2, 26, 48, 75),
                deviceProps = WaDeviceProps(os = "Scrollix")
            )
        )

        val socket = openWhatsAppSocket(WhatsAppHost, WhatsAppPort)
        try {
            val connection = WhatsAppHandshakeClient(socket, loginPayload = payload.encode()).perform()
            val node = assertNotNull(connection.receiveNode(), "The server sent no node")

            println("pairing node: $node attributes=${node.attributes}")
            assertEquals("failure", node.tag)
            assertEquals("405", node["reason"])
        } finally {
            socket.close()
        }
    }

    @Test
    fun unregisteredNumberGetsFailureNode() = runBlocking {
        if (System.getenv("SCROLLIX_WHATSAPP_LIVE") != "1") return@runBlocking

        val payload = WaClientPayload(
            username = 15551234567,
            pushName = "Scrollix",
            userAgent = WaUserAgent(
                platform = WaPlatform.ANDROID,
                appVersion = WaAppVersion(primary = 2, secondary = 26, tertiary = 48, quaternary = 75),
                osVersion = "14",
                manufacturer = "Google",
                device = "Pixel 7",
                osBuildNumber = "AP2A.240905.003",
                phoneId = "00000000-0000-0000-0000-000000000000",
                mcc = "310",
                mnc = "004",
                deviceBoard = "panther"
            )
        ).encode()

        val socket = openWhatsAppSocket(WhatsAppHost, WhatsAppPort)
        try {
            val connection = WhatsAppHandshakeClient(socket, loginPayload = payload).perform()
            val node = assertNotNull(connection.receiveNode(), "The server sent no node")

            println("node: $node attributes=${node.attributes}")
            assertEquals("failure", node.tag)
            assertEquals("401", node["reason"])
        } finally {
            socket.close()
        }
    }
}
