package com.mrboomdev.scrollix.data.model

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UploadProgressStoreTest {
    private val userPath = "/data/user/0/com.mrboomdev.scrollix/cache/upload.bin"
    private val dataPath = "/data/data/com.mrboomdev.scrollix/cache/upload.bin"

    @AfterTest
    fun cleanUp() {
        UploadProgressStore.clear(userPath)
        UploadProgressStore.clear(dataPath)
    }

    @Test
    fun `android data aliases share upload progress`() {
        UploadProgressStore.report(userPath, 0.4f)

        assertEquals(0.4f, UploadProgressStore.progress.value[dataPath])
        assertEquals(0.4f, UploadProgressStore.progress.value[userPath])
    }

    @Test
    fun `clearing one alias clears both`() {
        UploadProgressStore.report(dataPath, 0.75f)
        UploadProgressStore.clear(userPath)

        assertNull(UploadProgressStore.progress.value[dataPath])
        assertNull(UploadProgressStore.progress.value[userPath])
    }
}
