package org.fossify.messages.sync

import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.getStringValue
import org.fossify.commons.extensions.queryCursor
import org.fossify.messages.extensions.getConversations
import org.fossify.messages.extensions.getMessages
import org.fossify.messages.extensions.getThreadParticipants
import org.fossify.messages.helpers.MESSAGES_LIMIT
import org.fossify.messages.models.Message
import org.fossify.sync.protocol.HistoryMessage
import org.fossify.sync.protocol.MediaBlob
import org.fossify.sync.protocol.MediaRef
import org.fossify.sync.protocol.MessageStore
import org.fossify.sync.protocol.SendStatus
import org.fossify.sync.protocol.ThreadHistory
import org.fossify.sync.protocol.ThreadKey
import org.fossify.sync.protocol.ThreadSummary

/**
 * [MessageStore] backed by the device's real SMS/MMS store — the same source the app's own UI reads
 * (Telephony provider via [getConversations]/[getMessages]), so a servant gets the COMPLETE history,
 * not just whatever crossed the sync journal. Read-only: it never mutates the message database.
 *
 * Threads are addressed to servants by their device-local [Message.threadId] ([ThreadSummary.serverThreadId]),
 * which the servant echoes back verbatim to page history. A [ThreadKey] is also attached so live
 * journal frames (MSG_INBOUND / MSG_OUTCOME) can be correlated to the same conversation on the servant.
 */
class MessagesStore(private val context: Context) : MessageStore {

    override suspend fun threadList(): List<ThreadSummary> = withContext(Dispatchers.IO) {
        context.getConversations()
            .filterNot { it.isArchived }
            .sortedByDescending { it.date }
            .map { c ->
                // Use the FULL participant set for the key. Conversation.phoneNumber holds only the
                // first member for a group, so a group sharing its first member with a 1:1 thread
                // would otherwise collide on threadKey and the two would merge.
                val addresses = threadAddresses(c.threadId).ifEmpty { listOf(c.phoneNumber) }
                ThreadSummary(
                    serverThreadId = c.threadId,
                    threadKey = ThreadKey.of(addresses),
                    addresses = addresses,
                    displayName = c.title,
                    snippet = c.snippet,
                    timestampMs = c.date.toLong() * 1000L,
                    read = c.read,
                    unreadCount = c.unreadCount,
                    isGroup = c.isGroupConversation,
                )
            }
    }

    override suspend fun history(
        serverThreadId: Long,
        beforeTimestampMs: Long,
        limit: Int,
    ): ThreadHistory = withContext(Dispatchers.IO) {
        val pageLimit = if (limit > 0) limit else MESSAGES_LIMIT
        // getMessages' dateFrom is an exclusive upper bound in SECONDS (DATE < dateFrom*1000).
        val dateFrom = if (beforeTimestampMs > 0) (beforeTimestampMs / 1000L).toInt() else -1
        // Ask for one more than the page so we can tell whether older messages remain.
        val raw: List<Message> = context.getMessages(
            threadId = serverThreadId,
            dateFrom = dateFrom,
            includeScheduledMessages = false,
            limit = pageLimit + 1,
        )
        // getMessages returns oldest -> newest. If we got more than a page, the extra is the oldest;
        // drop it and flag hasMore.
        val hasMore = raw.size > pageLimit
        val page = if (hasMore) raw.subList(raw.size - pageLimit, raw.size) else raw

        // Key by the full participant set (same as the thread list) so a group and a 1:1 sharing a
        // member never collide — computing the key from page senders alone would drift per page.
        val threadKey = ThreadKey.of(threadAddresses(serverThreadId).ifEmpty { listOf(serverThreadId.toString()) })

        val messages = page.map { m ->
            HistoryMessage(
                serverThreadId = serverThreadId,
                threadKey = threadKey,
                body = m.body,
                timestampMs = m.date.toLong() * 1000L,
                incoming = m.isReceivedMessage(),
                address = m.senderPhoneNumber,
                media = mediaRefsOf(m),
                read = m.read,
                status = statusOf(m),
            )
        }
        val oldestMs = page.firstOrNull()?.let { it.date.toLong() * 1000L } ?: 0L
        ThreadHistory(
            serverThreadId = serverThreadId,
            threadKey = threadKey,
            messages = messages,
            hasMore = hasMore,
            oldestTimestampMs = oldestMs,
        )
    }

    /** MMS image/video/file parts become MediaRefs; the id is the MMS part id (the media locator). */
    private fun mediaRefsOf(m: Message): List<MediaRef> {
        val parts = m.attachment?.attachments ?: return emptyList()
        return parts.map { a ->
            MediaRef(
                sha256 = a.id.toString(),  // locator: the MMS part id, resolved by media()
                mimeType = a.mimetype,
                sizeBytes = 0L,
                fileName = a.filename,
            )
        }
    }

    override suspend fun media(mediaId: String): MediaBlob? = withContext(Dispatchers.IO) {
        val partId = mediaId.toLongOrNull() ?: return@withContext null
        val uri = Uri.withAppendedPath("content://mms/part".toUri(), partId.toString())
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (_: Exception) {
            null
        } ?: return@withContext null
        MediaBlob(mimeTypeOfPart(partId) ?: "application/octet-stream", bytes)
    }

    private fun mimeTypeOfPart(partId: Long): String? {
        var mime: String? = null
        try {
            context.queryCursor(
                "content://mms/part".toUri(),
                arrayOf(Mms.Part._ID, Mms.Part.CONTENT_TYPE),
                "${Mms.Part._ID} = ?",
                arrayOf(partId.toString()),
                showErrors = false,
            ) { cursor -> mime = cursor.getStringValue(Mms.Part.CONTENT_TYPE) }
        } catch (_: Exception) {
        }
        return mime
    }

    /** All participant phone numbers for a thread (the whole group, not just the first member). */
    private fun threadAddresses(threadId: Long): List<String> =
        try {
            context.getThreadParticipants(threadId, null)
                .mapNotNull { it.phoneNumbers.firstOrNull()?.normalizedNumber?.ifBlank { it.phoneNumbers.firstOrNull()?.value } }
                .filter { it.isNotBlank() }
                .distinct()
        } catch (_: Exception) {
            emptyList()
        }

    private fun statusOf(m: Message): SendStatus = when {
        m.isReceivedMessage() -> SendStatus.SENT
        m.type == Sms.MESSAGE_TYPE_FAILED -> SendStatus.FAILED
        m.type == Sms.MESSAGE_TYPE_OUTBOX || m.type == Sms.MESSAGE_TYPE_QUEUED -> SendStatus.HANDED_TO_RADIO
        else -> SendStatus.SENT
    }
}
