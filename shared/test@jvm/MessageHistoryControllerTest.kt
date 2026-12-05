package com.mrboomdev.scrollix.data.provider

import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.MessageSendState

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * TDLib's `getChatHistory(fromMessageId, offset = 0, limit)` includes the
 * from-message in the returned page. Every mock here follows that contract;
 * the previous exclusive mock is what let the pager lose a message per page
 * and declare the chat finished after one older page.
 */
class MessageHistoryControllerTest {
    @Test
    fun `loads the newest page and exposes it oldest first`() = runBlocking {
        val controller = controller { _, limit ->
            Result.success(page((100L downTo 100L - limit + 1).map(::message)))
        }

        val result = controller.loadLatest(limit = 50)

        assertTrue(result.isSuccess)
        assertEquals((51L..100L).toList(), ids(controller))
        assertTrue(controller.state.value.hasMoreOlder)
        assertFalse(controller.state.value.isLoadingInitial)
    }

    @Test
    fun `one older page adds a full page instead of losing the anchor`() = runBlocking {
        val requests = mutableListOf<Pair<Long, Int>>()
        val controller = controller { fromMessageId, limit ->
            requests += fromMessageId to limit
            Result.success(inclusivePage(fromMessageId, limit, newest = 200))
        }

        controller.loadLatest(limit = 50)
        val hasMore = controller.loadOlder(limit = 50)

        assertTrue(hasMore.getOrThrow())
        assertEquals((101L..200L).toList(), ids(controller))
        // Newest page + exactly one older request. The old implementation
        // needed a second, one-message request that contained only the anchor
        // and then set hasMoreOlder = false.
        assertEquals(2, requests.size)
        assertEquals(151L, requests.last().first)
        assertEquals(51, requests.last().second)
    }

    @Test
    fun `older pages reach the chat start and stop there`() = runBlocking {
        val requests = mutableListOf<Long>()
        val controller = controller { fromMessageId, limit ->
            requests += fromMessageId
            Result.success(inclusivePage(fromMessageId, limit, newest = 120))
        }

        controller.loadLatest(limit = 50)
        assertTrue(controller.loadOlder(limit = 50).getOrThrow())
        assertEquals((21L..120L).toList(), ids(controller))

        assertFalse(controller.loadOlder(limit = 50).getOrThrow())
        assertEquals((1L..120L).toList(), ids(controller))
        assertFalse(controller.state.value.hasMoreOlder)

        // Newest page, then 71..21 and 21..1. The id 1 page proves the start
        // without an extra probe.
        assertEquals(listOf(0L, 71L, 21L), requests)
    }

    @Test
    fun `jumps load history until the requested message is available`() = runBlocking {
        val controller = controller { fromMessageId, limit ->
            Result.success(inclusivePage(fromMessageId, limit, newest = 120))
        }

        controller.loadLatest(limit = 50)
        val loaded = controller.loadUntilLoaded(messageId = 10)

        assertTrue(loaded.getOrThrow())
        assertTrue(controller.state.value.contains(10))
        assertEquals(1L, controller.state.value.messages.first().messageId)
    }

    @Test
    fun `live updates replace existing messages and stay sorted`() = runBlocking {
        val controller = controller { _, _ ->
            // A short page means this is the whole chat.
            Result.success(page(listOf(message(2), message(1))))
        }

        controller.loadLatest(limit = 50)
        controller.merge(listOf(message(1, text = "edited"), message(3)))

        assertEquals(listOf(1L, 2L, 3L), ids(controller))
        assertEquals("edited", controller.state.value.messages.first().text)
        // A short page is not treated as proof of the chat start.
        assertTrue(controller.state.value.hasMoreOlder)
    }

    @Test
    fun `a short newest page does not hide older history`() = runBlocking {
        val controller = controller { fromMessageId, _ ->
            Result.success(
                page(
                    when (fromMessageId) {
                        0L -> listOf(message(10))
                        10L -> listOf(message(10), message(9), message(8), message(7))
                        7L -> listOf(message(7), message(6), message(5))
                        5L -> listOf(message(5), message(4), message(3))
                        3L -> listOf(message(3), message(2), message(1))
                        else -> listOf(message(fromMessageId))
                    }
                )
            )
        }

        controller.loadLatest(limit = 50)

        assertTrue(controller.state.value.hasMoreOlder)
        assertEquals(listOf(10L), ids(controller))

        controller.loadOlder(limit = 50)

        assertEquals((1L..10L).toList(), ids(controller))
        assertFalse(controller.state.value.hasMoreOlder)
    }

