package org.fossify.messages.wear.sync

import android.content.Context

/**
 * Per-watch pairing config: which relay to reach, which account/room, this device's id, and the
 * master's public key to pin. Defaults are baked for bring-up (same relay + account as the web
 * client); a pairing screen will set these later. Overridable via SharedPreferences.
 */
data class WearConfig(
    val relayUrl: String,
    val account: String,
    val deviceId: String,
    val masterPubSpkiB64: String,
) {
    companion object {
        private const val PREFS = "fossify_wear_config"

        // Bring-up defaults — the tailnet relay fronted by Tailscale HTTPS, same room as the phone.
        private const val DEFAULT_RELAY = "wss://srv1801269.tail4de7d5.ts.net/sync"
        private const val DEFAULT_ACCOUNT = "roman-live"
        private const val DEFAULT_DEVICE_ID = "watch"
        private const val DEFAULT_MASTER_PUB =
            "MCowBQYDK2VwAyEAvlF5YijT/AVtlHrAd1L1mIthkkMIAEl3I5Z2/YGaZhI="

        fun load(context: Context): WearConfig {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return WearConfig(
                relayUrl = p.getString("relayUrl", DEFAULT_RELAY)!!,
                account = p.getString("account", DEFAULT_ACCOUNT)!!,
                deviceId = p.getString("deviceId", DEFAULT_DEVICE_ID)!!,
                masterPubSpkiB64 = p.getString("masterPub", DEFAULT_MASTER_PUB)!!,
            )
        }

        fun save(context: Context, cfg: WearConfig) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
                putString("relayUrl", cfg.relayUrl)
                putString("account", cfg.account)
                putString("deviceId", cfg.deviceId)
                putString("masterPub", cfg.masterPubSpkiB64)
                apply()
            }
        }
    }
}
