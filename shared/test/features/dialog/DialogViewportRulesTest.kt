package com.mrboomdev.scrollix.features.dialog

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DialogViewportRulesTest {
    @Test
    fun `an empty list is never at the bottom`() {
        assertFalse(DialogViewportRules.isAtBottom(hasRows = false, canScrollForward = false))
        assertTrue(DialogViewportRules.isAtBottom(hasRows = true, canScrollForward = false))
        assertFalse(DialogViewportRules.isAtBottom(hasRows = true, canScrollForward = true))
    }

    @Test
    fun `older paging waits for the very top and a free pager`() {
        assertTrue(
            DialogViewportRules.shouldPageOlder(
                atOldestLoadedRow = true,
                hasMoreOlder = true,
                laidOut = true,
                hasRows = true,
                busy = false
            )
        )

        assertFalse(
            DialogViewportRules.shouldPageOlder(
                atOldestLoadedRow = true,
                hasMoreOlder = true,
                laidOut = true,
                hasRows = true,
                busy = true
            )
        )

        assertFalse(
            DialogViewportRules.shouldPageOlder(
                atOldestLoadedRow = false,
                hasMoreOlder = true,
                laidOut = true,
                hasRows = true,
                busy = false
            )
        )

        assertFalse(
            DialogViewportRules.isAtOldestLoadedRow(firstVisibleIndex = 0, firstVisibleOffset = 4)
        )
    }

    @Test
    fun `newer paging needs the last row on screen and no way to scroll further`() {
        assertTrue(
            DialogViewportRules.shouldPageNewer(
                hasMoreNewer = true,
                hasUnloadedGap = false,
                lastVisibleIndex = 9,
                totalItems = 10,
                canScrollForward = false
            )
        )

        // The undiscovered range fills itself through its own row first.
        assertFalse(
            DialogViewportRules.shouldPageNewer(
                hasMoreNewer = true,
                hasUnloadedGap = true,
                lastVisibleIndex = 9,
                totalItems = 10,
                canScrollForward = false
            )
        )

        assertFalse(
            DialogViewportRules.shouldPageNewer(
                hasMoreNewer = true,
                hasUnloadedGap = false,
                lastVisibleIndex = 5,
                totalItems = 10,
                canScrollForward = false
            )
        )

        assertFalse(
            DialogViewportRules.shouldPageNewer(
                hasMoreNewer = true,
                hasUnloadedGap = false,
                lastVisibleIndex = 9,
                totalItems = 10,
                canScrollForward = true
            )
        )

        assertFalse(
            DialogViewportRules.shouldPageNewer(
                hasMoreNewer = false,
                hasUnloadedGap = false,
                lastVisibleIndex = 9,
                totalItems = 10,
                canScrollForward = false
            )
        )
    }

    @Test
    fun `live messages never move a viewport the user is using`() {
        assertTrue(
            DialogViewportRules.shouldFollowNewest(
                isAtBottom = true,
                laidOut = true,
                scrolling = false
            )
        )

        assertFalse(
            DialogViewportRules.shouldFollowNewest(
                isAtBottom = true,
                laidOut = true,
                scrolling = true
            )
        )

        assertFalse(
            DialogViewportRules.shouldFollowNewest(
                isAtBottom = false,
                laidOut = true,
                scrolling = false
            )
        )

        assertFalse(
            DialogViewportRules.shouldFollowNewest(
                isAtBottom = true,
                laidOut = false,
                scrolling = false
            )
        )
    }

    @Test
    fun `a shrinking viewport keeps a reader at the newest message`() {
        assertTrue(
            DialogViewportRules.shouldFollowViewportShrink(
                shrank = true,
                wasAtBottom = true,
                scrolling = false
            )
        )

        // A growing viewport needs no correction: the rows below simply come
        // back into sight.
        assertFalse(
            DialogViewportRules.shouldFollowViewportShrink(
                shrank = false,
                wasAtBottom = true,
                scrolling = false
            )
        )

        // Someone reading older history keeps the rows under the finger, and
        // the keyboard opening must not drag them away.
        assertFalse(
            DialogViewportRules.shouldFollowViewportShrink(
                shrank = true,
                wasAtBottom = false,
                scrolling = false
            )
        )

        assertFalse(
            DialogViewportRules.shouldFollowViewportShrink(
                shrank = true,
                wasAtBottom = true,
                scrolling = true
            )
        )
    }

    @Test
    fun `a requested landing ignores the resting state but still needs rows`() {
        assertTrue(
            DialogViewportRules.shouldPinNewest(
                requested = true,
                hasRows = true,
                hasNewestRow = true,
                scrolling = false
            )
        )

        // Only an explicit landing may move the viewport. A frame whose
        // layout reports "at the bottom" during a page prepend used to pin a
        // chat the reader had scrolled up.
        assertFalse(
            DialogViewportRules.shouldPinNewest(
                requested = false,
                hasRows = true,
                hasNewestRow = true,
                scrolling = false
            )
        )

        assertFalse(
            DialogViewportRules.shouldPinNewest(
                requested = true,
                hasRows = false,
                hasNewestRow = true,
                scrolling = false
            )
        )
    }

    @Test
    fun `a landing waits for the newest row and for the finger`() {
        // A window that still ends with the gap loader has no newest row.
        // Pinning the loader left the chat stuck above the messages it was
        // still fetching.
        assertFalse(
            DialogViewportRules.shouldPinNewest(
                requested = true,
                hasRows = true,
                hasNewestRow = false,
                scrolling = false
            )
        )

        // A landing applied under a finger moved the rows being dragged, so
        // the list jumped as soon as the gesture reached for the history.
        assertFalse(
            DialogViewportRules.shouldPinNewest(
                requested = true,
                hasRows = true,
                hasNewestRow = true,
                scrolling = true
            )
        )
    }

    @Test
    fun `the gap fill starts one prefetch window before its row`() {
        assertTrue(DialogViewportRules.shouldPrefetchGap(lastVisibleIndex = 12, gapIndex = 20))
        assertTrue(DialogViewportRules.shouldPrefetchGap(lastVisibleIndex = 20, gapIndex = 20))
        assertFalse(DialogViewportRules.shouldPrefetchGap(lastVisibleIndex = 11, gapIndex = 20))
        assertFalse(DialogViewportRules.shouldPrefetchGap(lastVisibleIndex = 3, gapIndex = -1))
    }
}
