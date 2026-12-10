package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * Encodes nodes for the WhatsApp server, mirroring the APK's
 * `TreeNodeWriter` (`X.C00401ne`): known tags and attribute names are replaced
 * with dictionary tokens, everything else is written as a byte string.
 */
internal object WaBinaryWriter {
    fun encode(node: WaNode): ByteArray {
        val output = ByteArraySink()
        writeNode(node, output)
        return output.toByteArray()
    }

    private fun writeNode(node: WaNode, output: ByteArraySink) {
        val attributes = node.attributes.entries.toList()
        val hasPayload = node.content != null || node.children.isNotEmpty()

        writeListSize(attributes.size * 2 + 1 + if (hasPayload) 1 else 0, output)
        writeString(node.tag, output)

        for ((key, value) in attributes) {
            writeString(key, output)
            writeString(value, output)
        }

        when {
            node.content != null -> writeBytes(node.content, output)
            node.children.isNotEmpty() -> {
                writeListSize(node.children.size, output)
                node.children.forEach { writeNode(it, output) }
            }
        }
    }

    private fun writeListSize(size: Int, output: ByteArraySink) {
        when {
            size == 0 -> output.write(ListEmpty)
            size < 256 -> {
                output.write(List8)
                output.write(size)
            }
            size < 65536 -> {
                output.write(List16)
                output.write(size ushr 8)
                output.write(size and 0xff)
            }
            else -> throw IllegalArgumentException("Node list is too long: $size")
        }
    }

    private fun writeString(value: String, output: ByteArraySink) {
        val token = WaTokenLookup.tokenFor(value)
        if (token != null) {
            output.write(token)
            return
        }
        writeBytes(value.encodeToByteArray(), output)
    }

    private fun writeBytes(value: ByteArray, output: ByteArraySink) {
        when {
            value.size < 256 -> {
                output.write(Binary8)
                output.write(value.size)
            }
            value.size < 1 shl 20 -> {
                output.write(Binary20)
                output.write((value.size ushr 16) and 0x0f)
                output.write((value.size ushr 8) and 0xff)
                output.write(value.size and 0xff)
            }
            else -> {
                output.write(Binary32)
                output.write((value.size ushr 24) and 0xff)
                output.write((value.size ushr 16) and 0xff)
                output.write((value.size ushr 8) and 0xff)
                output.write(value.size and 0xff)
            }
        }
        output.write(value)
    }
}

/** Reverse index of [WaTokenDictionary]: string to its encoded token bytes. */
internal object WaTokenLookup {
    private val tokens: Map<String, ByteArray> by lazy {
        val map = HashMap<String, ByteArray>(1536)

        WaTokenDictionary.singleByte.forEachIndexed { index, value ->
            if (index in 1..235 && !value.isNullOrEmpty()) {
                map.putIfAbsent(value, byteArrayOf(index.toByte()))
            }
        }

        WaTokenDictionary.doubleByte.forEachIndexed { tableIndex, table ->
            val primary = 236 + tableIndex
            table.forEachIndexed { secondary, value ->
                if (value.isNotEmpty()) {
                    map.putIfAbsent(
                        value,
                        byteArrayOf(primary.toByte(), secondary.toByte())
                    )
                }
            }
        }

        map
    }

    fun tokenFor(value: String): ByteArray? = tokens[value]
}

/** Minimal growable byte sink, avoids a dependency on `java.io`. */
internal class ByteArraySink(initialCapacity: Int = 256) {
    private var buffer = ByteArray(initialCapacity)
    private var size = 0

    fun write(byte: Int) {
        ensure(size + 1)
        buffer[size++] = byte.toByte()
    }

    fun write(bytes: ByteArray) {
        ensure(size + bytes.size)
        bytes.copyInto(buffer, size)
        size += bytes.size
    }

    fun toByteArray(): ByteArray = buffer.copyOf(size)

    private fun ensure(needed: Int) {
        if (needed <= buffer.size) return
        var capacity = buffer.size
        while (capacity < needed) capacity *= 2
        buffer = buffer.copyOf(capacity)
    }
}

private const val ListEmpty = 0
private const val List8 = 248
private const val List16 = 249
private const val Binary8 = 252
private const val Binary20 = 253
private const val Binary32 = 254
