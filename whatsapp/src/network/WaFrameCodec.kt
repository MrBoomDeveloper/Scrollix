package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * The plaintext of every transport frame starts with a compression flag:
 * `0` for a raw binary node, `2` for a zlib-deflated one (the APK's
 * `TreeNodeWriter` prepends exactly these bytes and wraps the payload with
 * `DeflaterOutputStream` for `2`).
 */
internal object WaFrameCodec {
    fun decode(payload: ByteArray): ByteArray {
        require(payload.isNotEmpty()) { "Empty transport frame" }

        return when (val flag = payload[0].toInt() and 0xff) {
            Uncompressed -> payload.copyOfRange(1, payload.size)
            Compressed -> WaPlatformZip.inflate(payload.copyOfRange(1, payload.size))
            else -> throw IllegalArgumentException("Unknown frame compression flag $flag")
        }
    }

    private const val Uncompressed = 0
    private const val Compressed = 2
}

internal expect object WaPlatformZip {
    fun inflate(data: ByteArray): ByteArray
}