    @Test
    fun `jump to a missing message does not page through the whole history`() = runBlocking {
        var requests = 0

        val controller = controller { _, limit ->
            requests++
            Result.success(inclusivePage(0, limit, newest = 100))
        }

        controller.loadLatest(limit = 50)
        val loaded = controller.loadUntilLoaded(messageId = 120)

        assertFalse(loaded.getOrThrow())
        assertEquals(1, requests)
    }

    @Test
    fun `sparse pages keep paging until the page budget is used`() = runBlocking {
        var requests = 0

        val controller = controller { fromMessageId, _ ->
            requests++

            val id = if (fromMessageId == 0L) 100L else fromMessageId
            Result.success(page(listOf(message(id), message(maxOf(1L, id - 1)))))
        }

        controller.loadLatest(limit = 50)
        val hasMore = controller.loadOlder(limit = 50)

        assertTrue(hasMore.getOrThrow())
        // The newest page itself already contains 99, so the eight older
        // requests reach 91.
        assertEquals((91L..100L).toList(), ids(controller))
        assertEquals(9, requests)
    }

    @Test
    fun `stops when a page cannot move the cursor`() = runBlocking {
        val controller = controller { fromMessageId, _ ->
            val id = if (fromMessageId == 0L) 10L else fromMessageId
            Result.success(page(listOf(message(id))))
        }

        controller.loadLatest(limit = 50)

        assertFalse(controller.loadOlder(limit = 50).getOrThrow())
        assertFalse(controller.state.value.hasMoreOlder)
    }

    @Test
    fun `a failed initial load can be retried`() = runBlocking {
        var attempts = 0

        val controller = controller { _, _ ->
            attempts++
            if (attempts == 1) {
                Result.failure(IllegalStateException("offline"))
            } else {
                Result.success(page(listOf(message(2), message(1))))
            }
        }

        assertTrue(controller.loadLatest(limit = 50).isFailure)
        assertFalse(controller.state.value.isLoadingInitial)
        assertFalse(controller.state.value.isLoadingOlder)
        assertTrue(controller.state.value.messages.isEmpty())

        assertTrue(controller.loadLatest(limit = 50).isSuccess)
        assertEquals(listOf(1L, 2L), ids(controller))
    }

    @Test
    fun `a disjoint newest page replaces the cache preview`() = runBlocking {
        val controller = controller(
            initialMessages = (501L..600L).map(::message)
        ) { _, limit ->
            Result.success(inclusivePage(0, limit, newest = 1_000))
        }

        assertTrue(controller.state.value.messages.first().messageId == 501L)

        controller.loadLatest(limit = 50)

        // Merging the preview would leave 601..950 missing with no way to
        // fetch them; the network page must win.
        assertEquals((951L..1_000L).toList(), ids(controller))
    }

    @Test
    fun `an overlapping newest page replaces stale cached rows`() = runBlocking {
        val controller = controller(
            initialMessages = listOf(
                message(9, text = "deleted"),
                message(10, text = "stale")
            )
        ) { _, _ ->
            // The server no longer has 9 and carries the edited 10.
            Result.success(page(listOf(message(11), message(10, text = "edited"))))
        }

        controller.loadLatest(limit = 50)

        assertEquals(listOf(10L, 11L), ids(controller))
        assertEquals(
            "edited",
            controller.state.value.messages.first { it.messageId == 10L }.text
        )
    }

    @Test
    fun `seeding ignores pending and failed messages`() = runBlocking {
        val controller = controller { _, _ -> Result.success(page(emptyList())) }

        controller.seed(
            listOf(
                message(1),
                message(2, sendState = MessageSendState.Sending),
                message(3, sendState = MessageSendState.Failed)
            )
        )

        assertEquals(listOf(1L), ids(controller))
    }

