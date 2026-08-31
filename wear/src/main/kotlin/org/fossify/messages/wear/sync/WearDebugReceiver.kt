package org.fossify.messages.wear.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import org.fossify.messages.wear.BuildConfig

/**
 * Debug-only control surface for bringing the watch servant up over adb before a pairing UI exists.
 * Guarded by [BuildConfig.DEBUG] so it is inert in release builds. Used mainly to repoint the relay
 * URL for emulator testing (an emulator can't reach the tailnet, so it goes through a host tunnel at
 * 10.0.2.2).
 *
 *   adb shell am broadcast -a org.fossify.messages.wear.debug.SET_CONFIG \
 *     -e relayUrl ws://10.0.2.2:8787/sync -p org.fossify.messages.wear.debug
 */
class WearDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.action != ACTION_SET_CONFIG) return
        val current = WearConfig.load(context)
        val updated = current.copy(
            relayUrl = intent.getStringExtra("relayUrl") ?: current.relayUrl,
            account = intent.getStringExtra("account") ?: current.account,
            deviceId = intent.getStringExtra("deviceId") ?: current.deviceId,
            masterPubSpkiB64 = intent.getStringExtra("masterPub") ?: current.masterPubSpkiB64,
        )
        WearConfig.save(context, updated)
        Log.i("FossifyWear", "config updated via debug: relay=${updated.relayUrl} device=${updated.deviceId}")
    }

    companion object {
        const val ACTION_SET_CONFIG = "org.fossify.messages.wear.debug.SET_CONFIG"
    }
}
