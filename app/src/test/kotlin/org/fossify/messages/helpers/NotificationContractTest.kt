package org.fossify.messages.helpers

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows.shadowOf
import org.fossify.messages.extensions.showReceivedMessageNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies the Android Auto / Wear notification contract from Bug 1 by actually building and posting
 * a received-message notification and inspecting what landed in the NotificationManager. Runs on the
 * JVM via Robolectric; no device or emulator required.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationContractTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun postAndAwait(threadId: Long): Notification {
        context.showReceivedMessageNotification(
            messageId = 1L,
            isMms = false,
            address = "+15551234567",
            senderName = "Alice",
            body = "hello there",
            threadId = threadId,
            bitmap = null,
        )
        // The shortcut path may finish on a background thread; poll briefly for the posted notification.
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            // Drain the (paused) main looper so the Handler.post dispatch and any background-thread
            // notify that bounced back to it actually run.
            shadowOf(Looper.getMainLooper()).idle()
            val active = notificationManager.activeNotifications
            val match = active.firstOrNull { it.id == threadId.hashCode() }
            if (match != null) return match.notification
            Thread.sleep(25)
        }
        throw AssertionError("Notification was never posted")
    }

    @Test
    fun `received message posts a MessagingStyle notification with reply and mark-as-read semantic actions`() {
        // Not the open thread, so it must actually post.
        CurrentOpenThread.threadId = null
        val notification = postAndAwait(threadId = 7001L)

        // MessagingStyle is what Android Auto / Wear OS require to treat this as a conversation.
        val style = NotificationCompat.MessagingStyle
            .extractMessagingStyleFromNotification(notification)
        assertNotNull("notification must carry MessagingStyle", style)
        assertEquals("hello there", style!!.messages.last().text)

        assertEquals(Notification.CATEGORY_MESSAGE, notification.category)

        val actions: List<NotificationCompat.Action> =
            NotificationCompat.getInvisibleActions(notification) +
                (0 until NotificationCompat.getActionCount(notification)).mapNotNull {
                    NotificationCompat.getAction(notification, it)
                }
        val semanticActions = actions.map { it.semanticAction }
        assertTrue(
            "must expose a REPLY semantic action",
            semanticActions.contains(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
        )
        assertTrue(
            "must expose a MARK_AS_READ semantic action",
            semanticActions.contains(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
        )
        // The reply action must carry a RemoteInput so the car/watch can dictate a reply.
        val reply = actions.first {
            it.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_REPLY
        }
        assertNotNull(reply.remoteInputs)
        assertTrue(reply.remoteInputs!!.isNotEmpty())
    }

    @Test
    fun `no notification is posted when the conversation is already open`() {
        // Bug 4: suppress at the source instead of posting-then-cancelling.
        val threadId = 7002L
        CurrentOpenThread.threadId = threadId
        try {
            context.showReceivedMessageNotification(
                messageId = 2L,
                isMms = false,
                address = "+15551234567",
                senderName = "Alice",
                body = "you are looking at this thread",
                threadId = threadId,
                bitmap = null,
            )
            Thread.sleep(500)
            val match = notificationManager.activeNotifications.firstOrNull {
                it.id == threadId.hashCode()
            }
            assertEquals("open thread must not post a notification", null, match)
        } finally {
            CurrentOpenThread.threadId = null
        }
    }
}