    @Test
    fun `loading around a message replaces the window and marks newer history`() = runBlocking {
        val controller = controller { fromMessageId, limit ->
            Result.success(inclusivePage(fromMessageId, limit, newest = 1_000))
        }

        controller.loadLatest(limit = 50)
        val loaded = controller.loadAround(500, radius = 50)

        assertTrue(loaded.getOrThrow())
        assertEquals((450L..500L).toList(), ids(controller))
        assertTrue(controller.state.value.hasMoreNewer)
        assertTrue(controller.state.value.hasMoreOlder)

        controller.loadLatest(limit = 50)

        assertEquals((951L..1_000L).toList(), ids(controller))
        assertFalse(controller.state.value.hasMoreNewer)
    }

    @Test
    fun `a page in flight cannot resurrect a deleted message`() = runBlocking {
        val latest = (1L..10L).map(::message)
        val controller = controller { _, _ -> Result.success(page(latest)) }

        controller.loadLatest(limit = 50)
        controller.remove(setOf(5L))
        controller.merge(latest)

        assertFalse(controller.state.value.contains(5))
        assertEquals((1L..10L).filterNot { it == 5L }, ids(controller))
    }

    @Test
    fun `a replaced temporary id is not duplicated by a page`() = runBlocking {
        val controller = controller { _, _ ->
            Result.success(page(listOf(message(2), message(1))))
        }

        controller.loadLatest(limit = 50)
        controller.merge(listOf(message(100)))
        controller.replace(100, message(101))
        controller.merge(listOf(message(101)))
        controller.merge(listOf(message(100)))

        assertEquals(listOf(1L, 2L, 101L), ids(controller))
    }

    @Test
    fun `pending live messages do not open a hole above the cache preview`() = runBlocking {
        val controller = controller(
            initialMessages = (501L..600L).map(::message)
        ) { _, limit ->
            // The newest page overlaps the replayed live tail but not the
            // cache, which is the exact shape that used to leave a hole.
            Result.success(inclusivePage(0, limit, newest = 1_000))
        }

        controller.merge(listOf(message(1_000), message(1_001), message(1_002)))
        controller.loadLatest(limit = 50)

        assertEquals((951L..1_002L).toList(), ids(controller))
        assertFalse(controller.state.value.hasMoreNewer)
        assertFalse(controller.state.value.hasUnloadedGap)
    }

    @Test
    fun `a live message during the initial load is replayed after the page`() = runBlocking {
        lateinit var history: MessageHistoryController
        history = controller { _, limit ->
            history.merge(listOf(message(11)))
            Result.success(inclusivePage(0, limit, newest = 10))
        }

        history.loadLatest(limit = 10)

        assertEquals((1L..11L).toList(), ids(history))
    }

    @Test
    fun `a live message older than the window is never prepended`() = runBlocking {
        val controller = controller { _, limit ->
            Result.success(inclusivePage(0, limit, newest = 20))
        }

        controller.loadLatest(limit = 10)
        controller.merge(listOf(message(5)))

        assertEquals((11L..20L).toList(), ids(controller))

        controller.merge(listOf(message(21)))

        assertEquals((11L..21L).toList(), ids(controller))
    }

    @Test
    fun `a jump block accepts in-range updates, drops older and buffers newer`() = runBlocking {
        val controller = controller { fromMessageId, limit ->
            Result.success(inclusivePage(fromMessageId, limit, newest = 1_000))
        }

        controller.loadLatest(limit = 10)
        assertTrue(controller.loadAround(500, radius = 10).getOrThrow())

        controller.merge(
            listOf(
                message(400),
                message(495, text = "edited"),
                message(1_001),
                message(1_005)
            )
        )

        assertEquals((490L..500L).toList(), ids(controller))
        assertEquals(
            "edited",
            controller.state.value.messages.first { it.messageId == 495L }.text
        )
        assertFalse(controller.state.value.contains(400))

        // The buffered updates are replayed only once the newest page lands.
        controller.loadLatest(limit = 10)

        assertEquals((991L..1_000L).toList() + listOf(1_001L, 1_005L), ids(controller))
    }

