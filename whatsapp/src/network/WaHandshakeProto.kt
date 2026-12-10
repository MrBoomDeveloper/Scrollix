package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * Protobuf messages of the WhatsApp Noise handshake.
 *
 * Field numbers are taken from the generated classes in the WhatsApp APK
 * (`com.whatsapp` classes `HandshakeMessage`, `ClientHello`, `ServerHello`
 * and `ClientFinish`).
 */
internal data class HandshakeMessage(
    val clientHello: ClientHello? = null,
    val serverHello: ServerHello? = null,
    val clientFinish: ClientFinish? = null
) {
    fun encode(): ByteArray {
        val writer = WaProtoWriter()
        clientHello?.let { writer.message(ClientHelloField, it.encode()) }
        serverHello?.let { writer.message(ServerHelloField, it.encode()) }
        clientFinish?.let { writer.message(ClientFinishField, it.encode()) }
        return writer.toByteArray()
    }

    companion object {
        private const val ClientHelloField = 2
        private const val ServerHelloField = 3
        private const val ClientFinishField = 4

        fun decode(bytes: ByteArray): HandshakeMessage {
            val reader = WaProtoReader(bytes)
            var clientHello: ClientHello? = null
            var serverHello: ServerHello? = null
            var clientFinish: ClientFinish? = null

            while (true) {
                val field = reader.nextField()
                if (field < 0) break

                if (reader.currentWireType() != WireLengthDelimited) {
                    reader.skip(reader.currentWireType())
                    continue
                }

                when (field) {
                    ClientHelloField -> clientHello = ClientHello.decode(reader.readBytes())
                    ServerHelloField -> serverHello = ServerHello.decode(reader.readBytes())
                    ClientFinishField -> clientFinish = ClientFinish.decode(reader.readBytes())
                    else -> reader.skip(WireLengthDelimited)
                }
            }

            return HandshakeMessage(clientHello, serverHello, clientFinish)
        }
    }
}

/**
 * The client's first handshake message. Only [ephemeral] is used by this
 * client; the PQ fields belong to the ML-KEM variants that are not
 * implemented yet.
 */
internal data class ClientHello(
    val ephemeral: ByteArray,
    val static: ByteArray? = null,
    val payload: ByteArray? = null,
    val useExtended: Boolean = false,
    val pqMode: Int? = null,
    val extendedEphemeral: ByteArray? = null
) {
    fun encode(): ByteArray {
        val writer = WaProtoWriter()
        writer.bytes(1, ephemeral)
        static?.let { writer.bytes(2, it) }
        payload?.let { writer.bytes(3, it) }
        if (useExtended) writer.bool(4, true)
        pqMode?.let { writer.varint(9, it.toLong()) }
        extendedEphemeral?.let { writer.bytes(10, it) }
        return writer.toByteArray()
    }

    companion object {
        fun decode(bytes: ByteArray): ClientHello {
            val reader = WaProtoReader(bytes)
            var ephemeral: ByteArray? = null
            var static: ByteArray? = null
            var payload: ByteArray? = null
            var useExtended = false
            var pqMode: Int? = null
            var extendedEphemeral: ByteArray? = null

            while (true) {
                val field = reader.nextField()
                if (field < 0) break
                when (field) {
                    1 -> ephemeral = reader.readBytes()
                    2 -> static = reader.readBytes()
                    3 -> payload = reader.readBytes()
                    4 -> useExtended = reader.readVarint() != 0L
                    9 -> pqMode = reader.readVarint().toInt()
                    10 -> extendedEphemeral = reader.readBytes()
                    else -> reader.skip(reader.currentWireType())
                }
            }

            return ClientHello(
                ephemeral = requireNotNull(ephemeral) { "ClientHello without an ephemeral key" },
                static = static,
                payload = payload,
                useExtended = useExtended,
                pqMode = pqMode,
                extendedEphemeral = extendedEphemeral
            )
        }
    }
}

/** The server's reply: its ephemeral key, encrypted static key and cert chain. */
internal data class ServerHello(
    val ephemeral: ByteArray,
    val static: ByteArray,
    val payload: ByteArray,
    val extendedStatic: ByteArray? = null,
    val paddingBytes: ByteArray? = null,
    val extendedCiphertext: ByteArray? = null
) {
    fun encode(): ByteArray {
        val writer = WaProtoWriter()
        writer.bytes(1, ephemeral)
        writer.bytes(2, static)
        writer.bytes(3, payload)
        extendedStatic?.let { writer.bytes(4, it) }
        paddingBytes?.let { writer.bytes(5, it) }
        extendedCiphertext?.let { writer.bytes(6, it) }
        return writer.toByteArray()
    }

    companion object {
        fun decode(bytes: ByteArray): ServerHello {
            val reader = WaProtoReader(bytes)
            var ephemeral: ByteArray? = null
            var static: ByteArray? = null
            var payload: ByteArray? = null
            var extendedStatic: ByteArray? = null
            var paddingBytes: ByteArray? = null
            var extendedCiphertext: ByteArray? = null

            while (true) {
                val field = reader.nextField()
                if (field < 0) break
                when (field) {
                    1 -> ephemeral = reader.readBytes()
                    2 -> static = reader.readBytes()
                    3 -> payload = reader.readBytes()
                    4 -> extendedStatic = reader.readBytes()
                    5 -> paddingBytes = reader.readBytes()
                    6 -> extendedCiphertext = reader.readBytes()
                    else -> reader.skip(reader.currentWireType())
                }
            }

            return ServerHello(
                ephemeral = requireNotNull(ephemeral) { "ServerHello without an ephemeral key" },
                static = requireNotNull(static) { "ServerHello without a static key" },
                payload = requireNotNull(payload) { "ServerHello without a certificate payload" },
                extendedStatic = extendedStatic,
                paddingBytes = paddingBytes,
                extendedCiphertext = extendedCiphertext
            )
        }
    }
}

/** The client's final handshake message, carrying its static key and login payload. */
internal data class ClientFinish(
    val static: ByteArray,
    val payload: ByteArray,
    val extendedCiphertext: ByteArray? = null,
    val paddedBytes: ByteArray? = null,
    val simulateXxkemFs: Boolean = false
) {
    fun encode(): ByteArray {
        val writer = WaProtoWriter()
        writer.bytes(1, static)
        writer.bytes(2, payload)
        extendedCiphertext?.let { writer.bytes(3, it) }
        paddedBytes?.let { writer.bytes(4, it) }
        if (simulateXxkemFs) writer.bool(5, true)
        return writer.toByteArray()
    }

    companion object {
        fun decode(bytes: ByteArray): ClientFinish {
            val reader = WaProtoReader(bytes)
            var static: ByteArray? = null
            var payload: ByteArray? = null
            var extendedCiphertext: ByteArray? = null
            var paddedBytes: ByteArray? = null
            var simulateXxkemFs = false

            while (true) {
                val field = reader.nextField()
                if (field < 0) break
                when (field) {
                    1 -> static = reader.readBytes()
                    2 -> payload = reader.readBytes()
                    3 -> extendedCiphertext = reader.readBytes()
                    4 -> paddedBytes = reader.readBytes()
                    5 -> simulateXxkemFs = reader.readVarint() != 0L
                    else -> reader.skip(reader.currentWireType())
                }
            }

            return ClientFinish(
                static = requireNotNull(static) { "ClientFinish without a static key" },
                payload = requireNotNull(payload) { "ClientFinish without a payload" },
                extendedCiphertext = extendedCiphertext,
                paddedBytes = paddedBytes,
                simulateXxkemFs = simulateXxkemFs
            )
        }
    }
}
