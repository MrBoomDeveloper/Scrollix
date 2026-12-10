package com.mrboomdev.scrollix.data.whatsapp.network

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WaBinaryNodeTest {
    /**
     * Exactly what `g.whatsapp.net` answered to a login attempt:
     * `<failure reason="401" location="rva"/>`. The plaintext starts with the
     * `2` compression flag of a deflated frame (`f8 05 ...` is the node).
     */
    @Test
    fun decodesRecordedFailureNode() {
        val bytes = hex("f805ee3cec2e8d3dfc03727661")

        val node = assertNotNull(WaBinaryReader(bytes).readNode())
        assertEquals("failure", node.tag)
        assertEquals("401", node["reason"])
        assertEquals("rva", node["location"])
        assertNull(node.content)
        assertEquals(0, node.children.size)
    }

    @Test
    fun decodesNestedChildren() {
        val bytes = Encoder().apply {
            nodeWithChildren("iq", mapOf("type" to "get", "id" to "1"), childCount = 1) {
                node("ping", emptyMap())
            }
        }.toByteArray()

        val node = assertNotNull(WaBinaryReader(bytes).readNode())
        assertEquals("iq", node.tag)
        assertEquals("get", node["type"])
        assertEquals(1, node.children.size)
        assertEquals("ping", node.children.single().tag)
        assertNull(node.children.single().content)
    }

    @Test
    fun tokenTablesCoverBothRanges() {
        assertEquals(236, WaTokenDictionary.singleByte.size)
        assertEquals(4, WaTokenDictionary.doubleByte.size)
        assertEquals("failure", WaTokenDictionary.doubleByte[2][0x3c])
        assertEquals("reason", WaTokenDictionary.doubleByte[0][0x2e])
        assertEquals("401", WaTokenDictionary.singleByte[0x8d])
    }

    /** Minimal binary-node writer, used only to feed the decoder in tests. */
    private class Encoder {
        private val output = ArrayList<Byte>()

        fun node(tag: String, attributes: Map<String, String>) {
            listSize(attributes.size * 2 + 1)
            writeNodeBody(tag, attributes)
        }

        fun nodeWithChildren(
            tag: String,
            attributes: Map<String, String>,
            childCount: Int,
            block: Encoder.() -> Unit
        ) {
            listSize(attributes.size * 2 + 2)
            writeNodeBody(tag, attributes)
            listSize(childCount)
            block()
        }

        fun toByteArray(): ByteArray = output.toByteArray()

        private fun writeNodeBody(tag: String, attributes: Map<String, String>) {
            writeString(tag)
            attributes.forEach { (key, value) ->
                writeString(key)
                writeString(value)
            }
        }

        private fun listSize(size: Int) {
            if (size == 0) {
                output += 0
            } else {
                output += 248.toByte()
                output += size.toByte()
            }
        }

        private fun write(bytes: ByteArray) = bytes.forEach { output += it }

        private fun writeString(value: String) {
            val bytes = value.encodeToByteArray()
            output += 252.toByte()
            output += bytes.size.toByte()
            write(bytes)
        }
    }
}