    @Test
    fun `load gap keeps the gap on an empty page and joins when it reaches the tail`() = runBlocking {
        var gapPage: List<ChatMessage> = emptyList()

        val controller = controller(
            pageSize = 10,
            fetchWithOffset = { fromMessageId, limit, offset ->
                when {
                    fromMessageId == 0L ->
                        Result.success(inclusivePage(0, limit, newest = 300))

                    offset < 0 && fromMessageId == 10L ->
                        Result.success(page(gapPage))

                    offset < 0 -> Result.success(
                        forwardPage(fromMessageId, limit, newest = 300, offset = offset)
                    )

                    else -> Result.success(inclusivePage(fromMessageId, limit, newest = 300))
                }
            }
        )

        controller.loadLatest(limit = 10)
        assertTrue(controller.jumpToBeginning(limit = 10).getOrThrow())
        assertEquals((1L..10L).toList(), ids(controller))
        assertTrue(controller.state.value.showsGap)

        assertFalse(controller.loadGap(limit = 10).getOrThrow())

        // An empty page must not close the gap: the tail would disappear.
        assertTrue(controller.state.value.hasUnloadedGap)
        assertEquals((291L..300L).toList(), controller.state.value.newerMessages.map { it.messageId })

        gapPage = (11L..300L).map(::message)

        assertTrue(controller.loadGap(limit = 10).getOrThrow())
        assertEquals((1L..300L).toList(), ids(controller))
        assertFalse(controller.state.value.hasUnloadedGap)
        assertFalse(controller.state.value.hasMoreNewer)
    }

    @Test
    fun `jumping without a retained tail allows live merges`() = runBlocking {
        val controller = controller(
            fetchWithOffset = { fromMessageId, limit, offset ->
                if (offset < 0) {
                    Result.success(
                        forwardPage(fromMessageId, limit, newest = 20, offset = offset)
                    )
                } else {
                    Result.success(inclusivePage(fromMessageId, limit, newest = 20))
                }
            }
        )

        controller.loadLatest(limit = 50)
        assertTrue(controller.jumpToBeginning(limit = 50).getOrThrow())
        assertFalse(controller.state.value.hasMoreNewer)
        assertFalse(controller.state.value.hasUnloadedGap)

        controller.merge(listOf(message(21)))

        assertFalse(controller.state.value.hasMoreNewer)
        assertEquals((1L..21L).toList(), ids(controller))
    }

    @Test
    fun `a window that ends before the chat end pages forward at the bottom`() = runBlocking {
        val controller = controller(
            pageSize = 10,
            fetchWithOffset = { fromMessageId, limit, offset ->
                if (offset < 0) {
                    Result.success(
                        forwardPage(fromMessageId, limit, newest = 200, offset = offset)
                    )
                } else {
                    Result.success(inclusivePage(fromMessageId, limit, newest = 200))
                }
            }
        )

        controller.loadLatest(limit = 10)
        assertEquals((191L..200L).toList(), ids(controller))
        assertFalse(controller.state.value.hasMoreNewer)

        // A jump target, or a slice restored from the cache: the window
        // reaches past the target on both sides. Restoring a scroll anchor
        // that sits on the last row of the block clamped the viewport against
        // its own end, so the chat reopened a screen above the saved message.
        assertTrue(controller.loadAround(150, radius = 10).getOrThrow())
        assertEquals((145L..155L).toList(), ids(controller))
        assertTrue(controller.state.value.hasMoreNewer)
        assertFalse(controller.state.value.hasUnloadedGap)

        assertTrue(controller.loadGap(limit = 10).getOrThrow())
        assertEquals((145L..164L).toList(), ids(controller))
        assertTrue(controller.state.value.hasMoreNewer)

        // Scrolling down keeps the chat going instead of dead-ending on the
        // slice, which is what made the newest messages look missing.
        while (controller.state.value.hasMoreNewer) {
            controller.loadGap(limit = 10).getOrThrow()
        }

        assertEquals((145L..200L).toList(), ids(controller))

        // The window is the newest block again, so there is nothing to page.
        assertFalse(controller.loadGap(limit = 10).getOrThrow())
    }

