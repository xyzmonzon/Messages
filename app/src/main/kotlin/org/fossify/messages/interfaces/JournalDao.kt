package org.fossify.messages.interfaces

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import org.fossify.messages.models.JournalEntryEntity

@Dao
interface JournalDao {
    /** Returns the auto-assigned monotonic sequence number. */
    @Insert
    fun insert(entry: JournalEntryEntity): Long

    @Query("SELECT * FROM sync_journal WHERE seq > :afterSeq ORDER BY seq ASC LIMIT :limit")
    fun entriesAfter(afterSeq: Long, limit: Int): List<JournalEntryEntity>

    @Query("SELECT COALESCE(MAX(seq), 0) FROM sync_journal")
    fun latestSeq(): Long

    @Query("SELECT * FROM sync_journal WHERE seq = :seq")
    fun bySeq(seq: Long): JournalEntryEntity?

    /** Prune fully-applied history older than [seq] to bound the table (all devices past it). */
    @Query("DELETE FROM sync_journal WHERE seq <= :seq")
    fun pruneUpTo(seq: Long): Int
}
