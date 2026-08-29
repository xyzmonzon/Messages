package org.fossify.messages.sync

import android.content.Context
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.fossify.messages.extensions.getMessagesDB
import org.fossify.sync.protocol.DeviceCapability
import org.fossify.sync.protocol.DevicePlatform
import org.fossify.sync.protocol.DeviceProfile
import org.fossify.sync.protocol.DeviceRegistry
import org.fossify.sync.protocol.MasterSyncEngine
import org.fossify.sync.protocol.MediaRef
import org.fossify.sync.protocol.Radio
import org.fossify.sync.protocol.StateKind
import org.fossify.sync.protocol.ThreadKey

/**
 * Process-wide holder for the master sync engine on the phone. Instantiates [MasterSyncEngine] with
 * the Room-backed journal, a radio, and the OkHttp [RelayTransport], connects to the relay, restores
 * the idempotency map from the journal, and runs the liveness tick loop.
 *
 * This is the runtime that puts the phone on the sync network. The transport target and the paired
 * device set are supplied at start (from a debug trigger during bring-up; from the pairing UI and
 * saved config later).
 */
object SyncGateway {
    const val TAG = "FossifySync"
    const val MASTER_DEVICE_ID = "master"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registry = DeviceRegistry()

    @Volatile private var engine: MasterSyncEngine? = null
    @Volatile private var transport: RelayTransport? = null
    private var tickJob: Job? = null

    @Volatile private var running = false

    /**
     * The radio the engine transmits through. During bring-up this is a loopback that reports
     * success without touching the cellular modem (so the sync plane can be proven without holding
     * the default-SMS role). Swap for [MessagesRadio] once the app holds the SMS role on the phone.
     */
    var radio: Radio = LoopbackRadio()

    private class LoopbackRadio : Radio {
        override suspend fun transmit(send: org.fossify.sync.protocol.MsgSend): Radio.Result {
            Log.i(TAG, "loopback radio 'sent': to=${send.addresses} body=${send.body.take(40)}")
            return Radio.Result(success = true)
        }
    }

    @Synchronized
    fun start(context: Context, relayHost: String, relayPort: Int, accountId: String) {
        if (running) {
            Log.i(TAG, "gateway already running")
            return
        }
        val appContext = context.applicationContext
        val keys = DeviceIdentity.getOrCreate(appContext)
        val journal = RoomJournalStore(appContext.getMessagesDB().JournalDao())

        val transport = RelayTransport(
            relayHost = relayHost,
            relayPort = relayPort,
            accountId = accountId,
            masterDeviceId = MASTER_DEVICE_ID,
            signingKey = keys.signing,
            verifyKeyFor = { deviceId -> registry.get(deviceId)?.signPublicKey },
            onEnvelope = { envelope -> engine?.onFrame(envelope) },
            scope = scope,
            onLog = { Log.i(TAG, it) },
        )
        val engine = MasterSyncEngine(
            deviceId = MASTER_DEVICE_ID,
            journal = journal,
            registry = registry,
            transport = transport,
            radio = radio,
        )
        this.engine = engine
        this.transport = transport

        Log.i(TAG, "master public key (base64): ${DeviceIdentity.signingPublicKeyBase64(appContext)}")
        transport.connect()
        running = true

        scope.launch {
            engine.restoreFromJournal()
            Log.i(TAG, "journal restored; latest seq=${journal.latestSeq()}")
        }
        tickJob = scope.launch {
            while (running) {
                delay(5_000)
                engine.tick()
            }
        }
        Log.i(TAG, "gateway started -> $relayHost:$relayPort account=$accountId")
    }

    /** Register a paired servant device (its Ed25519 + X25519 public keys, base64). */
    fun addDevice(deviceId: String, signPubKeyB64: String, boxPubKeyB64: String = signPubKeyB64) {
        registry.register(
            DeviceProfile(
                deviceId = deviceId,
                name = deviceId,
                platform = DevicePlatform.OTHER,
                signPublicKey = Base64.decode(signPubKeyB64, Base64.NO_WRAP),
                boxPublicKey = Base64.decode(boxPubKeyB64, Base64.NO_WRAP),
                capabilities = setOf(DeviceCapability.MESSAGING),
                pairedAtMs = System.currentTimeMillis(),
            )
        )
        Log.i(TAG, "registered device: $deviceId")
    }

    /** Feed an inbound cellular message into the sync plane (SmsReceiver/MmsReceiver call this). */
    fun onInbound(fromAddress: String, body: String, media: List<MediaRef> = emptyList()) {
        val e = engine ?: return
        scope.launch { e.onInboundMessage(ThreadKey.of(listOf(fromAddress)), fromAddress, body, media) }
    }

    /** A thread was read on the phone; propagate to servants. */
    fun onLocalRead(address: String) {
        val e = engine ?: return
        scope.launch { e.onLocalStateChange(ThreadKey.of(listOf(address)), StateKind.READ) }
    }

    fun isRunning(): Boolean = running

    @Synchronized
    fun stop() {
        running = false
        tickJob?.cancel()
        transport?.close()
        transport = null
        engine = null
        Log.i(TAG, "gateway stopped")
    }
}