    @Test
    fun `jump to the beginning only probes anchors the provider accepts`() = runBlocking {
        // TDLib stores server ids as `serverId shl 20` and rejects any other
        // from_message_id with "Invalid value of parameter from_message_id
        // specified". A raw binary-search midpoint is such a rejection.
        val mask = 0xFFFFFL
        val newest = 30L shl 20
        val rejected = mutableListOf<Long>()

        val controller = controller(
            align = { anchor -> anchor and mask.inv() },
            fetchWithOffset = { fromMessageId, limit, offset ->
                if (fromMessageId != 0L && fromMessageId and mask != 0L) {
                    rejected += fromMessageId
                    Result.failure(
                        IllegalArgumentException(
                            "Invalid value of parameter from_message_id specified"
                        )
                    )
                } else if (offset < 0) {
                    val first = fromMessageId shr 20
                    val last = minOf(newest shr 20, first + limit - 1)
                    Result.success(page((first..last).map { id -> message(id shl 20) }))
                } else {
                    val start = if (fromMessageId == 0L) newest else fromMessageId
                    val first = maxOf(1L shl 20, start - ((limit - 1) shl 20))
                    Result.success(
                        page(((start shr 20) downTo (first shr 20)).map { id -> message(id shl 20) })
                    )
                }
            }
        )

        controller.loadLatest(limit = 10)
        assertTrue(controller.jumpToBeginning(limit = 10).getOrThrow())

        assertTrue(rejected.isEmpty(), "Anchors rejected by the provider: $rejected")
        assertEquals((1L..10L).map { id -> id shl 20 }, ids(controller))
    }

    @Test
    fun `jump to the beginning asks for the first page in one request`() = runBlocking {
        // Telegram answers a negative offset from the very first id with the
        // chat's oldest page, so the jump must not search the id range for it:
        // that search is what made the button take seconds on a big chat.
        val mask = 0xFFFFFL
        val newest = 300L shl 20
        val anchor = 1L shl 20
        var requests = 0

        val controller = controller(
            align = { value -> value and mask.inv() },
            firstAnchor = anchor,
            fetchWithOffset = { fromMessageId, limit, offset ->
                requests++

                if (offset < 0) {
                    val first = fromMessageId shr 20
                    val last = minOf(newest shr 20, first + limit - 1)
                    Result.success(page((first..last).map { id -> message(id shl 20) }))
                } else {
                    val start = if (fromMessageId == 0L) newest else fromMessageId
                    val end = maxOf(1L shl 20, start - ((limit - 1) shl 20))
                    Result.success(
                        page(((start shr 20) downTo (end shr 20)).map { id -> message(id shl 20) })
                    )
                }
            }
        )

        controller.loadLatest(limit = 10)
        val beforeJump = requests

        assertTrue(controller.jumpToBeginning(limit = 10).getOrThrow())

        assertEquals(1, requests - beforeJump)
        assertEquals((1L..10L).map { id -> id shl 20 }, ids(controller))
    }

    @Test
    fun `an anchor answer that is not the start falls back to the search`() = runBlocking {
        val mask = 0xFFFFFL
        val newest = 300L shl 20
        val anchor = 1L shl 20
        var lied = false

        val controller = controller(
            align = { value -> value and mask.inv() },
            firstAnchor = anchor,
            fetchWithOffset = { fromMessageId, limit, offset ->
                if (offset < 0) {
                    val first = if (fromMessageId == anchor && !lied) {
                        lied = true
                        100L
                    } else {
                        fromMessageId shr 20
                    }
                    val last = minOf(newest shr 20, first + limit - 1)
                    Result.success(page((first..last).map { id -> message(id shl 20) }))
                } else {
                    val start = if (fromMessageId == 0L) newest else fromMessageId
                    val end = maxOf(1L shl 20, start - ((limit - 1) shl 20))
                    Result.success(
                        page(((start shr 20) downTo (end shr 20)).map { id -> message(id shl 20) })
                    )
                }
            }
        )

        controller.loadLatest(limit = 10)
        assertTrue(controller.jumpToBeginning(limit = 10).getOrThrow())

        // A block that starts mid-chat must never be presented as the start.
        assertEquals((1L..10L).map { id -> id shl 20 }, ids(controller))
        assertFalse(controller.state.value.hasMoreOlder)
    }

