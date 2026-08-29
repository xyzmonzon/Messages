package org.fossify.messages.helpers

/**
 * Pure decision logic for whether the open conversation should auto-scroll to the newest message.
 * Extracted from ThreadActivity so it can be unit-tested without a RecyclerView.
 */
object ThreadScrollDecider {

    /**
     * @param lastItemChanged   whether the last item in the list actually changed (a genuinely new
     *                          message, not just a redraw).
     * @param lastAdapterPosition the index of the last item currently in the adapter (itemCount - 1),
     *                          computed BEFORE the new list is submitted.
     * @param lastVisiblePosition the last fully/partially visible position, or [noPosition] when the
     *                          list is empty / nothing is laid out yet.
     * @param noPosition        RecyclerView.NO_POSITION sentinel.
     *
     * Scroll only when the last item changed AND the user is already parked at (diff 0) or within one
     * row of (diff 1) the bottom. If they have deliberately scrolled up, we leave them where they are.
     */
    fun shouldScrollToBottom(
        lastItemChanged: Boolean,
        lastAdapterPosition: Int,
        lastVisiblePosition: Int,
        noPosition: Int,
    ): Boolean {
        if (!lastItemChanged) return false
        if (lastVisiblePosition == noPosition) return true
        return lastAdapterPosition - lastVisiblePosition <= 1
    }
}
