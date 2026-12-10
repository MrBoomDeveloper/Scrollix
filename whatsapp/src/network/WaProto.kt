package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * Minimal protobuf wire codec.
 *
 * WhatsApp wraps its Noise handshake in protobuf messages. Only the wire
 * format is needed (varints, length-delimited fields), so this module avoids a
 * protobuf runtime and its generated code.
 */
internal class WaProtoWriter(initialCapacity: Int = 64) {
    private var buffer = ByteArray(initialCapacity)
    private var size = 0

    fun varint(field: Int, value: Long): WaProtoWriter {
        tag(field, WireVarint)
        writeVarint(value)
        return this
    }

    fun bytes(field: Int, value: ByteArray): WaProtoWriter {
        tag(field, WireLengthDelimited)
        writeVarint(value.size.toLong())
        append(value)
        return this
    }

    fun bool(field: Int, value: Boolean): WaProtoWriter {
        return varint(field, if (value) 1L else 0L)
    }

    fun message(field: Int, value: ByteArray): WaProtoWriter {
        return bytes(field, value)
    }

    fun string(field: Int, value: String): WaProtoWriter {
        return bytes(field, value.encodeToByteArray())
    }

    fun toByteArray(): ByteArray = buffer.copyOf(size)

    private fun tag(field: Int, wireType: Int) {
        writeVarint(((field shl 3) or wireType).toLong())
    }

    private fun writeVarint(value: Long) {
        var remaining = value
        while (true) {
            val bits = (remaining and 0x7f).toInt()
            remaining = remaining ushr 7
            if (remaining == 0L) {
                append(bits)
                return
            }
            append(bits or 0x80)
        }
    }

    private fun append(value: Int) {
        ensure(size + 1)
        buffer[size++] = value.toByte()
    }

    private fun append(value: ByteArray) {
        ensure(size + value.size)
        value.copyInto(buffer, size)
        size += value.size
    }

    private fun ensure(needed: Int) {
        if (needed <= buffer.size) return
        var capacity = buffer.size
        while (capacity < needed) capacity *= 2
        buffer = buffer.copyOf(capacity)
    }
}

internal class WaProtoReader(private val data: ByteArray) {
    private var position = 0
    private var wireType = 0

    val hasMore: Boolean get() = position < data.size

    /** Reads the next tag and returns its field number, or -1 at the end. */
    fun nextField(): Int {
        if (!hasMore) return -1
        val tag = readVarint()
        wireType = (tag and 7L).toInt()
        return (tag ushr 3).toInt()
    }

    /** Wire type of the field whose tag [nextField] returned last. */
    fun currentWireType(): Int = wireType

    fun readBytes(): ByteArray {
        val length = readVarint().toInt()
        require(length >= 0 && position + length <= data.size) {
            "Truncated protobuf field"
        }
        return data.copyOfRange(position, position + length).also { position += length }
    }

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            require(position < data.size) { "Truncated protobuf varint" }
            val byte = data[position++].toInt() and 0xff
            result = result or ((byte and 0x7f).toLong() shl shift)
            if (byte and 0x80 == 0) return result
            shift += 7
            require(shift < 64) { "Protobuf varint is too long" }
        }
    }

    fun skip(wireType: Int) {
        when (wireType) {
            WireVarint -> readVarint()
            WireFixed64 -> position += 8
            WireLengthDelimited -> position += readVarint().toInt()
            WireFixed32 -> position += 4
            else -> throw IllegalArgumentException("Unsupported protobuf wire type $wireType")
        }
        require(position <= data.size) { "Truncated protobuf field" }
    }
}

internal const val WireVarint = 0
internal const val WireFixed64 = 1
internal const val WireLengthDelimited = 2
internal const val WireFixed32 = 5
