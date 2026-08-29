package org.fossify.messages.models

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One row of the master device's append-only sync journal (Phase 2 sync layer). The auto-increment
 * [seq] is the monotonic sequence number servants use for ordering and catch-up replay. [payload] is
 * the protobuf encoding of the matching sync-protocol frame payload (MsgOutcome / MsgInbound /
 * StateUpdate), and [kind] names which one.
 */
@Entity(tableName = "sync_journal")
data class JournalEntryEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "seq") val seq: Long = 0,
    @ColumnInfo(name = "kind") val kind: Int,
    @ColumnInfo(name = "payload") val payload: ByteArray,
    @ColumnInfo(name = "timestamp") val timestamp: Long,
) {
    override fun equals(other: Any?): Boolean = other is JournalEntryEntity &&
        other.seq == seq && other.kind == kind && other.timestamp == timestamp &&
        other.payload.contentEquals(payload)

    override fun hashCode(): Int = seq.hashCode()
}
