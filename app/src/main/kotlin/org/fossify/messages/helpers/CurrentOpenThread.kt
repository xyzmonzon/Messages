package org.fossify.messages.helpers

/**
 * Process-global record of the conversation thread currently visible on screen.
 *
 * Broadcast receivers (SmsReceiver / MmsReceiver) run in the same process as [ThreadActivity]
 * (no android:process split in the manifest), so they can read this to decide whether an incoming
 * message belongs to the thread the user is already looking at. When it does, we skip posting a
 * notification entirely rather than posting it and racing to cancel it.
 */
object CurrentOpenThread {
    @Volatile
    var threadId: Long? = null

    fun isOpen(threadId: Long): Boolean = this.threadId == threadId
}
