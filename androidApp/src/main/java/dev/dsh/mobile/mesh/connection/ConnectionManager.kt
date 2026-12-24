package dev.dsh.mobile.mesh.connection

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import dev.dsh.mobile.mesh.core.wire.ConnectionLoop
import dev.dsh.mobile.mesh.core.wire.ConnectionState
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.HarnessFileApi
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dev.dsh.mobile.mesh.core.wire.LoopConfig
import dev.dsh.mobile.mesh.core.wire.GenerationFailure
import dev.dsh.mobile.mesh.core.wire.HandshakeStep
import dev.dsh.mobile.mesh.core.wire.LoopSinks
import dev.dsh.mobile.mesh.core.wire.HarnessSession
import dev.dsh.mobile.mesh.core.wire.remoteConnectionLoginUrl
import dev.dsh.mobile.mesh.ui.screens.connect.ConnectFailure
import dev.dsh.mobile.mesh.ui.shouldRearmConnectionRecoveryOverlay
import dev.dsh.mobile.mesh.core.wire.HostGeneration
import dev.dsh.mobile.mesh.core.wire.RemoteStreamMux
import dev.dsh.mobile.mesh.core.wire.RemoteStreamException
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrame
import dev.dsh.mobile.mesh.core.wire.SessionExchange
import dev.dsh.mobile.mesh.core.wire.TransportFailure
import dev.dsh.mobile.mesh.core.wire.TransportFailures
import dev.dsh.mobile.mesh.core.wire.deviceHubReportBrowserDetails
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Deliberately excludes exception messages, which can contain endpoint or account details. */
internal fun safeTransportDiagnostic(cause: Throwable): String = when (cause) {
    is dev.dsh.mobile.mesh.core.wire.WebSocketClosedException ->
        "WebSocketClosedException:code=${cause.code}:${TransportFailures.classify(cause).name}"
    else -> "${cause.javaClass.simpleName}:${TransportFailures.classify(cause).name}"
}

/** UI-facing connection state. */
enum class ConnectionPhase { DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING }

/**
 * How far the readiness handshake has got, so the connect screen can say what it is doing.
 *
 * `OpeningStreams` is now one socket rather than two, and `Verifying` is waiting for the
 * host's ready frame rather than a `host.describe` answer. The names are kept because what
 * they mean to someone watching the screen has not changed.
 */
enum class ConnectStage { Idle, Validating, Reaching, OpeningStreams, Verifying, Connected }

data class ConnectionUiState(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val host: HostConfig? = null,
    val description: HostDescription? = null,
    val stage: ConnectStage = ConnectStage.Idle,
    /**
     * Why the most recent generation failed, or null.
     *
     * Survives the backoff ticks between attempts on purpose: the loop keeps retrying, and wiping
     * this on every state change would blank the only explanation the user gets.
     */
    val failure: ConnectFailure? = null,
    /** The private-network node is waiting for approval outside the app. */
    val authorizationPending: String? = null,
    /** The embedded Tailscale sign-in page, when this pending authorization needs one. */
    val tailscaleLoginUrl: String? = null,
    /** Consecutive failed handshake attempts; 0 while none has failed. */
    val attempts: Int = 0,
    /** True once at least one generation completed the readiness handshake. */
    val hasConnected: Boolean = false,
    /** True while the app has returned from background but the live carrier is not revalidated. */
    val foregroundCheckPending: Boolean = false,
    /** Global input fence while a background/lock-screen recovery rebuilds the connection. */
    val recoveryOverlayVisible: Boolean = false,
)

/**
 * Owns the live connection to one harness: the ConnectionLoop (readiness
 * handshake + reconnect/backoff), the foreground service binding for
 * background operation, and the UI state mirror. Single active host at a time.
 */
