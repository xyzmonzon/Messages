package org.fossify.messages.sync

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.fossify.sync.protocol.MsgSend
import org.fossify.sync.protocol.ThreadKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagesRadioTest {

    private fun send() = MsgSend(
        idempotencyKey = "k",
        threadKey = ThreadKey.of(listOf("+15551230000")),
        addresses = listOf("+15551230000"),
        body = "hi",
        sentAtMs = 0,
    )

    @Test
    fun `transmit reports success when the outcome resolves true`() = runBlocking {
        val radio = MessagesRadio(
            timeoutMs = 1000,
            dispatch = { 42L },
            awaitOutcome = { id, _ -> assertEquals(42L, id); true },
        )
        val result = radio.transmit(send())
        assertTrue(result.success)
    }

    @Test
    fun `transmit reports failure when the carrier reports failure`() = runBlocking {
        val radio = MessagesRadio(
            timeoutMs = 1000,
            dispatch = { 7L },
            awaitOutcome = { _, _ -> false },
        )
        val result = radio.transmit(send())
        assertFalse(result.success)
        assertTrue(result.errorMessage.contains("failure"))
    }

    @Test
    fun `transmit reports failure when dispatch throws (radio never wedges)`() = runBlocking {
        val radio = MessagesRadio(
            dispatch = { throw IllegalStateException("no SIM") },
            awaitOutcome = { _, _ -> true },
        )
        val result = radio.transmit(send())
        assertFalse(result.success)
        assertEquals("no SIM", result.errorMessage)
    }

    @Test
    fun `transmit times out when no status ever arrives`() = runBlocking {
        val radio = MessagesRadio(
            dispatch = { 99L },
            awaitOutcome = { _, _ -> null }, // simulate timeout
        )
        val result = radio.transmit(send())
        assertFalse(result.success)
        assertTrue(result.errorMessage.contains("timed out"))
    }

    @Test
    fun `end to end through the real outcome bus`() = runBlocking {
        val radio = MessagesRadio(timeoutMs = 2000, dispatch = { 123L })
        val transmit = async { radio.transmit(send()) }
        // Simulate the status receiver firing shortly after.
        delay(50)
        SendOutcomeBus.complete(123L, success = true)
        assertTrue(transmit.await().success)
    }

    @Test
    fun `outcome bus ignores unknown ids and resolves known ones once`() = runBlocking {
        SendOutcomeBus.complete(555L, true) // nobody waiting — must not throw
        val waiter = SendOutcomeBus.outcome(556L)
        SendOutcomeBus.complete(556L, true)
        assertTrue(waiter.await())
        // A second completion for the same id is a no-op (waiter already removed).
        SendOutcomeBus.complete(556L, false)
        assertTrue(waiter.getCompleted())
    }
}
