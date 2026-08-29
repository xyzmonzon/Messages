package org.fossify.messages.helpers

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrentOpenThreadTest {

    @After
    fun tearDown() {
        CurrentOpenThread.threadId = null
    }

    @Test
    fun `no thread is open by default`() {
        assertFalse(CurrentOpenThread.isOpen(123L))
    }

    @Test
    fun `reports the open thread and only that thread`() {
        CurrentOpenThread.threadId = 123L
        assertTrue(CurrentOpenThread.isOpen(123L))
        assertFalse(CurrentOpenThread.isOpen(456L))
    }

    @Test
    fun `clearing makes every thread not-open again`() {
        CurrentOpenThread.threadId = 123L
        CurrentOpenThread.threadId = null
        assertFalse(CurrentOpenThread.isOpen(123L))
    }
}
