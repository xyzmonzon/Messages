package org.fossify.messages.sync

import org.fossify.messages.interfaces.JournalDao
import org.fossify.messages.models.JournalEntryEntity
import org.fossify.sync.protocol.JournalEntry
import org.fossify.sync.protocol.JournalKind
import org.fossify.sync.protocol.JournalStore

/**
 * Room-backed implementation of the sync protocol's [JournalStore]. This is the durable spine of the
 * master device: the append-only, monotonic-sequence log that servants replay from to catch up.
 *
 * The protocol's [JournalKind] enum is mapped to/from a stable integer column so the ordinal can
 * never drift the stored data (enum order changes would otherwise corrupt history).
 */
class RoomJournalStore(private val dao: JournalDao) : JournalStore {

    override fun append(kind: JournalKind, payload: ByteArray, timestampMs: Long): JournalEntry {
        val seq = dao.insert(
            JournalEntryEntity(kind = kind.toColumn(), payload = payload, timestamp = timestampMs)
        )
        return JournalEntry(seq = seq, kind = kind, payload = payload, timestampMs = timestampMs)
    }

    override fun entriesAfter(afterSeq: Long, limit: Int): List<JournalEntry> {
        if (limit <= 0) return emptyList()
        return dao.entriesAfter(afterSeq.coerceAtLeast(0), limit).map { it.toProtocol() }
    }

    override fun latestSeq(): Long = dao.latestSeq()

    private fun JournalEntryEntity.toProtocol(): JournalEntry = JournalEntry(
        seq = seq,
        kind = kind.toKind(),
        payload = payload,
        timestampMs = timestamp,
    )

    companion object {
        // Stable column codes — do NOT reuse or reorder; append only.
        private const val CODE_OUTCOME = 0
        private const val CODE_INBOUND = 1
        private const val CODE_STATE = 2

        private fun JournalKind.toColumn(): Int = when (this) {
            JournalKind.OUTCOME -> CODE_OUTCOME
            JournalKind.INBOUND -> CODE_INBOUND
            JournalKind.STATE -> CODE_STATE
        }

        private fun Int.toKind(): JournalKind = when (this) {
            CODE_OUTCOME -> JournalKind.OUTCOME
            CODE_INBOUND -> JournalKind.INBOUND
            CODE_STATE -> JournalKind.STATE
            else -> throw IllegalStateException("unknown journal kind code $this")
        }
    }
}
