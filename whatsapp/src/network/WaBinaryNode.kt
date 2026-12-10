package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * A decoded WhatsApp binary node.
 *
 * Nodes carry either [children] or raw [content], never both; [tag] and the
 * attribute names/values are the strings the token dictionary expands to.
 */
internal class WaNode(
    val tag: String,
    val attributes: Map<String, String> = emptyMap(),
    val children: List<WaNode> = emptyList(),
    val content: ByteArray? = null
) {
    operator fun get(name: String): String? = attributes[name]

    override fun toString(): String {
        val attrs = if (attributes.isEmpty()) "" else attributes.entries.joinToString(
            prefix = " ",
            separator = " "
        ) { (key, value) -> "$key=\"$value\"" }

        return when {
            content != null -> "<$tag$attrs (${content.size} bytes)/>"
            children.isEmpty() -> "<$tag$attrs/>"
            else -> "<$tag$attrs>${children.size} children</$tag>"
        }
    }
}

/**
 * Decoder for WhatsApp's binary node format, matching the APK's
 * `TreeNodeReader` (`X.AnonymousClass114`).
 *
 * A node is a list size (counted as `attributes * 2 + 1`, plus one when the
 * node has children or content), then the tag, the attribute pairs, and one
 * extra byte that is either a list marker (children) or a content token.
 */
internal class WaBinaryReader(private val data: ByteArray) {
    private var position = 0

    /** Decodes the next top-level node, or null at the end of the buffer. */
    fun readNode(): WaNode? {
        if (position >= data.size) return null

        val size = readListSize(readByte())
        if (size == 0) return null

        val tagToken = readByte()
        // Token 2 is the stream-end marker and carries no node.
        if (tagToken == StreamEnd) return null

        val tag = readString(tagToken)
        val attributes = LinkedHashMap<String, String>((size - 1) / 2)
        repeat((size - 1) / 2) {
            val name = readString(readByte())
            attributes[name] = readString(readByte())
        }

        // Odd sizes stop at the attributes; even ones add children or content.
        if (size % 2 != 0) {
            return WaNode(tag = tag, attributes = attributes)
        }

        val marker = readByte()
        return when (marker) {
            ListEmpty, List8, List16 -> {
                val childCount = readListSize(marker)
                val children = ArrayList<WaNode>(childCount)
                repeat(childCount) {
                    children += requireNotNull(readNode()) { "Truncated node children" }
                }
                WaNode(tag = tag, attributes = attributes, children = children)
            }
            else -> {
                // A content token can be a plain token string or a byte string.
                val content = when (marker) {
                    Hex8, Nibble8, Binary8, Binary20, Binary32 -> readTaggedBytes(marker)
                    else -> readString(marker).encodeToByteArray()
                }
                WaNode(tag = tag, attributes = attributes, content = content)
            }
        }
    }

    private fun readListSize(header: Int): Int = when (header) {
        ListEmpty -> 0
        List8 -> readByte()
        List16 -> readInt16()
        else -> throw IllegalArgumentException("Invalid list size token $header")
    }

    private fun readString(token: Int): String {
        return when {
            token in 3..235 -> WaTokenDictionary.singleByte[token]
                ?: throw IllegalStateException("Unused token $token")
            token in 236..239 -> {
                val table = WaTokenDictionary.doubleByte[token - 236]
                table[readByte()]
            }
            token == JidPair -> {
                val user = readString(readByte())
                val server = readString(readByte())
                if (user.isEmpty()) "@$server" else "$user@$server"
            }
            token == Hex8 || token == Nibble8 -> unpackBytes(readByte()).decodeToString()
            token == Binary8 -> readBytes(readByte()).decodeToString()
            token == Binary20 -> {
                val first = readByte()
                readBytes(((first and 0x0f) shl 16) or readInt16()).decodeToString()
            }
            token == Binary32 -> readBytes(readInt32()).decodeToString()
            else -> throw IllegalStateException("Unknown binary token $token")
        }
    }

    private fun readTaggedBytes(token: Int): ByteArray {
        return when (token) {
            Hex8, Nibble8 -> unpackBytes(readByte())
            Binary8 -> readBytes(readByte())
            Binary20 -> {
                val first = readByte()
                readBytes(((first and 0x0f) shl 16) or readInt16())
            }
            Binary32 -> readBytes(readInt32())
            else -> throw IllegalStateException("Expected a byte string, got token $token")
        }
    }

    private fun readBytes(length: Int): ByteArray {
        require(length >= 0 && position + length <= data.size) {
            "Truncated binary node (need $length bytes at $position of ${data.size})"
        }
        return data.copyOfRange(position, position + length).also { position += length }
    }

    /**
     * Unpacks the nibble/hex encoding: each packed byte holds two values,
     * `0`-`9`, `A`-`F`, and `-`/`.` for 10 and 11. The length byte carries the
     * number of packed bytes in its low seven bits and an "odd character
     * count" flag in the high bit.
     */
    private fun unpackBytes(encodedLength: Int): ByteArray {
        val odd = encodedLength and 0x80 != 0
        val packed = readBytes(encodedLength and 0x7f)
        val digits = "0123456789ABCDEF"
        val output = ByteArray(packed.size * 2 - if (odd) 1 else 0)
        var index = 0

        for (byte in packed) {
            for (shift in intArrayOf(4, 0)) {
                if (index >= output.size) break
                val value = (byte.toInt() ushr shift) and 0x0f
                output[index++] = when (value) {
                    10 -> '-'.code.toByte()
                    11 -> '.'.code.toByte()
                    else -> digits[value].code.toByte()
                }
            }
        }

        return output
    }

    private fun readByte(): Int {
        require(position < data.size) { "Truncated binary node" }
        return data[position++].toInt() and 0xff
    }

    private fun readInt16(): Int = (readByte() shl 8) or readByte()

    private fun readInt32(): Int = (readByte() shl 24) or (readByte() shl 16) or (readByte() shl 8) or readByte()
}

private const val StreamEnd = 2
private const val ListEmpty = 0
private const val List8 = 248
private const val List16 = 249
private const val JidPair = 250
private const val Hex8 = 251
private const val Binary8 = 252
private const val Binary20 = 253
private const val Binary32 = 254
private const val Nibble8 = 255