@Singleton
class ConnectionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clientFactory: HarnessClientFactory,
    private val hostsStore: HostsStore,
    private val meshTransport: MeshTransportManager,
    private val sshTunnel: SshTunnelManager,
    private val sessions: HarnessSessionStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val networkTracker = DefaultNetworkTracker(connectivity.activeNetwork)
    private val networkRecoveryGate = NetworkRecoveryGate()
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val internet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            trace(
                "network-capabilities",
                describeNetwork(network) + " foreground=$appInForeground retained=$keepConnectedInBackground" +
                    " hasHost=${activeHost != null} gatePending=${networkRecoveryGate.isPending()}",
            )
            if (!shouldRecoverOnNetworkEvent(appInForeground, keepConnectedInBackground, activeHost != null) ||
                !internet
            ) return
            if (networkRecoveryGate.isPending() && shouldStartNetworkRecovery(
                    isActiveNetwork = connectivity.activeNetwork == network,
                    hasInternetCapability = internet,
                )) {
                Log.d("ConnectionManager", "Validated replacement network available: $network")
                markCarrierRecoveryNeeded()
                startPendingNetworkRecovery()
                trace("handover-network-ready", describeNetwork(network))
            }
        }

        override fun onAvailable(network: Network) {
            trace(
                "network-available",
                describeNetwork(network) + " previous=${networkTracker.current()} active=${connectivity.activeNetwork}" +
                    " foreground=$appInForeground retained=$keepConnectedInBackground hasHost=${activeHost != null}" +
                    " phase=${_state.value.phase} hasConnected=${_state.value.hasConnected}",
            )
            val connected = _state.value.phase == ConnectionPhase.CONNECTED
            val (operationInFlight, operationNetwork) = synchronized(operationLock) {
                val inFlight = connectJob?.isActive == true
                inFlight to if (inFlight) connectOperationNetwork else null
            }
            val previous = networkTracker.current()
            networkTracker.onAvailable(network, connected)
            defaultNetwork = networkTracker.current()
            networkLostWhileConnected = networkTracker.hasRecoveryNeeded()
            synchronized(operationLock) {
                var markedHandover = false
                if (networkLostWhileConnected && previous != network) {
                    networkRecoveryGate.markPending()
                    markedHandover = true
                }
                // A replacement network also unblocks a stranded recovery against the old path.
                if (shouldReArmOnReplacementNetwork(
                        connected = connected,
                        networkChanged = previous != network,
                        hasDesiredHost = activeHost != null || suspendedHost != null,
                        operationInFlight = connectJob != null,
                        operationTargetsReplacementNetwork = connectJob != null && connectOperationNetwork == network,
                    )) {
                    networkRecoveryGate.markPending()
                    markedHandover = true
                }
                if (previous != network && markedHandover) supersedeRecoveryRetryLocked("new-network")
            }
            Log.d("ConnectionManager", "Default network available: $network (previous=$previous, dirty=${networkRecoveryGate.isPending()})")
            trace(
                "network-default-changed",
                "network=$network previous=$previous recoveryNeeded=$networkLostWhileConnected" +
                    " gatePending=${networkRecoveryGate.isPending()} active=${connectivity.activeNetwork}" +
                    " operationInFlight=$operationInFlight phase=${_state.value.phase}",
            )
            if (previous != network) {
                // A retained userspace mesh keeps the direct paths it learned on the previous
                // underlay; ZeroTier prefers them for minutes and black-holes every dial meanwhile.
                meshTransport.noteDefaultNetworkChanged()
            }
            if (shouldRecoverOnNetworkEvent(appInForeground, keepConnectedInBackground, activeHost != null) && networkRecoveryGate.isPending()) {
                markCarrierRecoveryNeeded()
                trace("handover-recovery-arm", describeNetwork(network))
                if (shouldStartNetworkRecovery(
                        isActiveNetwork = connectivity.activeNetwork == network,
                        hasInternetCapability = connectivity.getNetworkCapabilities(network)
                            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
                    )) {
                    startPendingNetworkRecovery()
                } else {
                    Log.d("ConnectionManager", "Replacement network is not internet-capable yet; keeping recovery pending")
                    schedulePendingNetworkRecoveryRecheck()
                }
            }
        }

        override fun onLost(network: Network) {
            trace(
                "network-lost",
                describeNetwork(network) + " current=${networkTracker.current()}" +
                    " foreground=$appInForeground retained=$keepConnectedInBackground" +
                    " phase=${_state.value.phase} hasConnected=${_state.value.hasConnected}",
            )
            val before = networkTracker.current()
            networkTracker.onLost(network, _state.value.phase == ConnectionPhase.CONNECTED)
            defaultNetwork = networkTracker.current()
            networkLostWhileConnected = networkTracker.hasRecoveryNeeded()
            if (networkLostWhileConnected && before == network) {
                synchronized(operationLock) {
                    networkRecoveryGate.markPending()
                    supersedeRecoveryRetryLocked("new-network")
                }
                if (shouldScheduleForegroundNetworkRecheck(
                        appInForeground,
                        networkRecoveryGate.isPending(),
                        keepConnectedInBackground,
                    )) schedulePendingNetworkRecoveryRecheck()
            }
            if (before != network) {
                Log.d("ConnectionManager", "Ignoring stale network lost: $network (current=$before)")
            } else {
                Log.d("ConnectionManager", "Default network lost: $network")
            }
        }
    }

    private val _state = MutableStateFlow(ConnectionUiState())
    val state: StateFlow<ConnectionUiState> = _state.asStateFlow()

    private var loop: ConnectionLoop? = null
    private var api: DshApiClient? = null
    private val eventApis = java.util.concurrent.ConcurrentHashMap<String, DshApiClient>()
    private var activeHost: HostConfig? = null
    private var activeBaseUrl: String? = null
    /** The current generation's `/api/file` route; images must not outlive the connection that served them. */
    @Volatile private var activeFileApi: HarnessFileApi? = null
    private var pendingTransportReady: (suspend (String) -> Unit)? = null
    private val authorizationResumeMutex = Mutex()
    /** Serializes every mutation of the singleton mesh/SSH resource stack. */
    private val lifecycleMutex = Mutex()
    /** Makes token validation and API/loop publication atomic against retirement. */
    private val publicationLock = Any()
    /** Protects replacement of the one manager-owned operation job and its monotonic start time. */
    private val operationLock = Any()
    /** Monotonic start time and network target for the current connectJob. */
    private var connectOperationStartedAtNanos = 0L
    private var connectOperationNetwork: Network? = null
    private data class ConnectionIntent(
        val host: HostConfig,
        val afterTransportReady: suspend (String) -> Unit,
        val protocolSelection: HarnessProtocolSelection = HarnessProtocolSelection(host.lastProtocol),
    )
    private val activeProtocol = MutableStateFlow<HarnessProtocol?>(null)
    /** API family for the current connection; fallback results can later be corrected. */
    val harnessProtocol: HarnessProtocol? get() = activeProtocol.value
    val harnessProtocolChanges: StateFlow<HarnessProtocol?> = activeProtocol.asStateFlow()
    @Volatile private var activeUserQuestionsCapability: Boolean? = null
    /** True only after a read-only projection positively identifies the timed question service. */
    val supportsUserQuestionsRemote: Boolean get() = activeUserQuestionsCapability == true
    private val _terminalAvailable = MutableStateFlow(false)
    val terminalAvailable: StateFlow<Boolean> = _terminalAvailable.asStateFlow()
    /** The selected API family replaces `subagents/list` with a parent projection. */
    val supportsSubagentCatalogProjection: Boolean
        get() = activeProtocol.value == HarnessProtocol.PARENT_CATALOG
    val subagentCatalogProtocolUndetermined: Boolean
        get() = activeProtocol.value == HarnessProtocol.UNDETERMINED
    /** Modern permission projections carry only currentValue; catalog RPC supplies selectable options. */
    val supportsPermissionPresetsCatalog: Boolean
        get() = activeProtocol.value == HarnessProtocol.PARENT_CATALOG
    private val lifecycle = ConnectionLifecycleCoordinator<ConnectionIntent>()
    private var teardownJob: Job? = null
    @Volatile private var connectJob: Job? = null
    @Volatile private var transportRecoveryInFlight = false
    /** A carrier failure can arrive while another operation is unwinding; keep it armed until the slot is free. */
    @Volatile private var carrierRecoveryPending = false
    @Volatile private var networkLostWhileConnected = false
    /** Version reserved by an active recovery; a later callback is never acknowledged by it. */
    @Volatile private var networkRecoveryAttemptVersion: Long? = null
    @Volatile private var networkRecoveryTransportSucceeded = false
    /** Carrier failure recovered successfully but its network handover still needs claiming. */
    @Volatile private var carrierRecoverySucceededPendingHandover = false
    @Volatile private var defaultNetwork: Network? = null
    @Volatile private var lifecycleEpoch = 0L
    private val recoveryLock = Any()
    private val loopFence = RecoveryCallbackFence()
    @Volatile private var recoveryJob: Job? = null
    @Volatile private var recoveryRetryJob: Job? = null
    @Volatile private var foregroundRetryNeedsResume = false
    @Volatile private var recoveryRetryWaitingForOperation = false
    // These values are protected by operationLock. A retry belongs only to the claimed handover
    // that failed; a later network event must start with the fast first-attempt policy.
    private var recoveryRetryWaitingAttempt = 0
    private var handoverRetryVersion: Long? = null
    private var handoverRetryTargetRevision: Long? = null
    private var handoverRetryAttempt = 0
    /** If foreground resumes during a claimed recovery, its failure must schedule from the fresh round. */
    private var foregroundRecoveryBackoffResetPending = false
    @Volatile private var probeRecoveryPending = false
    @Volatile private var appInForeground = false
    /** Identifies the foreground visit observed by the diagnostic collector, or null in background. */
    private val watchdogForegroundEpoch = MutableStateFlow<Long?>(null)
    /** Wall clock of the last background stop; 0 until this process has actually been backgrounded. */
    @Volatile private var backgroundedAtMs = 0L
    /** `elapsedRealtime - uptimeMillis` at background, so resume can report deep-sleep time. */
    @Volatile private var backgroundSleepBaseMs = 0L
    private val lifecycleTransitionLock = Any()
    private val serviceStartGate = ForegroundServiceStartGate()
    @Volatile private var keepConnectedInBackground = false
    private val activeFileTransferLeases = AtomicInteger(0)
    @Volatile private var foregroundProbeJob: Job? = null
    @Volatile private var publishedGenerationNeedsProbe = false
    /** A retained background carrier remains usable, but must be checked on the next foreground. */
    private var verifyOnNextForeground = false
    private var foregroundTransitionEpoch = 0L
    private var foregroundProbeGeneration: HostGeneration? = null
    private var lastPublishedGeneration: HostGeneration? = null
    private var generationOwner: RecoveryCallbackFence.Token? = null
    private var generationEpoch = -1L
    /**
     * Monotonic revision of the published-generation slot, guarded by [lifecycleTransitionLock].
     *
     * An asynchronous probe result commits inside that lock, but its recovery side effect runs
     * later, outside it. The revision lets that effect prove no generation was published, failed
     * or retired in between: comparing only `generation == null` cannot tell two generations apart.
     */
    private var generationRevision = 0L
    /** Failure reason from the last retired mux, retained across ConnectionLoop's reconnect window. */
    @Volatile private var lastMuxCarrierFailure: Throwable? = null
    /** Latest desired host retained across a background-disabled suspension. */
    @Volatile private var suspendedHost: HostConfig? = null
    private var suspendedTransportReady: (suspend (String) -> Unit)? = null
    @Volatile private var suspendedForBackground = false
    private val backgroundSuspendInProgress = AtomicBoolean(false)
    /** One silent launch-token exchange per recovery episode; a repeated 401 means it did not help. */
    private val silentSessionRenewalClaimed = AtomicBoolean(false)
    /** Every 401 while this is set belongs to the exchange already running; do not publish it. */
    @Volatile private var silentSessionRenewalInFlight = false
    /** Serializes silent exchanges so a foreground refresh and a recovery repair cannot race. */
    private val sessionRenewalMutex = Mutex()
    @Volatile private var sessionRefreshJob: Job? = null
    /** Serializes token-link reads from connection publication and the Web-page entry. */
    private val launchTokenRefreshMutex = Mutex()
    @Volatile private var launchTokenRefreshJob: Job? = null
    @Volatile private var devicePresenceJob: Job? = null
    /** Host whose stored launch token the last proactive exchange refused; retrying it is pointless. */
    @Volatile private var sessionRefreshBlockedHostId: String? = null
    private val _sessionTokenStale = MutableStateFlow(false)
    /**
     * The active connection still works, but the harness refused its stored launch token.
     *
     * The cookie will expire eventually and only a new token can renew it, so the connection list
     * offers the token prompt while the user still has time to replace it.
     */
    val sessionTokenStale: StateFlow<Boolean> = _sessionTokenStale.asStateFlow()

    init {
        // SSHJ only exposes a forwarder's terminal event by returning from listen(). Turn that into
        // the same state transition as a mux carrier failure instead of waiting for a timer, ping,
        // or the next user request to discover a dead local relay.
        sshTunnel.onRelayTerminated = { token -> onSshRelayTerminated(token) }
        runCatching {
            defaultNetwork = connectivity.activeNetwork
            connectivity.registerDefaultNetworkCallback(networkCallback)
        }.onFailure { Log.w("ConnectionManager", "Unable to register network callback", it) }
        // Apply the background-retention toggle immediately instead of waiting for a later
        // handshake. This also tears down the foreground-service notification when it is disabled.
        // Recovery is normally sub-second; anything still blocked after ten seconds is the
        // symptom users report hours later, when logcat has rolled over. The watchdog journals a
        // self-describing snapshot so the next export says what was still pending and on which
        // network, instead of only that the spinner was up.
        scope.launch { recoveryWatchdog() }
        scope.launch {
            // A published connection ends the recovery episode; the next outage may renew again.
            var connected = false
            _state.collect { state ->
                val nowConnected = state.phase == ConnectionPhase.CONNECTED
                if (nowConnected && !connected) silentSessionRenewalClaimed.set(false)
                connected = nowConnected
            }
        }
        scope.launch {
            hostsStore.settings.collect { settings ->
                keepConnectedInBackground = settings.keepConnectedInBackground
                lifecycle.setRetainInBackground(settings.keepConnectedInBackground)
                if (settings.keepConnectedInBackground && _state.value.phase == ConnectionPhase.CONNECTED && appInForeground) {
                    startService()
                } else if (!settings.keepConnectedInBackground) {
                    stopService()
                    if (shouldSuspendAfterRetentionDisabled(
                            keepConnectedInBackground = settings.keepConnectedInBackground,
                            appInForeground = appInForeground,
                            hasDesiredHost = activeHost != null || suspendedHost != null,
                            activeFileTransfer = activeFileTransferLeases.get() > 0,
                            alreadySuspended = suspendedForBackground,
                        )) suspendConnectionForBackground()
                }
            }
        }
    }

    /**
     * The current generation, or null while disconnected.
     *
     * Screens need it for two things the unary client cannot give them: the mux, to open a
     * session journal or the control stream, and the `clientId` every waterfall answer has to
     * carry. It is replaced wholesale on each reconnect, so nothing may cache the mux out of it.
     */
    @Volatile
    var generation: HostGeneration? = null
        private set

    /**
     * Host event frames (screens subscribe here).
     *
     * One flow now, where there were two: 0.1.2 delivers notifications and pending waterfalls
     * on the single `$events` stream, and the mux/host split it replaced no longer exists.
     *
     * Nothing here is replayed after a reconnect. State that must survive one has to come from
     * a query or a stream baseline instead — an `emit` that arrives while disconnected is gone.
     */
    val eventFrames = kotlinx.coroutines.flow.MutableSharedFlow<RemoteEventFrame>(extraBufferCapacity = 256)

    /** Emits every newly published transport generation, including same-phase CONNECTED replacements. */
    val connectedGenerations = kotlinx.coroutines.flow.MutableSharedFlow<HostGeneration>(extraBufferCapacity = 8)

    private fun restoreTerminalCapability() {
        val selection = lifecycle.current()?.value?.protocolSelection ?: return
        _terminalAvailable.value = terminalCapabilityForConnection(selection, null, null)
    }

    /** One recovery/handover decision for the durable diagnostic journal (see [ConnectionTrace]). */
    private fun trace(event: String, detail: String = "") = ConnectionTrace.record(event, detail)

    /**
     * Stable failure category for the journal.
     *
     * Release builds rename exception classes, so `simpleName` reads as an obfuscated token there;
     * these checks carry across builds and answer the question the export is used for: did the
     * mesh never become ready, did the host refuse, or did the operation time out?
     */
    private fun failureKind(error: Throwable): String = when {
        error is MeshNotReady -> "mesh-not-ready"
        error is MeshAuthorizationPending -> "mesh-authorization-pending"
        error is TimeoutCancellationException -> "operation-timeout"
        error is CancellationException -> "cancelled"
        TransportFailures.classify(error) != TransportFailure.OTHER ->
            "transport-${TransportFailures.classify(error).name.lowercase()}"
        error is java.io.IOException -> "io"
        else -> "other"
    }

    /**
     * Network identity in one token: an id alone cannot tell a Wi-Fi drop from a cellular handover,
     * and the transport plus capabilities are what explain a recovery decision later.
     */
    private fun describeNetwork(network: Network?): String {
        if (network == null) return "network=none"
        val capabilities = runCatching { connectivity.getNetworkCapabilities(network) }.getOrNull()
        val transports = buildList {
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) add("wifi")
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) add("cellular")
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) add("vpn")
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) add("ethernet")
        }
        return "network=$network transport=${transports.ifEmpty { listOf("unknown") }.joinToString("+")}" +
            " internet=${capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true}" +
            " validated=${capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true}" +
            " suspended=${capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED) == false}"
    }

    private fun sinksFor(
        token: RecoveryCallbackFence.Token,
        owner: ConnectionLifecycleCoordinator.Token,
    ): LoopSinks = object : LoopSinks {
        override fun onEventFrame(frame: RemoteEventFrame) {
            loopFence.runIfCurrent(token) { eventFrames.tryEmit(frame) }
        }

        override fun onConnected(generation: HostGeneration) {
            // Arbitrate a ready generation and a pending handover using the same slot lock.
            // The callback fence is always acquired after operationLock, never the reverse.
            synchronized(operationLock) {
            loopFence.runIfCurrent(token) {
            if (!lifecycle.accepts(owner)) return@runIfCurrent
            val generationApi = api ?: return@runIfCurrent
            acknowledgeNetworkHandoverFromReadyGeneration(generation)
            synchronized(lifecycleTransitionLock) {
            this@ConnectionManager.generation = generation
            generationOwner = token
            generationEpoch = lifecycleEpoch
            generationRevision++
            if (publishedGenerationNeedsProbe) _terminalAvailable.value = false
            eventApis[generation.clientId] = generationApi
            val host = activeHost
            val previousState = _state.value
            val needsLivenessProbe = shouldProbePublishedGeneration(
                hasConnected = previousState.hasConnected,
                recoveryOverlayVisible = previousState.recoveryOverlayVisible || previousState.foregroundCheckPending,
                generationAlreadyNeedsProbe = publishedGenerationNeedsProbe,
            )
            Log.d("ConnectionManager", "Connected generation published for ${host?.id} needsLivenessProbe=$needsLivenessProbe")
            trace(
                "generation-ready",
                "host=${host?.id} clientId=${generation.clientId} needsLivenessProbe=$needsLivenessProbe" +
                    " foreground=$appInForeground phase=${previousState.phase} hasConnected=${previousState.hasConnected}" +
                    " previouslyPublished=${lastPublishedGeneration !== generation}",
            )
            if (host != null) scope.launch { hostsStore.touchHost(host.host, host.port) }
            publishedGenerationNeedsProbe = needsLivenessProbe
            if (needsLivenessProbe) {
                _state.value = ConnectionUiState(
                    phase = ConnectionPhase.RECONNECTING,
                    host = activeHost,
                    description = generation.description,
                    stage = ConnectStage.Verifying,
                    attempts = previousState.attempts,
                    hasConnected = true,
                    recoveryOverlayVisible = true,
                    foregroundCheckPending = true,
                )
                Log.w("ConnectionManager", "Generation opened after lifecycle boundary; withholding CONNECTED until host probe succeeds")
                trace("generation-withheld", "host=${host?.id} clientId=${generation.clientId} foreground=$appInForeground")
                if (appInForeground) probePublishedGeneration(generation, generationApi, host?.id, lifecycleEpoch)
                return@runIfCurrent
            }
            _state.value = ConnectionUiState(
                phase = ConnectionPhase.CONNECTED,
                host = activeHost,
                description = generation.description,
                stage = ConnectStage.Connected,
                failure = null,
                attempts = 0,
                hasConnected = true,
                recoveryOverlayVisible = needsLivenessProbe,
                foregroundCheckPending = needsLivenessProbe,
            )
            restoreTerminalCapability()
            lastPublishedGeneration = generation
            connectedGenerations.tryEmit(generation)
            scheduleLaunchTokenRefresh()
            startDevicePresence(generation, generationApi)
            lastMuxCarrierFailure = null
            maybeStartService()
            trace("generation-published", "host=${host?.id} clientId=${generation.clientId} foreground=$appInForeground")
            }
            }
            }
        }

        override fun onStateChange(state: ConnectionState) {
            var recoverCarrier = false
            loopFence.runIfCurrent(token) {
            // The mux generation is no longer usable as soon as the carrier starts reconnecting.
            // Keep the unary client: it is an HTTP client, not the retired WebSocket generation, and
            // clearing it here makes the UI report "not connected" forever after the next successful
            // reconnect because the loop does not need to rebuild this stateless client.
            val current = _state.value
            if (state == ConnectionState.RECONNECTING) {
                val carrierFailure = generation?.mux?.failure ?: lastMuxCarrierFailure
                if (carrierFailure != null) lastMuxCarrierFailure = carrierFailure
                synchronized(lifecycleTransitionLock) {
                    generation = null
                    generationOwner = null
                    generationEpoch = -1L
                    generationRevision++
                }
                trace(
                    "loop-reconnecting",
                    "carrierFailure=${carrierFailure?.let(::safeTransportDiagnostic) ?: "none"}" +
                        " phase=${current.phase} hasConnected=${current.hasConnected}" +
                        " foreground=$appInForeground gatePending=${networkRecoveryGate.isPending()}",
                )
                // The loop emits RECONNECTING for its first generation after a carrier replacement.
                // That is not a second carrier loss: the replacement's own ready handshake is still
                // authoritative, and renewing here creates a foreground relay churn loop.
                if (shouldIgnoreReplacementLoopReconnect(
                        phase = current.phase,
                        transportRecoveryInFlight = synchronized(recoveryLock) { transportRecoveryInFlight },
                    )) return@runIfCurrent
                // Only an established carrier moving from CONNECTED to RECONNECTING can be a
                // dead relay. A new loop also announces RECONNECTING as its first state.
                if (current.phase == ConnectionPhase.CONNECTED) {
                    markCarrierRecoveryNeeded()
                    // Renew the local mesh relay only when the old mux carries an actual I/O failure;
                    // readiness/business errors belong to the host and can use the existing relay.
                    if (appInForeground && shouldRenewCarrierAfterLoopFailure(
                            sshEnabled = activeHost?.sshEnabled == true,
                            networkRecoveryPending = networkRecoveryGate.isPending() || networkLostWhileConnected,
                            recoveryInFlight = synchronized(recoveryLock) { transportRecoveryInFlight },
                            failedAttempt = current.attempts + 1,
                            isCarrierFailure = loopFailureIsCarrierFailure(carrierFailure),
                        )) recoverCarrier = true
                }
            }
            synchronized(lifecycleTransitionLock) {
                val latest = _state.value
                val phase = publishedLoopPhase(
                    state = state,
                    hasConnected = latest.hasConnected,
                    probePending = publishedGenerationNeedsProbe,
                )
                // Read and publish under the same lock as probe completion: an already successful
                // probe must not be changed back to RECONNECTING by a stale CONNECTED callback.
                _state.value = latest.copy(
                    phase = phase,
                    foregroundCheckPending = latest.foregroundCheckPending ||
                        (latest.hasConnected && phase == ConnectionPhase.RECONNECTING && appInForeground),
                    recoveryOverlayVisible = latest.recoveryOverlayVisible ||
                        (latest.hasConnected && phase == ConnectionPhase.RECONNECTING),
                )
            }
            }
            if (recoverCarrier) synchronized(operationLock) {
                if (loopFence.accepts(token) && lifecycle.accepts(owner)) recoverTransportAfterCarrierLoss()
            }
        }

        override fun onHandshakeStep(step: HandshakeStep) {
            loopFence.runIfCurrent(token) {
            val stage = when (step) {
                HandshakeStep.OPENING_MUX -> ConnectStage.OpeningStreams
                HandshakeStep.AWAITING_READY -> ConnectStage.Verifying
            }
            _state.value = _state.value.copy(stage = stage)
            }
        }

        override fun onGenerationFailed(attempt: Int, failure: GenerationFailure, failedMux: RemoteStreamMux?, carrierFailure: Throwable?) {
            var recoverCarrier = false
            loopFence.runIfCurrent(token) {
            _terminalAvailable.value = false
            val muxDiagnostics = failedMux?.diagnostics?.let { stats ->
                " mux=in:${stats.inboundMessages},out:${stats.outboundMessages},streams:${stats.activeStreams}"
            } ?: ""
            val safeCause = carrierFailure?.let(::safeTransportDiagnostic) ?: "none"
            Log.w("ConnectionManager", "Generation $attempt failed: $failure carrierCause=$safeCause$muxDiagnostics")
            val failureDiagnostic = when (failure) {
                is GenerationFailure.MuxTimedOut -> "type=mux-timeout timeoutMs=${failure.timeoutMs}"
                is GenerationFailure.MuxFailed -> "type=mux-failed kind=${failure.kind}"
                is GenerationFailure.ReadyFailed ->
                    "type=ready-failed transport=${TransportFailures.of(failure.error)} status=${TransportFailures.statusOf(failure.error)}"
            }
            trace(
                "generation-failed",
                "attempt=$attempt $failureDiagnostic carrierCause=$safeCause$muxDiagnostics" +
                    " foreground=$appInForeground retained=$keepConnectedInBackground" +
                    " recoveryInFlight=${synchronized(recoveryLock) { transportRecoveryInFlight }}",
            )
            val carrierCanRenew = loopFailureCanRenewCarrier(failure)
            if (carrierCanRenew) {
                // The generation failure proves the retained path cannot carry traffic. Mark
                // cached ZeroTier paths stale now so even a generation retry that dials through
                // the existing relay resets them before using the dead path again.
                meshTransport.noteRetainedPathStale()
            }
            val diagnosed = ConnectFailure.from(failure)
            // A 401 from an established host is almost always its absolute cookie lifetime running
            // out. Exchange the stored launch token once, silently, so the next generation carries
            // a fresh cookie instead of sending the user to the connection list for a token they
            // already supplied. The failure stays off the screen unless that exchange also fails,
            // and while it is in flight: the loop keeps reporting 401s until the cookie is renewed.
            val deferred = deferFailureForSilentSessionRenewal(diagnosed)
            _state.value = _state.value.copy(
                failure = if (deferred) _state.value.failure else diagnosed,
                attempts = attempt,
            )
            // A loop-level mux retry cannot revive a stale ZeroTier/SSH relay. Renew the physical
            // carrier too, including while the foreground service retains the process in background.
            if (shouldRenewCarrierAfterLoopFailure(
                    sshEnabled = activeHost?.sshEnabled == true,
                    networkRecoveryPending = networkRecoveryGate.isPending() || networkLostWhileConnected,
                    recoveryInFlight = synchronized(recoveryLock) { transportRecoveryInFlight },
                    failedAttempt = attempt,
                    isCarrierFailure = loopFailureIsCarrierFailure(carrierFailure ?: lastMuxCarrierFailure),
                ) && carrierCanRenew && shouldRenewCarrierAfterGenerationFailure(
                    hasActiveHost = activeHost != null,
                    appInForeground = appInForeground,
                    retainInBackground = keepConnectedInBackground,
                    recoveryInFlight = synchronized(recoveryLock) { transportRecoveryInFlight },
                )) {
                markCarrierRecoveryNeeded()
                recoverCarrier = true
            }
            }
            if (recoverCarrier) synchronized(operationLock) {
                if (loopFence.accepts(token) && lifecycle.accepts(owner)) recoverTransportAfterCarrierLoss()
            }
        }
    }

    val connectedApi: DshApiClient?
        get() = api?.takeIf {
            isConnectionStateAuthoritative(
                phase = _state.value.phase,
                generationPublished = generation != null,
                probePending = publishedGenerationNeedsProbe,
            )
        }

    /**
     * Read one image through the Host's `/api/file` route, or null when the route is unavailable
     * (an older Host, a refused session, a non-image answer) so the caller can fall back to the
     * workspace RPC.
     */
    suspend fun readWorkspaceImage(absolutePath: String): ByteArray? {
        val api = activeFileApi ?: return null
        return runCatching { api.readImage(absolutePath) }
            .onFailure { Log.w("ConnectionManager", "Host file route failed path=$absolutePath", it) }
            .getOrNull()
    }

    /**
     * Read any workspace file through the Host's `/api/file` route, or null when the route is
     * unavailable or refuses the file so the caller can fall back to the workspace RPC.
     */
    suspend fun readWorkspaceFile(absolutePath: String): ByteArray? {
        val api = activeFileApi ?: return null
        return runCatching { api.readFile(absolutePath) }
            .onFailure { Log.w("ConnectionManager", "Host file route failed path=$absolutePath", it) }
            .getOrNull()
    }

    fun apiForEvent(clientId: String): DshApiClient? = eventApis[clientId]

    /** Effective origin for pairing while the active mesh/SSH relay is alive. */
    fun pairingBaseUrl(config: HostConfig): String =
        activeBaseUrl.takeIf { activeHost?.id == config.id } ?: config.baseUrl

    /**
     * Read the Host's advertised token login link and keep the stored launch token current.
     *
     * The process launch token rotates on every Host restart, while this app's browser session
     * cookie survives it. Reading `remoteConnection/loginUrl` over the authenticated connection
     * therefore replaces a stale stored token before it is needed for a session renewal or a
     * Web-page load. When the Host does not compose the Remote connection plugin the call reports
     * a missing route; that is not an error and leaves the stored token untouched.
     *
     * @returns the token carried by the login link, or null when the link is unavailable.
     */
    suspend fun refreshLaunchTokenFromHost(): String? {
        val api = connectedApi ?: return null
        val host = activeHost ?: return null
        val result = launchTokenRefreshMutex.withLock { api.remoteConnectionLoginUrl() }
        if (result is RpcResult.Err) {
            if (!missingUnaryRemoteEndpoint(result.error, "remoteConnection/loginUrl")) {
                Log.w("ConnectionManager", "Could not read the Host login link: ${result.error.code}")
            }
            return null
        }
        val url = (result as RpcResult.Ok).value
        val token = HarnessSession.tokenFrom(url)?.takeIf { it.isNotBlank() } ?: return null
        adoptLaunchToken(host.id, token)
        return token
    }

    private fun scheduleLaunchTokenRefresh() {
        if (connectedApi == null) return
        launchTokenRefreshJob?.cancel()
        launchTokenRefreshJob = scope.launch {
            try {
                refreshLaunchTokenFromHost()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Log.w("ConnectionManager", "Could not refresh the stored launch token", error)
            }
        }
    }

    /**
     * Hold the Host device directory's presence stream for this generation.
     *
     * The directory marks a login online only while its own presence stream is consumed; without
     * it a connected native client stays "Waiting for connection". The first frame proves the
     * stream is admitted, after which the app reports its display fields for this login.
     */
    private fun startDevicePresence(generation: HostGeneration, api: DshApiClient) {
        devicePresenceJob?.cancel()
        devicePresenceJob = scope.launch {
            val report = currentDeviceBrowserDetailsReport()
            var retryDelayMs = 2_000L
            while (isActive && this@ConnectionManager.generation === generation && !generation.mux.isClosed) {
                var reported = false
                try {
                    generation.mux.openStream("deviceHub/presence").collect {
                        if (!reported) {
                            reported = true
                            try {
                                api.deviceHubReportBrowserDetails(report)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // An older Host lacks the report route; request headers still identify us.
                            }
                        }
                    }
                    return@launch
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: RemoteStreamException) {
                    if (error.carrier) return@launch
                    val retryable = when (error.error.code) {
                        "device-hub/disposed" -> true
                        "gateway/definition-unavailable",
                        "gateway/service-unavailable",
                        -> true
                        "gateway/invocation-unavailable" ->
                            !missingRemoteEndpoint(error.error.code, error.error.details, "deviceHub/presence")
                        else -> false
                    }
                    if (!retryable) return@launch
                }
                delay(retryDelayMs)
                retryDelayMs = (retryDelayMs * 2).coerceAtMost(10_000L)
            }
        }
    }

    private suspend fun adoptLaunchToken(hostId: String, token: String) {
        if (activeHost?.id != hostId) return
        try {
            hostsStore.saveLaunchToken(hostId, token)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w("ConnectionManager", "Could not persist the refreshed launch token", error)
        }
        synchronized(lifecycleTransitionLock) {
            val host = activeHost
            if (host?.id != hostId) return
            if (host.launchToken != token) {
                activeHost = host.copy(launchToken = token)
                val latest = _state.value
                if (latest.host?.id == hostId) {
                    _state.value = latest.copy(host = latest.host.copy(launchToken = token))
                }
            }
            sessionRefreshBlockedHostId = null
            markSessionTokenStale(false)
        }
        lifecycle.update { intent ->
            if (intent.host.id == hostId) intent.copy(host = intent.host.copy(launchToken = token)) else intent
        }
    }

    private fun markSessionTokenStale(stale: Boolean) {
        if (_sessionTokenStale.value != stale) _sessionTokenStale.value = stale
    }

    /**
     * Start the one silent exchange a recovery episode gets, when it can actually help.
     *
     * Returns true for every 401 that renewal covers: the exchange needs an established connection
     * (an initial connect owns its own prompt), a stored launch token, and the live transport's
     * base URL — an SSH or private-network host is only reachable through that relay, never
     * through the configured public address.
     */
    private fun deferFailureForSilentSessionRenewal(failure: ConnectFailure): Boolean {
        if (failure !is ConnectFailure.Unauthenticated) return false
        if (silentSessionRenewalInFlight) return true
        val host = activeHost ?: return false
        if (!_state.value.hasConnected) return false
        if (host.launchToken.isBlank()) return false
        if (activeBaseUrl == null) return false
        if (!silentSessionRenewalClaimed.compareAndSet(false, true)) return false
        silentSessionRenewalInFlight = true
        scope.launch {
            try {
                renewRecoverySessionSilently(host, failure)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                // A failed rebuild must not take the process down; the next 401 publishes the
                // failure once the claim is spent and the connection list owns the prompt.
                Log.w("ConnectionManager", "Silent harness session renewal could not complete", error)
            } finally {
                silentSessionRenewalInFlight = false
            }
        }
        return true
    }

    /**
     * Re-mint the browser session from the stored launch token and rebuild the recovery around it.
     *
     * A granted exchange replaces the stored cookie and starts a fresh operation, so its mux, unary
     * client and file route are all rebuilt against the new credential. A refusal or timeout
     * publishes the original failure, which is what owns the connection list's token prompt.
     */
    private suspend fun renewRecoverySessionSilently(host: HostConfig, failure: ConnectFailure) {
        val baseUrl = activeBaseUrl
        val outcome = if (baseUrl == null) {
            SessionExchange.Unreachable(TransportFailure.OTHER, "transport retired")
        } else {
            sessionRenewalMutex.withLock {
                sessions.pair(host, baseUrl, host.launchToken, host.harnessAuthority)
            }
        }
        if (outcome is SessionExchange.Granted) {
            markSessionTokenStale(false)
            Log.i("ConnectionManager", "Renewed harness session from the stored launch token; rebuilding the operation")
            restartOperationAfterSessionRenewal(host)
            return
        }
        Log.w("ConnectionManager", "Silent harness session renewal did not succeed: $outcome")
        synchronized(lifecycleTransitionLock) {
            val current = _state.value
            if (current.host?.id == host.id && current.hasConnected &&
                current.phase != ConnectionPhase.CONNECTED
            ) {
                _state.value = current.copy(failure = failure)
            }
        }
    }

    /**
     * Rebuild the operation around the cookie just renewed.
     *
     * A generation's mux reads the cookie per attempt, but the operation's unary client and file
     * route captured the expired one when its transport came up. Only a fresh operation rebuilds
     * every one of them, so the recovery cannot publish a connection whose API surface still
     * answers 401. Mirrors the recovery entry point without its "operation in flight" refusal:
     * the operation that just answered 401 is exactly the one this replacement must retire.
     */
    private fun restartOperationAfterSessionRenewal(host: HostConfig) {
        synchronized(operationLock) {
            // A user switch mid-exchange owns the next operation; renewing does not give this
            // attempt the right to replace it.
            if (activeHost?.id != host.id) {
                trace("session-renewal-restart-skipped", "reason=host-changed host=${host.id}")
                return
            }
            val target = synchronized(recoveryLock) {
                if (transportRecoveryInFlight) {
                    null
                } else {
                    lifecycle.retryToken()?.also { transportRecoveryInFlight = true }
                }
            } ?: return
            trace("session-renewal-restart", "target=${target.token} network=${connectivity.activeNetwork}")
            try {
                replaceOperation(target, reconnect = true, recoveryOperation = true)
            } catch (error: Throwable) {
                synchronized(recoveryLock) { transportRecoveryInFlight = false }
                throw error
            }
        }
    }

    /**
     * Keep a foreground connection's cookie fresh ahead of its absolute expiry.
     *
     * The harness never rolls the cookie on ordinary API traffic, so its `Max-Age` is the whole
     * lifetime: once it passes, every call 401s until the launch token is exchanged again. The
     * deadline is stored at 75% of that lifetime, leaving a quarter for a failed refresh to be
     * retried — or for the reactive 401 repair — without an outage. Runs only while the app is in
     * the foreground, the way the connection itself is kept alive there.
     */
    private fun ensureSessionRefreshLoop() {
        if (sessionRefreshJob?.isActive == true) return
        sessionRefreshJob = scope.launch {
            while (isActive) {
                refreshSessionIfDue()
                delay(SESSION_REFRESH_POLL_MS)
            }
        }
    }

    /**
     * Renew the cookie before a reconnect builds its clients, when the stored deadline is due.
     *
     * This is the path that removes the "resume and the cookie just expired" window: the recovery
     * that starts on resume exchanges the token first, so its mux, unary client and file route are
     * all built with a fresh credential instead of answering 401.
     */
    private suspend fun renewSessionBeforeHandshakeIfDue(config: HostConfig, baseUrl: String) {
        if (config.launchToken.isBlank()) return
        if (sessionRefreshBlockedHostId == config.id) return
        val deadline = sessions.refreshAt(config) ?: return
        if (System.currentTimeMillis() < deadline) return
        when (val outcome = sessionRenewalMutex.withLock {
            sessions.pair(config, baseUrl, config.launchToken, config.harnessAuthority)
        }) {
            is SessionExchange.Granted -> {
                markSessionTokenStale(false)
                Log.i("ConnectionManager", "Renewed harness session before the reconnect handshake")
            }
            is SessionExchange.Refused -> {
                // Only the host's own 401 says the launch token rotated. A proxy error page or a
                // restarting listener answers without a cookie too, and must not be mistaken for a
                // replacement prompt or stop later attempts.
                if (outcome.status == 401) {
                    // A stale launch token cannot be fixed here; the existing cookie may still be
                    // valid, so keep the connection and let the list offer the replacement prompt.
                    sessionRefreshBlockedHostId = config.id
                    markSessionTokenStale(true)
                    Log.w("ConnectionManager", "Harness session renewal refused before the handshake")
                } else {
                    Log.w(
                        "ConnectionManager",
                        "Harness session renewal answered ${outcome.status} before the handshake; keeping the stored token",
                    )
                }
            }
            is SessionExchange.Unreachable ->
                Log.w("ConnectionManager", "Harness session renewal unreachable before the handshake: ${outcome.message}")
        }
    }

    private suspend fun refreshSessionIfDue() {
        if (!appInForeground) return
        val host = activeHost ?: return
        if (_state.value.phase != ConnectionPhase.CONNECTED) return
        if (host.launchToken.isBlank()) return
        if (sessionRefreshBlockedHostId == host.id) return
        val deadline = sessions.refreshAt(host) ?: return
        if (System.currentTimeMillis() < deadline) return
        val baseUrl = activeBaseUrl ?: return
        when (val outcome = sessionRenewalMutex.withLock {
            sessions.pair(host, baseUrl, host.launchToken, host.harnessAuthority)
        }) {
            is SessionExchange.Granted -> {
                markSessionTokenStale(false)
                Log.i("ConnectionManager", "Refreshed harness session before expiry")
            }
            is SessionExchange.Refused -> {
                if (outcome.status == 401) {
                    // The launch token rotates with its harness process. Only a new token the user
                    // supplies can renew this host, so stop burning exchanges until one arrives,
                    // and surface the prompt while the current cookie still works.
                    sessionRefreshBlockedHostId = host.id
                    markSessionTokenStale(true)
                    Log.w("ConnectionManager", "Harness session refresh refused; waiting for a new launch token")
                } else {
                    Log.w(
                        "ConnectionManager",
                        "Harness session refresh answered ${outcome.status}; keeping the stored token",
                    )
                }
            }
            is SessionExchange.Unreachable ->
                Log.w("ConnectionManager", "Harness session refresh unreachable: ${outcome.message}")
        }
    }

    /**
     * Start driving [config]. Progress and failure arrive through [state], not a callback.
     *
     * There used to be a 2500ms timer here that reported failure if the phase was still CONNECTING.
     * It could never fire: the loop's first act is to publish RECONNECTING, so the phase had always
     * moved on by the time the timer checked. The result was a Connect button that stayed disabled
     * forever with nothing on screen. The loop now reports each failed generation directly, which
     * is both sooner and specific.
     */
    suspend fun connect(
        config: HostConfig,
        afterTransportReady: suspend (baseUrl: String) -> Unit = {},
    ) {
        // Callers may still hold the HostConfig from before the last successful probe.
        // Start each new intent with the latest persisted result for this exact endpoint.
        val currentConfig = config.copy(lastProtocol = hostsStore.protocolFor(config))
        // A fresh intent is a new recovery episode, and a user-supplied token must be allowed to
        // unblock a host whose previous token the proactive exchange refused.
        silentSessionRenewalClaimed.set(false)
        sessionRefreshBlockedHostId = null
        markSessionTokenStale(false)
        trace("connect-requested", "host=${currentConfig.host}:${currentConfig.port} scheme=${currentConfig.meshTransport}")
        synchronized(operationLock) {
            activeProtocol.value = null
            activeUserQuestionsCapability = null
            _terminalAvailable.value = false
            val target = lifecycle.request(ConnectionIntent(currentConfig, afterTransportReady))
            suspendedHost = currentConfig
            suspendedTransportReady = afterTransportReady
            suspendedForBackground = !lifecycle.mayRun()
            if (lifecycle.mayRun()) replaceOperation(target, reconnect = false)
        }
    }

    private fun replaceOperation(
        target: ConnectionLifecycleCoordinator.Target<ConnectionIntent>,
        reconnect: Boolean,
        attempt: Int = 0,
        preservePendingIdentity: Boolean = false,
        foregroundRestart: Boolean = false,
        recoveryOperation: Boolean = false,
    ) {
        val job: Job
        val operationId = java.util.UUID.randomUUID().toString()
        synchronized(operationLock) {
            // A resumed target can already have been replaced or disconnected while waiting for
            // the operation slot. Reject it before cancelling any newer operation or carrier.
            if (foregroundRestart && !lifecycle.accepts(target.token)) return
            if (foregroundRestart && synchronized(lifecycleTransitionLock) {
                    val ready = generation
                    val pendingProbe = foregroundProbeJob
                    val probeRunning = pendingProbe != null && !pendingProbe.isCancelled && !pendingProbe.isCompleted &&
                        foregroundProbeGeneration === ready
                    val published = ready != null && lastPublishedGeneration === ready
                    val readyApi = api
                    if (appInForeground && ready != null && readyApi != null && !ready.mux.isClosed &&
                        generationEpoch == lifecycleEpoch && activeHost?.id == target.value.host.id &&
                        lifecycle.accepts(target.token) && !networkLostWhileConnected &&
                        !networkRecoveryGate.isPending() && networkRecoveryAttemptVersion == null &&
                        (probeRunning || published)
                    ) {
                        if (!probeRunning && published) {
                            // The resume decision may have copied a stale RECONNECTING snapshot
                            // after this generation was published; re-enter verification instead.
                            _state.value = _state.value.copy(phase = ConnectionPhase.CONNECTED)
                            val expectedTransition = foregroundTransitionEpoch
                            val expectedEpoch = lifecycleEpoch
                            val hostId = activeHost?.id
                            scope.launch {
                                synchronized(lifecycleTransitionLock) {
                                    if (appInForeground && foregroundTransitionEpoch == expectedTransition &&
                                        lifecycleEpoch == expectedEpoch && generation === ready && api === readyApi &&
                                        lifecycle.accepts(target.token) && !networkLostWhileConnected &&
                                        !networkRecoveryGate.isPending() && networkRecoveryAttemptVersion == null
                                    ) probePublishedGeneration(ready, readyApi, hostId, expectedEpoch)
                                }
                            }
                        }
                        trace(
                            "foreground-restart-kept",
                            "host=${activeHost?.id} clientId=${ready.clientId} probeRunning=$probeRunning" +
                                " published=$published backgroundSkipped=true",
                        )
                        true
                    } else false
                }) return
            val previousOperation = connectJob
            val previousOperationAgeMs = if (previousOperation != null && connectOperationStartedAtNanos > 0L) {
                java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                    (System.nanoTime() - connectOperationStartedAtNanos).coerceAtLeast(0L),
                )
            } else 0L
            trace(
                "operation-replace",
                "operationId=$operationId host=${target.value.host.id} reconnect=$reconnect foregroundRestart=$foregroundRestart" +
                    " recoveryOperation=$recoveryOperation previousOperation=${previousOperation != null}" +
                    " previousOperationAgeMs=$previousOperationAgeMs" +
                    // Nothing in a healthy recovery should hold the slot this long; a stalled
                    // native call or a frozen process is the only realistic explanation.
                    " previousOperationStalled=${previousOperationAgeMs > OPERATION_STALL_SUSPECT_MS}" +
                    " activeTransport=${meshTransport.activeTransport()}",
            )
            previousOperation?.cancel()
            if (previousOperation?.isActive == true) {
                meshTransport.cancelTailscaleStart()
            }
            cancelAuxiliaryOperations()
            retirePublishedConnection(
                stopConnectionService = shouldStopConnectionServiceOnRetire(
                    reconnecting = reconnect,
                    keepConnectedInBackground = keepConnectedInBackground,
                ),
            )
            val previousTeardown = teardownJob
            connectOperationStartedAtNanos = System.nanoTime()
            connectOperationNetwork = connectivity.activeNetwork
            job = scope.launch(start = CoroutineStart.LAZY) {
                suspend fun awaitPrevious(phase: String, previous: Job?) {
                    if (previous == null) return
                    val elapsedStart = SystemClock.elapsedRealtime()
                    val uptimeStart = SystemClock.uptimeMillis()
                    trace("operation-wait", "operationId=$operationId phase=$phase result=start elapsedRealtimeMs=$elapsedStart uptimeMs=$uptimeStart")
                    try {
                        previous.join()
                        trace(
                            "operation-wait",
                            "operationId=$operationId phase=$phase result=completed elapsedDeltaMs=${SystemClock.elapsedRealtime() - elapsedStart}" +
                                " uptimeDeltaMs=${SystemClock.uptimeMillis() - uptimeStart} previousCancelled=${previous.isCancelled}",
                        )
                    } catch (error: Throwable) {
                        val result = if (error is CancellationException) "cancelled" else "error"
                        trace(
                            "operation-wait",
                            "operationId=$operationId phase=$phase result=$result elapsedDeltaMs=${SystemClock.elapsedRealtime() - elapsedStart}" +
                                " uptimeDeltaMs=${SystemClock.uptimeMillis() - uptimeStart}",
                        )
                        throw error
                    }
                }
                awaitPrevious("previous-operation", previousOperation)
                awaitPrevious("previous-teardown", previousTeardown)
                val mutexElapsedStart = SystemClock.elapsedRealtime()
                val mutexUptimeStart = SystemClock.uptimeMillis()
                trace(
                    "operation-wait",
                    "operationId=$operationId phase=lifecycle-mutex result=start elapsedRealtimeMs=$mutexElapsedStart uptimeMs=$mutexUptimeStart",
                )
                var mutexAcquired = false
                try {
                    lifecycleMutex.withLock {
                        mutexAcquired = true
                        val elapsedDelta = SystemClock.elapsedRealtime() - mutexElapsedStart
                        val uptimeDelta = SystemClock.uptimeMillis() - mutexUptimeStart
                        // Do not take ConnectionTrace's internal lock while holding lifecycleMutex.
                        // Capture both clocks here and enqueue the diagnostic independently.
                        scope.launch {
                            trace(
                                "operation-wait",
                                "operationId=$operationId phase=lifecycle-mutex result=acquired" +
                                    " elapsedDeltaMs=$elapsedDelta uptimeDeltaMs=$uptimeDelta",
                            )
                        }
                        if (!lifecycle.accepts(target.token)) return@withLock
                        sshTunnel.stop()
                        if (!reconnect && shouldStopMeshBeforeConnect(
                                activeTransport = meshTransport.activeTransport(),
                                nextTransport = target.value.host.meshTransport,
                                preservePendingIdentity = preservePendingIdentity,
                            )) meshTransport.stop()
                    }
                } catch (error: Throwable) {
                    if (!mutexAcquired) {
                        val result = if (error is CancellationException) "cancelled" else "error"
                        trace(
                            "operation-wait",
                            "operationId=$operationId phase=lifecycle-mutex result=$result elapsedDeltaMs=${SystemClock.elapsedRealtime() - mutexElapsedStart}" +
                                " uptimeDeltaMs=${SystemClock.uptimeMillis() - mutexUptimeStart}",
                        )
                    }
                    throw error
                }
                if (!lifecycle.accepts(target.token)) return@launch
                runConnectionOperation(target, reconnect, attempt, preservePendingIdentity)
            }
            connectJob = job
            if (recoveryOperation) synchronized(recoveryLock) { transportRecoveryInFlight = true }
            // Start while the slot lock is still held. Otherwise another replacement could cancel
            // this not-yet-started job, whose completion would run inline inside that replacement's
            // critical section and observe a half-installed slot.
            job.start()
        }
        job.invokeOnCompletion {
            val ownsOperationSlot = synchronized(operationLock) {
                if (!mayCompleteRecoveryOperation(job, connectJob)) false else {
                    connectJob = null
                    connectOperationStartedAtNanos = 0L
                    connectOperationNetwork = null
                    synchronized(recoveryLock) { transportRecoveryInFlight = false }
                    networkRecoveryAttemptVersion?.let { version ->
                        networkRecoveryGate.complete(version, transportSucceeded = networkRecoveryTransportSucceeded)
                        if (networkRecoveryTransportSucceeded && handoverRetryVersion == version) {
                            handoverRetryVersion = null
                            handoverRetryTargetRevision = null
                            handoverRetryAttempt = 0
                        }
                        networkRecoveryAttemptVersion = null
                        foregroundRecoveryBackoffResetPending = false
                        networkRecoveryTransportSucceeded = false
                    }
                    true
                }
            }
            if (!ownsOperationSlot) return@invokeOnCompletion
            // A handover noticed while this operation was already building its relay must not be
            // dropped: that operation dialled the retired path, so re-arm recovery now the slot is free.
            // Every pending flag is consumed under the slot lock that arms it, so a losing start can
            // never leave a flag armed after the only operation that could consume it has finished.
            synchronized(operationLock) {
                if (carrierRecoverySucceededPendingHandover) {
                    carrierRecoverySucceededPendingHandover = false
                    if (networkRecoveryGate.isPending()) startPendingNetworkRecovery()
                }
                if (recoveryRetryWaitingForOperation && lifecycle.mayRun()) {
                    recoveryRetryWaitingForOperation = false
                    val retryAttempt = recoveryRetryWaitingAttempt
                    recoveryRetryWaitingAttempt = 0
                    if (lifecycle.current() != null) {
                        Log.d("ConnectionManager", "Retrying recovery after prior operation released its slot")
                        if (networkRecoveryGate.isPending()) startPendingNetworkRecovery()
                        else startRecovery(retryAttempt)
                    }
                }
                if (carrierRecoveryPending && startRecovery(0)) {
                    carrierRecoveryPending = false
                }
                if (probeRecoveryPending && appInForeground && startRecovery(0)) {
                    probeRecoveryPending = false
                }
            }
            if (networkRecoveryGate.isPending() && recoveryRetryJob?.isActive != true &&
                (appInForeground || keepConnectedInBackground)
            ) {
                val activeNetwork = connectivity.activeNetwork
                val capabilities = activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
                if (shouldStartNetworkRecovery(
                        isActiveNetwork = activeNetwork != null,
                        hasInternetCapability = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
                    )) startPendingNetworkRecovery()
                else {
                    Log.d("ConnectionManager", "Pending recovery remains deferred until network validation")
                    schedulePendingNetworkRecoveryRecheck()
                }
            }
            // A foreground verification can be requested after this operation publishes its
            // generation but before its job finishes. Reclaim that debt when the slot is free;
            // the job/generation fence inside probePublishedGeneration prevents duplicate probes.
            synchronized(operationLock) {
                if (connectJob == null) synchronized(lifecycleTransitionLock) {
                    val ready = generation
                    val readyApi = api
                    val hostId = activeHost?.id
                    if (appInForeground && publishedGenerationNeedsProbe && ready != null &&
                        readyApi != null && hostId != null && !ready.mux.isClosed &&
                        generationEpoch == lifecycleEpoch && lifecycle.accepts(target.token) &&
                        !networkLostWhileConnected && !networkRecoveryGate.isPending() &&
                        networkRecoveryAttemptVersion == null
                    ) probePublishedGeneration(ready, readyApi, hostId, lifecycleEpoch)
                }
            }
        }
    }

    private suspend fun runConnectionOperation(
        target: ConnectionLifecycleCoordinator.Target<ConnectionIntent>,
        reconnect: Boolean,
        attempt: Int,
        preservePendingIdentity: Boolean,
    ) {
        val intent = target.value
        val config = intent.host
        val epoch = lifecycleEpoch
        val previouslyConnected = _state.value.hasConnected
        val timing = if (reconnect) RecoveryTiming() else null
        val operationStartedAt = timing?.start("operation")
        activeHost = config
        pendingTransportReady = intent.afterTransportReady
        _state.value = ConnectionUiState(
            phase = if (reconnect) ConnectionPhase.RECONNECTING else ConnectionPhase.CONNECTING,
            host = config,
            stage = ConnectStage.OpeningStreams,
            hasConnected = _state.value.hasConnected,
            foregroundCheckPending = reconnect || _state.value.foregroundCheckPending,
            recoveryOverlayVisible = _state.value.recoveryOverlayVisible ||
                (reconnect && _state.value.hasConnected),
            authorizationPending = _state.value.authorizationPending,
            tailscaleLoginUrl = _state.value.tailscaleLoginUrl,
        )
        suspend fun handleOperationFailure(error: Throwable) {
            timing?.phase("operation", operationStartedAt ?: System.nanoTime(), "error", "type=${error::class.simpleName}")
            if (!lifecycle.accepts(target.token)) {
                cleanupResources()
                return
            }
            if (error is MeshAuthorizationPending) {
                hostsStore.upsertHost(config)
                // Keep the retained tsnet identity and its login URL. A pending authorization is
                // not a failed connection and must not enter the reconnect loop; the ViewModel's
                // single polling job is the only code allowed to request a resume.
                lifecycle.pauseForAuthorization()
                _state.value = ConnectionUiState(
                    phase = ConnectionPhase.DISCONNECTED,
                    host = config,
                    stage = ConnectStage.Idle,
                    hasConnected = _state.value.hasConnected,
                    recoveryOverlayVisible = false,
                    authorizationPending = error.message.orEmpty(),
                    tailscaleLoginUrl = (error as? TailscaleLoginRequired)?.loginUrl,
                )
                return
            }
            val willRetry = shouldRetryConnectionOperation(
                reconnect = reconnect,
                hasConnected = _state.value.hasConnected,
                lifecycleMayRun = lifecycle.mayRun(),
                failure = error,
            )
            Log.w(
                "ConnectionManager",
                "Connection operation failed (reconnect=$reconnect, timeout=${error is TimeoutCancellationException}): ${error.message}",
            )
            trace(
                "operation-failed",
                "host=${config.id} reconnect=$reconnect timeout=${error is TimeoutCancellationException}" +
                    " willRetry=$willRetry phase=${_state.value.phase} failure=${failureKind(error)}" +
                    " transport=${TransportFailures.classify(error)}",
            )
            activeBaseUrl = null
            activeFileApi = null
            api = null
            _state.value = ConnectionUiState(
                phase = if (willRetry) ConnectionPhase.RECONNECTING else ConnectionPhase.DISCONNECTED,
                host = config,
                stage = if (willRetry) ConnectStage.OpeningStreams else ConnectStage.Idle,
                failure = ConnectFailure.Other(error.message ?: "Unable to start private-network transport"),
                hasConnected = _state.value.hasConnected,
                recoveryOverlayVisible = willRetry && _state.value.hasConnected,
                authorizationPending = _state.value.authorizationPending,
                tailscaleLoginUrl = _state.value.tailscaleLoginUrl,
            )
            val failedJob = kotlin.coroutines.coroutineContext[Job]
            val failedHandoverVersion = synchronized(operationLock) {
                if (connectJob === failedJob) networkRecoveryAttemptVersion else null
            }
            cleanupResources()
            if (willRetry) scheduleRetry(
                attempt + 1,
                target.token,
                failedJob,
                failedHandoverVersion,
            )
        }
        try {
            val transportStartedAt = timing?.start("transport") ?: System.nanoTime()
            val baseUrl = lifecycleMutex.withLock {
                val timeoutMs = transportOperationTimeoutMs(config, preservePendingIdentity)
                withConnectionOperationTimeout(timeoutMs) {
                    if (reconnect || preservePendingIdentity) reconnectTransports(config) else startTransports(config)
                }
            }
            val transportLatencyMs = heartbeatLatencySample(transportStartedAt, System.nanoTime())
            timing?.phase("transport", transportStartedAt, "ok", "latencyMs=$transportLatencyMs")
            Log.d("ConnectionManager", "Transport stack returned; entering callback boundary reconnect=$reconnect preserve=$preservePendingIdentity latencyMs=$transportLatencyMs")
            val acceptsTransport = lifecycle.accepts(target.token)
            Log.d("ConnectionManager", "Transport acceptance=$acceptsTransport target=${target.token} epoch=$lifecycleEpoch")
            Log.d("ConnectionManager", "Transport stack returned baseUrl=$baseUrl accepts=$acceptsTransport reconnect=$reconnect")
            if (!acceptsTransport) {
                Log.w("ConnectionManager", "Transport ready discarded because lifecycle target is stale")
                cleanupResources()
                return
            }
            if (reconnect && networkRecoveryAttemptVersion != null) networkRecoveryTransportSucceeded = true
            if (shouldCarryNetworkHandoverAfterCarrierRecovery(
                    reconnect = reconnect,
                    hasClaimedHandover = networkRecoveryAttemptVersion != null,
                    networkRecoveryPending = networkRecoveryGate.isPending(),
                    transportSucceeded = true,
                )) {
                carrierRecoverySucceededPendingHandover = true
            }
            activeBaseUrl = baseUrl
            // The operation's unary client and file route capture the cookie as they are built, and
            // the readiness handshake needs the same one. Renew ahead of both when the absolute
            // lifetime is nearly spent; the callback below owns pairing for explicit attempts, so
            // leave that path untouched.
            if (!shouldRunTransportReadyCallback(reconnect, preservePendingIdentity)) {
                renewSessionBeforeHandshakeIfDue(config, baseUrl)
            }
            Log.d("ConnectionManager", "Transport ready callback about to run baseUrl=$baseUrl reconnect=$reconnect")
            _state.value = _state.value.copy(authorizationPending = null, tailscaleLoginUrl = null)
            if (shouldRunTransportReadyCallback(reconnect, preservePendingIdentity)) {
                withTimeout(TRANSPORT_READY_CALLBACK_TIMEOUT_MS) {
                    intent.afterTransportReady(baseUrl)
                }
                Log.d("ConnectionManager", "Transport ready callback finished")
            } else {
                Log.d("ConnectionManager", "Transport ready callback skipped for ordinary carrier recovery")
            }
            if (!lifecycle.accepts(target.token)) {
                cleanupResources()
                return
            }
            // Built after the transport-ready callback because an explicit token or interactive
            // sign-in may have just stored the browser session this route has to carry.
            activeFileApi = runCatching { clientFactory.fileApiFor(config, baseUrl) }
                .onFailure { Log.w("ConnectionManager", "Failed to build the Host file route client", it) }
                .getOrNull()
            val publishStartedAt = timing?.start("publish")
            val nextApi = clientFactory.clientFor(config, baseUrl = baseUrl)
            // The ready frame has no version. Session summaries gained `agentAvailable` in the
            // same host change that replaced subagents/list with the parent catalog. Inspect this
            // read-only list once after pairing; reconnects reuse the intent's observed result.
            // Protocol discovery is optional; do not make a slow metadata read prevent publishing
            // an already-ready transport. The ordinary session baseline fetches the authoritative
            // list once the generation is online.
            var observedSessionId: String? = null
            val selectedProtocol = protocolForRecoveredConnection(
                reconnect, previouslyConnected, target.value.protocolSelection.selected,
            ) ?: target.value.protocolSelection.detectOptional(
                probe = {
                    runCatching { nextApi.sessionListProbe() }.getOrElse { error ->
                        if (error is CancellationException) throw error
                        throw ProtocolProbeException("probe", error.message ?: "session/list probe failed")
                    }.also { result ->
                        if (result is RpcResult.Ok) observedSessionId = sessionIdForCapabilityProbe(result.value)
                    }
                },
                probeProjection = {
                    runCatching {
                        nextApi.sessionProjections(dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsRequest("__dsh_mobile_protocol_probe__"))
                    }.getOrElse { error ->
                        if (error is CancellationException) throw error
                        throw ProtocolProbeException("probe", error.message ?: "session/projections probe failed")
                    }
                },
            )
            val selection = target.value.protocolSelection
            // Persist every positively identified API generation as soon as detection succeeds,
            // before optional capability probes or publication can fail. HostsStore merges this
            // with the remembered endpoint so a process restart can reuse it after a transient
            // probe timeout.
            if (selection.confirmed && selectedProtocol != HarnessProtocol.UNDETERMINED) {
                try {
                    hostsStore.cacheProtocol(config, selectedProtocol)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w("ConnectionManager", "Could not persist confirmed Harness API", error)
                }
            }
            // Publish cached capability observations immediately. Optional read-only discovery
            // belongs below publication; two slow providers must not add another 16s to startup.
            val terminalSupported = terminalCapabilityForConnection(selection, null, null)
            Log.d("ConnectionManager", "Harness API generation detected: $selectedProtocol; capability results=${selection.capabilities}")
            Log.d("ConnectionManager", "Session API protocol selected: $selectedProtocol")
            synchronized(publicationLock) {
                if (!lifecycle.accepts(target.token)) return
                pendingTransportReady = null
                activeProtocol.value = selectedProtocol
                activeUserQuestionsCapability = selection.supports(HarnessCapability.USER_QUESTIONS)
                _terminalAvailable.value = terminalSupported
                api = nextApi
                eventApis.clear()
                val token = loopFence.next()
                loop = ConnectionLoop(muxFactory(config, baseUrl, transportLatencyMs), sinksFor(token, target.token), LoopConfig()).also { it.start() }
            }
            // One discovery job per transport: reuse each list response for both protocol and
            // optional capabilities, and retry only while the API generation is inconclusive.
            scope.launch {
                try {
                    var sessionId = observedSessionId
                    var capabilitiesProbed = false
                    // Resolve an unknown/stale protocol before optional reads can consume two
                    // more timeout budgets; still try capabilities if that retry is inconclusive.
                    var protocolRetried = selection.confirmed
                    var persistedProtocol = selectedProtocol
                    var retryDelayMs = 2_500L
                    while (api === nextApi && lifecycle.accepts(target.token)) {
                        val confirmedProtocol = selection.selected?.takeIf { selection.confirmed }
                        synchronized(publicationLock) {
                            if (api === nextApi && lifecycle.accepts(target.token)) {
                                if (confirmedProtocol != null) activeProtocol.value = confirmedProtocol
                                activeUserQuestionsCapability = selection.supports(HarnessCapability.USER_QUESTIONS)
                                _terminalAvailable.value = terminalCapabilityForConnection(selection, null, null)
                            }
                        }
                        if (confirmedProtocol != null && confirmedProtocol != persistedProtocol &&
                            api === nextApi && lifecycle.accepts(target.token)
                        ) {
                            try {
                                hostsStore.cacheProtocol(config, confirmedProtocol)
                                persistedProtocol = confirmedProtocol
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                Log.w("ConnectionManager", "Could not persist confirmed Harness API", error)
                            }
                        }
                        if (selection.confirmed &&
                            (capabilitiesProbed || !needsDeferredCapabilityProbe(selection.selected ?: selectedProtocol, selection))
                        ) break
                        if (protocolRetried && !capabilitiesProbed && sessionId != null) {
                            val knownSessionId = sessionId ?: continue
                            try {
                                withTimeoutOrNull(HARNESS_PROTOCOL_PROBE_TIMEOUT_MS) {
                                    when (val projection = nextApi.sessionProjections(
                                        dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsRequest(knownSessionId),
                                    )) {
                                        is RpcResult.Ok -> projection.value?.let { selection.observeProjectionKeys(it.values) }
                                        is RpcResult.Err -> Unit
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) { }
                            try {
                                withTimeoutOrNull(HARNESS_PROTOCOL_PROBE_TIMEOUT_MS) {
                                    selection.probeBooleanCapability(HarnessCapability.TERMINAL) {
                                        nextApi.terminalList(knownSessionId)
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) { }
                            capabilitiesProbed = true
                        }
                        if (api !== nextApi || !lifecycle.accepts(target.token)) break
                        synchronized(publicationLock) {
                            if (api === nextApi && lifecycle.accepts(target.token)) {
                                activeUserQuestionsCapability = selection.supports(HarnessCapability.USER_QUESTIONS)
                                _terminalAvailable.value = terminalCapabilityForConnection(selection, null, null)
                            }
                        }
                        if (selection.confirmed && capabilitiesProbed) continue

                        delay(retryDelayMs)
                        if (api !== nextApi || !lifecycle.accepts(target.token)) break
                        if (!selection.confirmed) {
                            selection.detectOptional(
                                probe = {
                                    nextApi.sessionListProbe().also {
                                        if (it is RpcResult.Ok) sessionIdForCapabilityProbe(it.value)?.let { id -> sessionId = id }
                                    }
                                },
                                probeProjection = {
                                    nextApi.sessionProjections(dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsRequest("__dsh_mobile_protocol_probe__"))
                                },
                            )
                            protocolRetried = true
                            if (api !== nextApi || !lifecycle.accepts(target.token)) break
                        } else if (sessionId == null) {
                            // A recovered connection may know the API but have no current session ID.
                            sessionId = withTimeoutOrNull(HARNESS_PROTOCOL_PROBE_TIMEOUT_MS) {
                                (nextApi.sessionListProbe() as? RpcResult.Ok)?.value?.let(::sessionIdForCapabilityProbe)
                            }
                            if (sessionId == null) break
                        }
                        retryDelayMs = (retryDelayMs * 2).coerceAtMost(30_000L)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.w("ConnectionManager", "Optional Harness discovery failed; retaining published connection", error)
                }
            }
            timing?.phase("publish", publishStartedAt ?: System.nanoTime(), "ok")
            // The host was saved before connecting; do not restore this stale connection snapshot
            // over an edit or deletion made while protocol discovery was in progress.
            hostsStore.setActiveConnectionId(config.id)
        } catch (error: CancellationException) {
            cleanupResources()
            throw error
        } catch (error: Throwable) {
            handleOperationFailure(error)
        } finally {
            if (lifecycle.accepts(target.token) &&
                _state.value.phase == ConnectionPhase.CONNECTED &&
                !publishedGenerationNeedsProbe &&
                foregroundProbeJob?.isActive != true
            ) {
                _state.value = _state.value.copy(
                    foregroundCheckPending = false,
                    recoveryOverlayVisible = false,
                )
            }
            timing?.phase("operation", operationStartedAt ?: System.nanoTime(), "finished")
            Log.d("ConnectionManager", "Connection operation finished (reconnect=$reconnect, epoch=$epoch)")
            trace(
                "operation-finished",
                "host=${config.host} reconnect=$reconnect epoch=$epoch phase=${_state.value.phase}" +
                    " needsProbe=$publishedGenerationNeedsProbe foreground=$appInForeground",
            )
        }
    }

    private suspend fun cleanupResources() {
        withContext(NonCancellable) {
            lifecycleMutex.withLock {
                sshTunnel.stop()
                meshTransport.stop()
            }
        }
    }

    fun disconnect() {
        silentSessionRenewalClaimed.set(false)
        markSessionTokenStale(false)
        trace(
            "disconnect-requested",
            "host=${activeHost?.host}:${activeHost?.port} phase=${_state.value.phase} generation=${generation?.clientId}",
        )
        synchronized(operationLock) {
            activeProtocol.value = null
            activeUserQuestionsCapability = null
            _terminalAvailable.value = false
            lifecycle.disconnect()
            scope.launch { hostsStore.setActiveConnectionId(null) }
            suspendedHost = null
            suspendedTransportReady = null
            suspendedForBackground = false
            stopConnection()
        }
    }

    private fun cancelAuxiliaryOperations() {
        synchronized(lifecycleTransitionLock) {
            lifecycleEpoch++
            foregroundProbeJob?.cancel()
            foregroundProbeJob = null
            foregroundProbeGeneration = null
        }
        carrierRecoveryPending = false
        probeRecoveryPending = false
        recoveryRetryWaitingForOperation = false
        recoveryRetryWaitingAttempt = 0
        recoveryRetryJob?.cancel()
        recoveryRetryJob = null
        synchronized(recoveryLock) {
            recoveryJob?.cancel()
            recoveryJob = null
            transportRecoveryInFlight = false
        }
    }

    private fun retirePublishedConnection(stopConnectionService: Boolean = true) {
        devicePresenceJob?.cancel()
        devicePresenceJob = null
        lastMuxCarrierFailure = null
        synchronized(publicationLock) {
            loopFence.invalidate()
            loop?.stop()
            loop = null
            api = null
            activeBaseUrl = null
            activeFileApi = null
            synchronized(lifecycleTransitionLock) {
                publishedGenerationNeedsProbe = false
                lastPublishedGeneration = null
                generation = null
                generationOwner = null
                generationEpoch = -1L
                generationRevision++
            }
            eventApis.clear()
            activeHost = null
        }
        if (stopConnectionService) stopService()
    }

    private fun stopConnection() {
        networkRecoveryGate.clear()
        carrierRecoveryPending = false
        networkTracker.consumeRecoveryNeeded()
        networkLostWhileConnected = false
        synchronized(operationLock) {
            handoverRetryVersion = null
            handoverRetryTargetRevision = null
            handoverRetryAttempt = 0
            val previousOperation = connectJob
            previousOperation?.cancel()
            if (previousOperation?.isActive == true) {
                meshTransport.cancelTailscaleStart()
            }
            cancelAuxiliaryOperations()
            retirePublishedConnection()
            pendingTransportReady = null
            val previousTeardown = teardownJob
            teardownJob = scope.launch {
                previousOperation?.join()
                previousTeardown?.join()
                lifecycleMutex.withLock {
                    sshTunnel.stop()
                    meshTransport.stop()
                }
            }
            connectJob = null
        }
        _state.value = ConnectionUiState(
            phase = if (suspendedHost != null) ConnectionPhase.RECONNECTING else ConnectionPhase.DISCONNECTED,
            host = suspendedHost,
            stage = if (suspendedHost != null) ConnectStage.OpeningStreams else ConnectStage.Idle,
            hasConnected = suspendedHost != null,
            foregroundCheckPending = suspendedHost != null,
            recoveryOverlayVisible = suspendedHost != null,
        )
    }

    /**
     * Recreate mesh and SSH layers after an established carrier dies.
     *
     * ConnectionLoop deliberately owns WebSocket retry, but it cannot make a stale loopback relay
     * usable again. Serialize one full renewal per outage so its own retries never race teardown.
     */
    /** Publish the dead-carrier transition before potentially slow relay teardown begins. */
    private fun markCarrierRecoveryNeeded() {
        val current = _state.value
        if (current.phase != ConnectionPhase.CONNECTING) {
            _state.value = current.copy(
                phase = ConnectionPhase.RECONNECTING,
                stage = ConnectStage.OpeningStreams,
                failure = null,
                recoveryOverlayVisible = current.hasConnected,
            )
        } else if (current.hasConnected && !current.recoveryOverlayVisible) {
            _state.value = current.copy(recoveryOverlayVisible = true)
        }
    }

    /**
     * A ConnectionLoop retry can re-open a complete mux generation while a network handover retry is
     * still cooling down. That ready frame already proves the new path reaches the host; consume only
     * an unclaimed handover so its delayed timer cannot tear down this healthy relay a moment later.
     * Explicit recovery operations keep ownership of their claimed handover.
     */
    private fun acknowledgeNetworkHandoverFromReadyGeneration(generation: HostGeneration) {
        if (!networkRecoveryGate.isPending()) return
        val operationInFlight = synchronized(operationLock) { connectJob?.isActive == true }
        val recoveryInFlight = synchronized(recoveryLock) { transportRecoveryInFlight }
        if (operationInFlight || recoveryInFlight || networkRecoveryAttemptVersion != null) return
        if (!networkRecoveryGate.acknowledgeIfUnclaimed()) return

        networkLostWhileConnected = false
        networkTracker.consumeRecoveryNeeded()
        carrierRecoveryPending = false
        recoveryRetryWaitingForOperation = false
        probeRecoveryPending = false
        recoveryRetryJob?.let { retry ->
            recoveryRetryJob = null
            retry.cancel()
        }
        Log.i(
            "ConnectionManager",
            "Network handover satisfied by ready generation clientId=${generation.clientId}; skipped redundant relay renewal",
        )
        trace("handover-acknowledged", "clientId=${generation.clientId} network=${connectivity.activeNetwork}")
    }

    private fun recoverTransportAfterCarrierLoss() {
        // Check the slot and arm the pending retry in one critical section: otherwise the
        // operation could finish between the failed start and the flag write, and its completion
        // would have already looked at an empty flag, losing the retry entirely.
        val deferred = synchronized(operationLock) {
            val operationInFlight = connectJob != null
            val recoveryInFlight = synchronized(recoveryLock) { transportRecoveryInFlight }
            if (shouldDeferCarrierRecovery(operationInFlight, recoveryInFlight) || !startRecovery(0)) {
                carrierRecoveryPending = true
                true
            } else false
        }
        if (deferred) {
            Log.d("ConnectionManager", "Carrier recovery deferred until the current operation completes")
            trace(
                "carrier-recovery-deferred",
                "slotBusy=${connectJob != null} reservation=${synchronized(recoveryLock) { transportRecoveryInFlight }}",
            )
        }
    }

    /**
     * The SSH forwarder has an authoritative terminal event: its listener returned. Do not wait for
     * an HTTP/WebSocket timeout to infer this locally-observable relay failure.
     */
    private fun onSshRelayTerminated(token: Long) {
        val current = _state.value
        if (token != sshTunnel.activeRelayToken || activeHost?.sshEnabled != true || current.phase != ConnectionPhase.CONNECTED) return
        Log.w("ConnectionManager", "Active SSH relay terminated; scheduling transport recovery")
        trace("ssh-relay-terminated", "host=${activeHost?.host} token=$token phase=${current.phase}")
        synchronized(lifecycleTransitionLock) {
            if (generation != null) {
                generation = null
                generationOwner = null
                generationEpoch = -1L
                generationRevision++
            }
        }
        markCarrierRecoveryNeeded()
        if (shouldRecoverTerminatedSshRelay(appInForeground, keepConnectedInBackground)) recoverTransportAfterCarrierLoss()
    }

    /**
     * Replace a dead relay through exactly one serialized recovery job.
     *
     * onResume, network callbacks and WorkManager can all notice the same dead carrier. They must
     * converge on the same job: two concurrent libzt/SSH replacements can tear down the other's
     * socket while it is handshaking and were the source of foreground crashes.
     */
    fun reconnectIfNeeded() {
        if (_state.value.authorizationPending != null) {
            Log.d("ConnectionManager", "Reconnect skipped during authorization")
            trace("recovery-skipped", "reason=authorization-pending trigger=reconnectIfNeeded")
            return
        }
        startRecovery(0)
    }

    /** Caller owns operationLock; supersede only a timer or a retry waiting for that slot. */
    private fun supersedeRecoveryRetryLocked(reason: String) {
        val retry = recoveryRetryJob
        recoveryRetryJob = null
        retry?.cancel()
        recoveryRetryWaitingForOperation = false
        recoveryRetryWaitingAttempt = 0
        if (retry != null) trace("retry-superseded", "reason=$reason")
    }

    /** Caller owns operationLock; the next claim starts again from the fast first-attempt step. */
    private fun resetRecoveryBackoffLocked(reason: String) {
        // A claimed operation carries its retry attempt as a local value. If it is still in flight,
        // remember that the following failure must restart at the first foreground step as well.
        foregroundRecoveryBackoffResetPending = connectJob != null && networkRecoveryAttemptVersion != null
        handoverRetryVersion = null
        handoverRetryTargetRevision = null
        handoverRetryAttempt = 0
        recoveryRetryWaitingAttempt = 0
        trace("recovery-backoff-reset", "reason=$reason")
    }

    private fun startPendingNetworkRecovery() = synchronized(operationLock) {
        val version = networkRecoveryGate.claimIfCanStart(connectJob == null)
        if (version == null) {
            Log.d("ConnectionManager", "Network handover recovery remains pending until operation slot is free")
            trace(
                "handover-claim-deferred",
                "network=${connectivity.activeNetwork} gatePending=${networkRecoveryGate.isPending()}" +
                    " slotBusy=${connectJob != null}",
            )
            return
        }
        val targetRevision = lifecycle.current()?.token?.targetRevision
        val attempt = if (handoverRetryVersion == version && handoverRetryTargetRevision == targetRevision) {
            handoverRetryAttempt
        } else {
            // A newer network event (or a different desired host) is a fresh recovery, not a
            // continuation of the previous network's backoff.
            handoverRetryVersion = null
            handoverRetryTargetRevision = null
            handoverRetryAttempt = 0
            0
        }
        trace("handover-claimed", "version=$version attempt=$attempt network=${connectivity.activeNetwork}")
        networkRecoveryAttemptVersion = version
        if (!startRecovery(attempt)) {
            // The claim is provisional until the operation slot has actually been won.
            trace("handover-claim-released", "version=$version reason=recovery-not-started")
            networkRecoveryAttemptVersion = null
            networkRecoveryGate.release(version)
            if (shouldScheduleForegroundNetworkRecheck(appInForeground, networkRecoveryGate.isPending(), keepConnectedInBackground)) {
                schedulePendingNetworkRecoveryRecheck()
            }
            return
        }
        networkTracker.consumeRecoveryNeeded()
        networkLostWhileConnected = false
    }

    private fun startRecovery(attempt: Int): Boolean {
        val activeNetwork = connectivity.activeNetwork
        val capabilities = activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
        if (!shouldStartNetworkRecovery(
                isActiveNetwork = activeNetwork != null && connectivity.activeNetwork == activeNetwork,
                hasInternetCapability = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            )) {
            Log.d("ConnectionManager", "Recovery deferred until active network is Internet-capable")
            trace(
                "recovery-deferred",
                "reason=network-not-internet-capable network=${connectivity.activeNetwork}" +
                    " foreground=$appInForeground retained=$keepConnectedInBackground",
            )
            synchronized(operationLock) {
                // Releasing an in-flight claim already leaves that version pending. Do not create
                // a synthetic newer event on each failed admission: that would reset its backoff.
                if (networkRecoveryAttemptVersion == null && !networkRecoveryGate.isPending()) {
                    networkRecoveryGate.markPending()
                }
            }
            // Battery saver/Doze can publish the only network callback before foreground recovery
            // marks this gate. Recheck from our own lifecycle-owned timer so RECONNECTING never
            // waits forever for a callback Android has already delivered.
            if (shouldScheduleForegroundNetworkRecheck(appInForeground, networkRecoveryGate.isPending(), keepConnectedInBackground)) {
                schedulePendingNetworkRecoveryRecheck()
            }
            return false
        }
        if (recoveryRetryJob?.isActive == true) {
            Log.d("ConnectionManager", "Transport recovery retry already scheduled")
            trace("recovery-skipped", "reason=retry-already-scheduled attempt=$attempt")
            return false
        }
        if (!appInForeground && !keepConnectedInBackground) {
            Log.d("ConnectionManager", "Recovery deferred while background retention is disabled")
            trace("recovery-deferred", "reason=background-retention-disabled attempt=$attempt")
            return false
        }
        // Claim the operation slot, the recovery reservation and the lifecycle token in one
        // critical section. Two callbacks can notice the same dead carrier; if they raced here,
        // the loser's retryToken() would advance the epoch and strand the winner's target, so
        // neither recovery would start. Only the caller that wins the slot may take a token.
        return synchronized(operationLock) {
            if (connectJob != null) {
                Log.d("ConnectionManager", "Connection operation already in flight")
                trace("recovery-deferred", "reason=operation-slot-busy attempt=$attempt")
                return@synchronized false
            }
            val target = synchronized(recoveryLock) {
                if (transportRecoveryInFlight) {
                    Log.d("ConnectionManager", "Transport recovery already scheduled")
                    trace("recovery-skipped", "reason=reservation-taken attempt=$attempt")
                    null
                } else {
                    // retryToken advances the lifecycle epoch; claim it only while the slot and
                    // the recovery reservation are both held so nobody can invalidate it.
                    lifecycle.retryToken()?.also { transportRecoveryInFlight = true }
                }
            }
            if (target == null) return@synchronized false
            Log.d("ConnectionManager", "Starting tokened transport recovery (attempt ${attempt + 1})")
            trace(
                "recovery-started",
                "attempt=${attempt + 1} target=${target.token} network=${connectivity.activeNetwork}" +
                    " foreground=$appInForeground retained=$keepConnectedInBackground" +
                    " gatePending=${networkRecoveryGate.isPending()} networkLostWhileConnected=$networkLostWhileConnected",
            )
            // replaceOperation clears the auxiliary reservations while it retires the old carrier;
            // recoveryOperation restores this claim inside the same operation slot. If teardown or
            // service management throws before the slot is installed, the claim must not stay set:
            // a stranded reservation would defer every later recovery forever.
            try {
                replaceOperation(target, reconnect = true, attempt = attempt, recoveryOperation = true)
            } catch (error: Throwable) {
                synchronized(recoveryLock) { transportRecoveryInFlight = false }
                throw error
            }
            true
        }
    }

    private fun schedulePendingNetworkRecoveryRecheck(): Unit = synchronized(operationLock) {
        if (recoveryRetryJob?.isActive == true) return
        val recheckDelayMs = networkRecoveryRecheckDelayMs(appInForeground)
        trace(
            "network-recheck-scheduled",
            "delayMs=$recheckDelayMs foreground=$appInForeground gatePending=${networkRecoveryGate.isPending()}" +
                " network=${connectivity.activeNetwork}",
        )
        lateinit var recheck: Job
        recheck = scope.launch(start = CoroutineStart.LAZY) {
            kotlinx.coroutines.delay(recheckDelayMs)
            synchronized(operationLock) {
                if (recoveryRetryJob !== recheck) return@launch
                recoveryRetryJob = null
                if (!shouldScheduleForegroundNetworkRecheck(appInForeground, networkRecoveryGate.isPending(), keepConnectedInBackground)) return@launch
                val activeNetwork = connectivity.activeNetwork
                val capabilities = activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
                if (shouldStartNetworkRecovery(
                        isActiveNetwork = activeNetwork != null && connectivity.activeNetwork == activeNetwork,
                        hasInternetCapability = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
                    )) {
                    Log.d("ConnectionManager", "Foreground network recheck found an Internet-capable network")
                    trace("network-recheck", "result=internet-capable network=$activeNetwork")
                    startPendingNetworkRecovery()
                    if (networkRecoveryGate.isPending() && (appInForeground || keepConnectedInBackground) &&
                        connectJob == null
                    ) schedulePendingNetworkRecoveryRecheck()
                } else {
                    // The callback can be coalesced while power constrained; keep checking until
                    // a usable network arrives, without dropping this handover's retry attempt.
                    schedulePendingNetworkRecoveryRecheck()
                }
            }
        }
        recoveryRetryJob = recheck
        recheck.start()
        Unit
    }

    private fun scheduleRetry(
        attempt: Int,
        failedToken: ConnectionLifecycleCoordinator.Token,
        failedJob: Job?,
        failedHandoverVersion: Long?,
    ): Unit = synchronized(operationLock) {
        // A cancelled predecessor must not cancel or overwrite a retry belonging to its successor.
        if (failedJob == null || connectJob !== failedJob || !lifecycle.accepts(failedToken)) return
        recoveryRetryJob?.cancel()
        val retryAttempt = if (failedHandoverVersion != null && foregroundRecoveryBackoffResetPending) {
            foregroundRecoveryBackoffResetPending = false
            1
        } else attempt
        if (failedHandoverVersion != null) {
            handoverRetryVersion = failedHandoverVersion
            handoverRetryTargetRevision = failedToken.targetRevision
            handoverRetryAttempt = retryAttempt
        }
        // A claimed version is excluded from isPending(), so any pending event was not handled
        // by this operation. Do not impose the old network's backoff on that replacement.
        val newerHandover = networkRecoveryGate.isPending()
        val delayMs = if (newerHandover) 0L else recoveryRetryDelayMs(retryAttempt, appInForeground)
        trace("retry-scheduled", "attempt=$retryAttempt delayMs=$delayMs token=$failedToken")
        lateinit var retry: Job
        retry = scope.launch(start = CoroutineStart.LAZY) {
            kotlinx.coroutines.delay(delayMs)
            synchronized(operationLock) {
                if (recoveryRetryJob !== retry) return@launch
                recoveryRetryJob = null
                val current = lifecycle.current() ?: return@launch
                if (!lifecycle.mayRun() || current.token != failedToken) return@launch
                if (_state.value.authorizationPending != null) {
                    Log.d("ConnectionManager", "Scheduled recovery skipped during authorization")
                    trace("retry-skipped", "attempt=$retryAttempt reason=authorization-pending")
                    return@launch
                }
                // Arm and consume under the slot lock, so completion cannot miss the retry.
                if (connectJob != null) {
                    recoveryRetryWaitingForOperation = true
                    recoveryRetryWaitingAttempt = retryAttempt
                    Log.d("ConnectionManager", "Recovery retry elapsed while prior operation is cleaning up; retry retained")
                    trace("retry-retained", "attempt=$retryAttempt reason=operation-slot-busy")
                    return@launch
                }
                recoveryRetryWaitingForOperation = false
                recoveryRetryWaitingAttempt = 0
                if (shouldUsePendingNetworkRecoveryOnRetry(networkRecoveryGate.isPending())) {
                    startPendingNetworkRecovery()
                } else {
                    startRecovery(retryAttempt)
                }
            }
        }
        recoveryRetryJob = retry
        retry.start()
        Unit
    }

    /**
     * Called as the activity returns to the foreground. It skips the normal reconnect-loop delay:
     * if the carrier was suspended or the underlying mobile network changed while backgrounded,
     * immediately rebuild the stale relay path. The cooldown absorbs duplicate activity resumes.
     */
    fun recoverForForeground(forceCheck: Boolean = false) {
        // A refresh that was due while backgrounded runs on this resume, using the transport the
        // resume is about to verify (or retain).
        ensureSessionRefreshLoop()
        trace(
            "foreground-resume-requested",
            "forceCheck=$forceCheck foreground=$appInForeground retained=$keepConnectedInBackground" +
                " phase=${_state.value.phase} hasConnected=${_state.value.hasConnected}" +
                " generation=${generation?.clientId} probePending=$publishedGenerationNeedsProbe" +
                " verifyDebt=$verifyOnNextForeground ${describeNetwork(connectivity.activeNetwork)}" +
                " gatePending=${networkRecoveryGate.isPending()} networkLost=$networkLostWhileConnected",
        )
        val foregroundTiming = RecoveryTiming()
        val foregroundStartedAt = foregroundTiming.start("foreground-resume")
        val retryWasCancelledOnBackground = foregroundRetryNeedsResume
        foregroundRetryNeedsResume = false
        val enteredForegroundEpoch = synchronized(lifecycleTransitionLock) {
            if (!shouldHandleLifecycleTransition(appInForeground, targetForeground = true) && !forceCheck) {
                foregroundTiming.phase("foreground-resume", foregroundStartedAt, "ignored", "duplicate=true")
                return
            }
            val entered = !appInForeground
            if (entered) foregroundTransitionEpoch++
            appInForeground = true
            watchdogForegroundEpoch.value = foregroundTransitionEpoch
            if (verifyOnNextForeground) {
                publishedGenerationNeedsProbe = true
                verifyOnNextForeground = false
                trace("foreground-verify-debt", "generation=${generation?.clientId} reason=background-hop")
            }
            foregroundTransitionEpoch.takeIf { entered }
        }
        if (enteredForegroundEpoch != null) synchronized(operationLock) {
            synchronized(lifecycleTransitionLock) {
                val recoveryPending = networkRecoveryAttemptVersion != null || networkRecoveryGate.isPending() ||
                    networkLostWhileConnected || recoveryRetryWaitingForOperation || recoveryRetryJob?.isActive == true
                if (appInForeground && foregroundTransitionEpoch == enteredForegroundEpoch &&
                    (_state.value.phase != ConnectionPhase.CONNECTED || recoveryPending) &&
                    _state.value.authorizationPending == null &&
                    (connectJob == null || networkRecoveryAttemptVersion != null)
                ) {
                    supersedeRecoveryRetryLocked("foreground-resume")
                    // A resume is a fresh recovery round: keeping the background outage's backoff
                    // would make the user wait up to the cap before the next attempt.
                    resetRecoveryBackoffLocked("foreground-resume")
                }
            }
        }
        if (shouldStartConnectionService(keepConnectedInBackground, appInForeground)) startService()
        // Returning from Google sign-in can recreate the Activity while tsnet is still waiting for
        // authorization. Re-publish the retained login URL and keep the pending identity alive; do
        // not let ordinary foreground recovery replace it with the settings screen.
        if (shouldDeferForegroundRecoveryForAuthorization(
                authorizationPending = _state.value.authorizationPending != null,
                loginUrl = _state.value.tailscaleLoginUrl,
            )) {
            foregroundTiming.phase("foreground-resume", foregroundStartedAt, "deferred", "authorization=true")
            Log.d("ConnectionManager", "Foreground recovery deferred during authorization")
            // The WebView may complete Google sign-in while this Activity is stopped. Kick one
            // immediate native status check on return instead of waiting for the ViewModel polling
            // coroutine to be recreated; a successful check clears the URL and closes the dialog.
            if (shouldResumeAuthorizationOnForeground(
                    authorizationPending = _state.value.authorizationPending != null,
                    loginUrl = _state.value.tailscaleLoginUrl,
                )) {
                scope.launch { resumeAuthorization() }
            }
            return
        }
        val currentBeforeResume = _state.value
        val currentPhaseBeforeResume = currentBeforeResume.phase
        val backgroundDurationBeforeResume = backgroundDurationSinceLastStopMs()
        val resumeNetwork = connectivity.activeNetwork
        val resumeCapabilities = resumeNetwork?.let { connectivity.getNetworkCapabilities(it) }
        val resumeNetworkReady = shouldStartNetworkRecovery(
            isActiveNetwork = resumeNetwork != null && connectivity.activeNetwork == resumeNetwork,
            hasInternetCapability = resumeCapabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
        )
        val handoverPendingAtResume = networkLostWhileConnected || networkRecoveryGate.isPending() ||
            networkRecoveryAttemptVersion != null
        val recoveryInFlightAtResume = connectJob?.isActive == true ||
            synchronized(recoveryLock) { transportRecoveryInFlight }
        val networkRecoveryPreferredAtResume = currentPhaseBeforeResume == ConnectionPhase.CONNECTED &&
            activeHost != null && shouldRecoverBeforeForegroundProbe(
                handoverPending = handoverPendingAtResume,
                activeNetworkInternetCapable = resumeNetworkReady,
                recoveryInFlight = recoveryInFlightAtResume,
            )
        if (forceCheck && currentBeforeResume.hasConnected && currentPhaseBeforeResume == ConnectionPhase.CONNECTED &&
            !networkRecoveryPreferredAtResume
        ) {
            synchronized(lifecycleTransitionLock) {
                val latest = _state.value
                if (appInForeground && latest.hasConnected && latest.phase == ConnectionPhase.CONNECTED) {
                    publishedGenerationNeedsProbe = true
                    _state.value = latest.copy(foregroundCheckPending = true, recoveryOverlayVisible = true)
                }
            }
            Log.d("ConnectionManager", "Interactive resume forced foreground liveness check")
        }
        // A very short background transition can clear the presentation latch in onStop before the
        // transport loop publishes RECONNECTING. Re-arm the global input fence from the authoritative
        // phase/gate snapshot so a yellow reconnecting status can never appear without the spinner.
        if (currentBeforeResume.hasConnected && (
                currentPhaseBeforeResume != ConnectionPhase.CONNECTED ||
                    currentBeforeResume.foregroundCheckPending ||
                    networkRecoveryGate.isPending() ||
                    networkLostWhileConnected ||
                    (currentPhaseBeforeResume == ConnectionPhase.CONNECTED &&
                        backgroundDurationBeforeResume >= FOREGROUND_VERIFY_AFTER_MS)
            )) {
            // Show the input fence immediately, but do not set foregroundCheckPending before
            // choosing the action below: foregroundRecoveryAction treats that flag as an already
            // running probe and would return NONE, leaving a retained CONNECTED carrier stuck under
            // the spinner after a long background stay.
            synchronized(lifecycleTransitionLock) {
                _state.update { latest ->
                    latest.copy(
                        recoveryOverlayVisible = true,
                        foregroundCheckPending = latest.foregroundCheckPending ||
                            latest.phase != ConnectionPhase.CONNECTED,
                    )
                }
            }
            Log.d("ConnectionManager", "Foreground resume re-armed recovery overlay")
        }
        val resumedTarget = lifecycle.foreground()
        if (resumedTarget != null && currentPhaseBeforeResume != ConnectionPhase.CONNECTED) {
            // Keep a fresh retained recovery in flight, but don't trust one that may have been
            // suspended by Doze for >=5s: replaceOperation cancels it and joins its teardown before
            // dialing the successor. onStart and onResume may both request recovery; replacement is
            // serialized, but slow/non-cancellable native teardown can still delay resume. See the
            // policy KDoc for test device validation scope and crash-diagnostic hints.
            suspendedForBackground = false
            val (operationInFlight, operationAgeMs) = synchronized(operationLock) {
                val operationInFlight = connectJob?.isActive == true
                val operationAgeMs = if (operationInFlight && connectOperationStartedAtNanos > 0L) {
                    java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                        (System.nanoTime() - connectOperationStartedAtNanos).coerceAtLeast(0L),
                    )
                } else 0L
                operationInFlight to operationAgeMs
            }
            if (operationInFlight && !shouldRestartStaleForegroundOperation(
                    backgroundDurationBeforeResume,
                    operationInFlight = operationInFlight,
                    operationAgeMs = operationAgeMs,
                )) {
                // onAppBackgrounded() clears this presentation latch while retaining the transport.
                // Re-arm it before returning so the existing session is visibly blocked for the
                // remainder of the in-flight foreground recovery.
                if (shouldRearmConnectionRecoveryOverlay(
                        hasConnected = _state.value.hasConnected,
                        recoveryInFlight = true,
                    )) {
                    _state.value = _state.value.copy(
                        foregroundCheckPending = true,
                        recoveryOverlayVisible = true,
                    )
                }
                foregroundTiming.phase("foreground-resume", foregroundStartedAt, "in-flight")
                Log.d("ConnectionManager", "Foreground recovery already in flight; keeping current operation operationAgeMs=$operationAgeMs backgroundMs=$backgroundDurationBeforeResume")
                trace(
                    "foreground-resume-in-flight",
                    "operationAgeMs=$operationAgeMs backgroundMs=$backgroundDurationBeforeResume" +
                        " phase=$currentPhaseBeforeResume ${describeNetwork(resumeNetwork)}",
                )
                return
            }
            Log.d("ConnectionManager", "Foreground resume renews connection for ${resumedTarget.value.host.id}")
            trace(
                "foreground-resume-replace",
                "host=${resumedTarget.value.host.id} phase=$currentPhaseBeforeResume" +
                    " backgroundMs=$backgroundDurationBeforeResume ${describeNetwork(resumeNetwork)}",
            )
            if (networkRecoveryGate.isPending()) startPendingNetworkRecovery()
            else replaceOperation(resumedTarget, reconnect = true, foregroundRestart = true)
            return
        }
        if (connectJob?.isActive != true && currentPhaseBeforeResume == ConnectionPhase.DISCONNECTED) {
            // A manual connect requested while the Activity was still starting can be stranded when
            // lifecycle.mayRun() was false. Re-arm the latest desired intent on the first foreground.
            val pending = lifecycle.current()
            if (pending != null) {
                Log.d("ConnectionManager", "Foreground resumes pending connection for ${pending.value.host.id}")
                replaceOperation(pending, reconnect = false)
                suspendedForBackground = false
                return
            }
        }
        if (suspendedForBackground || (resumedTarget != null && activeHost == null && connectJob?.isActive != true)) {
            suspendedForBackground = false
            if (resumedTarget != null) {
                val hadConnected = _state.value.hasConnected
                _state.value = _state.value.copy(
                    phase = foregroundRestartPhase(hadConnected),
                    host = resumedTarget.value.host,
                    stage = ConnectStage.OpeningStreams,
                    hasConnected = hadConnected,
                    foregroundCheckPending = hadConnected,
                    recoveryOverlayVisible = hadConnected,
                )
                foregroundTiming.phase("foreground-resume", foregroundStartedAt, "restart", "host=${resumedTarget.value.host.id}")
                Log.d("ConnectionManager", "Foreground resume starts latest desired connection for ${resumedTarget.value.host.id}")
                replaceOperation(resumedTarget, reconnect = false)
            }
            return
        }
        val current = _state.value
        val backgroundDuration = backgroundDurationSinceLastStopMs()
        val recoveryInFlight = connectJob?.isActive == true || foregroundProbeJob?.isActive == true ||
            synchronized(recoveryLock) { transportRecoveryInFlight }
        val retryRecoveryOnResume = shouldRetryRecoveryAfterForegroundResume(
            recoveryFailed = retryWasCancelledOnBackground,
            hasActiveHost = activeHost != null,
            lifecycleCanRun = lifecycle.mayRun(),
            phase = currentPhaseBeforeResume,
        )
        val action = if (networkRecoveryPreferredAtResume && !recoveryInFlight) {
            ForegroundRecoveryAction.RECOVER
        } else if (retryRecoveryOnResume) {
            ForegroundRecoveryAction.RECOVER
        } else if (shouldVerifyRearmedGeneration(publishedGenerationNeedsProbe, appInForeground, recoveryInFlight)) {
            ForegroundRecoveryAction.VERIFY
        } else foregroundRecoveryAction(
            ForegroundRecoveryFacts(
                phase = current.phase,
                hasActiveHost = activeHost != null,
                recoveryInFlight = recoveryInFlight,
                backgroundDurationMs = backgroundDuration,
                networkChanged = networkLostWhileConnected || networkRecoveryGate.isPending(),
                foregroundCheckPending = effectiveForegroundCheckPending(
                    presentationPending = current.foregroundCheckPending,
                    recoveryInFlight = recoveryInFlight,
                ),
            ),
        )
        foregroundTiming.phase("foreground-resume", foregroundStartedAt, "action", "phase=${current.phase} action=$action backgroundMs=$backgroundDuration")
        Log.d("ConnectionManager", "Foreground recovery requested: phase=${current.phase}, backgroundMs=$backgroundDuration, action=$action")
        // Only meaningful across a real background hop; before the first one the base is unset.
        val deepSleepDuringBackgroundMs = if (backgroundSleepBaseMs == 0L) {
            0L
        } else {
            (SystemClock.elapsedRealtime() - SystemClock.uptimeMillis() - backgroundSleepBaseMs).coerceAtLeast(0L)
        }
        trace(
            "foreground-resume-action",
            "action=$action phase=${current.phase} backgroundMs=$backgroundDuration" +
                " deepSleepMs=$deepSleepDuringBackgroundMs" +
                " recoveryInFlight=$recoveryInFlight retryWasCancelledOnBackground=$retryWasCancelledOnBackground" +
                " ${describeNetwork(connectivity.activeNetwork)} gatePending=${networkRecoveryGate.isPending()}" +
                " networkLostWhileConnected=$networkLostWhileConnected",
        )
        if (action == ForegroundRecoveryAction.NONE && shouldClearConnectedRecoveryPresentation(
                phase = current.phase,
                recoveryInFlight = recoveryInFlight,
                networkChanged = networkLostWhileConnected || networkRecoveryGate.isPending(),
            )) {
            _state.value = current.copy(
                foregroundCheckPending = false,
                recoveryOverlayVisible = false,
            )
            Log.d("ConnectionManager", "Cleared stale connected recovery presentation")
            return
        }
        if (retryRecoveryOnResume && !recoveryInFlight) {
            Log.d("ConnectionManager", "Foreground resumes cancelled transport retry after $currentPhaseBeforeResume")
            _state.value = current.copy(
                phase = ConnectionPhase.RECONNECTING,
                foregroundCheckPending = true,
                recoveryOverlayVisible = true,
            )
            if (networkRecoveryGate.isPending()) startPendingNetworkRecovery()
            else recoverTransportAfterCarrierLoss()
            return
        }
        if (effectiveForegroundCheckPending(current.foregroundCheckPending, recoveryInFlight)) {
            // A retained background recovery can finish between lifecycle callbacks. If the UI
            // latch survived but no operation/retry/network gate owns the recovery, clear it only
            // long enough to re-enter the authoritative decision; never silently return fenced.
            if (!recoveryInFlight) {
                _state.value = current.copy(foregroundCheckPending = false, recoveryOverlayVisible = false)
            } else return
        }
        if (action == ForegroundRecoveryAction.VERIFY) {
            _state.value = current.copy(foregroundCheckPending = true)
        }
        when (action) {
            ForegroundRecoveryAction.NONE -> {
                if (current.phase == ConnectionPhase.CONNECTING && activeHost != null && !current.foregroundCheckPending) {
                    startRecovery(0)
                }
                return
            }
            ForegroundRecoveryAction.RECOVER -> {
                // Never cooldown a stranded reconnect. onStop cancels its delayed retry; onStart is
                // the authoritative signal that must re-arm recovery when no job is currently alive.
                if (!shouldStartForegroundRecovery(
                        action,
                        recoveryInFlight,
                    )) return
                _state.value = _state.value.copy(foregroundCheckPending = true)
                markCarrierRecoveryNeeded()
                if (networkRecoveryGate.isPending()) {
                    startPendingNetworkRecovery()
                } else {
                    networkTracker.consumeRecoveryNeeded()
                    networkLostWhileConnected = false
                    recoverTransportAfterCarrierLoss()
                }
            }
            ForegroundRecoveryAction.VERIFY -> {
                val expectedGeneration = generation
                val expectedApi = api
                if (expectedGeneration != null && expectedApi != null) {
                    probePublishedGeneration(expectedGeneration, expectedApi, activeHost?.id, lifecycleEpoch)
                } else {
                    markCarrierRecoveryNeeded()
                    recoverTransportAfterCarrierLoss()
                }
            }
        }
    }

    private fun probePublishedGeneration(
        expectedGeneration: HostGeneration,
        expectedApi: DshApiClient,
        expectedHostId: String?,
        expectedEpoch: Long,
    ) {
        val job = synchronized(lifecycleTransitionLock) {
            if (!appInForeground || generation !== expectedGeneration || lifecycleEpoch != expectedEpoch) {
                trace(
                    "probe-skipped",
                    "reason=ownership host=$expectedHostId clientId=${expectedGeneration.clientId}" +
                        " foreground=$appInForeground epochMatch=${lifecycleEpoch == expectedEpoch}",
                )
                return
            }
            val existing = foregroundProbeJob
            if (existing != null && !existing.isCancelled && !existing.isCompleted &&
                foregroundProbeGeneration === expectedGeneration
            ) {
                trace("probe-already-running", "clientId=${expectedGeneration.clientId}")
                return
            }
            foregroundProbeJob?.cancel()
            val transitionEpoch = foregroundTransitionEpoch
            publishedGenerationNeedsProbe = true
            _state.value = _state.value.copy(foregroundCheckPending = true, recoveryOverlayVisible = true)
            trace(
                "probe-start",
                "host=$expectedHostId clientId=${expectedGeneration.clientId} epoch=$expectedEpoch" +
                    " timeoutMs=${foregroundProbeTimeoutMs(activeHost?.meshTransport)}" +
                    " transition=$transitionEpoch foreground=$appInForeground",
            )
            val next = scope.launch(start = CoroutineStart.LAZY) {
                val probeStartedAt = System.nanoTime()
                val carrierOpen = !expectedGeneration.mux.isClosed
                val result = if (carrierOpen) try {
                    withTimeoutOrNull(foregroundProbeTimeoutMs(activeHost?.meshTransport)) {
                        expectedApi.connectionProbe()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                } else null
                val reachedHost = foregroundProbeReachedHost(carrierOpen, result)
                val ownJob = kotlin.coroutines.coroutineContext[Job]
                var failedRevision = -1L
                val ownsResult = synchronized(lifecycleTransitionLock) {
                    if (foregroundProbeJob !== ownJob || foregroundTransitionEpoch != transitionEpoch ||
                        !appInForeground || lifecycleEpoch != expectedEpoch ||
                        activeHost?.id != expectedHostId || generation !== expectedGeneration
                    ) false else {
                        if (reachedHost) {
                            // Completion of the network call is the ownership boundary, not Job
                            // completion. A following forceCheck must be able to install a new probe.
                            foregroundProbeJob = null
                            foregroundProbeGeneration = null
                            publishedGenerationNeedsProbe = false
                            restoreTerminalCapability()
                            _state.value = _state.value.copy(
                                phase = ConnectionPhase.CONNECTED,
                                host = activeHost,
                                description = expectedGeneration.description,
                                stage = ConnectStage.Connected,
                                failure = null,
                                attempts = 0,
                                hasConnected = true,
                                foregroundCheckPending = false,
                                recoveryOverlayVisible = false,
                            )
                            if (lastPublishedGeneration !== expectedGeneration) {
                                lastPublishedGeneration = expectedGeneration
                                connectedGenerations.tryEmit(expectedGeneration)
                            }
                        } else {
                            generation = null
                            generationOwner = null
                            generationEpoch = -1L
                            // Claim this failure: any later generation publish, failure or
                            // retirement bumps the revision and invalidates the recovery below.
                            failedRevision = ++generationRevision
                            _state.value = _state.value.copy(
                                phase = ConnectionPhase.RECONNECTING,
                                foregroundCheckPending = true,
                                recoveryOverlayVisible = true,
                            )
                        }
                        true
                    }
                }
                if (!ownsResult) {
                    trace(
                        "probe-discarded",
                        "reason=superseded host=$expectedHostId clientId=${expectedGeneration.clientId}",
                    )
                    return@launch
                }
                if (reachedHost) {
                    scheduleLaunchTokenRefresh()
                    startDevicePresence(expectedGeneration, expectedApi)
                }
                val probeElapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - probeStartedAt)
                trace(
                    "probe-result",
                    "host=$expectedHostId clientId=${expectedGeneration.clientId} reached=$reachedHost" +
                        " carrierOpen=$carrierOpen elapsedMs=$probeElapsedMs",
                )
                if (reachedHost) {
                    Log.d("ConnectionManager", "Published generation end-to-end probe succeeded")
                } else {
                    // Acting on the failure outside the state lock is only safe while this probe
                    // still owns the connection intent; a disconnect or a new generation must not
                    // be retired by an already-superseded probe result.
                    var claimed = false
                    synchronized(operationLock) {
                        claimed = synchronized(lifecycleTransitionLock) {
                            generationRevision == failedRevision &&
                                lifecycleEpoch == expectedEpoch &&
                                activeHost?.id == expectedHostId
                        }
                        if (claimed) {
                            Log.w("ConnectionManager", "Published generation probe failed; renewing transport")
                            // The probe just proved the retained path cannot carry a request. Mark the
                            // cached ZeroTier paths stale so the first recovery dial resets them
                            // instead of spending its short budget on the same dead path.
                            meshTransport.noteRetainedPathStale()
                            markCarrierRecoveryNeeded()
                            if (shouldArmRecoveryAfterProbeFailure(appInForeground, connectJob != null)) {
                                probeRecoveryPending = true
                            } else {
                                recoverTransportAfterCarrierLoss()
                            }
                        }
                    }
                    if (!claimed) {
                        Log.d("ConnectionManager", "Discarding superseded probe failure; connection intent changed")
                    }
                }
            }
            foregroundProbeGeneration = expectedGeneration
            foregroundProbeJob = next
            next.invokeOnCompletion {
                synchronized(lifecycleTransitionLock) {
                    if (foregroundProbeJob === next) {
                        foregroundProbeJob = null
                        foregroundProbeGeneration = null
                    }
                }
            }
            next
        }
        job.start()
    }

    /**
     * Time spent stopped since the last background hop; 0 before this process has been backgrounded.
     *
     * The unset base must not be read as a timestamp: that would turn the first foreground
     * transition after launch into a multi-hour "resume". See [backgroundDurationMs].
     */
    private fun backgroundDurationSinceLastStopMs(): Long =
        backgroundDurationMs(backgroundedAtMs, System.currentTimeMillis())

    /** Keep the carrier alive while a system document picker or its file upload is in flight. */
    fun acquireFileTransferLease(): AutoCloseable {
        activeFileTransferLeases.incrementAndGet()
        Log.d("ConnectionManager", "File-transfer lifecycle lease acquired count=${activeFileTransferLeases.get()}")
        val closed = AtomicBoolean(false)
        return AutoCloseable {
            if (closed.compareAndSet(false, true)) {
                val remaining = activeFileTransferLeases.decrementAndGet().coerceAtLeast(0)
                Log.d("ConnectionManager", "File-transfer lifecycle lease released count=$remaining")
                if (remaining == 0) scheduleBackgroundSuspendAfterFileTransfer()
            }
        }
    }

    private fun scheduleBackgroundSuspendAfterFileTransfer() {
        scope.launch {
            kotlinx.coroutines.delay(FILE_TRANSFER_BACKGROUND_GRACE_MS)
            if (appInForeground || keepConnectedInBackground || activeFileTransferLeases.get() > 0) return@launch
            if (shouldPreserveAuthorizationOnBackground(
                    authorizationPending = _state.value.authorizationPending != null,
                    loginUrl = _state.value.tailscaleLoginUrl,
                )) return@launch
            Log.d("ConnectionManager", "File transfer finished in background; suspending retained connection")
            suspendConnectionForBackground()
        }
    }

    private fun suspendConnectionForBackground() {
        if (shouldPreserveAuthorizationOnBackground(
                authorizationPending = _state.value.authorizationPending != null,
                loginUrl = _state.value.tailscaleLoginUrl,
            )) return
        if (suspendedForBackground || !backgroundSuspendInProgress.compareAndSet(false, true)) return
        try {
            recoveryRetryJob?.cancel()
            recoveryRetryJob = null
            // Do not let a startup/recovery coroutine retain lifecycleMutex while Android suspends its
            // network path. Tear carriers down, then restart the latest desired host on foreground.
            val desiredHost = activeHost ?: suspendedHost
            val desiredCallback = pendingTransportReady ?: suspendedTransportReady
            // stopConnection() republishes the desired host as a retained reconnect. Capture the
            // established flag first: a first connect never established one.
            val wasConnected = _state.value.hasConnected
            Log.d(
                "ConnectionManager",
                "Background retention disabled; suspending active connection phase=${_state.value.phase} " +
                    "hasConnected=${_state.value.hasConnected} keepConnectedInBackground=$keepConnectedInBackground",
            )
            stopConnection()
            suspendedHost = desiredHost
            suspendedTransportReady = desiredCallback
            suspendedForBackground = desiredHost != null
            if (desiredHost != null) {
                _state.value = suspendedConnectionState(_state.value, desiredHost, wasConnected)
            }
        } finally {
            backgroundSuspendInProgress.set(false)
        }
    }

    /** Mark carrier callbacks as backgrounded; foreground recovery is resumed explicitly on resume. */
    fun onAppBackgrounded() {
        sessionRefreshJob?.cancel()
        sessionRefreshJob = null
        trace(
            "background-requested",
            "foreground=$appInForeground retained=$keepConnectedInBackground phase=${_state.value.phase}" +
                " hasConnected=${_state.value.hasConnected} generation=${generation?.clientId}" +
                " probePending=$publishedGenerationNeedsProbe ${describeNetwork(connectivity.activeNetwork)}" +
                " gatePending=${networkRecoveryGate.isPending()} operationInFlight=${connectJob != null}",
        )
        val backgroundTiming = RecoveryTiming()
        val backgroundStartedAt = backgroundTiming.start("background-transition")
        val withheld = synchronized(lifecycleTransitionLock) {
            if (!shouldHandleLifecycleTransition(appInForeground, targetForeground = false)) {
                backgroundTiming.phase("background-transition", backgroundStartedAt, "ignored", "duplicate=true")
                return
            }
            appInForeground = false
            watchdogForegroundEpoch.value = null
            foregroundTransitionEpoch++
            foregroundProbeJob?.cancel()
            foregroundProbeJob = null
            foregroundProbeGeneration = null
            if (shouldRearmPublishedGenerationAfterBackground(keepConnectedInBackground, _state.value.hasConnected)) {
                // The debt is only a foreground fence. It must not suppress a ready generation or
                // its API while the foreground service retains the connection in the background.
                verifyOnNextForeground = true
                publishedGenerationNeedsProbe = false
                trace(
                    "background-verify-debt",
                    "generation=${generation?.clientId} lastPublished=${lastPublishedGeneration?.clientId}" +
                        " needsPublish=${generation != null && lastPublishedGeneration !== generation}",
                )
                val ready = generation
                val owner = generationOwner
                if (ready != null && owner != null && lastPublishedGeneration !== ready) owner to ready else null
            } else null
        }
        lifecycle.background()
        // Do not acquire loopFence while holding the transition lock: retirement takes the fence
        // first. Recheck the owner and generation after taking the fence in its existing lock order.
        withheld?.let { (owner, ready) ->
            loopFence.runIfCurrent(owner) {
                synchronized(lifecycleTransitionLock) {
                    val host = activeHost
                    if (!appInForeground && keepConnectedInBackground && generation === ready &&
                        generationOwner === owner && generationEpoch == lifecycleEpoch &&
                        lastPublishedGeneration !== ready && !ready.mux.isClosed && api != null &&
                        host != null && lifecycle.current()?.value?.host?.id == host.id &&
                        !networkLostWhileConnected && !networkRecoveryGate.isPending() &&
                        networkRecoveryAttemptVersion == null
                    ) {
                        _state.value = _state.value.copy(
                            phase = ConnectionPhase.CONNECTED,
                            host = host,
                            description = ready.description,
                            stage = ConnectStage.Connected,
                            failure = null,
                            attempts = 0,
                            hasConnected = true,
                            foregroundCheckPending = false,
                            recoveryOverlayVisible = false,
                        )
                        restoreTerminalCapability()
                        lastPublishedGeneration = ready
                        connectedGenerations.tryEmit(ready)
                        trace(
                            "generation-published",
                            "host=${host.id} clientId=${ready.clientId} foreground=false reason=background-withheld",
                        )
                    }
                }
            }
        }
        backgroundedAtMs = System.currentTimeMillis()
        backgroundSleepBaseMs = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis()
        val retryPendingBeforeBackground = recoveryRetryJob?.isActive == true &&
            _state.value.hasConnected && _state.value.phase != ConnectionPhase.CONNECTED
        val networkRecoveryNeedsResume = networkRecoveryGate.isPending() && _state.value.hasConnected
        if (shouldPreserveForegroundRecoveryRetry(
                retryPending = retryPendingBeforeBackground,
                networkHandoverPending = networkRecoveryNeedsResume,
                hasConnected = _state.value.hasConnected,
            )) {
            foregroundRetryNeedsResume = true
            Log.d(
                "ConnectionManager",
                "Background transition retains recovery retry flag retry=$retryPendingBeforeBackground handover=$networkRecoveryNeedsResume",
            )
        }
        if (backgroundConnectionAction(
                keepConnectedInBackground = keepConnectedInBackground,
                activeFileTransfer = activeFileTransferLeases.get() > 0,
            ) == BackgroundConnectionAction.SUSPEND &&
            !shouldPreserveAuthorizationOnBackground(
                authorizationPending = _state.value.authorizationPending != null,
                loginUrl = _state.value.tailscaleLoginUrl,
            )) {
            suspendConnectionForBackground()
        } else {
            if (!keepConnectedInBackground && activeFileTransferLeases.get() > 0) {
                Log.d("ConnectionManager", "Deferring background suspension for file transfer count=${activeFileTransferLeases.get()}")
            }
            val operationInFlight = synchronized(operationLock) { connectJob?.isActive == true }
            val retryScheduled = recoveryRetryJob?.isActive == true
            _state.update { latest ->
                val preserve = shouldPreserveRecoveryPresentationOnBackground(
                    keepConnectedInBackground = keepConnectedInBackground,
                    phase = latest.phase,
                    operationInFlight = operationInFlight,
                    retryScheduled = retryScheduled,
                )
                latest.copy(foregroundCheckPending = preserve, recoveryOverlayVisible = preserve)
            }
        }
        backgroundTiming.phase("background-transition", backgroundStartedAt, "retained", "phase=${_state.value.phase}")
        trace(
            "background-settled",
            "phase=${_state.value.phase} hasConnected=${_state.value.hasConnected}" +
                " overlay=${_state.value.recoveryOverlayVisible} probePending=${_state.value.foregroundCheckPending}" +
                " verifyDebt=$verifyOnNextForeground gatePending=${networkRecoveryGate.isPending()}" +
                " operationInFlight=${connectJob != null}",
        )
    }

    /** Retry the retained mesh identity after the native authorization-completed event. */
    suspend fun resumeAuthorization() {
        authorizationResumeMutex.withLock {
            if (!shouldStartAuthorizationResume(
                    authorizationPending = _state.value.authorizationPending != null,
                    lifecycleForegroundOrRetained = lifecycle.mayResumeAuthorization(),
                    operationInFlight = synchronized(operationLock) { connectJob?.isActive == true },
                )) return
            lifecycle.resumeAfterAuthorization()
            val target = lifecycle.retryToken() ?: return
            _state.value = _state.value.copy(
                phase = ConnectionPhase.CONNECTING,
                stage = ConnectStage.OpeningStreams,
            )
            replaceOperation(target, reconnect = false, preservePendingIdentity = true)
        }
    }

    /**
     * A per-generation mux builder for [host].
     *
     * The loop calls this once per attempt and owns the socket's lifetime, so the credential is
     * re-read on every reconnect rather than baked in once. That matters for the same reason
     * [reconnectIfNeeded] rebuilds its client: a relay token can rotate while the app is
     * backgrounded, and a socket built with the old one is refused at the upgrade.
     */
    private fun muxFactory(
        host: HostConfig,
        baseUrl: String,
        initialLatencyMs: Long? = null,
    ): suspend () -> RemoteStreamMux = {
        clientFactory.muxFor(host, baseUrl, initialLatencyMs)
    }

    private suspend fun startTransports(config: HostConfig): String {
        Log.d("ConnectionManager", "Starting transports host=${config.host}:${config.port} mesh=${config.meshTransport} ssh=${config.sshEnabled}")
        val meshRelay = meshTransport.start(config)
        Log.d("ConnectionManager", "Mesh transport returned relay=${meshRelay?.host}:${meshRelay?.port}")
        return finishTransportStart(config, meshRelay)
    }

    private suspend fun reconnectTransports(config: HostConfig): String {
        val timing = RecoveryTiming()
        val startedAt = timing.start("transport-total")
        Log.d("ConnectionManager", "Reconnect transport start for ${config.id}")
        // A backgrounded TCP carrier can look alive to both libzt and SSH while no longer moving
        // bytes. Reusing that relay only makes the new mux time out forever. Stop the Java relay
        // endpoints first, then create fresh sockets against the retained ZeroTier node identity.
        // ZeroTierConnector.stop deliberately retains that process-global node, so this is not the
        // unsafe native NodeService teardown that previously crashed test device.
        // replaceOperation() already stopped the old SSH relay before entering this operation.
        // Avoid a second close/interrupt cycle here: on mobile this can race the forwarder thread
        // and needlessly delay the new relay.
        val meshStartedAt = timing.start("mesh-reconnect")
        val meshRelay = try {
            meshTransport.reconnect(config).also {
                timing.phase("mesh-reconnect", meshStartedAt, "ok", "transport=${config.meshTransport ?: "direct"}")
            }
        } catch (error: Throwable) {
            timing.phase("mesh-reconnect", meshStartedAt, "error", "type=${error::class.simpleName}")
            throw error
        }
        Log.d("ConnectionManager", "Mesh transport ready in ${elapsedMs(startedAt)}ms")
        trace("transport-mesh-ready", "host=${config.host} mesh=${config.meshTransport} elapsedMs=${elapsedMs(startedAt)}")
        val sshStartedAt = timing.start("ssh-start")
        val baseUrl = try {
            finishTransportStart(config, meshRelay, recovery = true).also {
                timing.phase("ssh-start", sshStartedAt, "ok")
            }
        } catch (error: Throwable) {
            timing.phase("ssh-start", sshStartedAt, "error", "type=${error::class.simpleName}")
            timing.phase("transport-total", startedAt, "error", "type=${error::class.simpleName}")
            throw error
        }
        Log.d("ConnectionManager", "SSH/API relay ready in ${elapsedMs(startedAt)}ms at $baseUrl")
        trace("transport-ssh-ready", "host=${config.host} elapsedMs=${elapsedMs(startedAt)}")
        timing.phase("transport-total", startedAt, "ok")
        return baseUrl
    }

    private fun elapsedMs(startedAt: Long): Long =
        java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)

    private suspend fun finishTransportStart(
        config: HostConfig,
        meshRelay: MeshRelay?,
        recovery: Boolean = false,
    ): String {
        if (!config.sshEnabled) return meshRelay?.baseUrl(config.useTls) ?: config.baseUrl
        val sshHost = meshRelay?.host ?: config.host
        val sshPort = meshRelay?.port ?: config.sshPort
        return sshTunnel.start(config, sshHost, sshPort, recovery = recovery).baseUrl(config.useTls)
    }


    private fun maybeStartService() {
        if (keepConnectedInBackground && appInForeground) startService()
    }

    private fun startService() {
        val intent = Intent(context, ConnectionService::class.java)
        serviceStartGate.requestStart()
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (error: Throwable) {
            if (serviceStartGate.startFailed()) context.stopService(intent)
            throw error
        }
    }

    private fun stopService() {
        if (serviceStartGate.requestStop()) context.stopService(Intent(context, ConnectionService::class.java))
    }

    /**
     * Journal one self-describing snapshot per slow-recovery milestone.
     *
     * This only observes published state; it never changes recovery behaviour and cannot retry or
     * tear anything down, so a diagnostic warning can never be the cause of a failure.
     */
    private suspend fun recoveryWatchdog() {
        combine(_state, watchdogForegroundEpoch) { state, foregroundEpoch ->
            foregroundEpoch?.takeIf {
                state.hasConnected && (
                    state.phase != ConnectionPhase.CONNECTED ||
                        state.foregroundCheckPending ||
                        state.recoveryOverlayVisible
                    )
            }
        }.distinctUntilChanged().collectLatest { foregroundEpoch ->
            if (foregroundEpoch == null) return@collectLatest
            // This timer exists only while a previously connected foreground session is blocked.
            // A background or healthy state cancels it immediately; neither has periodic wakeups.
            val startedAt = android.os.SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(RECOVERY_SLOW_WARN_MS)
            while (true) {
                val state = _state.value
                // Recheck at the timer boundary as lifecycle/state updates may be concurrent with
                // flow delivery. A stopped activity or recovered connection must not emit warnings.
                if (watchdogForegroundEpoch.value != foregroundEpoch || !appInForeground || !state.hasConnected || (
                        state.phase == ConnectionPhase.CONNECTED &&
                            !state.foregroundCheckPending && !state.recoveryOverlayVisible
                    )) return@collectLatest
                // Diagnostics must never cancel the watchdog or affect connection recovery.
                runCatching {
                    trace(
                        "recovery-slow",
                        "elapsedMs=${android.os.SystemClock.elapsedRealtime() - startedAt} phase=${state.phase}" +
                            " overlay=${state.recoveryOverlayVisible} foregroundCheckPending=${state.foregroundCheckPending}" +
                            " needsProbe=$publishedGenerationNeedsProbe stage=${state.stage} attempts=${state.attempts}" +
                            " generation=${generation?.clientId} operationInFlight=${connectJob != null}" +
                            " foreground=$appInForeground retained=$keepConnectedInBackground" +
                            " gatePending=${networkRecoveryGate.isPending()} networkLost=$networkLostWhileConnected" +
                            " ${describeNetwork(connectivity.activeNetwork)}",
                    )
                }
                kotlinx.coroutines.delay(RECOVERY_SLOW_REPEAT_MS)
            }
        }
    }

    /** Called only after the service has satisfied Android's startForegroundService deadline. */
    internal fun onForegroundServiceStarted() {
        if (serviceStartGate.foregroundStarted()) context.stopService(Intent(context, ConnectionService::class.java))
    }

    private companion object {
        const val FILE_TRANSFER_BACKGROUND_GRACE_MS = 1_500L
        /** A recovery still visible after this long is what users report; journal one snapshot then. */
        const val RECOVERY_SLOW_WARN_MS = 10_000L
        const val RECOVERY_SLOW_REPEAT_MS = 30_000L
        /** Bound the resume probe so fake green is replaced promptly, even for a black-holed TCP path. */
        const val FOREGROUND_RECOVERY_TRANSPORT_TIMEOUT_MS = 10_000L
        /** An operation older than this cannot be explained by its own bounded waits. */
        const val OPERATION_STALL_SUSPECT_MS = 60_000L
        /** A due cookie refresh is checked by this foreground poll; the deadline itself is exact. */
        const val SESSION_REFRESH_POLL_MS = 10 * 60 * 1000L
        const val AUTHORIZATION_RESUME_TIMEOUT_MS = ConnectionTimeoutPolicy.authorizationResumeMs
        const val TRANSPORT_READY_CALLBACK_TIMEOUT_MS = ConnectionTimeoutPolicy.transportReadyCallbackMs
    }
}
