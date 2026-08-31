package org.fossify.messages.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import org.fossify.messages.BuildConfig
import org.fossify.messages.sync.SyncGateway

/**
 * Debug-only control surface for bringing the sync gateway up on a device over adb, before the
 * pairing UI exists. Guarded by BuildConfig.DEBUG so it is inert in release builds.
 *
 * Register a servant:
 *   adb shell am broadcast -a org.fossify.messages.debug.SYNC_ADD_DEVICE \
 *     -e id macbook -e signPub <base64> -e boxPub <base64> -p org.fossify.messages.debug
 * Inject an inbound message (proves fan-out without needing a real SMS):
 *   adb shell am broadcast -a org.fossify.messages.debug.SYNC_INBOUND \
 *     -e from +15551234567 -e body "hello" -p org.fossify.messages.debug
 */
class SyncDebugReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        when (intent.action) {
            ACTION_ADD_DEVICE -> {
                val id = intent.getStringExtra("id") ?: return
                val signPub = intent.getStringExtra("signPub") ?: return
                val boxPub = intent.getStringExtra("boxPub") ?: signPub
                SyncGateway.addDevice(id, signPub, boxPub)
            }

            ACTION_INBOUND -> {
                val from = intent.getStringExtra("from") ?: return
                val body = intent.getStringExtra("body") ?: ""
                SyncGateway.onInbound(from, body)
                Log.i(SyncGateway.TAG, "debug inbound injected from $from")
            }

            ACTION_READ -> {
                val address = intent.getStringExtra("address") ?: return
                SyncGateway.onLocalRead(address)
            }

            // Dump (and optionally clear) the persistent DND decision ring log to logcat, so a
            // drive can be diagnosed after the fact regardless of logcat rollover:
            //   adb shell am broadcast -a org.fossify.messages.debug.DND_LOG -p org.fossify.messages.debug
            ACTION_DND_LOG -> {
                val entries = org.fossify.messages.helpers.DndDecisionLog.dump(context)
                Log.i("FossifyDnd", "---- DND decision log (${entries.size} entries) ----")
                entries.forEach { Log.i("FossifyDnd", it) }
                Log.i("FossifyDnd", "---- end ----")
                if (intent.getBooleanExtra("clear", false)) {
                    org.fossify.messages.helpers.DndDecisionLog.clear(context)
                }
            }
        }
    }

    companion object {
        const val ACTION_ADD_DEVICE = "org.fossify.messages.debug.SYNC_ADD_DEVICE"
        const val ACTION_INBOUND = "org.fossify.messages.debug.SYNC_INBOUND"
        const val ACTION_READ = "org.fossify.messages.debug.SYNC_READ"
        const val ACTION_DND_LOG = "org.fossify.messages.debug.DND_LOG"
    }
}
