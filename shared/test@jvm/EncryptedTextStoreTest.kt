package com.mrboomdev.scrollix.data.storage

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EncryptedTextStoreTest {
    private val keyDirectory: File = File.createTempFile("scrollix-keystore", "").let { file ->
        file.delete()
        file.mkdirs()
        file
    }

    @BeforeTest
    fun useTemporaryKeyDirectory() {
        System.setProperty("scrollix.keystore.dir", keyDirectory.absolutePath)
    }

    @AfterTest
    fun cleanup() {
        System.clearProperty("scrollix.keystore.dir")
        keyDirectory.deleteRecursively()
    }

    @Test
    fun `a written token is not readable in the file`() {
        val storage = MemoryStorage()
        val token = "vk1.a.SECRET-ACCESS-TOKEN"

        EncryptedTextStore.write(storage, "vk/1/session.json", token)

        val raw = assertNotNull(storage.readBytes("vk/1/session.json"))
        assertFalse(String(raw, Charsets.UTF_8).contains("SECRET"))
        assertEquals(token, EncryptedTextStore.read(storage, "vk/1/session.json"))
    }

    @Test
    fun `a legacy plaintext session is handed back and migrated in place`() {
        val storage = MemoryStorage()
        storage.writeText("vk/1/session.json", "{\"token\":\"legacy-token\"}")

        assertEquals(
            "{\"token\":\"legacy-token\"}",
            EncryptedTextStore.read(storage, "vk/1/session.json")
        )

        // The same read migrated the file: a second read goes through the key,
        // and the secret is no longer stored in the clear.
        val migrated = assertNotNull(storage.readBytes("vk/1/session.json"))
        assertFalse(String(migrated, Charsets.UTF_8).contains("legacy-token"))
        assertEquals(
            "{\"token\":\"legacy-token\"}",
            EncryptedTextStore.read(storage, "vk/1/session.json")
        )
    }

    @Test
    fun `a missing file reads as a signed-out account`() {
        assertNull(EncryptedTextStore.read(MemoryStorage(), "vk/1/session.json"))
    }

    @Test
    fun `a payload without our magic is treated as legacy text`() {
        val storage = MemoryStorage()
        storage.writeBytes("max/1/session.json", byteArrayOf(0x53, 0x4C, 0x58))

        // Too short to be a sealed box: read as text rather than failing.
        assertTrue(EncryptedTextStore.read(storage, "max/1/session.json") != null)
    }

    @Test
    fun `deleting removes the sealed file`() {
        val storage = MemoryStorage()
        EncryptedTextStore.write(storage, "vk/1/session.json", "token")

        EncryptedTextStore.delete(storage, "vk/1/session.json")

        assertNull(EncryptedTextStore.read(storage, "vk/1/session.json"))
    }

    private class MemoryStorage : PlatformStorage {
        private val files = mutableMapOf<String, ByteArray>()

        override val rootDirectory: String = "/memory"

        override fun readText(relativePath: String): String? =
            files[relativePath]?.let { bytes -> String(bytes, Charsets.UTF_8) }

        override fun writeText(relativePath: String, text: String) {
            files[relativePath] = text.toByteArray()
        }

        override fun readBytes(relativePath: String): ByteArray? = files[relativePath]?.copyOf()

        override fun writeBytes(relativePath: String, bytes: ByteArray) {
            files[relativePath] = bytes.copyOf()
        }

        override fun delete(relativePath: String) {
            files.remove(relativePath)
        }

        override fun ensureDirectory(relativePath: String): String = "$rootDirectory/$relativePath"

        override fun absolutePath(relativePath: String): String = "$rootDirectory/$relativePath"

        override fun exists(relativePath: String): Boolean = files.containsKey(relativePath)

        override fun listFiles(relativePath: String): List<String> = files.keys.toList()

        override fun size(relativePath: String): Long = files.values.sumOf { it.size.toLong() }
    }
}
