package com.mrboomdev.scrollix.data.storage

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecentMediaProtectionTest {

    @Test
    fun `a file read just now is protected from eviction`() {
        CacheStore.markMediaUsed("recent-test/abc", now = 1_000L)

        val protected = CacheStore.recentMediaPaths(now = 1_000L + 59_000L)

        assertTrue("recent-test/abc" in protected)
    }

    @Test
    fun `protection expires so old files can be evicted`() {
        CacheStore.markMediaUsed("expired-test/abc", now = 1_000L)

        val protected = CacheStore.recentMediaPaths(now = 1_000L + 61_000L)

        assertFalse("expired-test/abc" in protected)
    }

    @Test
    fun `reading a file again restarts its protection`() {
        CacheStore.markMediaUsed("refresh-test/abc", now = 1_000L)
        CacheStore.markMediaUsed("refresh-test/abc", now = 50_000L)

        val protected = CacheStore.recentMediaPaths(now = 100_000L)

        assertTrue("refresh-test/abc" in protected)
    }
}
