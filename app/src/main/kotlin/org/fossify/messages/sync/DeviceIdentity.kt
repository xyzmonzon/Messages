package org.fossify.messages.sync

import android.content.Context
import android.util.Base64
import org.fossify.sync.protocol.SyncCrypto
import java.security.KeyFactory
import java.security.KeyPair
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

/**
 * The master device's stable cryptographic identity, persisted so it survives process restarts (a
 * servant that paired with this phone keeps trusting it). Keys are stored base64-encoded in
 * SharedPreferences. NOTE: a production build should move the private keys into the Android Keystore;
 * this prefs-backed form is the first working iteration for on-device bring-up.
 */
object DeviceIdentity {
    private const val PREFS = "fossify_sync_identity"
    private const val KEY_SIGN_PRIV = "sign_priv"
    private const val KEY_SIGN_PUB = "sign_pub"
    private const val KEY_BOX_PRIV = "box_priv"
    private const val KEY_BOX_PUB = "box_pub"

    @Volatile
    private var cached: SyncCrypto.DeviceKeys? = null

    fun getOrCreate(context: Context): SyncCrypto.DeviceKeys {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val keys = if (prefs.contains(KEY_SIGN_PRIV)) {
                SyncCrypto.DeviceKeys(
                    signing = load(prefs, KEY_SIGN_PRIV, KEY_SIGN_PUB, "Ed25519"),
                    agreement = load(prefs, KEY_BOX_PRIV, KEY_BOX_PUB, "X25519"),
                )
            } else {
                SyncCrypto.generateDeviceKeys().also { save(context, it) }
            }
            cached = keys
            return keys
        }
    }

    /** The master's Ed25519 public key, base64 — the value a servant pins to trust this phone. */
    fun signingPublicKeyBase64(context: Context): String =
        Base64.encodeToString(getOrCreate(context).signing.public.encoded, Base64.NO_WRAP)

    private fun save(context: Context, keys: SyncCrypto.DeviceKeys) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            putString(KEY_SIGN_PRIV, b64(keys.signing.private.encoded))
            putString(KEY_SIGN_PUB, b64(keys.signing.public.encoded))
            putString(KEY_BOX_PRIV, b64(keys.agreement.private.encoded))
            putString(KEY_BOX_PUB, b64(keys.agreement.public.encoded))
            apply()
        }
    }

    private fun load(
        prefs: android.content.SharedPreferences,
        privKey: String,
        pubKey: String,
        algorithm: String,
    ): KeyPair {
        val factory = KeyFactory.getInstance(algorithm)
        val priv = factory.generatePrivate(PKCS8EncodedKeySpec(unb64(prefs.getString(privKey, "")!!)))
        val pub = factory.generatePublic(X509EncodedKeySpec(unb64(prefs.getString(pubKey, "")!!)))
        return KeyPair(pub, priv)
    }

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
}
