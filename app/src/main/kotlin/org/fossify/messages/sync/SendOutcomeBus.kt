package org.fossify.messages.sync

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/**
 * Correlates a fired outgoing SMS/MMS with its eventual sent-status broadcast, so the sync layer's
 * [MessagesRadio] can turn the app's fire-and-forget send path into a suspend call that resolves
 * when the carrier confirms sent or failed.
 *
 * The send path assigns a telephony row id; the status receivers
 * ([org.fossify.messages.receivers.SmsStatusSentReceiver] / MmsSentReceiver) already know that id
 * and whether it succeeded — they call [complete] with it. A waiter registered under the same id
 * (via [outcome]) is then resolved. Unknown ids are ignored (a normal in-app send nobody awaits).
 */
object SendOutcomeBus {
    private val waiters = ConcurrentHashMap<Long, CompletableDeferred<Boolean>>()

    /** Register interest in [messageId]'s outcome before firing the send. Idempotent per id. */
    fun outcome(messageId: Long): CompletableDeferred<Boolean> =
        waiters.getOrPut(messageId) { CompletableDeferred() }

    /** Called from a status receiver: resolve any waiter for [messageId]. Safe if none exists. */
    fun complete(messageId: Long, success: Boolean) {
        waiters.remove(messageId)?.complete(success)
    }

    /** Drop a waiter without resolving it (e.g. the transmit threw before firing). */
    fun cancel(messageId: Long) {
        waiters.remove(messageId)
    }
}
