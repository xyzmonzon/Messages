package org.fossify.messages.sync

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
import org.fossify.sync.protocol.ServantTransport
import java.security.KeyPair
import java.util.concurrent.TimeUnit

/**
 * OkHttp-based WebSocket transport for the Android master (the phone with the SIM). It connects to a
 * relay, announces itself as MASTER, signs every outgoing frame and verifies every incoming one via
 * [EnvelopeCodec] — so the relay stays a blind router. Implements [ServantTransport]: the master
 * hands it frames already stamped with a `recipientDeviceId`; the relay broadcasts to all servants
 * and each servant drops frames not addressed to it.
 *
 * Mirrors the JVM `RelayClient` used in the tailnet harness, but with OkHttp (the standard Android
 * WebSocket stack) instead of Ktor's client.
 */
class RelayTransport(
    private val relayHost: String,
    private val relayPort: Int,
    private val accountId: String,
    private val masterDeviceId: String,
    private val signingKey: KeyPair,
    private val verifyKeyFor: (String) -> ByteArray?,
    private val onEnvelope: suspend (Envelope) -> Unit,
    private val scope: CoroutineScope,
    private val onLog: (String) -> Unit = {},
) : ServantTransport {

    private val client = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var shouldRun = false

    @Volatile
    private var reconnectDelayMs = MIN_RECONNECT_MS

    fun connect() {
        shouldRun = true
        openSocket()
    }

    private fun openSocket() {
        if (!shouldRun) return
        val url = "ws://$relayHost:$relayPort/sync"
        val request = Request.Builder().url(url).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                // Relay handshake: a JSON RelayHello text frame, then (if auth is on) a challenge.
                val hello = """{"accountId":"$accountId","deviceId":"$masterDeviceId","role":"MASTER"}"""
                webSocket.send(hello)
                reconnectDelayMs = MIN_RECONNECT_MS // reset backoff on a good connection
                onLog("relay socket open, authenticating: $url")
            }

            // Ed25519 connection auth (text frames): sign the relay's nonce with the master key.
            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val obj = org.json.JSONObject(text)
                    when (obj.optString("type")) {
                        "AUTH_CHALLENGE" -> {
                            val nonce = android.util.Base64.decode(obj.getString("nonce"), android.util.Base64.NO_WRAP)
                            val sig = org.fossify.sync.protocol.SyncCrypto.sign(nonce, signingKey)
                            webSocket.send("""{"sig":"${android.util.Base64.encodeToString(sig, android.util.Base64.NO_WRAP)}"}""")
                        }
                        "AUTH_OK" -> onLog("relay connected (authenticated)")
                    }
                } catch (e: Exception) {
                    onLog("auth handshake failed: ${e.message}")
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val raw = bytes.toByteArray()
                val envelope = try {
                    EnvelopeCodec.decodeAndVerify(raw) { verifyKeyFor(it) }
                } catch (e: FrameAuthException) {
                    onLog("dropped unverified frame: ${e.message}")
                    return
                }
                scope.launch { onEnvelope(envelope) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                onLog("relay socket failure: ${t.message}")
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onLog("relay socket closed: $code $reason")
                scheduleReconnect()
            }
        })
    }

    /**
     * Reconnect with exponential backoff so a dropped socket (Doze, network change, relay restart)
     * heals on its own. Without this the phone silently falls off the sync network until the app is
     * restarted. On reconnect the servants drive their own backfill, so no state is lost.
     */
    private fun scheduleReconnect() {
        if (!shouldRun) return
        val delay = reconnectDelayMs
        reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(MAX_RECONNECT_MS)
        scope.launch {
            kotlinx.coroutines.delay(delay)
            if (shouldRun) {
                onLog("relay reconnecting…")
                openSocket()
            }
        }
    }

    override suspend fun send(deviceId: String, envelope: Envelope) {
        // The envelope already carries its recipientDeviceId; the relay broadcasts and servants
        // filter. A dropped send is fine — the engine's ACK/replay heals it.
        webSocket?.send(EnvelopeCodec.encode(envelope, signingKey).toByteString())
    }

    fun close() {
        shouldRun = false
        webSocket?.close(1000, "gateway stopping")
        webSocket = null
    }

    companion object {
        private const val MIN_RECONNECT_MS = 2_000L
        private const val MAX_RECONNECT_MS = 30_000L
    }
}
