package org.fossify.messages.sync

import kotlinx.coroutines.withTimeoutOrNull
import org.fossify.sync.protocol.MsgSend
import org.fossify.sync.protocol.Radio

/**
 * Bridges the sync protocol's [Radio] (what the master's engine calls to transmit) to the Messages
 * app's real SMS/MMS send path. It is deliberately decoupled from the Android send stack through two
 * injected seams so it can be unit-tested without a device:
 *
 *  - [dispatch]  performs the actual send and returns the telephony message id the send was
 *                assigned (the app inserts the outgoing row, fires the SMS/MMS, and the id is what
 *                the sent-status broadcast will carry). It may throw on an immediate failure.
 *  - [awaitOutcome] suspends until [SendOutcomeBus] resolves that id, returning true/false, or null
 *                on timeout.
 *
 * The Android wiring (in the gateway service) supplies real implementations; tests supply fakes.
 */
class MessagesRadio(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val dispatch: (MsgSend) -> Long,
    private val awaitOutcome: suspend (messageId: Long, timeoutMs: Long) -> Boolean? = { id, t ->
        withTimeoutOrNull(t) { SendOutcomeBus.outcome(id).await() }
    },
) : Radio {

    override suspend fun transmit(send: MsgSend): Radio.Result {
        val messageId = try {
            dispatch(send)
        } catch (t: Throwable) {
            return Radio.Result(success = false, errorMessage = t.message ?: "send failed")
        }
        val result = awaitOutcome(messageId, timeoutMs)
        return when (result) {
            true -> Radio.Result(success = true)
            false -> Radio.Result(success = false, errorMessage = "carrier reported send failure")
            null -> {
                SendOutcomeBus.cancel(messageId)
                Radio.Result(success = false, errorMessage = "send timed out")
            }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 60_000L
    }
}
