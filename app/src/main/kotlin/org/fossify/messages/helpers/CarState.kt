package org.fossify.messages.helpers

import android.app.NotificationManager
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import org.fossify.commons.extensions.notificationManager

/**
 * Helpers for honoring Do Not Disturb while driving with Android Auto.
 *
 * Android Auto reads *posted* messaging notifications, independent of whether the phone silenced
 * them. So respecting DND in the car isn't about making the notification quiet on the phone — it's
 * about not posting a message notification Android Auto would announce.
 *
 * Car detection uses the CarConnection content provider (hosted by the Android Auto host app) with
 * TWO mechanisms, because a single cold one-shot query from a broadcast receiver has proven
 * unreliable in the field:
 *  1. [CarConnectionMonitor] — registered at app start, observes the provider and caches the latest
 *     connection state, so an established projection session is known before any message arrives.
 *  2. [probeCarConnection] — a synchronous query at decision time (also reports HOW it failed, for
 *     the persistent decision log), covering cold starts where the monitor hasn't primed yet.
 * A car is considered connected if EITHER says so.
 */

private const val CAR_CONNECTION_AUTHORITY = "androidx.car.app.connection"
private const val CAR_CONNECTION_STATE = "CarConnectionState"

const val CAR_CONNECTION_UNKNOWN = -1
const val CAR_CONNECTION_NOT_CONNECTED = 0
const val CAR_CONNECTION_NATIVE = 1
const val CAR_CONNECTION_PROJECTION = 2

/** One synchronous look at the provider, with the failure mode preserved for diagnostics. */
data class CarProbe(val type: Int, val detail: String)

fun Context.probeCarConnection(): CarProbe {
    return try {
        val uri = Uri.parse("content://$CAR_CONNECTION_AUTHORITY")
        val cursor = contentResolver.query(uri, arrayOf(CAR_CONNECTION_STATE), null, null, null)
            ?: return CarProbe(CAR_CONNECTION_UNKNOWN, "null-cursor")
        cursor.use {
            val index = it.getColumnIndex(CAR_CONNECTION_STATE)
            when {
                index < 0 -> CarProbe(CAR_CONNECTION_UNKNOWN, "no-state-column")
                !it.moveToNext() -> CarProbe(CAR_CONNECTION_UNKNOWN, "no-rows")
                else -> CarProbe(it.getInt(index), "row")
            }
        }
    } catch (e: Exception) {
        CarProbe(CAR_CONNECTION_UNKNOWN, "exception:${e.javaClass.simpleName}:${e.message?.take(60)}")
    }
}

/**
 * App-lifetime observer of the car connection state. Started once from the Application class; keeps
 * the last known state so the notification path doesn't depend on a fresh query racing a cold
 * provider. All provider I/O runs on its own handler thread.
 */
object CarConnectionMonitor {
    private const val TAG = "FossifyDnd"

    @Volatile
    var lastKnownType: Int = CAR_CONNECTION_UNKNOWN
        private set

    @Volatile
    var lastUpdatedMs: Long = 0L
        private set

    @Volatile
    private var started = false

    fun start(context: Context) {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            val appContext = context.applicationContext
            val thread = HandlerThread("car-connection-monitor").also { it.start() }
            val handler = Handler(thread.looper)
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    refresh(appContext)
                }
            }
            try {
                appContext.contentResolver.registerContentObserver(
                    Uri.parse("content://$CAR_CONNECTION_AUTHORITY"), false, observer
                )
            } catch (e: Exception) {
                Log.w(TAG, "car connection observer failed: ${e.message}")
            }
            handler.post { refresh(appContext) }
        }
    }

    /** Called on the monitor thread (or any background thread) to re-read the state. */
    fun refresh(context: Context) {
        val probe = context.probeCarConnection()
        if (probe.type != CAR_CONNECTION_UNKNOWN) {
            lastKnownType = probe.type
            lastUpdatedMs = System.currentTimeMillis()
        }
        Log.d(TAG, "car connection monitor: probe=${probe.type}(${probe.detail}) cached=$lastKnownType")
    }
}

/** True when either detection mechanism says the phone is projected to / running in a car. */
fun Context.isCarConnected(): Boolean {
    val probe = probeCarConnection()
    return probe.type > CAR_CONNECTION_NOT_CONNECTED ||
        CarConnectionMonitor.lastKnownType > CAR_CONNECTION_NOT_CONNECTED
}

/** The raw interruption filter, for logging. 1 = allow all (DND off); 2/3/4 = a DND mode. */
fun Context.currentInterruptionFilterSafe(): Int = try {
    notificationManager.currentInterruptionFilter
} catch (_: Exception) {
    NotificationManager.INTERRUPTION_FILTER_UNKNOWN
}

/** True when the phone's interruption filter is anything other than "allow all" (i.e. DND is on). */
fun Context.isDndActive(): Boolean =
    currentInterruptionFilterSafe() > NotificationManager.INTERRUPTION_FILTER_ALL
