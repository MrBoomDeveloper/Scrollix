package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * Runs the client side of the WhatsApp Noise handshake over a TLS socket.
 *
 * The returned [WhatsAppConnection] speaks the encrypted transport, but its
 * login payload is empty for now: registration/login (`ClientPayload`) is the
 * next milestone, so the server closes the connection right after the
 * handshake.
 */
internal class WhatsAppHandshakeClient(
    private val socket: WhatsAppSocket,
    private val handshake: NoiseHandshake = NoiseHandshake(),
    private val loginPayload: ByteArray = ByteArray(0)
) {
    suspend fun perform(): WhatsAppConnection {
        val clientHello = handshake.createClientHello()
        socket.write(NoisePrologue + int24(clientHello.size) + clientHello)

        val serverHeader = socket.readFully(3)
        require(!serverHeader.contentEquals(WhatsAppResumeRejected)) {
            "The server rejected the noise handshake"
        }

        val frame = socket.readFully(readInt24(serverHeader))
        val message = HandshakeMessage.decode(frame)
        val serverHello = requireNotNull(message.serverHello) {
            "The server did not send a server hello"
        }

        val server = handshake.acceptServerHello(serverHello)
        val clientFinish = handshake.createClientFinish(loginPayload)
        socket.write(int24(clientFinish.size) + clientFinish)

        return WhatsAppConnection(
            socket = socket,
            transport = NoiseTransport(handshake.transportKeys()),
            server = server
        )
    }
}

private const val FrameUncompressed = 0

internal class WhatsAppConnection(
    private val socket: WhatsAppSocket,
    private val transport: NoiseTransport,
    val server: ServerHandshake
) {
    /** Sends one encrypted transport frame. */
    suspend fun send(payload: ByteArray) {
        socket.write(transport.encrypt(payload))
    }

    /**
     * Reads the next encrypted frame. The plaintext is an encrypted binary
     * node; decoding it needs the token dictionary, which is not implemented
     * yet.
     */
    suspend fun receive(): ByteArray {
        val header = socket.readFully(3)
        val frame = socket.readFully(readInt24(header))
        return transport.decrypt(frame)
    }

    /** Sends one binary node, prefixed with the "not compressed" flag. */
    suspend fun send(node: WaNode) {
        val body = WaBinaryWriter.encode(node)
        socket.write(transport.encrypt(byteArrayOf(FrameUncompressed.toByte()) + body))
    }

    /**
     * Reads and decodes the next server node, or null when the server closes
     * the connection without sending one.
     */
    suspend fun receiveNode(): WaNode? {
        val header = socket.readFully(3)
        if (header.contentEquals(WhatsAppResumeRejected)) return null
        val frame = socket.readFully(readInt24(header))
        val plaintext = WaFrameCodec.decode(transport.decrypt(frame))
        return WaBinaryReader(plaintext).readNode()
    }

    suspend fun close() {
        socket.close()
    }
}
