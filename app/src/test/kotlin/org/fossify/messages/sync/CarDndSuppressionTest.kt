package org.fossify.messages.sync

import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ApplicationProvider
import org.fossify.messages.extensions.showReceivedMessageNotification
import org.fossify.messages.helpers.CurrentOpenThread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Verifies the DND-while-driving fix: when the phone is projected to Android Auto AND Do Not Disturb
 * is on, an incoming message must NOT post a notification (Android Auto reads posted messages, so the
 * only way to obey DND in the car is to not post). When not in the car, DND does not suppress the
 * post here — the phone/channel handles it — so the message still surfaces normally.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CarDndSuppressionTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** Fake of the Android Auto CarConnection provider; carState is toggled per test. */
    class FakeCarConnectionProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?,
        ): Cursor = MatrixCursor(arrayOf("CarConnectionState")).apply { addRow(arrayOf(carState)) }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

        companion object {
            @Volatile var carState: Int = 0 // 0 = not connected, 2 = projection
        }
    }

    @Before
    fun setUp() {
        CurrentOpenThread.threadId = null
        // Register the fake CarConnection provider for the authority the app queries.
        val provider = FakeCarConnectionProvider()
        provider.attachInfo(context, null)
        shadowOf(context.contentResolver).registerInputStream(Uri.EMPTY, null) // touch shadow
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(
            "androidx.car.app.connection", provider
        )
    }

    @After
    fun tearDown() {
        FakeCarConnectionProvider.carState = 0
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    /** Returns true if a notification for the thread is posted within the deadline. */
    private fun posts(threadId: Long): Boolean {
        context.showReceivedMessageNotification(
            messageId = 1L, isMms = false, address = "+15551234567",
            senderName = "Alice", body = "driving?", threadId = threadId, bitmap = null,
        )
        val deadline = System.currentTimeMillis() + 4000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            if (notificationManager.activeNotifications.any { it.id == threadId.hashCode() }) return true
            Thread.sleep(25)
        }
        return false
    }

    @Test
    fun `suppresses the notification when projected to a car with DND on`() {
        FakeCarConnectionProvider.carState = 2 // PROJECTION
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        org.junit.Assert.assertFalse("must not post while driving under DND", posts(9001L))
    }

    @Test
    fun `still posts when not in a car and DND is off (baseline)`() {
        FakeCarConnectionProvider.carState = 0 // not connected
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        org.junit.Assert.assertTrue("normal message must surface", posts(9002L))
    }

    @Test
    fun `still posts when in a car but DND is off`() {
        FakeCarConnectionProvider.carState = 2
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        org.junit.Assert.assertTrue("driving without DND should still surface the message", posts(9003L))
    }
}