    @Test
    fun `a late seed after an empty page is ignored`() = runBlocking {
        val controller = controller { _, _ -> Result.success(page(emptyList())) }

        controller.loadLatest(limit = 50)
        controller.seed(listOf(message(1)))

        assertTrue(controller.state.value.messages.isEmpty())
        assertFalse(controller.state.value.hasMoreOlder)
    }

    @Test
    fun `remove, replace and mutate keep the pending buffer in sync`() = runBlocking {
        val controller = controller { _, _ -> Result.success(page(emptyList())) }

        controller.merge(listOf(message(100), message(101), message(102)))
        controller.remove(setOf(101L))
        controller.replace(100, message(200, text = "sent"))
        controller.mutate { cached ->
            if (cached.messageId == 102L) cached.copy(text = "edited") else cached
        }

        controller.loadLatest(limit = 50)

        assertEquals(listOf(102L, 200L), ids(controller))
        assertEquals(
            "edited",
            controller.state.value.messages.first { it.messageId == 102L }.text
        )
        assertEquals(
            "sent",
            controller.state.value.messages.first { it.messageId == 200L }.text
        )
        assertFalse(controller.state.value.contains(100))
    }

    @Test
    fun `a short newer page does not declare the chat end`() = runBlocking {
        // Two pages that hold fewer messages than asked although more exist:
        // TDLib answers like that, and the size-based check used to hide the
        // newest messages of the chat until it was reopened.
        var shortPages = 2

        val controller = controller(
            pageSize = 10,
            fetchWithOffset = { fromMessageId, limit, offset ->
                when {
                    offset < 0 && shortPages > 0 -> {
                        shortPages--
                        Result.success(
                            page((fromMessageId..(fromMessageId + 2)).map(::message))
                        )
                    }

                    offset < 0 -> Result.success(
                        forwardPage(fromMessageId, limit, newest = 100, offset = offset)
                    )

                    else -> Result.success(inclusivePage(fromMessageId, limit, newest = 100))
                }
            }
        )

        controller.loadLatest(limit = 10)
        assertTrue(controller.loadAround(50, radius = 10).getOrThrow())
        assertEquals((50L..52L).toList(), ids(controller))
        assertTrue(controller.state.value.hasMoreNewer)

        assertTrue(controller.loadGap(limit = 10).getOrThrow())
        assertEquals((50L..54L).toList(), ids(controller))
        assertTrue(controller.state.value.hasMoreNewer)

        assertTrue(controller.loadGap(limit = 10).getOrThrow())
        assertEquals((50L..63L).toList(), ids(controller))
        assertTrue(controller.state.value.hasMoreNewer)

        while (controller.state.value.hasMoreNewer) {
            controller.loadGap(limit = 10).getOrThrow()
        }

        assertEquals((50L..100L).toList(), ids(controller))
        assertFalse(controller.state.value.hasMoreNewer)
    }

    @Test
    fun `live messages buffered in a slice land when it reaches the chat end`() = runBlocking {
        val controller = controller(
            pageSize = 10,
            fetchWithOffset = { fromMessageId, limit, offset ->
                if (offset < 0) {
                    Result.success(
                        forwardPage(fromMessageId, limit, newest = 60, offset = offset)
                    )
                } else {
                    Result.success(inclusivePage(fromMessageId, limit, newest = 60))
                }
            }
        )

        controller.loadLatest(limit = 10)
        assertTrue(controller.loadAround(30, radius = 10).getOrThrow())
        assertEquals((25L..35L).toList(), ids(controller))
        assertTrue(controller.state.value.hasMoreNewer)

        // Arrives while the window is a slice: buffered, not spliced in.
        controller.merge(listOf(message(61)))
        assertFalse(controller.state.value.contains(61))

        while (controller.state.value.hasMoreNewer) {
            controller.loadGap(limit = 10).getOrThrow()
        }

        assertEquals((25L..61L).toList(), ids(controller))
    }

