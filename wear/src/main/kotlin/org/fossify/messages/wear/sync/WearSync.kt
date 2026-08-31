package org.fossify.messages.wear.sync

import android.content.Context
import android.util.Log
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.fossify.messages.wear.data.WearDatabase
import org.fossify.messages.wear.data.WearMessageEntity
import org.fossify.messages.wear.data.WearThreadEntity
import org.fossify.messages.wear.data.messageSig
import org.fossify.sync.protocol.ErrorFrame
import org.fossify.sync.protocol.MediaData
import org.fossify.sync.protocol.MsgInbound
import org.fossify.sync.protocol.MsgOutcome
import org.fossify.sync.protocol.SendStatus
import org.fossify.sync.protocol.ServantListener
import org.fossify.sync.protocol.ServantSyncEngine
import org.fossify.sync.protocol.StateUpdate
import org.fossify.sync.protocol.ThreadHistory
import org.fossify.sync.protocol.ThreadList

data class WearStatus(val connected: Boolean = false, val text: String = "connecting")

/**
 * Process-wide holder for the watch's servant sync runtime. Wires [ServantSyncEngine] to the relay
 * ([WearRelayTransport]) and a listener that writes every frame into the Room cache the UI observes.
 * The watch reaches the phone over its own Wi-Fi/LTE, so this is the whole standalone-away-from-phone
 * path — the phone (master) does the actual SMS send.
 */
object WearSync {
    private const val TAG = "FossifyWear"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var engine: ServantSyncEngine? = null
    private var transport: WearRelayTransport? = null
    private lateinit var db: WearDatabase

    @Volatile private var started = false

    private val _status = MutableStateFlow(WearStatus())
    val status: StateFlow<WearStatus> = _status.asStateFlow()

    /**
     * Register BouncyCastle so Ed25519/X25519 key generation and ChaCha20-Poly1305 resolve on Wear
     * images whose platform provider lacks them. Android ships a stripped-down "BC" provider, so we
     * replace it with the full one.
     */
    private fun installCryptoProvider() {
        if (java.security.Security.getProvider("BC") is org.bouncycastle.jce.provider.BouncyCastleProvider) return
        try {
            java.security.Security.removeProvider("BC")
            java.security.Security.insertProviderAt(org.bouncycastle.jce.provider.BouncyCastleProvider(), 1)
            Log.i(TAG, "BouncyCastle provider installed")
        } catch (t: Throwable) {
            Log.w(TAG, "BouncyCastle install failed: ${t.message}")
        }
    }

    fun threads(): Flow<List<WearThreadEntity>> = db.threadDao().observeThreads()
    fun messages(threadKey: String): Flow<List<WearMessageEntity>> = db.messageDao().observeMessages(threadKey)

    @Synchronized
    fun start(context: Context) {
        if (started) return
        installCryptoProvider()
        val app = context.applicationContext
        db = Room.databaseBuilder(app, WearDatabase::class.java, "fossify_wear.db")
            .fallbackToDestructiveMigration(true)
            .build()

        val cfg = WearConfig.load(app)
        val keys = WearDeviceIdentity.getOrCreate(app)
        Log.i(TAG, "watch public key (register on phone): ${WearDeviceIdentity.signingPublicKeyBase64(app)}")

        val listener = CacheListener()
        val transport = WearRelayTransport(
            config = cfg,
            signingKey = keys.signing,
            masterPubSpkiB64 = cfg.masterPubSpkiB64,
            onEnvelope = { env -> engine?.onFrame(env) },
            onConnected = {
                _status.value = WearStatus(true, "syncing")
                engine?.onReconnected()      // resend outbox + journal backfill
                engine?.requestThreadList()  // hydrate the conversation list
            },
            onStatus = { ok, text -> _status.value = WearStatus(ok, text) },
            scope = scope,
        )
        val engine = ServantSyncEngine(
            deviceId = cfg.deviceId,
            transport = transport,
            listener = listener,
        )
        this.engine = engine
        this.transport = transport
        started = true
        transport.connect()
    }

