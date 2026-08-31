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
import org.fossify.messages.extensions.messagingUtils
import org.fossify.messages.messaging.getSendMessageSettings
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
     * Override to force a specific radio (tests). Normally null: the gateway picks the real
     * [MessagesRadio] when the app holds the default-SMS role, else a loopback for bring-up.
     */
    var radioOverride: Radio? = null

    private class LoopbackRadio : Radio {
        override suspend fun transmit(send: org.fossify.sync.protocol.MsgSend): Radio.Result {
            Log.i(TAG, "loopback radio 'sent' (app is not default SMS): to=${send.addresses}")
            return Radio.Result(success = true)
        }
    }

    /** Real SMS send via the app's send path, correlated to the sent-status broadcast. */
    private fun realRadio(appContext: Context): Radio = MessagesRadio(
        dispatch = { send ->
            val settings = appContext.getSendMessageSettings()
            val id = appContext.messagingUtils.sendSmsMessage(
                text = send.body,
                addresses = send.addresses.toSet(),
                subId = settings.subscriptionId,
                requireDeliveryReport = settings.deliveryReports,
            ) ?: throw IllegalStateException("send produced no message id")
            Log.i(TAG, "real radio dispatched SMS to ${send.addresses}, id=$id")
            id
        },
    )

    private fun isDefaultSmsApp(context: Context): Boolean {
        // RoleManager is the source of truth on Q+; getDefaultSmsPackage reads a legacy setting that
        // isn't always in sync (e.g. when the role is granted without the old default being written).
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(android.app.role.RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_SMS)) {
                return rm.isRoleHeld(android.app.role.RoleManager.ROLE_SMS)
            }
        }
        return android.provider.Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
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
        val radio = radioOverride ?: if (isDefaultSmsApp(appContext)) {
            Log.i(TAG, "using real SMS radio (app is default SMS)")
            realRadio(appContext)
        } else {
            Log.i(TAG, "using loopback radio (app is not default SMS)")
            LoopbackRadio()
        }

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
            messageStore = MessagesStore(appContext),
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