    @Test
    fun `the window id changes on replacement and stays while pages extend it`() = runBlocking {
        val controller = controller(
            pageSize = 10,
            fetchWithOffset = { fromMessageId, limit, offset ->
                if (offset < 0) {
                    Result.success(
                        forwardPage(fromMessageId, limit, newest = 100, offset = offset)
                    )
                } else {
                    Result.success(inclusivePage(fromMessageId, limit, newest = 100))
                }
            }
        )

        controller.loadLatest(limit = 10)
        val initial = controller.state.value.windowId

        controller.loadOlder(limit = 10)
        assertEquals(initial, controller.state.value.windowId)

        assertTrue(controller.loadAround(50, radius = 10).getOrThrow())
        val afterJump = controller.state.value.windowId
        assertTrue(afterJump > initial)

        assertTrue(controller.loadGap(limit = 10).getOrThrow())
        assertEquals(afterJump, controller.state.value.windowId)

        controller.loadOlder(limit = 10)
        assertEquals(afterJump, controller.state.value.windowId)
    }

    @Test
    fun `an older page that lands after a jump is dropped`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var held = false

        val controller = controller(
            pageSize = 10,
            fetchWithOffset = { fromMessageId, limit, _ ->
                if (fromMessageId == 0L) {
                    Result.success(inclusivePage(0, limit, newest = 200))
                } else {
                    if (fromMessageId == 191L) {
                        held = true
                        gate.await()
                    }

                    Result.success(inclusivePage(fromMessageId, limit, newest = 200))
                }
            }
        )

        controller.loadLatest(limit = 10)
        assertEquals((191L..200L).toList(), ids(controller))

        // The older page is in flight when the jump replaces the window.
        val older = async { controller.loadOlder(limit = 10) }
        while (!held) delay(1)

        assertTrue(controller.loadAround(100, radius = 10).getOrThrow())
        assertEquals((90L..100L).toList(), ids(controller))
        val afterJump = controller.state.value.windowId

        gate.complete(Unit)
        older.await()

