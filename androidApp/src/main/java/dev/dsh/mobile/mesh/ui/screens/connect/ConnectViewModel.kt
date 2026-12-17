package dev.dsh.mobile.mesh.ui.screens.connect

import android.os.SystemClock
import dev.dsh.mobile.mesh.core.wire.SessionExchange
import dev.dsh.mobile.mesh.core.wire.PairingCreateOutcome
import dev.dsh.mobile.mesh.core.wire.PairingCredential
import dev.dsh.mobile.mesh.core.wire.PairingPollOutcome
import dev.dsh.mobile.mesh.core.wire.RemoteCookieGrant
import dev.dsh.mobile.mesh.core.wire.HarnessRemoteLogin
import dev.dsh.mobile.mesh.core.wire.QrLoginLink
import dev.dsh.mobile.mesh.core.wire.parseQrLoginLink
import dev.dsh.mobile.mesh.connection.HarnessSessionStore
import dev.dsh.mobile.mesh.connection.shouldPairLaunchToken
import dev.dsh.mobile.mesh.connection.resolveSignInHost
import dev.dsh.mobile.mesh.connection.ConnectionSignInAbortedException
import dev.dsh.mobile.mesh.connection.matchesQrLoginLink
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.dsh.mobile.mesh.connection.ConnectStage
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionTrace
import dev.dsh.mobile.mesh.connection.ConnectionDraft
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.connection.DiscoveredHost
import dev.dsh.mobile.mesh.connection.DiscoveryEngine
import dev.dsh.mobile.mesh.connection.HostConfig
import dev.dsh.mobile.mesh.connection.HostsStore
import dev.dsh.mobile.mesh.connection.MeshTransport
import dev.dsh.mobile.mesh.connection.SshAuthentication
import dev.dsh.mobile.mesh.connection.SshCredentials
import dev.dsh.mobile.mesh.connection.SshSecretStore
import dev.dsh.mobile.mesh.connection.ZeroTierPlanetStore
import android.net.Uri
import dev.dsh.mobile.mesh.connection.ProbeOutcome
import dev.dsh.mobile.mesh.connection.ProbeTimeouts
import dev.dsh.mobile.mesh.connection.parseHostInput
import dev.dsh.mobile.mesh.connection.resolveUseTls
import dev.dsh.mobile.mesh.connection.urlAuthority
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.util.UUID
import javax.inject.Inject

/** Whether a remembered harness is answering right now. */
sealed interface HostProbe {
    /** The probe is in flight. */
    data object Probing : HostProbe

    /** The protocol answered; the optional home subtitle may not have been requested. */
    data class Reachable(val description: HostDescription?) : HostProbe

    /** No answer — switched off, asleep, or on another network. */
    data object Unreachable : HostProbe
}

internal fun hostProbeFromOutcome(outcome: ProbeOutcome?): HostProbe =
    if (outcome is ProbeOutcome.Reachable) HostProbe.Reachable(outcome.description) else HostProbe.Unreachable

/** How far the subnet sweep has got, so the UI can show more than a spinner. */
data class ScanProgress(val probed: Int, val total: Int)

/** Why a launch-token exchange did not produce a browser session. */
enum class SignInError {
    /** The screen has no remembered host to sign in to — nothing was attempted yet. */
    NoHost,

    /** The harness answered and issued no session; the token is not the current process's. */
    Refused,

    /** The exchange never reached a harness. */
    Unreachable,

    /** The scanned QR text is not a Harness login URL with a valid credential. */
    QrInvalid,

    /** The scanned QR credential was already used, replaced, or expired. */
    QrExpired,

    /** The Host refused the QR login address (for example its trust fence). */
    QrForbidden,

    /** The Host's Remote login service is temporarily unavailable. */
    QrUnavailable,

    /** Any other refusal of the QR exchange. */
    QrFailed,

    /** The scanned QR belongs to a different scheme or authority than this connection. */
    QrHostMismatch,

    /** The Host refused or could not create the pairing request. */
    PairingRefused,

    /** Pairing request creation is rate-limited or the Host is busy. */
    PairingBusy,

    /** The Host's pairing service is temporarily unavailable. */
    PairingUnavailable,
}

enum class PairingSignInPhase { Idle, Requesting, Waiting, Denied, Expired, Cancelled, Failed }

data class PairingSignInUiState(
    val phase: PairingSignInPhase = PairingSignInPhase.Idle,
    val code: String? = null,
    val remainingSeconds: Int = 0,
    val error: SignInError? = null,
)

/** How the next connection attempt should obtain its browser session. */
sealed interface ConnectLoginSpec {
    data object Token : ConnectLoginSpec
    data object Pairing : ConnectLoginSpec
    data class Qr(val link: QrLoginLink) : ConnectLoginSpec
}

private sealed interface PendingInteractiveLogin {
    data object Pairing : PendingInteractiveLogin
    data class Qr(val link: QrLoginLink) : PendingInteractiveLogin
}

private data class ActivePairingLogin(
    val host: HostConfig,
    val baseUrl: String,
    val credential: PairingCredential,
    val code: String,
    val pollIntervalMs: Long,
    val expiresAtElapsedMs: Long,
)

data class ConnectUiState(
    val remembered: List<HostConfig> = emptyList(),
    /** Liveness per remembered host, keyed by `host:port`. Absent = not probed yet. */
    val recentStatus: Map<String, HostProbe> = emptyMap(),
    val discovered: List<DiscoveredHost> = emptyList(),
    val scanning: Boolean = false,
    val scanProgress: ScanProgress? = null,
    /** What the connect attempt is doing right now. */
    val stage: ConnectStage = ConnectStage.Idle,
    /** Why the last attempt failed, or null. */
    val failure: ConnectFailure? = null,
    /** An embedded private-network node needs approval before it can receive an address. */
    val authorizationPending: String? = null,
    /** Tailscale's in-app authorization page, or null for other pending mesh approvals. */
    val tailscaleLoginUrl: String? = null,
    /** The authority actually attempted, e.g. `192.168.1.20:3080` — never the live field text. */
    val attempted: String? = null,
    /** The loop is still retrying in the background, so a cancel is worth offering. */
    val retrying: Boolean = false,
    /**
     * The active connection still works, but the harness refused its stored launch token.
     *
     * The browser session will expire and only a new token can renew it, so the connection list
     * offers the token prompt while there is still time to replace it.
     */
    val sessionTokenStale: Boolean = false,
    /** The launch-token prompt is showing. */
    val signInOpen: Boolean = false,
    /** Remembered host currently requesting a token update, never inferred from a mutable address. */
    val signInHostId: String? = null,
    /** An exchange is in flight. */
    val signingIn: Boolean = false,
    /** Why the last exchange did not produce a session, or null. */
    val signInError: SignInError? = null,
    /** Live owner-approval state for the pairing login method. */
    val pairingSignIn: PairingSignInUiState = PairingSignInUiState(),
    val autoConnectLast: Boolean = true,
    val autoConnectLan: Boolean = false,
    val showAdvanced: Boolean = false,
) {
    /**
     * Derived, never stored.
     *
     * The old stored boolean was only ever cleared by a callback that could not fire, so a failed
     * connect left the button disabled for the rest of the session. Reading it off the stage means
     * there is no latch to get stuck: `disconnect()` resets the whole state object, and every other
     * path ends in either [ConnectStage.Connected] or a failure the screen displays.
     */
    val connecting: Boolean
        get() = stage != ConnectStage.Idle && stage != ConnectStage.Connected

    /**
     * Discovered harnesses that are not already remembered.
     *
     * A harness in both lists used to render twice, with two different Connect buttons doing the
     * same thing; the Recent card is the one with the history on it, so the sweep yields.
     */
    val unknownDiscovered: List<DiscoveredHost>
        get() {
            val known = remembered.map { it.authority }.toSet()
            return discovered.filterNot { it.authority in known }
        }

}

