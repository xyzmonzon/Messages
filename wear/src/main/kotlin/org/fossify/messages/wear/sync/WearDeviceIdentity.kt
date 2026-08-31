package org.fossify.messages.wear.sync

import android.content.Context
import android.util.Base64
import org.fossify.sync.protocol.SyncCrypto
import java.security.KeyFactory
import java.security.KeyPair
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

/**
 * The watch's stable cryptographic identity as a servant device — persisted so the pairing with the
 * phone (master) survives restarts. Mirrors the phone's DeviceIdentity. The watch signs every frame
 * it sends with [signing]; the master verifies against the public half, which must be registered on
 * the phone once (its base64 form is [signingPublicKeyBase64]).
 */
object WearDeviceIdentity {
    private const val PREFS = "fossify_wear_identity"
    private const val KEY_SIGN_PRIV = "sign_priv"
    private const val KEY_SIGN_PUB = "sign_pub"
    private const val KEY_BOX_PRIV = "box_priv"
    private const val KEY_BOX_PUB = "box_pub"

    // Baked "watch" identity — pre-authorized in the relay roster and registered on the phone. Every
    // fresh install adopts it, so a standalone watch reachable only over LTE (no adb) is trusted
    // without a per-device pairing step. Personal-build convenience; a public build would pair per
    // device instead of shipping a key.
    private const val BAKED_SIGN_PRIV = "MFECAQEwBQYDK2VwBCIEIDGO+NgBpsriyBRV/uILYkDTS+b8eUt9f2oAI+Plu15igSEA2U0cQkoI1i9eZx759dJKsog8Zu2MLorsieF49DdQl6E="
    private const val BAKED_SIGN_PUB = "MCowBQYDK2VwAyEA2U0cQkoI1i9eZx759dJKsog8Zu2MLorsieF49DdQl6E="
    private const val BAKED_BOX_PRIV = "MFECAQEwBQYDK2VuBCIEIOCDfPh7ftz0e52qyItBYe8vj9TmTLNX5AGss057p2pdgSEA8rcnhkSb+Ca6jUrn6n2jnV3pM1XfpSS73T/8rddNODQ="
    private const val BAKED_BOX_PUB = "MCowBQYDK2VuAyEA8rcnhkSb+Ca6jUrn6n2jnV3pM1XfpSS73T/8rddNODQ="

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
                bakedKeys().also { save(context, it) }
            }
            cached = keys
            return keys
        }
    }

    private fun bakedKeys(): SyncCrypto.DeviceKeys = SyncCrypto.DeviceKeys(
        signing = keyPairOf(BAKED_SIGN_PRIV, BAKED_SIGN_PUB, "Ed25519"),
        agreement = keyPairOf(BAKED_BOX_PRIV, BAKED_BOX_PUB, "X25519"),
    )

    private fun keyPairOf(privB64: String, pubB64: String, algorithm: String): KeyPair {
        val factory = KeyFactory.getInstance(algorithm)
        val priv = factory.generatePrivate(PKCS8EncodedKeySpec(unb64(privB64)))
        val pub = factory.generatePublic(X509EncodedKeySpec(unb64(pubB64)))
        return KeyPair(pub, priv)
    }

    /** The watch's Ed25519 public key, base64 (X.509/SPKI) — register this on the phone once. */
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
