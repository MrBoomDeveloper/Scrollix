package com.mrboomdev.scrollix.data.whatsapp.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.io.IOException
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal actual suspend fun openWhatsAppSocket(
    host: String,
    port: Int
): WhatsAppSocket = withContext(Dispatchers.IO) {
    val address = InetSocketAddress(host, port)
    val socket = Socket()
    socket.connect(address, ConnectTimeoutMillis)
    socket.soTimeout = ReadTimeoutMillis

    val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory)
        .createSocket(socket, host, port, true) as SSLSocket

    // SNI and hostname verification, exactly as a normal HTTPS client.
    tls.sslParameters = tls.sslParameters.apply {
        endpointIdentificationAlgorithm = "HTTPS"
        serverNames = listOf(javax.net.ssl.SNIHostName(host))
    }
    tls.startHandshake()

    TlsWhatsAppSocket(tls)
}

private const val ConnectTimeoutMillis = 20_000
private const val ReadTimeoutMillis = 60_000

private class TlsWhatsAppSocket(private val socket: SSLSocket) : WhatsAppSocket {
    private val input = DataInputStream(socket.inputStream)
    private val output = socket.outputStream

    override suspend fun readFully(length: Int): ByteArray = withContext(Dispatchers.IO) {
        val bytes = ByteArray(length)
        input.readFully(bytes)
        bytes
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        output.write(bytes)
        output.flush()
    }

    override suspend fun close() = withContext(Dispatchers.IO) {
        try {
            socket.close()
        } catch (_: IOException) {
            // The connection may already be gone; closing must not throw.
        }
    }
}
