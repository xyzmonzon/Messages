package org.fossify.messages.helpers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NO_POSITION = -1

class ThreadScrollDeciderTest {

    @Test
    fun `does not scroll when the last item did not change`() {
        // A redraw with no new message must never yank the user's position.
        assertFalse(
            ThreadScrollDecider.shouldScrollToBottom(
                lastItemChanged = false,
                lastAdapterPosition = 50,
                lastVisiblePosition = 50,
                noPosition = NO_POSITION,
            )
        )
    }

    @Test
    fun `scrolls when parked exactly at the bottom and a new message arrives`() {
        // This is the regression: user at the bottom means diff == 0, which the old `== 1` check missed.
        assertTrue(
            ThreadScrollDecider.shouldScrollToBottom(
                lastItemChanged = true,
                lastAdapterPosition = 50,
                lastVisiblePosition = 50,
                noPosition = NO_POSITION,
            )
        )
    }

    @Test
    fun `scrolls when within one row of the bottom`() {
        assertTrue(
            ThreadScrollDecider.shouldScrollToBottom(
                lastItemChanged = true,
                lastAdapterPosition = 50,
                lastVisiblePosition = 49,
                noPosition = NO_POSITION,
            )
        )
    }

    @Test
    fun `does not scroll when the user has scrolled up to read history`() {
        assertFalse(
            ThreadScrollDecider.shouldScrollToBottom(
                lastItemChanged = true,
                lastAdapterPosition = 50,
                lastVisiblePosition = 20,
                noPosition = NO_POSITION,
            )
        )
    }

    @Test
    fun `scrolls on the first layout when nothing is laid out yet`() {
        assertTrue(
            ThreadScrollDecider.shouldScrollToBottom(
                lastItemChanged = true,
                lastAdapterPosition = 0,
                lastVisiblePosition = NO_POSITION,
                noPosition = NO_POSITION,
            )
        )
    }
}
