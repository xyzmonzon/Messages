package org.fossify.messages.wear.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * A small local mirror of the phone's threads/messages — a window, not a full copy. The watch is a
 * servant: this cache is filled by the sync engine (THREAD_LIST / THREAD_HISTORY / live frames) and
 * observed by the UI. Everything is keyed by [threadKey] (the address-derived key every sync frame
 * carries); [serverThreadId] rides along so the watch can page a thread's history from the phone.
 */
@Entity(tableName = "wear_threads")
data class WearThreadEntity(
    @PrimaryKey val threadKey: String,
    val serverThreadId: Long,
    val title: String,
    val addresses: String, // comma-joined
    val snippet: String,
    val timestampMs: Long,
    val unread: Int,
) {
    fun addressList(): List<String> = addresses.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

@Entity(
    tableName = "wear_messages",
    indices = [Index(value = ["threadKey", "sig"], unique = true), Index(value = ["threadKey"])],
)
data class WearMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val threadKey: String,
    val body: String,
    val timestampMs: Long,
    val incoming: Boolean,
    val status: String,
    /** De-dup key: same message arriving via history and the live journal collapses to one row. */
    val sig: String,
)

@Dao
interface WearThreadDao {
    @Query("SELECT * FROM wear_threads ORDER BY timestampMs DESC")
    fun observeThreads(): Flow<List<WearThreadEntity>>

    @Query("SELECT * FROM wear_threads WHERE threadKey = :threadKey")
    suspend fun getThread(threadKey: String): WearThreadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(thread: WearThreadEntity)

    @Query("UPDATE wear_threads SET unread = 0 WHERE threadKey = :threadKey")
    suspend fun clearUnread(threadKey: String)
}

@Dao
interface WearMessageDao {
    @Query("SELECT * FROM wear_messages WHERE threadKey = :threadKey ORDER BY timestampMs ASC")
    fun observeMessages(threadKey: String): Flow<List<WearMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(message: WearMessageEntity): Long
}

@Database(
    entities = [WearThreadEntity::class, WearMessageEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class WearDatabase : RoomDatabase() {
    abstract fun threadDao(): WearThreadDao
    abstract fun messageDao(): WearMessageDao
}

/** Compute the de-dup signature — direction + whole-second time + body (matches the web client). */
fun messageSig(incoming: Boolean, timestampMs: Long, body: String): String =
    "${if (incoming) "in" else "out"}|${timestampMs / 1000}|$body"
