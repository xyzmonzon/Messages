package org.fossify.messages.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.fossify.messages.databases.MessagesDatabase
import org.fossify.sync.protocol.JournalKind
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Proves the Room-backed journal is a faithful [org.fossify.sync.protocol.JournalStore] against a
 * REAL in-memory Room database (not a fake) — monotonic sequence assignment, correct windowing, and
 * kind round-trip through the integer column. This is the master device's durable spine, so it has
 * to match the in-memory reference the protocol tests use.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomJournalStoreTest {

    private lateinit var db: MessagesDatabase
    private lateinit var store: RoomJournalStore

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            MessagesDatabase::class.java,
        ).allowMainThreadQueries().build()
        store = RoomJournalStore(db.JournalDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `assigns monotonic sequence numbers starting at 1`() {
        repeat(5) { i ->
            val entry = store.append(JournalKind.INBOUND, byteArrayOf(i.toByte()), i.toLong())
            assertEquals((i + 1).toLong(), entry.seq)
        }
        assertEquals(5L, store.latestSeq())
    }

    @Test
    fun `windows entriesAfter correctly and never returns applied history`() {
        repeat(10) { i -> store.append(JournalKind.OUTCOME, byteArrayOf(i.toByte()), i.toLong()) }

        assertEquals(listOf(1L, 2L, 3L), store.entriesAfter(0, 3).map { it.seq })
        assertEquals(listOf(8L, 9L, 10L), store.entriesAfter(7, 100).map { it.seq })
        assertTrue(store.entriesAfter(10, 100).isEmpty())
        // Defensive clamps (a hostile servant could send these).
        assertEquals(1L, store.entriesAfter(-50, 1).first().seq)
        assertTrue(store.entriesAfter(0, 0).isEmpty())
    }

    @Test
    fun `round-trips kind and payload exactly`() {
        val payload = byteArrayOf(9, 8, 7, 6, 5, 4, 3, 2, 1, 0)
        store.append(JournalKind.STATE, payload, 123L)
        val back = store.entriesAfter(0, 1).single()
        assertEquals(JournalKind.STATE, back.kind)
        assertEquals(123L, back.timestampMs)
        assertArrayEquals(payload, back.payload)
    }

    @Test
    fun `sequence keeps climbing even after the newest rows are pruned`() {
        repeat(3) { store.append(JournalKind.INBOUND, byteArrayOf(0), 0) }
        db.JournalDao().pruneUpTo(3)
        // AUTOINCREMENT guarantees the next seq is 4, not a reused 1 — critical so servant cursors
        // never collide with a recycled sequence number.
        val next = store.append(JournalKind.INBOUND, byteArrayOf(1), 1)
        assertEquals(4L, next.seq)
    }
}
