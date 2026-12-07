package com.mrboomdev.scrollix.features.dialog

import kotlinx.datetime.LocalDate

/**
 * Decisions about the message list that depend only on numbers.
 *
 * Indices are the LazyColumn's: 0 is the oldest loaded row and the last index
 * is the newest one. Keeping these rules out of the scroll effects makes them
 * testable: the effects used to decide "near the gap", "at the bottom" and
 * "follow the newest message" inline, where a single wrong comparison showed
 * up only as a history that jumped or dead-ended.
 */
internal object DialogViewportRules {
    /**
     * How many rows before the undiscovered range its fill starts. A page is
     * 50 messages, so a handful of rows is roughly one screen of lead time.
     */
    const val GapPrefetchRows = 8

    /**
     * The list rests on the newest row. `canScrollForward` already accounts for
     * the bottom content padding, which is the measured composer height:
     * comparing the last row to the viewport edge marked the list as "at
     * bottom" while the newest message was still behind the floating composer.
     */
    fun isAtBottom(hasRows: Boolean, canScrollForward: Boolean): Boolean =
        hasRows && !canScrollForward

    /** The oldest loaded row is fully visible, so older history is due. */
    fun isAtOldestLoadedRow(firstVisibleIndex: Int, firstVisibleOffset: Int): Boolean =
        firstVisibleIndex == 0 && firstVisibleOffset == 0

    /** Older paging starts at the very top and never while a page is running. */
    fun shouldPageOlder(
        atOldestLoadedRow: Boolean,
        hasMoreOlder: Boolean,
        laidOut: Boolean,
        hasRows: Boolean,
        busy: Boolean
    ): Boolean = atOldestLoadedRow && hasMoreOlder && laidOut && hasRows && !busy

    /**
     * A window that ends before the chat end — a slice restored from the cache
     * or a block loaded around a jump target — has no gap row to page through.
     * Its last row reaching the viewport continues the chat downwards, which is
     * what made the newest messages look missing until the chat was reopened.
     *
     * [totalItems] is part of the check on purpose: every appended page changes
     * it, so the list keeps filling while the user rests at the bottom instead
     * of dead-ending until the next gesture.
     */
    fun shouldPageNewer(
        hasMoreNewer: Boolean,
        hasUnloadedGap: Boolean,
        lastVisibleIndex: Int,
        totalItems: Int,
        canScrollForward: Boolean
    ): Boolean = hasMoreNewer &&
        !hasUnloadedGap &&
        totalItems > 0 &&
        lastVisibleIndex >= totalItems - 1 &&
        !canScrollForward

    /**
     * A live message may move the viewport only while the user rests at the
     * bottom; otherwise it raises the "new messages" indicator instead of
     * shifting content under a finger.
     */
    fun shouldFollowNewest(
        isAtBottom: Boolean,
        laidOut: Boolean,
        scrolling: Boolean
    ): Boolean = isAtBottom && laidOut && !scrolling

    /**
     * A date separator belongs between two real, already-loaded messages.
     *
     * The first row of a page has no previous row yet, so it used to draw a
     * date pill even when older history was still unloaded above it. As soon
     * as the next page arrived with the same day, the pill disappeared and
     * shrank that row, which pulled the chat under the reader. The same is
     * true on the first row after an undiscovered gap: the real separator is
     * inside the gap and must not be guessed.
     */
    fun shouldShowDatePill(
        hasPreviousMessage: Boolean,
        previousIsGap: Boolean,
        previousDate: LocalDate?,
        date: LocalDate
    ): Boolean = hasPreviousMessage &&
        !previousIsGap &&
        (previousDate == null || previousDate != date)

    /**
     * Pin the newest row before layout instead of scrolling to it after.
     *
     * Only an explicit [requested] landing may move the viewport: a jump, a
     * live message while the reader rests at the bottom, or an appended page.
     *
     * The old automatic pin also fired on the first frame whose layout
     * reported "at the bottom". A page prepend or a short cached window
     * satisfies that for a moment, and that frame pinned a chat the reader
     * had scrolled up and saved its position as "at the bottom", so the
     * next visit always jumped to the newest message.
     *
     * [hasNewestRow] and [scrolling] keep the landing from parking the chat
     * in the middle of its history. A window that still ends with the gap
     * loader does not contain the newest row, and pinning that loader landed
     * the viewport above the messages it was still fetching; there the chat
     * looked stuck in the middle and could not be scrolled down. A landing
     * that also ran under the reader's finger moved the rows being dragged.
     */
    fun shouldPinNewest(
        requested: Boolean,
        hasRows: Boolean,
        hasNewestRow: Boolean,
        scrolling: Boolean,
        /**
         * An explicit "scroll to latest" landing owns the viewport. It cancels
         * the reader's fling instead of waiting for the gesture to finish, so
         * [scrolling] is deliberately ignored for it.
         */
        landing: Boolean = false
    ): Boolean = requested && hasRows && hasNewestRow && (landing || !scrolling)

    /**
     * The keyboard (and the strip of its own actions) takes its height from the
     * viewport. A reader resting on the newest message must stay on it: the
     * list keeps its scroll offset while the viewport shrinks, so the last rows
     * slide under the keys and only a manual flick brings them back.
     *
     * [wasAtBottom] is the state of the frame *before* the change, because by
     * the time the input method has grown the list already reports that it can
     * scroll forward.
     */
    fun shouldFollowViewportShrink(
        shrank: Boolean,
        wasAtBottom: Boolean,
        scrolling: Boolean
    ): Boolean = shrank && wasAtBottom && !scrolling

    /** The gap fill starts within one screen of the boundary. */
    fun shouldPrefetchGap(lastVisibleIndex: Int, gapIndex: Int): Boolean =
        gapIndex >= 0 && lastVisibleIndex >= gapIndex - GapPrefetchRows
}
