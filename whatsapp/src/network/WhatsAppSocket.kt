package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * The raw TLS stream below the Noise layer.
 *
 * WhatsApp's chat endpoint speaks TLS from the first byte; the Noise preamble
 * is written inside that TLS session.
 */
internal interface WhatsAppSocket {
    suspend fun readFully(length: Int): ByteArray
    suspend fun write(bytes: ByteArray)
    suspend fun close()
}

internal expect suspend fun openWhatsAppSocket(
    host: String,
    port: Int
): WhatsAppSocket

internal const val WhatsAppHost: String = "g.whatsapp.net"
internal const val WhatsAppPort: Int = 5222

/** Matches the APK: a frame that starts with this has no server hello. */
internal val WhatsAppResumeRejected: ByteArray = byteArrayOf('G'.code.toByte(), 'O'.code.toByte(), 'A'.code.toByte())