        // The stale page must not splice the old range into the new block.
        assertEquals((90L..100L).toList(), ids(controller))
        assertEquals(afterJump, controller.state.value.windowId)
        assertFalse(controller.state.value.isLoadingOlder)
    }

    @Test
    fun `a newer page does not wait for an older page in flight`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var held = false

        val controller = controller(
            pageSize = 10,
            fetchWithOffset = { fromMessageId, limit, offset ->
                when {
                    fromMessageId == 0L ->
                        Result.success(inclusivePage(0, limit, newest = 200))

                    fromMessageId == 95L -> {
                        held = true
                        gate.await()
                        Result.success(inclusivePage(fromMessageId, limit, newest = 200))
                    }

                    offset < 0 ->
                        Result.success(
                        forwardPage(fromMessageId, limit, newest = 200, offset = offset)
                    )

                    else ->
                        Result.success(inclusivePage(fromMessageId, limit, newest = 200))
                }
            }
        )

        controller.loadLatest(limit = 10)
        assertTrue(controller.loadAround(100, radius = 10).getOrThrow())
        assertEquals((95L..105L).toList(), ids(controller))

        val older = async { controller.loadOlder(limit = 10) }
        while (!held) delay(1)

        // With one lock for every page this would block until the older page
        // finished; the two directions must progress independently.
        val newer = withTimeout(5_000) { controller.loadGap(limit = 10) }
        assertTrue(newer.getOrThrow())
        assertEquals((95L..114L).toList(), ids(controller))

        gate.complete(Unit)
        older.await()
        assertEquals((85L..114L).toList(), ids(controller))
    }

    @Test
    fun `a long upward scroll keeps the window bounded`() = runBlocking {
        val controller = controller(
            pageSize = 100,
            fetchWithOffset = { fromMessageId, limit, _ ->
                Result.success(inclusivePage(fromMessageId, limit, newest = 5000))
            }
        )

        controller.loadLatest(limit = 100)
        repeat(5) { controller.loadOlder(limit = 100) }

        val state = controller.state.value
        assertEquals(400, state.messages.size)
        assertEquals(4401L, state.oldestMessageId)

        // The dropped end is paging territory again, not a lost range.
        assertTrue(state.hasMoreNewer)
        assertTrue(state.hasMoreOlder)

        controller.loadOlder(limit = 100)
        assertEquals(400, controller.state.value.messages.size)
        assertEquals(4301L, controller.state.value.oldestMessageId)
    }

    @Test
    fun `paging towards the chat end keeps the window bounded`() = runBlocking {
        val controller = controller(
            pageSize = 50,
            fetchWithOffset = { fromMessageId, limit, offset ->
                if (offset < 0) {
                    Result.success(
                        forwardPage(fromMessageId, limit, newest = 5000, offset = offset)
                    )
                } else {
                    Result.success(inclusivePage(fromMessageId, limit, newest = 5000))
                }
            }
        )

        assertTrue(controller.loadAround(4000, radius = 50).getOrThrow())
        repeat(12) { controller.loadGap(limit = 50) }

        val state = controller.state.value
        assertEquals(400, state.messages.size)
        assertTrue(state.oldestMessageId!! > 3951L)
    }

    @Test
    fun `any message sees only the loaded window`() = runBlocking {
        val controller = controller(
            pageSize = 3,
            fetchWithOffset = { fromMessageId, limit, _ ->
                Result.success(inclusivePage(fromMessageId, limit, newest = 10))
            }
        )

        controller.loadLatest(limit = 3)

        assertTrue(controller.anyMessage { message -> message.messageId == 8L })
        assertFalse(controller.anyMessage { message -> message.messageId == 7L })
    }

    private fun controller(
        pageSize: Int = 50,
        maxJumpPages: Int = 100,
        maxRequestsPerPage: Int = 8,
        initialMessages: List<ChatMessage> = emptyList(),
        align: (Long) -> Long = { anchor -> anchor },
        firstAnchor: Long? = null,
        fetchWithOffset: (suspend (fromMessageId: Long, limit: Int, offset: Int) -> Result<MessagePage>)? = null,
        fetch: suspend (fromMessageId: Long, limit: Int) -> Result<MessagePage> = { fromMessageId, limit ->
            val loader = fetchWithOffset ?: error("No page loader provided")
            loader(fromMessageId, limit, 0)
        }
    ): MessageHistoryController {
        return MessageHistoryController(
            pageSize = pageSize,
            pageLoader = object : MessagePageLoader {
                override suspend fun load(
                    fromMessageId: Long,
                    limit: Int
                ): Result<MessagePage> {
                    return fetch(fromMessageId, limit)
                }

                override suspend fun load(
                    fromMessageId: Long,
                    limit: Int,
                    offset: Int
                ): Result<MessagePage> {
                    return fetchWithOffset?.invoke(fromMessageId, limit, offset)
                        ?: fetch(fromMessageId, limit)
                }

                override fun alignAnchor(anchor: Long): Long = align(anchor)

                override fun firstAnchor(): Long? = firstAnchor
            },
            maxJumpPages = maxJumpPages,
            maxRequestsPerPage = maxRequestsPerPage,
            initialMessages = initialMessages
        )
    }

    /**
     * Mirrors `getChatHistory(fromMessageId, offset = 0, limit)`:
     * the from-message is included and the page walks towards id 1.
     */
    private fun inclusivePage(
        fromMessageId: Long,
        limit: Int,
        newest: Long
    ): MessagePage {
        val start = if (fromMessageId == 0L) newest else fromMessageId
        val end = maxOf(1L, start - limit + 1)
        return page((start downTo end).map(::message))
    }

    /**
     * Mirrors a negative TDLib offset: the page starts |[offset]| messages
     * newer than the anchor and walks back down for `limit` messages, so the
     * anchor sits inside the page instead of on its edge.
     */
    private fun forwardPage(
        fromMessageId: Long,
        limit: Int,
        newest: Long,
        offset: Int = -(limit - 1)
    ): MessagePage {
        val start = minOf(newest, fromMessageId + abs(offset))
        val end = maxOf(1L, start - limit + 1)
        return page((start downTo end).map(::message))
    }

    private fun page(messages: List<ChatMessage>) = MessagePage(messages)

    private fun message(
        id: Long,
        text: String = "message $id",
        sendState: MessageSendState = MessageSendState.Sent
    ) = ChatMessage(
        providerId = "test",
        accountId = "test",
        providerDialogId = "1",
        messageId = id,
        senderId = 1,
        text = text,
        timestamp = id,
        isOutgoing = false,
        sendState = sendState
    )

    private fun ids(controller: MessageHistoryController): List<Long> {
        return controller.state.value.messages.map { message -> message.messageId }
    }
}
