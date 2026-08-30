package org.fossify.messages.helpers

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import org.fossify.commons.extensions.notificationManager

/**
 * Helpers for honoring Do Not Disturb while driving with Android Auto.
 *
 * Android Auto reads *posted* messaging notifications, independent of whether the phone silenced
 * them. So respecting DND in the car isn't about making the notification quiet on the phone — it's
 * about not posting a message notification Android Auto would announce. These two checks let the
 * notification path suppress at the source when the phone is projected to a car and DND is on.
 */

// androidx.car.app CarConnection content provider — the sanctioned way to know if we're connected to
// a car. Queried directly (no heavy dependency); the provider is hosted by the Android Auto/
// Automotive host, so it's absent (→ NOT_CONNECTED) when no car is present.
private const val CAR_CONNECTION_AUTHORITY = "androidx.car.app.connection"
private const val CAR_CONNECTION_STATE = "CarConnectionState"

const val CAR_CONNECTION_NOT_CONNECTED = 0
const val CAR_CONNECTION_NATIVE = 1
const val CAR_CONNECTION_PROJECTION = 2

fun Context.getCarConnectionType(): Int {
    return try {
        val uri = Uri.parse("content://$CAR_CONNECTION_AUTHORITY")
        contentResolver.query(uri, arrayOf(CAR_CONNECTION_STATE), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(CAR_CONNECTION_STATE)
            if (index >= 0 && cursor.moveToNext()) cursor.getInt(index) else CAR_CONNECTION_NOT_CONNECTED
        } ?: CAR_CONNECTION_NOT_CONNECTED
    } catch (_: Exception) {
        CAR_CONNECTION_NOT_CONNECTED
    }
}

/** True when projected to Android Auto or running on Android Automotive. */
fun Context.isCarConnected(): Boolean = getCarConnectionType() != CAR_CONNECTION_NOT_CONNECTED

/** True when the phone's interruption filter is anything other than "allow all" (i.e. DND is on). */
fun Context.isDndActive(): Boolean {
    return try {
        notificationManager.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
    } catch (_: Exception) {
        false
    }
}
