package org.fossify.messages.wear.sync

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.fossify.sync.protocol.Envelope
import org.fossify.sync.protocol.EnvelopeCodec
import org.fossify.sync.protocol.FrameAuthException
import org.fossify.sync.protocol.MasterTransport
import java.security.KeyPair
import java.util.concurrent.TimeUnit

/**
 * The watch's servant transport: an OkHttp WebSocket to the relay. Announces itself as SERVANT,
 * signs every outgoing frame with the watch key and verifies every incoming frame against the
 * master's pinned public key (so the relay stays a blind router). Auto-reconnects with backoff —
 * the watch drops off the network constantly (Doze, LTE handoff), and the sync engine's replay
 * heals any gap on reconnect.
 *
 * Implements [MasterTransport] (servant → master send); inbound verified frames are handed to
 * [onEnvelope] (the sync engine's onFrame).
 */
class WearRelayTransport(
    private val config: WearConfig,
    private val signingKey: KeyPair,
    private val masterPubSpkiB64: String,
    private val onEnvelope: suspend (Envelope) -> Unit,
    private val onConnected: suspend () -> Unit,
    private val onStatus: (Boolean, String) -> Unit,
    private val scope: CoroutineScope,
) : MasterTransport {

    private val client = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val masterPub: ByteArray = Base64.decode(masterPubSpkiB64, Base64.NO_WRAP)

    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var shouldRun = false
    @Volatile private var reconnectDelayMs = MIN_RECONNECT_MS

    fun connect() {
        shouldRun = true
        openSocket()
    }

    private fun openSocket() {
        if (!shouldRun) return
        onStatus(false, "connecting")
        val request = Request.Builder().url(config.relayUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val hello = """{"accountId":"${config.account}","deviceId":"${config.deviceId}","role":"SERVANT"}"""
                webSocket.send(hello)
                reconnectDelayMs = MIN_RECONNECT_MS
                onStatus(false, "authenticating")
                Log.i(TAG, "relay socket open, authenticating: ${config.relayUrl}")
            }

            // Auth handshake arrives as text frames; sign the nonce, sync on AUTH_OK.
            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val obj = org.json.JSONObject(text)
                    when (obj.optString("type")) {
                        "AUTH_CHALLENGE" -> {
                            val nonce = Base64.decode(obj.getString("nonce"), Base64.NO_WRAP)
                            val sig = org.fossify.sync.protocol.SyncCrypto.sign(nonce, signingKey)
                            webSocket.send("""{"sig":"${Base64.encodeToString(sig, Base64.NO_WRAP)}"}""")
                        }
                        "AUTH_OK" -> {
                            onStatus(true, "connected")
                            Log.i(TAG, "relay authenticated: ${config.relayUrl}")
                            scope.launch { onConnected() }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "auth handshake failed: ${e.message}")
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val envelope = try {
                    EnvelopeCodec.decodeAndVerify(bytes.toByteArray()) { deviceId ->
                        if (deviceId == MASTER_DEVICE_ID) masterPub else null
                    }
                } catch (e: FrameAuthException) {
                    Log.w(TAG, "dropped unverified frame: ${e.message}")
                    return
                }
                scope.launch { onEnvelope(envelope) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onStatus(false, "offline")
                Log.w(TAG, "relay socket failure: ${t.message}")
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onStatus(false, "offline")
                scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        if (!shouldRun) return
        val delay = reconnectDelayMs
        reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(MAX_RECONNECT_MS)
        scope.launch {
            kotlinx.coroutines.delay(delay)
            if (shouldRun) openSocket()
        }
    }

    override suspend fun send(envelope: Envelope) {
        webSocket?.send(EnvelopeCodec.encode(envelope, signingKey).toByteString())
    }

    fun close() {
        shouldRun = false
        webSocket?.close(1000, "watch stopping")
        webSocket = null
    }

    companion object {
        private const val TAG = "FossifyWear"
        private const val MASTER_DEVICE_ID = "master"
        private const val MIN_RECONNECT_MS = 2_000L
        private const val MAX_RECONNECT_MS = 30_000L
    }
}
