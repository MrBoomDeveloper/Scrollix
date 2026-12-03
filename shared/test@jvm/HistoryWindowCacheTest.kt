package com.mrboomdev.scrollix.data.provider

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HistoryWindowCacheTest {

    @Test
    fun `the least recently used unobserved window is dropped`() {
        val histories = windows(10)

        histories.recordHistoryUse("10")

        assertEquals(8, histories.value.size)
        assertFalse("1" in histories.value)
        assertFalse("2" in histories.value)
        assertEquals((3..10).map(Int::toString), histories.value.keys.toList())
    }

    @Test
    fun `the window in use survives even when it is the oldest`() {
        val histories = windows(9)

        histories.recordHistoryUse("1")

        assertEquals(8, histories.value.size)
        assertTrue("1" in histories.value)
        assertFalse("2" in histories.value)
    }

    @Test
    fun `an observed window is never dropped`() = runBlocking {
        val histories = windows(10)
        val observed = histories.value.getValue("1")

        val collecting = launch { observed.state.collect { } }
        while (observed.observerCount == 0) yield()

        histories.recordHistoryUse("10")

        assertEquals(8, histories.value.size)
        assertTrue("1" in histories.value)
        assertFalse("2" in histories.value)
        assertFalse("3" in histories.value)

        collecting.cancel()
    }

    private fun windows(
        count: Int
    ): MutableStateFlow<Map<String, MessageHistoryController>> = MutableStateFlow(
        (1..count).associate { id ->
            id.toString() to MessageHistoryController(
                pageLoader = object : MessagePageLoader {
                    override suspend fun load(
                        fromMessageId: Long,
                        limit: Int
                    ): Result<MessagePage> = Result.success(MessagePage(emptyList()))
                }
            )
        }
    )
}