@HiltViewModel
class ConnectViewModel @Inject constructor(
    private val connectionManager: ConnectionManager,
    private val discoveryEngine: DiscoveryEngine,
    private val hostsStore: HostsStore,
    private val harnessSessions: HarnessSessionStore,
    private val sshSecrets: SshSecretStore,
    private val zeroTierPlanets: ZeroTierPlanetStore,
) : ViewModel() {

    private val _state = MutableStateFlow(ConnectUiState())
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()
    val draft = hostsStore.connectionDraft

    fun saveDraft(draft: ConnectionDraft) {
        viewModelScope.launch { hostsStore.saveConnectionDraft(draft) }
    }

    fun clearDraft() {
        viewModelScope.launch { hostsStore.clearConnectionDraft() }
    }

    /**
     * Non-null while this ViewModel owns the outcome rather than the manager.
     *
     * Validation and the pre-flight probe happen here and can end the attempt before the manager is
     * ever engaged; everything from the handshake on belongs to the manager. Set to null only when
     * handing over, so a locally-decided result is not overwritten by a manager still reporting the
     * previous attempt — and so a stale manager stage cannot pin the screen on "Reaching…".
     */
    @Volatile
    private var localStage: ConnectStage? = null

    /** The sweep in flight, so a second tap cannot start a rival one and Cancel has something to stop. */
    private var scanJob: Job? = null

    /** One status poll at a time while tsnet waits for the embedded browser authorization. */
    private var tailscaleLoginJob: Job? = null

    /** One-time token supplied with a manual connection; it is never persisted. */
    private var pendingLaunchToken: String? = null
    private var tokenPairingJob: Job? = null
    private var pendingInteractiveLogin: PendingInteractiveLogin? = null
    private var activePairing: ActivePairingLogin? = null
    /** Latest remembered-host selection; older connect coroutines must not pair or publish over it. */
    private val connectFence = ConnectRequestFence()

    /**
     * Exchange a harness launch token for a browser session, then retry the connection.
     *
     * Harness 0.1.2 authenticates its whole `/api` surface, so a direct connection to a harness
     * this device has never signed in to is refused before any method runs. The token is printed
     * once per harness process and is only accepted on the index route, which is why this is a
     * separate step rather than something a connection attempt could do on its own.
     *
     * [input] may be the bare token, the `?token=…` URL, or the whole startup line.
     */
    fun signIn(input: String) {
        val host = _state.value.let { current ->
            resolveSignInHost(
                signInHostId = current.signInHostId,
                remembered = current.remembered,
                activeHost = connectionManager.state.value.host,
                attempted = current.attempted,
            )
        }
        if (host == null) {
            _state.update { it.copy(signInError = SignInError.NoHost) }
            return
        }
        // A failed unauthenticated loop may already have lost its private relay. Recreate the
        // transport and exchange the token from `connectTo`'s transport-ready callback instead
        // of trying to reuse a stale local endpoint.
        _state.update { it.copy(signInOpen = false, signInHostId = null, signInError = null) }
        viewModelScope.launch {
            val token = input.trim()
            hostsStore.saveLaunchToken(host.id, token)
            // Retry with the freshly entered token attached to the same host snapshot. This avoids
            // the stale launchToken from the remembered list winning during a reconnect race.
            connectTo(host.copy(launchToken = token), token, attemptAuthority = connectionAttemptAuthority(host.host, host.port, host.sshEnabled, host.sshPort))
        }
    }

    /** Start owner-approved pairing for the host this sign-in prompt belongs to. */
    fun startPairingSignIn() {
        val host = resolveCurrentSignInHost() ?: run {
            _state.update { it.copy(signInOpen = true, signInError = SignInError.NoHost) }
            return
        }
        connectTo(
            host = host,
            attemptAuthority = connectionAttemptAuthority(host.host, host.port, host.sshEnabled, host.sshPort),
            login = ConnectLoginSpec.Pairing,
        )
    }

    /** Sign in with a QR URL scanned from another signed-in device for the prompt's host. */
    fun signInWithQr(raw: String) {
        val host = resolveCurrentSignInHost() ?: run {
            _state.update { it.copy(signInOpen = true, signInError = SignInError.NoHost) }
            return
        }
        val link = parseQrLoginLink(raw) ?: run {
            _state.update { it.copy(signInOpen = true, signInError = SignInError.QrInvalid) }
            return
        }
        if (!host.matchesQrLoginLink(link)) {
            _state.update { it.copy(signInOpen = true, signInError = SignInError.QrHostMismatch) }
            return
        }
        connectTo(
            host = host,
            attemptAuthority = connectionAttemptAuthority(host.host, host.port, host.sshEnabled, host.sshPort),
            login = ConnectLoginSpec.Qr(link),
        )
    }

    /**
     * Create and connect a new direct connection from a scanned QR login URL.
     * @returns false when the QR text is not a valid Harness login URL and no attempt started.
     */
    fun connectQrLink(raw: String): Boolean {
        val link = parseQrLoginLink(raw) ?: run {
            _state.update { it.copy(signInOpen = false, signInError = SignInError.QrInvalid) }
            return false
        }
        viewModelScope.launch {
            val config = runCatching {
                hostsStore.addKnownPort(link.port)
                hostsStore.rememberHost(
                    name = hostLabel(link.host),
                    host = link.host,
                    port = link.port,
                    isLoopback = link.host == LOOPBACK || link.host == "localhost",
                    useTls = link.useTls,
                    sshEnabled = false,
                )
            }.getOrElse {
                _state.update { current -> current.copy(signInOpen = false, signInError = SignInError.QrFailed) }
                return@launch
            }
            connectTo(
                host = config,
                attemptAuthority = connectionAttemptAuthority(link.host, link.port, false, null),
                login = ConnectLoginSpec.Qr(link),
            )
        }
        return true
    }

    private fun resolveCurrentSignInHost(): HostConfig? = _state.value.let { current ->
        resolveSignInHost(
            signInHostId = current.signInHostId,
            remembered = current.remembered,
            activeHost = connectionManager.state.value.host,
            attempted = current.attempted,
        )
    }

    /** The QR credential is bound to the advertised Host authority; never send it to another one. */
    private fun qrLoginMatchesTarget(login: ConnectLoginSpec, authority: String, useTls: Boolean): Boolean {
        val link = (login as? ConnectLoginSpec.Qr)?.link ?: return true
        return link.useTls == useTls &&
            urlAuthority(link.host, link.port).equals(authority.trim(), ignoreCase = true)
    }

    private fun failQrTargetMismatch(attempted: String? = null) {
        localStage = ConnectStage.Idle
        _state.update {
            it.copy(
                stage = ConnectStage.Idle,
                failure = null,
                retrying = false,
                signingIn = false,
                signInOpen = false,
                signInError = SignInError.QrHostMismatch,
                attempted = attempted ?: it.attempted,
            )
        }
    }

    /** Cancel a pending pairing request and stop its connection attempt. */
    fun cancelPairingSignIn() {
        cancelPairing(keepDialogOpen = true)
    }

    private fun cancelPairing(keepDialogOpen: Boolean) {
        val session = activePairing
        val pairingActive = _state.value.pairingSignIn.phase == PairingSignInPhase.Requesting ||
            _state.value.pairingSignIn.phase == PairingSignInPhase.Waiting
        connectFence.next()
        activePairing = null
        pendingInteractiveLogin = null
        localStage = ConnectStage.Idle
        val hostId = session?.host?.id ?: _state.value.signInHostId
        _state.update {
            it.copy(
                stage = ConnectStage.Idle,
                failure = null,
                retrying = false,
                signingIn = false,
                signInOpen = keepDialogOpen,
                signInHostId = if (keepDialogOpen) hostId else null,
                signInError = null,
                pairingSignIn = PairingSignInUiState(),
            )
        }
        if (session != null) {
            connectionManager.disconnect()
            viewModelScope.launch {
                runCatching {
                    harnessSessions.pollPairing(
                        host = session.host,
                        baseUrl = session.baseUrl,
                        credential = session.credential,
                        cancel = true,
                    )
                }
            }
        } else if (pairingActive) {
            connectionManager.disconnect()
        }
    }

    /** Open or close the launch-token prompt. */
    fun setSignInOpen(open: Boolean) {
        if (!open) {
            val pairingActive = _state.value.pairingSignIn.phase == PairingSignInPhase.Requesting ||
                _state.value.pairingSignIn.phase == PairingSignInPhase.Waiting
            if (pairingActive) {
                cancelPairing(keepDialogOpen = false)
                return
            }
            _state.update {
                it.copy(
                    signInOpen = false,
                    signInHostId = null,
                    signInError = null,
                    pairingSignIn = PairingSignInUiState(),
                )
            }
            return
        }
        _state.update { current ->
            current.copy(
                signInOpen = true,
                signInHostId = current.signInHostId ?: current.remembered
                    .firstOrNull { it.authority == current.attempted }?.id,
                signInError = null,
            )
        }
    }

    /** Prompt for a replacement token before connecting the selected remembered host. */
    fun requestTokenUpdate(host: HostConfig) {
        tokenPairingJob?.cancel()
        tokenPairingJob = null
        pendingLaunchToken = null
        _state.update {
            it.copy(
                signInOpen = true,
                signInHostId = host.id,
                signInError = null,
                pairingSignIn = PairingSignInUiState(),
                failure = null,
                attempted = connectionAttemptAuthority(host.host, host.port, host.sshEnabled, host.sshPort),
                retrying = false,
            )
        }
    }

    init {
        viewModelScope.launch {
            connectionManager.state.collect { conn ->
                _state.update { current ->
                    val connected = conn.phase == ConnectionPhase.CONNECTED
                    val owned = localStage != null
                    current.copy(
                        stage = localStage ?: conn.stage,
                        failure = when {
                            connected -> null
                            owned -> current.failure
                            else -> conn.failure
                        },
                        authorizationPending = conn.authorizationPending,
                        tailscaleLoginUrl = conn.tailscaleLoginUrl,
                        // Whoever started the attempt owns this normally, but pairing connects
                        // through the manager directly — so a failure after pairing arrived with
                        // no address at all, and the message read "Something answered at , but…".
                        // Keep the SSH endpoint selected by a manual attempt; the manager only knows
                        // the Harness config authority, which would incorrectly replace SSH :36000 with :3080.
                        attempted = current.attempted ?: conn.host?.let { host ->
                            connectionAttemptAuthority(host.host, host.port, host.sshEnabled, host.sshPort)
                        },
                        retrying = !owned && !connected && conn.attempts > 0 && conn.phase != ConnectionPhase.DISCONNECTED,
                        // The Recent card's liveness dot used to be greyed by the failure callback
                        // that no longer exists; without this a dead entry keeps looking healthy.
                        recentStatus = current.attempted
                            ?.takeIf { !owned && conn.failure != null }
                            ?.let { current.recentStatus + (it to HostProbe.Unreachable) }
                            ?: current.recentStatus,
                    )
                }
                if (shouldPollTailscaleLogin(
                        loginUrl = conn.tailscaleLoginUrl,
                        authorizationPending = conn.authorizationPending != null,
                        pollActive = tailscaleLoginJob?.isActive == true,
                    )) {
                    startTailscaleLoginPolling()
                }
                else if (
                    conn.phase == ConnectionPhase.CONNECTED || conn.failure != null ||
                    (conn.phase == ConnectionPhase.DISCONNECTED && conn.authorizationPending == null)
                ) {
                    tailscaleLoginJob?.cancel()
                    tailscaleLoginJob = null
                }
                val token = pendingLaunchToken
                val host = conn.host
                if (conn.failure is ConnectFailure.Unauthenticated && host != null &&
                    shouldPairLaunchToken(hasSession = false, token = token) &&
                    tokenPairingJob?.isActive != true) {
                    pairLaunchToken(host, token!!)
                }
            }
        }
        viewModelScope.launch {
            connectionManager.sessionTokenStale.collect { stale ->
                _state.update { it.copy(sessionTokenStale = stale) }
            }
        }
    }

    init {
        viewModelScope.launch {
            val settings = hostsStore.settingsOnce()
            _state.update {
                it.copy(
                    autoConnectLast = settings.autoConnectLast,
                    autoConnectLan = settings.autoConnectLan,
                )
            }
            hostsStore.hosts.collect { hosts ->
                _state.update { it.copy(remembered = hosts) }
            }
        }
        // Restore only the explicitly active host. Other remembered hosts stay dormant until the
        // user selects them; a saved host list alone must never cause an unsolicited connection.
        viewModelScope.launch { restoreActiveConnection() }
    }

    /**
     * Probe every remembered host once, concurrently.
     *
     * Without this a Recent row can only offer a Connect button that may or may not do anything;
     * one `host.describe` per entry is what turns the list into something you can read before
     * tapping. Results are folded back into storage so the metadata survives the harness going away.
     */
    private suspend fun probeRemembered() {
        val hosts = hostsStore.hosts.first()
        if (hosts.isEmpty()) return
        // Do not probe every saved endpoint on launch. The list is a selector, not a dashboard of
        // liveness; inactive rows must remain idle until selected.
        val activeId = connectionManager.state.value.host?.id
        val targets = hosts.filter { it.id == activeId }
        if (targets.isEmpty()) return
        _state.update { current ->
            current.copy(recentStatus = targets.associate { it.authority to HostProbe.Probing })
        }
        supervisorScope {
            targets.map { host ->
                async {
                    // A private transport has to be started as a whole; probing its DSH port on the
                    // device's ordinary routes would only manufacture an "unreachable" result.
                    if (host.sshEnabled || host.meshTransport != null) {
                        _state.update { current ->
                            current.copy(recentStatus = current.recentStatus - host.authority)
                        }
                        return@async
                    }
                    val outcome = runCatching {
                        // A remembered host is named, not swept — worth waiting for.
                        discoveryEngine.probeOutcome(host.host, host.port, ProbeTimeouts.Manual, config = host)
                    }.getOrNull()
                    _state.update { current ->
                        current.copy(recentStatus = current.recentStatus + (host.authority to hostProbeFromOutcome(outcome)))
                    }
                    (outcome as? ProbeOutcome.Reachable)?.description?.let { description ->
                        hostsStore.cacheDescription(host.host, host.port, description)
                    }
                }
            }.awaitAll()
        }
    }

    /** Re-run the liveness pass, e.g. after the user comes back to the screen. */
    fun refreshRecent() {
        viewModelScope.launch { probeRemembered() }
    }

    /**
     * Reconnect only the host explicitly marked active by the last successful connection,
     * and only while the user has automatic reconnection enabled.
     */
    private suspend fun restoreActiveConnection() {
        if (!hostsStore.settingsOnce().autoConnectLast) return
        val activeId = hostsStore.activeConnectionId() ?: return
        val host = hostsStore.hosts.first().firstOrNull { it.id == activeId } ?: run {
            hostsStore.setActiveConnectionId(null)
            return
        }
        connectTo(host.copy(launchToken = host.launchToken.takeIf { it.isNotBlank() } ?: ""))
    }

    /** Legacy/manual auto-discovery path retained for explicit callers and settings behavior. */
    private suspend fun autoConnect() {
        val settings = hostsStore.settingsOnce()
        if (settings.autoConnectLast) {
            // Hosts are ordered by the timestamp of their last *successful* connection. The
            // editable draft may describe a connection the user is preparing, but must not change
            // the automatic default: restarting preserves the actual last ZeroTier/Tailscale path.
            val last = hostsStore.hosts.first().firstOrNull()
            if (last != null) {
                // Startup restoration has exactly one candidate: the active/most recently used host.
                // Do not fall through to another saved host when this one is offline.
                if (last.sshEnabled) {
                    if (shouldSkipLegacySshRestore(last.meshTransport?.storedValue)) return
                    // One migration path for releases that kept this field in the global editable
                    // draft: adopt it only when that draft describes this exact connection. New
                    // tokens are always stored on HostConfig, never shared across hosts.
                    val draft = hostsStore.connectionDraft.first()
                    val legacyToken = draft.launchToken.trim().takeIf {
                        it.isNotEmpty() && draft.host.trim() == last.host &&
                            draft.port.trim().toIntOrNull() == last.port &&
                            draft.meshTransport == (last.meshTransport?.storedValue ?: "direct")
                    }
                    val token = last.launchToken.trim().takeIf { it.isNotEmpty() } ?: legacyToken
                    if (legacyToken != null && last.launchToken.isBlank()) {
                        hostsStore.saveLaunchToken(last.id, legacyToken)
                    }
                    connectTo(if (token == null) last else last.copy(launchToken = token))
                    return
                }
                val outcome = discoveryEngine.probeOutcome(last.host, last.port, ProbeTimeouts.Manual, config = last)
                if (outcome is ProbeOutcome.Reachable) connectTo(last)
                return
            }
        }
        // 2. LAN discovery.
        if (settings.autoConnectLan) {
            val first = firstReachableOnLan(settings.knownPorts)
            if (first != null) {
                val config = hostsStore.rememberHost(
                    name = hostLabel(first.host),
                    host = first.host,
                    port = first.port,
                    isLoopback = false,
                    description = first.description,
                    sshEnabled = false,
                )
                connectTo(config)
                return
            }
        }
    }

    /**
     * Sweep only until something answers, then stop.
     *
     * Auto-connect has no use for the rest of the subnet, so finishing the sweep before making the
     * first attempt is latency nobody asked for. A trust-fenced host does not count — auto-connect
     * cannot do anything with one, and stopping on it would hide a usable harness further along.
     */
    private suspend fun firstReachableOnLan(ports: List<Int>): DiscoveredHost? = coroutineScope {
        val hit = CompletableDeferred<DiscoveredHost?>()
        val sweep = launch {
            val all = discoveryEngine.scan(ports, onFound = { found ->
                if (found.trusted) hit.complete(found)
            })
            hit.complete(all.firstOrNull { it.trusted })
        }
        val result = hit.await()
        sweep.cancel()
        result
    }

    /**
     * Sweep the subnet, showing hosts as they are confirmed.
     *
     * Results stream rather than landing in one batch at the end: the harness someone is looking
     * for is usually found in the first fraction of the sweep, and making them watch the remaining
     * two hundred addresses finish before it appears is the difference between "fast" and "fast on
     * paper". [discovered] is therefore cleared at the start and appended to, not replaced.
     */
    fun scan() {
        if (scanJob?.isActive == true) return
        _state.update {
            it.copy(scanning = true, scanProgress = null, failure = null, discovered = emptyList())
        }
        scanJob = viewModelScope.launch {
            try {
                val settings = hostsStore.settingsOnce()
                discoveryEngine.scan(
                    ports = settings.knownPorts,
                    onProgress = { probed, total ->
                        _state.update { it.copy(scanProgress = ScanProgress(probed, total)) }
                    },
                    onFound = { found ->
                        _state.update { state ->
                            if (state.discovered.any { it.authority == found.authority }) state
                            else state.copy(discovered = state.discovered + found)
                        }
                    },
                )
            } finally {
                // Also the cancel path: a sweep the user stopped keeps whatever it already found.
                _state.update { it.copy(scanning = false, scanProgress = null) }
            }
        }
    }

    /** Stop a sweep in flight, keeping anything it has already turned up. */
    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
    }

    fun connectManual(
        name: String,
        host: String,
        port: String,
        httpsEnabled: Boolean,
        sshEnabled: Boolean,
        sshPort: String,
        sshUsername: String,
        sshAuthentication: SshAuthentication,
        sshPassword: String,
        sshPrivateKey: String,
        sshPrivateKeyPassphrase: String,
        sshDshHost: String,
        launchToken: String,
        login: ConnectLoginSpec = ConnectLoginSpec.Token,
    ) {
        // The field takes what people actually have — a pasted URL as readily as a bare address.
        // A port named inside it was typed as part of this address, so it outranks the port field,
        // which may still hold the default from a different harness.
        val input = parseHostInput(host)
        val portInt = input?.port ?: port.trim().toIntOrNull()
        if (input == null || portInt == null || portInt !in 1..65535) {
            fail(ConnectFailure.InvalidInput, attempted = null)
            return
        }
        // An explicit scheme decides; otherwise the form's HTTPS switch does.
        val useTls = resolveUseTls(input.useTls, httpsEnabled)
        val sshPortInt = sshPort.trim().toIntOrNull()
        if (sshEnabled && (
                sshPortInt !in 1..65535 || sshUsername.isBlank() ||
                    sshDshHost.isBlank() ||
                    (sshAuthentication == SshAuthentication.PASSWORD && sshPassword.isEmpty()) ||
                    (sshAuthentication == SshAuthentication.PRIVATE_KEY && sshPrivateKey.isBlank())
                )) {
            fail(ConnectFailure.InvalidInput, attempted = null)
            return
        }
        val authority = connectionAttemptAuthority(input.host, portInt, sshEnabled, sshPortInt)
        val qrAuthority = if (sshEnabled) {
            urlAuthority(sshDshHost.trim(), portInt)
        } else {
            urlAuthority(input.host, portInt)
        }
        if (!qrLoginMatchesTarget(login, qrAuthority, useTls)) {
            failQrTargetMismatch(authority)
            return
        }
        val isLoopback = input.host == LOOPBACK || input.host == "localhost"

        localStage = ConnectStage.Validating
        _state.update { it.copy(stage = ConnectStage.Validating, failure = null, attempted = authority) }

        viewModelScope.launch {
            if (sshEnabled) {
                val config = hostsStore.rememberHost(
                    name = name,
                    host = input.host,
                    port = portInt,
                    isLoopback = isLoopback,
                    useTls = useTls,
                    sshEnabled = true,
                    sshPort = sshPortInt!!,
                    sshUsername = sshUsername.trim(),
                    sshAuthentication = sshAuthentication,
                    sshDshHost = sshDshHost.trim(),
                )
                sshSecrets.put(
                    config.id,
                    SshCredentials(
                        password = sshPassword.takeIf { sshAuthentication == SshAuthentication.PASSWORD },
                        privateKey = sshPrivateKey.takeIf { sshAuthentication == SshAuthentication.PRIVATE_KEY },
                        privateKeyPassphrase = sshPrivateKeyPassphrase.takeIf { it.isNotEmpty() },
                    ),
                )
                connectTo(
                    config,
                    launchToken,
                    attemptAuthority = connectionAttemptAuthority(input.host, portInt, true, sshPortInt),
                    login = login,
                )
                return@launch
            }
            localStage = ConnectStage.Reaching
            _state.update { it.copy(stage = ConnectStage.Reaching) }
            val outcome = discoveryEngine.probeOutcome(
                host = input.host,
                port = portInt,
                timeouts = ProbeTimeouts.Manual,
                preflight = true,
                useTls = useTls,
            )
            val explicitLogin = login != ConnectLoginSpec.Token
            if (outcome !is ProbeOutcome.Reachable &&
                !(outcome is ProbeOutcome.Unauthenticated && (launchToken.isNotBlank() || explicitLogin))) {
                fail(ConnectFailure.from(outcome), authority)
                return@launch
            }
            hostsStore.addKnownPort(portInt)
            val config = hostsStore.rememberHost(
                name = name,
                host = input.host,
                port = portInt,
                isLoopback = isLoopback,
                useTls = useTls,
                description = (outcome as? ProbeOutcome.Reachable)?.description,
                sshEnabled = false,
            )
            if (outcome is ProbeOutcome.Unauthenticated && !explicitLogin) pairLaunchToken(config, launchToken)
            else connectTo(
                config,
                launchToken,
                attemptAuthority = authority,
                login = login,
            )
        }
    }

    /** Save a private-network target and start its embedded userspace relay. */
    fun connectMesh(
        name: String,
        host: String,
        port: String,
        httpsEnabled: Boolean,
        transport: MeshTransport,
        networkId: String = "",
        hostname: String = "",
        sshEnabled: Boolean,
        sshPort: String,
        sshUsername: String,
        sshAuthentication: SshAuthentication,
        sshPassword: String,
        sshPrivateKey: String,
        sshPrivateKeyPassphrase: String,
        sshDshHost: String,
        zeroTierPlanetId: String?,
        zeroTierPlanetBase64: String = "",
        launchToken: String,
        login: ConnectLoginSpec = ConnectLoginSpec.Token,
    ) {
        val input = parseHostInput(host)
        val portInt = input?.port ?: port.trim().toIntOrNull()
        val sshPortInt = sshPort.trim().toIntOrNull()
        if (input == null || portInt == null || portInt !in 1..65535 ||
            (transport == MeshTransport.ZERO_TIER && !networkId.trim().matches(Regex("[0-9a-fA-F]{16}"))) ||
            (sshEnabled && (sshPortInt !in 1..65535 || sshUsername.isBlank() || sshDshHost.isBlank() ||
                (sshAuthentication == SshAuthentication.PASSWORD && sshPassword.isEmpty()) ||
                (sshAuthentication == SshAuthentication.PRIVATE_KEY && sshPrivateKey.isBlank())))) {
            fail(ConnectFailure.InvalidInput, attempted = null)
            return
        }
        val authority = connectionAttemptAuthority(input.host, portInt, sshEnabled, sshPortInt)
        val useTls = resolveUseTls(input.useTls, httpsEnabled)
        val qrAuthority = if (sshEnabled) {
            urlAuthority(sshDshHost.trim().ifEmpty { "127.0.0.1" }, portInt)
        } else {
            urlAuthority(input.host, portInt)
        }
        if (!qrLoginMatchesTarget(login, qrAuthority, useTls)) {
            failQrTargetMismatch(authority)
            return
        }
        Log.d("ConnectViewModel", "Starting mesh connection to $authority transport=${transport.storedValue} ssh=$sshEnabled")
        localStage = ConnectStage.Reaching
        _state.update { it.copy(stage = ConnectStage.Reaching, failure = null, attempted = authority) }
        viewModelScope.launch {
            val config = hostsStore.rememberHost(
                name = name,
                host = input.host,
                port = portInt,
                isLoopback = false,
                useTls = useTls,
                meshTransport = transport,
                zeroTierNetworkId = networkId.trim().lowercase().takeIf { transport == MeshTransport.ZERO_TIER },
                zeroTierPlanetId = zeroTierPlanetId?.takeIf { transport == MeshTransport.ZERO_TIER },
                zeroTierPlanetBase64 = zeroTierPlanetBase64
                    .filterNot(Char::isWhitespace)
                    .takeIf { transport == MeshTransport.ZERO_TIER && it.isNotBlank() },
                tailscaleHostname = hostname.trim().takeIf { transport == MeshTransport.TAILSCALE && it.isNotEmpty() },
                sshEnabled = sshEnabled,
                sshPort = sshPortInt ?: 22,
                sshUsername = sshUsername.trim().takeIf { sshEnabled },
                sshAuthentication = sshAuthentication,
                sshDshHost = sshDshHost.trim().ifEmpty { "127.0.0.1" },
            )
            hostsStore.saveLaunchToken(config.id, launchToken.trim())
            if (sshEnabled) sshSecrets.put(
                config.id,
                SshCredentials(
                    password = sshPassword.takeIf { sshAuthentication == SshAuthentication.PASSWORD },
                    privateKey = sshPrivateKey.takeIf { sshAuthentication == SshAuthentication.PRIVATE_KEY },
                    privateKeyPassphrase = sshPrivateKeyPassphrase.takeIf { it.isNotEmpty() },
                ),
            )
            connectTo(
                config,
                launchToken,
                attemptAuthority = connectionAttemptAuthority(input.host, portInt, sshEnabled, sshPortInt),
                login = login,
            )
        }
    }

    suspend fun importZeroTierPlanet(uri: Uri): Result<String> = runCatching {
        zeroTierPlanets.import(uri)
    }

    suspend fun importZeroTierPlanetBase64(encoded: String): Result<String> = runCatching {
        zeroTierPlanets.importBase64(encoded)
    }

    fun savedSshCredentials(hostId: String): SshCredentials? = sshSecrets.get(hostId)

    /** Persist the form without starting or replacing the live connection. */
    fun saveConnection(
        existing: HostConfig?,
        name: String,
        host: String,
        port: String,
        httpsEnabled: Boolean,
        transport: MeshTransport?,
        networkId: String,
        planetId: String?,
        planetBase64: String,
        tailscaleHostname: String,
        sshEnabled: Boolean,
        sshPort: String,
        sshUsername: String,
        sshAuthentication: SshAuthentication,
        sshPassword: String,
        sshPrivateKey: String,
        sshPrivateKeyPassphrase: String,
        sshDshHost: String,
        launchToken: String,
        onSaved: () -> Unit = {},
        onFailed: (Throwable) -> Unit = {},
    ) {
        val connectionState = connectionManager.state.value
        val connectionPhase = connectionState.phase
        if (existing != null && connectionState.host?.id == existing.id && connectionPhase == ConnectionPhase.RECONNECTING) {
            onFailed(IllegalStateException("Cannot edit while this connection is reconnecting"))
            return
        }
        viewModelScope.launch {
            runCatching {
                val input = parseHostInput(host) ?: error("invalid host address")
                val portInt = input.port ?: port.trim().toIntOrNull() ?: error("invalid port")
                if (portInt !in 1..65535) error("port must be between 1 and 65535")
                val importedPlanetId = if (transport == MeshTransport.ZERO_TIER && planetBase64.isNotBlank()) {
                    zeroTierPlanets.importBase64(planetBase64).also { }
                } else planetId
                val config = HostConfig(
                id = existing?.id ?: UUID.randomUUID().toString(),
                name = name.trim().ifEmpty { input.host },
                host = input.host,
                port = portInt,
                isLoopback = input.host == LOOPBACK || input.host == "localhost",
                useTls = resolveUseTls(input.useTls, httpsEnabled),
                lastConnectedAt = existing?.lastConnectedAt ?: 0L,
                lastHome = existing?.lastHome,
                meshTransport = transport,
                zeroTierNetworkId = networkId.trim().lowercase().takeIf { transport == MeshTransport.ZERO_TIER },
                zeroTierPlanetId = importedPlanetId?.takeIf { transport == MeshTransport.ZERO_TIER },
                zeroTierPlanetBase64 = planetBase64.filterNot(Char::isWhitespace).takeIf { transport == MeshTransport.ZERO_TIER && it.isNotBlank() },
                tailscaleHostname = tailscaleHostname.trim().takeIf { transport == MeshTransport.TAILSCALE && it.isNotBlank() },
                sshEnabled = sshEnabled,
                sshPort = sshPort.trim().toIntOrNull() ?: 22,
                sshUsername = sshUsername.trim().takeIf { sshEnabled && it.isNotBlank() },
                sshAuthentication = sshAuthentication,
                sshDshHost = sshDshHost.trim().ifEmpty { "127.0.0.1" },
                launchToken = launchToken.trim(),
            )
            hostsStore.upsertHost(config)
            if (sshEnabled) {
                sshSecrets.put(config.id, SshCredentials(
                    password = sshPassword.takeIf { sshAuthentication == SshAuthentication.PASSWORD && it.isNotEmpty() },
                    privateKey = sshPrivateKey.takeIf { sshAuthentication == SshAuthentication.PRIVATE_KEY && it.isNotEmpty() },
                    privateKeyPassphrase = sshPrivateKeyPassphrase.takeIf { it.isNotEmpty() },
                ))
            } else {
                sshSecrets.remove(config.id)
            }
                onSaved()
            }.onFailure(onFailed)
        }
    }

    /** Stop a connect attempt that the loop would otherwise keep retrying every few seconds. */
    fun cancelConnect() {
        // Journaled because a disconnect can only be explained from the outside when the journal
        // says which surface asked for it: the manager's own trace cannot tell them apart.
        ConnectionTrace.record("ui-action", "action=cancelConnect")
        // Keep ownership: the manager resets its own state on disconnect, but claiming Idle here
        // means the screen is never briefly re-driven by a trailing emission.
        localStage = ConnectStage.Idle
        connectionManager.disconnect()
        _state.update { it.copy(stage = ConnectStage.Idle, failure = null, retrying = false) }
    }

    fun resumeTailscaleLogin() {
        startTailscaleLoginPolling()
    }

    fun cancelTailscaleLogin() {
        tailscaleLoginJob?.cancel()
        tailscaleLoginJob = null
        cancelConnect()
    }

    private fun startTailscaleLoginPolling() {
        // Tailscale's native watcher is event-driven: login completion is observed by the retained
        // tsnet IPN bus and resumeAuthorization performs one serialized retry. Do not poll the same
        // identity from the UI every ten seconds, which races relay replacement and obscures the
        // authoritative completion event.
        if (tailscaleLoginJob?.isActive == true) return
        tailscaleLoginJob = viewModelScope.launch {
            connectionManager.resumeAuthorization()
        }.also { job ->
            job.invokeOnCompletion { tailscaleLoginJob = null }
        }
    }

    /**
     * End the attempt with a reason, and mark the attempted host unreachable if there was one.
     *
     * Holds [localStage] at Idle rather than releasing it: this outcome was decided here, and a
     * manager emission from an earlier attempt must not replace it or revive `connecting`.
     */
    private fun fail(failure: ConnectFailure, attempted: String?) {
        localStage = ConnectStage.Idle
        _state.update {
            it.copy(
                stage = ConnectStage.Idle,
                failure = failure,
                attempted = attempted ?: it.attempted,
                retrying = false,
                recentStatus = attempted?.let { key -> it.recentStatus + (key to HostProbe.Unreachable) }
                    ?: it.recentStatus,
            )
        }
    }

    /**
     * Connect to a remembered host, and say so when it does not work.
     *
     * Progress and failure now arrive on the manager's own state flow, which the collector in
     * `init` folds in — so a tap on a dead Recent entry reports the same diagnosis as a manual
     * attempt instead of looking like an inert button.
     */
    fun selectHost(host: HostConfig) {
        viewModelScope.launch { hostsStore.setActiveConnectionId(host.id) }
        connectTo(host)
    }

    /** Clear a stale auto-restore marker without disturbing remembered profiles. */
    fun clearActiveConnection() {
        viewModelScope.launch { hostsStore.setActiveConnectionId(null) }
    }

    fun connectTo(
        host: HostConfig,
        launchToken: String? = null,
        attemptAuthority: String? = null,
        login: ConnectLoginSpec = ConnectLoginSpec.Token,
    ) {
        ConnectionTrace.record(
            "ui-action",
            "action=connectTo explicit=${launchToken != null} login=${login::class.simpleName}",
        )
        val requestId = connectFence.next()
        val interactive: PendingInteractiveLogin? = when (login) {
            is ConnectLoginSpec.Qr -> PendingInteractiveLogin.Qr(login.link)
            ConnectLoginSpec.Pairing -> PendingInteractiveLogin.Pairing
            ConnectLoginSpec.Token -> null
        }
        val token = if (interactive == null) {
            launchToken?.trim()?.takeIf { it.isNotEmpty() }
                ?: host.launchToken.trim().takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val displayAttempt = attemptAuthority ?: connectionAttemptAuthority(
            host.host,
            host.port,
            host.sshEnabled,
            host.sshPort,
        )
        // Token ownership follows the latest host selection. Retaining the previous host's token
        // during a rapid switch can pair it against the replacement host and corrupt its session.
        activePairing?.let { previous ->
            activePairing = null
            viewModelScope.launch {
                runCatching {
                    harnessSessions.pollPairing(
                        host = previous.host,
                        baseUrl = previous.baseUrl,
                        credential = previous.credential,
                        cancel = true,
                    )
                }
            }
        }
        if (login is ConnectLoginSpec.Qr && !host.matchesQrLoginLink(login.link)) {
            pendingInteractiveLogin = null
            failQrTargetMismatch(displayAttempt)
            return
        }
        pendingInteractiveLogin = interactive
        pendingLaunchToken = token
        tokenPairingJob?.cancel()
        tokenPairingJob = null
        localStage = null
        _state.update {
            it.copy(
                stage = ConnectStage.OpeningStreams,
                failure = null,
                authorizationPending = null,
                tailscaleLoginUrl = null,
                signInOpen = false,
                signInHostId = null,
                signInError = null,
                signingIn = false,
                pairingSignIn = PairingSignInUiState(),
                attempted = displayAttempt,
                retrying = false,
            )
        }
        viewModelScope.launch {
            connectionManager.connect(host, afterTransportReady = { baseUrl ->
                if (!connectFence.accepts(requestId)) return@connect
                val interactiveLogin = pendingInteractiveLogin
                if (interactiveLogin != null) {
                    val result = when (interactiveLogin) {
                        PendingInteractiveLogin.Pairing -> performPairingLogin(host, baseUrl, requestId)
                        is PendingInteractiveLogin.Qr -> performQrLogin(host, baseUrl, interactiveLogin.link.token, requestId)
                    }
                    if (!connectFence.accepts(requestId) || result == InteractiveLoginResult.Stale) return@connect
                    pendingInteractiveLogin = null
                    if (result == InteractiveLoginResult.Failed) {
                        throw ConnectionSignInAbortedException("Interactive sign-in did not complete")
                    }
                    _state.update {
                        it.copy(
                            signingIn = false,
                            signInOpen = false,
                            signInHostId = null,
                            signInError = null,
                            pairingSignIn = PairingSignInUiState(),
                        )
                    }
                    return@connect
                }
                // Keep the token pending until the exchange is granted. The transport startup can
                // fail before this callback runs (or be cancelled by a lifecycle recovery), and
                // clearing it early otherwise turns the next 401 into an unrecoverable retry loop.
                val tokenCandidate = pendingLaunchToken
                if (!shouldPairLaunchToken(
                        hasSession = harnessSessions.hasSession(host),
                        token = tokenCandidate,
                        explicitlySubmitted = launchToken != null,
                    )) {
                    // A remembered host already has a valid browser session. Switching back to it
                    // must not exchange the stale launch token again or surface a false token prompt.
                    pendingLaunchToken = null
                    Log.d("ConnectViewModel", "Transport ready; reusing persisted DSH browser session")
                    return@connect
                }
                val tokenToPair = tokenCandidate ?: run {
                    Log.w("ConnectViewModel", "Transport ready without a pending launch token")
                    return@connect
                }
                Log.d("ConnectViewModel", "Transport ready; pairing DSH launch token through relay")
                _state.update { it.copy(signingIn = true, signInError = null) }
                when (val exchange = harnessSessions.pair(host, baseUrl, tokenToPair, host.harnessAuthority)) {
                    is SessionExchange.Granted -> {
                        Log.d("ConnectViewModel", "DSH launch token pairing granted")
                        if (!connectFence.accepts(requestId)) return@connect
                        pendingLaunchToken = null
                        _state.update { it.copy(signingIn = false) }
                    }
                    is SessionExchange.Refused -> {
                        Log.w("ConnectViewModel", "DSH launch token pairing refused status=${exchange.status}")
                        if (!connectFence.accepts(requestId)) return@connect
                        pendingLaunchToken = null
                        _state.update {
                            it.copy(signingIn = false, signInOpen = true, signInError = SignInError.Refused)
                        }
                        throw IllegalArgumentException("Harness launch token was refused")
                    }
                    is SessionExchange.Unreachable -> {
                        Log.w("ConnectViewModel", "DSH launch token pairing unreachable kind=${exchange.kind}")
                        if (!connectFence.accepts(requestId)) return@connect
                        _state.update {
                            it.copy(signingIn = false, signInOpen = true, signInError = SignInError.Unreachable)
                        }
                        throw IllegalArgumentException("Harness could not be reached for token pairing")
                    }
                }
            })
        }
    }

    private enum class InteractiveLoginResult { Success, Failed, Stale }

    private suspend fun performQrLogin(
        host: HostConfig,
        baseUrl: String,
        token: String,
        requestId: Long,
    ): InteractiveLoginResult {
        if (!connectFence.accepts(requestId)) return InteractiveLoginResult.Stale
        _state.update {
            it.copy(
                signingIn = true,
                signInOpen = false,
                signInError = null,
                pairingSignIn = PairingSignInUiState(),
            )
        }
        val outcome = try {
            harnessSessions.exchangeQr(host, baseUrl, token)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            RemoteCookieGrant.Unreachable(dev.dsh.mobile.mesh.core.wire.TransportFailure.OTHER, null)
        }
        if (!connectFence.accepts(requestId)) return InteractiveLoginResult.Stale
        return when (outcome) {
            is RemoteCookieGrant.Granted -> InteractiveLoginResult.Success
            is RemoteCookieGrant.Unreachable -> {
                failInteractiveLogin(host, pairing = PairingSignInUiState(), error = SignInError.Unreachable)
                InteractiveLoginResult.Failed
            }
            is RemoteCookieGrant.Refused -> {
                val error = when (outcome.status) {
                    400 -> SignInError.QrInvalid
                    403 -> SignInError.QrForbidden
                    410 -> SignInError.QrExpired
                    503 -> SignInError.QrUnavailable
                    else -> SignInError.QrFailed
                }
                failInteractiveLogin(host, pairing = PairingSignInUiState(), error = error)
                InteractiveLoginResult.Failed
            }
        }
    }

    private suspend fun performPairingLogin(
        host: HostConfig,
        baseUrl: String,
        requestId: Long,
    ): InteractiveLoginResult {
        if (!connectFence.accepts(requestId)) return InteractiveLoginResult.Stale
        _state.update {
            it.copy(
                signingIn = true,
                signInOpen = true,
                signInHostId = host.id,
                signInError = null,
                pairingSignIn = PairingSignInUiState(phase = PairingSignInPhase.Requesting),
            )
        }
        val credential = HarnessRemoteLogin.newPairingCredential()
        val created = try {
            harnessSessions.createPairing(host, baseUrl, credential)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PairingCreateOutcome.Unreachable(dev.dsh.mobile.mesh.core.wire.TransportFailure.OTHER, null)
        }
        if (!connectFence.accepts(requestId)) return InteractiveLoginResult.Stale
        val ticket = when (created) {
            is PairingCreateOutcome.Created -> created.ticket
            is PairingCreateOutcome.Refused -> {
                val error = when (created.status) {
                    429 -> SignInError.PairingBusy
                    503 -> SignInError.PairingUnavailable
                    else -> SignInError.PairingRefused
                }
                failInteractiveLogin(host, PairingSignInUiState(phase = PairingSignInPhase.Failed, error = error), null)
                return InteractiveLoginResult.Failed
            }
            is PairingCreateOutcome.Unreachable -> {
                failInteractiveLogin(
                    host,
                    PairingSignInUiState(phase = PairingSignInPhase.Failed, error = SignInError.Unreachable),
                    null,
                )
                return InteractiveLoginResult.Failed
            }
        }
        val pollMs = ticket.pollIntervalMs.coerceAtLeast(100L)
        val expiresAt = SystemClock.elapsedRealtime() + ticket.expiresInMs
        val session = ActivePairingLogin(
            host = host,
            baseUrl = baseUrl,
            credential = credential,
            code = ticket.code,
            pollIntervalMs = pollMs,
            expiresAtElapsedMs = expiresAt,
        )
        activePairing = session
        _state.update {
            it.copy(
                pairingSignIn = PairingSignInUiState(
                    phase = PairingSignInPhase.Waiting,
                    code = ticket.code,
                    remainingSeconds = ((ticket.expiresInMs + 999L) / 1000L).toInt(),
                ),
            )
        }
        var failures = 0
        var nextPollAt = SystemClock.elapsedRealtime() + pollMs
        while (true) {
            if (!connectFence.accepts(requestId)) {
                if (activePairing === session) activePairing = null
                return InteractiveLoginResult.Stale
            }
            val now = SystemClock.elapsedRealtime()
            val remainingMs = expiresAt - now
            val seconds = if (remainingMs <= 0L) 0 else ((remainingMs + 999L) / 1000L).toInt()
            _state.update { current ->
                if (activePairing === session && current.pairingSignIn.phase == PairingSignInPhase.Waiting &&
                    current.pairingSignIn.remainingSeconds != seconds
                ) {
                    current.copy(pairingSignIn = current.pairingSignIn.copy(remainingSeconds = seconds))
                } else {
                    current
                }
            }
            if (remainingMs <= 0L) {
                if (activePairing === session) activePairing = null
                cancelPairingInBackground(session)
                failInteractiveLogin(host, PairingSignInUiState(phase = PairingSignInPhase.Expired), null)
                return InteractiveLoginResult.Failed
            }
            if (now >= nextPollAt) {
                val outcome = try {
                    harnessSessions.pollPairing(host, baseUrl, credential)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    PairingPollOutcome.Unreachable(dev.dsh.mobile.mesh.core.wire.TransportFailure.OTHER, null)
                }
                if (!connectFence.accepts(requestId)) {
                    if (activePairing === session) activePairing = null
                    return InteractiveLoginResult.Stale
                }
                when (outcome) {
                    PairingPollOutcome.Pending -> {
                        failures = 0
                        nextPollAt = now + pollMs
                    }
                    PairingPollOutcome.SlowDown -> {
                        failures = 0
                        nextPollAt = now + pollMs
                    }
                    is PairingPollOutcome.Completed -> {
                        if (activePairing === session) activePairing = null
                        return InteractiveLoginResult.Success
                    }
                    PairingPollOutcome.Denied -> {
                        activePairing = null
                        failInteractiveLogin(host, PairingSignInUiState(phase = PairingSignInPhase.Denied), null)
                        return InteractiveLoginResult.Failed
                    }
                    PairingPollOutcome.Cancelled -> {
                        activePairing = null
                        failInteractiveLogin(host, PairingSignInUiState(phase = PairingSignInPhase.Cancelled), null)
                        return InteractiveLoginResult.Failed
                    }
                    PairingPollOutcome.Expired -> {
                        activePairing = null
                        failInteractiveLogin(host, PairingSignInUiState(phase = PairingSignInPhase.Expired), null)
                        return InteractiveLoginResult.Failed
                    }
                    PairingPollOutcome.Unavailable -> {
                        if (failures >= MAX_PAIRING_POLL_RETRIES) {
                            activePairing = null
                            cancelPairingInBackground(session)
                            failInteractiveLogin(
                                host,
                                PairingSignInUiState(
                                    phase = PairingSignInPhase.Failed,
                                    error = SignInError.PairingUnavailable,
                                ),
                                null,
                            )
                            return InteractiveLoginResult.Failed
                        }
                        failures++
                        nextPollAt = now + minOf(10_000L, pollMs * (1L shl failures.coerceAtMost(4)))
                    }
                    is PairingPollOutcome.Refused -> {
                        if (outcome.status == 429) {
                            nextPollAt = now + pollMs
                        } else {
                            activePairing = null
                            cancelPairingInBackground(session)
                            val error = if (outcome.status == 400 || outcome.status == 403) {
                                SignInError.PairingRefused
                            } else {
                                SignInError.PairingUnavailable
                            }
                            failInteractiveLogin(
                                host,
                                PairingSignInUiState(phase = PairingSignInPhase.Failed, error = error),
                                null,
                            )
                            return InteractiveLoginResult.Failed
                        }
                    }
                    is PairingPollOutcome.Unreachable -> {
                        if (failures >= MAX_PAIRING_POLL_RETRIES) {
                            activePairing = null
                            cancelPairingInBackground(session)
                            failInteractiveLogin(
                                host,
                                PairingSignInUiState(
                                    phase = PairingSignInPhase.Failed,
                                    error = SignInError.Unreachable,
                                ),
                                null,
                            )
                            return InteractiveLoginResult.Failed
                        }
                        failures++
                        nextPollAt = now + minOf(10_000L, pollMs * (1L shl failures.coerceAtMost(4)))
                    }
                }
            }
            delay(minOf(250L, remainingMs.coerceAtLeast(1L)))
        }
    }

    private fun failInteractiveLogin(host: HostConfig, pairing: PairingSignInUiState, error: SignInError?) {
        localStage = ConnectStage.Idle
        _state.update {
            it.copy(
                stage = ConnectStage.Idle,
                failure = null,
                retrying = false,
                signingIn = false,
                signInOpen = true,
                signInHostId = host.id,
                signInError = error,
                pairingSignIn = pairing,
            )
        }
    }

    private fun cancelPairingInBackground(session: ActivePairingLogin) {
        viewModelScope.launch {
            runCatching {
                harnessSessions.pollPairing(
                    host = session.host,
                    baseUrl = session.baseUrl,
                    credential = session.credential,
                    cancel = true,
                )
            }
        }
    }

    private fun pairLaunchToken(host: HostConfig, token: String) {
        tokenPairingJob = viewModelScope.launch {
            hostsStore.saveLaunchToken(host.id, token)
            _state.update { it.copy(signingIn = true, signInError = null) }
            when (val outcome = harnessSessions.pair(
                host, connectionManager.pairingBaseUrl(host), token, host.harnessAuthority,
            )) {
                is SessionExchange.Granted -> {
                    pendingLaunchToken = null
                    _state.update { it.copy(signingIn = false) }
                    connectTo(host.copy(launchToken = token))
                }
                is SessionExchange.Refused -> {
                    pendingLaunchToken = null
                    _state.update {
                        it.copy(signingIn = false, signInOpen = true, signInError = SignInError.Refused)
                    }
                }
                is SessionExchange.Unreachable -> _state.update {
                    it.copy(signingIn = false, signInOpen = true, signInError = SignInError.Unreachable)
                }
            }
        }
    }

    fun connectDiscovered(discovered: DiscoveredHost) {
        _state.update { it.copy(failure = null, attempted = discovered.authority) }
        viewModelScope.launch {
            hostsStore.addKnownPort(discovered.port)
            val config = hostsStore.rememberHost(
                name = hostLabel(discovered.host),
                host = discovered.host,
                port = discovered.port,
                isLoopback = false,
                description = discovered.description,
                sshEnabled = false,
            )
            connectTo(config)
        }
    }

    fun forget(host: HostConfig) {
        if (connectionManager.state.value.host?.id == host.id &&
            connectionManager.state.value.phase != ConnectionPhase.DISCONNECTED
        ) return
        viewModelScope.launch {
            sshSecrets.remove(host.id)
            hostsStore.removeHost(host.id)
        }
    }

    fun setAuto(key: String, value: Boolean) {
        viewModelScope.launch {
            hostsStore.setSetting { current ->
                when (key) {
                    "last" -> current.copy(autoConnectLast = value)
                    "lan" -> current.copy(autoConnectLan = value)
                    else -> current
                }
            }
            refreshSettings()
        }
    }

    private suspend fun refreshSettings() {
        val settings = hostsStore.settingsOnce()
        _state.update {
            it.copy(
                autoConnectLast = settings.autoConnectLast,
                autoConnectLan = settings.autoConnectLan,
            )
        }
    }

    fun clearError() = _state.update { it.copy(failure = null) }

    /**
     * A readable name for an address: reverse DNS when the network offers one, the address itself
     * otherwise. Storing the IP as the name made a card's two lines say the same thing twice.
     */
    private suspend fun hostLabel(address: String): String = withContext(Dispatchers.IO) {
        runCatching {
            val canonical = InetAddress.getByName(address).canonicalHostName
            canonical.takeIf { it.isNotBlank() && it != address }?.substringBefore('.') ?: address
        }.getOrDefault(address)
    }

    private companion object {
        const val LOOPBACK = "127.0.0.1"
        const val MAX_PAIRING_POLL_RETRIES = 3
    }
}