    /** User opened a thread: page its history from the phone and mark it read. */
    fun openThread(threadKey: String) {
        scope.launch {
            db.threadDao().clearUnread(threadKey)
            val t = db.threadDao().getThread(threadKey)
            engine?.markRead(org.fossify.sync.protocol.ThreadKey(threadKey))
            if (t != null && t.serverThreadId != 0L) {
                engine?.requestThreadHistory(t.serverThreadId, 0L, 0)
            }
        }
    }

    /** Send a text from the watch — the phone transmits it over cellular. */
    fun sendText(threadKey: String, body: String) {
        scope.launch {
            val t = db.threadDao().getThread(threadKey)
            val addresses = t?.addressList()?.takeIf { it.isNotEmpty() } ?: threadKey.split("|")
            engine?.sendText(addresses, body)
        }
    }

    // ---- listener: sync frames -> Room cache --------------------------------------------------

    private class CacheListener : ServantListener {
        override fun onThreadList(list: ThreadList) {
            scope.launch {
                for (s in list.threads) {
                    val key = s.threadKey.key
                    val existing = db.threadDao().getThread(key)
                    db.threadDao().upsert(
                        WearThreadEntity(
                            threadKey = key,
                            serverThreadId = s.serverThreadId,
                            title = s.displayName.ifEmpty { s.addresses.joinToString(", ") }.ifEmpty { key },
                            addresses = s.addresses.joinToString(","),
                            snippet = s.snippet,
                            timestampMs = maxOf(s.timestampMs, existing?.timestampMs ?: 0L),
                            unread = s.unreadCount,
                        )
                    )
                }
            }
        }

        override fun onThreadHistory(history: ThreadHistory) {
            scope.launch {
                for (m in history.messages) {
                    insertMessage(m.threadKey.key, m.body, m.timestampMs, m.incoming, if (m.incoming) "" else "sent")
                }
            }
        }

        override fun onInbound(inbound: MsgInbound) {
            scope.launch {
                val key = inbound.threadKey.key
                insertMessage(key, inbound.body, inbound.timestampMs, incoming = true, status = "")
                bumpThread(key, inbound.fromAddress, inbound.body, inbound.timestampMs, incUnread = true)
            }
        }

        override fun onOutcome(outcome: MsgOutcome) {
            scope.launch {
                val key = outcome.threadKey.key
                val status = when (outcome.status) {
                    SendStatus.SENT, SendStatus.DELIVERED -> "sent"
                    SendStatus.FAILED -> "failed"
                    else -> "queued"
                }
                insertMessage(key, outcome.body, outcome.timestampMs, incoming = false, status = status)
                bumpThread(key, null, outcome.body, outcome.timestampMs, incUnread = false)
            }
        }

        override fun onState(update: StateUpdate) { /* read-state: v1 no-op */ }
        override fun onMediaData(chunk: MediaData) { /* media on watch: later */ }
        override fun onError(error: ErrorFrame) {
            _status.value = WearStatus(_status.value.connected, "server: ${error.code}")
        }
    }

    private suspend fun insertMessage(threadKey: String, body: String, ts: Long, incoming: Boolean, status: String) {
        db.messageDao().insert(
            WearMessageEntity(
                threadKey = threadKey,
                body = body,
                timestampMs = ts,
                incoming = incoming,
                status = status,
                sig = messageSig(incoming, ts, body),
            )
        )
    }

    private suspend fun bumpThread(threadKey: String, fromAddress: String?, snippet: String, ts: Long, incUnread: Boolean) {
        val existing = db.threadDao().getThread(threadKey)
        db.threadDao().upsert(
            WearThreadEntity(
                threadKey = threadKey,
                serverThreadId = existing?.serverThreadId ?: 0L,
                title = existing?.title ?: fromAddress ?: threadKey,
                addresses = existing?.addresses ?: (fromAddress ?: threadKey),
                snippet = snippet,
                timestampMs = maxOf(ts, existing?.timestampMs ?: 0L),
                unread = (existing?.unread ?: 0) + if (incUnread) 1 else 0,
            )
        )
    }
}
