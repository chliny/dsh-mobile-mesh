package dev.dsh.mobile.mesh.ui.screens.settings

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.connection.missingUnaryRemoteEndpoint
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.deviceHubList
import dev.dsh.mobile.mesh.core.wire.deviceHubRequestLogout
import dev.dsh.mobile.mesh.core.wire.dto.RemoteConnectionStatus
import dev.dsh.mobile.mesh.core.wire.remoteConnectionCancel
import dev.dsh.mobile.mesh.core.wire.remoteConnectionCreate
import dev.dsh.mobile.mesh.core.wire.remoteConnectionDecidePairing
import dev.dsh.mobile.mesh.core.wire.remoteConnectionLoginUrl
import dev.dsh.mobile.mesh.core.wire.remoteConnectionPairingRequests
import dev.dsh.mobile.mesh.core.wire.remoteConnectionStatus
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Readiness of the token-bearing access link shown by the Remote connection settings panel. */
internal enum class RemoteLinkPhase { Loading, Ready, Error }

internal data class RemoteConnectionUiState(
    val unsupported: Boolean = false,
    val deployment: RemoteConnectionStatus? = null,
    val phase: RemoteConnectionPhase = RemoteConnectionPhase.Loading,
    val ticket: String? = null,
    val ticketUrl: String? = null,
    val error: RemoteConnectionError? = null,
    val remainingSeconds: Int = 0,
    val retainDetails: Boolean = false,
    val linkUrl: String? = null,
    val linkPhase: RemoteLinkPhase = RemoteLinkPhase.Loading,
    val copiedCredential: Boolean = false,
    val pairing: dev.dsh.mobile.mesh.core.wire.dto.PairingRequestsValue? = null,
    val pairingLoading: Boolean = false,
    val pairingFailed: Boolean = false,
    val pairingSupported: Boolean = true,
    val pairingBusy: Boolean = false,
    val pairingNotice: RemotePairingNotice? = null,
    val pairingNoticeSequence: Long = 0,
    val devices: dev.dsh.mobile.mesh.core.wire.dto.DeviceList? = null,
    val devicesLoading: Boolean = false,
    val devicesFailed: Boolean = false,
    val devicesSupported: Boolean = true,
    val logoutPending: Set<String> = emptySet(),
    val logoutNotice: RemoteLogoutOutcome? = null,
    val logoutNoticeDeviceName: String? = null,
    val logoutNoticeSequence: Long = 0,
)

@HiltViewModel
internal class RemoteConnectionViewModel @Inject constructor(
    private val manager: ConnectionManager,
) : ViewModel() {
    private val _state = MutableStateFlow(RemoteConnectionUiState())
    val state = _state.asStateFlow()

    private var active = false
    private var visit = 0L
    private var deadlineElapsedRealtime = 0L
    private var linkKey: String? = null
    private var watchJob: Job? = null
    private var generationWatchJob: Job? = null
    private var statusJob: Job? = null
    private var ticketJob: Job? = null
    private var linkJob: Job? = null
    private var pairingJob: Job? = null
    private var deviceJob: Job? = null

    private fun busy(): Boolean =
        _state.value.phase == RemoteConnectionPhase.Creating || _state.value.phase == RemoteConnectionPhase.Cancelling

    private fun cancelPollingJobs() {
        statusJob?.cancel(); statusJob = null
        ticketJob?.cancel(); ticketJob = null
        linkJob?.cancel(); linkJob = null
        pairingJob?.cancel(); pairingJob = null
        deviceJob?.cancel(); deviceJob = null
    }

    private fun clearSensitiveAndReset(error: RemoteConnectionError? = null) {
        visit++
        cancelPollingJobs()
        deadlineElapsedRealtime = 0L
        linkKey = null
        _state.value = if (error == null) {
            RemoteConnectionUiState()
        } else {
            RemoteConnectionUiState(phase = RemoteConnectionPhase.Error, error = error)
        }
    }

    /** Start polling and credential reads while the panel is on screen; discard all secrets on leave. */
    fun setActive(next: Boolean) {
        if (active == next) return
        active = next
        if (!next) {
            visit++
            watchJob?.cancel(); watchJob = null
            generationWatchJob?.cancel(); generationWatchJob = null
            cancelPollingJobs()
            deadlineElapsedRealtime = 0L
            linkKey = null
            _state.value = RemoteConnectionUiState()
            return
        }
        visit++
        watchConnectionState()
        refreshAll()
    }

    private fun watchConnectionState() {
        watchJob?.cancel()
        watchJob = viewModelScope.launch {
            var wasConnected = manager.state.value.phase == ConnectionPhase.CONNECTED
            manager.state.collect { state ->
                if (!active) return@collect
                val connected = state.phase == ConnectionPhase.CONNECTED
                if (!connected) {
                    if (wasConnected || _state.value.deployment != null) {
                        clearSensitiveAndReset(RemoteConnectionError.LoadFailed)
                    }
                } else if (!wasConnected) {
                    refreshAll()
                }
                wasConnected = connected
            }
        }
        generationWatchJob?.cancel()
        generationWatchJob = viewModelScope.launch {
            manager.connectedGenerations.collect {
                if (!active) return@collect
                clearSensitiveAndReset()
                refreshAll()
            }
        }
    }

    fun refreshAll() {
        if (!active) return
        startPairingPolling()
        startDevicePolling()
        loadStatus(reloadLink = true)
    }

    fun retryPairing() {
        if (!active || _state.value.pairingBusy) return
        _state.update { it.copy(pairingFailed = false, pairingLoading = it.pairing == null) }
        startPairingPolling()
    }

    fun retryDevices() {
        if (!active) return
        _state.update { it.copy(devicesFailed = false, devicesLoading = it.devices == null) }
        startDevicePolling()
    }

    private fun loadStatus(reloadLink: Boolean) {
        if (!active || busy()) return
        val connection = manager.hostSettingsConnection()
        if (connection == null) {
            _state.update {
                it.copy(phase = RemoteConnectionPhase.Error, error = RemoteConnectionError.LoadFailed)
            }
            return
        }
        val requestVisit = visit
        val ticketId = _state.value.ticket
        ticketJob?.cancel(); ticketJob = null
        statusJob?.cancel()
        if (reloadLink) linkKey = null
        _state.update {
            it.copy(
                phase = RemoteConnectionPhase.Loading,
                error = null,
                retainDetails = it.phase == RemoteConnectionPhase.Pending,
                unsupported = false,
            )
        }
        statusJob = viewModelScope.launch {
            val result = connection.api.remoteConnectionStatus(ticketId)
            if (!active || requestVisit != visit || !connection.isCurrent(manager)) return@launch
            when (result) {
                is RpcResult.Ok -> {
                    val status = result.value
                    val phase = remoteConnectionPhaseAfterStatus(ticketId != null, status.ticket)
                    val keepTicket = ticketId != null && status.availability == "available" &&
                        phase == RemoteConnectionPhase.Pending
                    _state.update {
                        it.copy(
                            deployment = status,
                            phase = phase,
                            ticket = if (keepTicket) ticketId else null,
                            ticketUrl = if (keepTicket) it.ticketUrl else null,
                            error = null,
                            retainDetails = false,
                            remainingSeconds = if (keepTicket) remainingSeconds() else 0,
                        )
                    }
                    maybeLoadLink(connection, status)
                    if (keepTicket) startTicketPolling() else ticketJob?.cancel()
                }
                is RpcResult.Err -> {
                    if (missingUnaryRemoteEndpoint(result.error, "remoteConnection/status")) {
                        cancelPollingJobs()
                        _state.value = RemoteConnectionUiState(unsupported = true, phase = RemoteConnectionPhase.Error)
                    } else {
                        _state.update {
                            it.copy(
                                phase = RemoteConnectionPhase.Error,
                                error = if (ticketId == null) {
                                    RemoteConnectionError.LoadFailed
                                } else {
                                    RemoteConnectionError.StatusFailed
                                },
                                retainDetails = false,
                                linkUrl = null,
                                linkPhase = RemoteLinkPhase.Error,
                                copiedCredential = false,
                            )
                        }
                        linkKey = null
                    }
                }
            }
        }
    }

    private fun maybeLoadLink(
        connection: HostSettingsConnection,
        deployment: RemoteConnectionStatus,
    ) {
        val key = "${deployment.url}|${deployment.loginUrlAllowed}"
        if (key == linkKey) return
        linkKey = key
        linkJob?.cancel()
        val requestVisit = visit
        if (!deployment.loginUrlAllowed) {
            _state.update {
                it.copy(linkUrl = null, linkPhase = RemoteLinkPhase.Ready, copiedCredential = false)
            }
            return
        }
        _state.update {
            it.copy(linkUrl = null, linkPhase = RemoteLinkPhase.Loading, copiedCredential = false)
        }
        linkJob = viewModelScope.launch {
            val result = connection.api.remoteConnectionLoginUrl()
            if (!active || requestVisit != visit || !connection.isCurrent(manager)) return@launch
            if (result is RpcResult.Ok) {
                _state.update {
                    it.copy(linkUrl = result.value, linkPhase = RemoteLinkPhase.Ready)
                }
            } else {
                _state.update {
                    it.copy(linkUrl = null, linkPhase = RemoteLinkPhase.Error)
                }
            }
        }
    }

    fun createTicket() {
        if (!active || busy()) return
        val deployment = _state.value.deployment ?: return
        if (deployment.availability != "available") return
        val connection = manager.hostSettingsConnection() ?: return
        val requestVisit = visit
        val retainDetails = _state.value.phase == RemoteConnectionPhase.Pending
        statusJob?.cancel()
        ticketJob?.cancel()
        deadlineElapsedRealtime = 0L
        _state.update {
            it.copy(
                phase = RemoteConnectionPhase.Creating,
                ticket = null,
                ticketUrl = null,
                error = null,
                retainDetails = retainDetails,
            )
        }
        viewModelScope.launch {
            val result = connection.api.remoteConnectionCreate()
            if (!active || requestVisit != visit || !connection.isCurrent(manager)) return@launch
            when (result) {
                is RpcResult.Ok -> {
                    val ticket = result.value
                    deadlineElapsedRealtime = SystemClock.elapsedRealtime() + ticket.lifetimeMs
                    _state.update {
                        it.copy(
                            ticket = ticket.id,
                            ticketUrl = ticket.url,
                            phase = RemoteConnectionPhase.Pending,
                            remainingSeconds = remainingSeconds(),
                            retainDetails = false,
                            error = null,
                        )
                    }
                    startTicketPolling()
                }
                is RpcResult.Err -> {
                    deadlineElapsedRealtime = 0L
                    _state.update {
                        it.copy(
                            phase = RemoteConnectionPhase.Error,
                            error = RemoteConnectionError.CreateFailed,
                            retainDetails = false,
                        )
                    }
                }
            }
        }
    }

    fun cancelTicket() {
        if (!active || busy()) return
        val ticket = _state.value.ticket ?: return
        val connection = manager.hostSettingsConnection() ?: return
        val requestVisit = visit
        val retainDetails = _state.value.phase == RemoteConnectionPhase.Pending
        statusJob?.cancel()
        ticketJob?.cancel()
        _state.update {
            it.copy(phase = RemoteConnectionPhase.Cancelling, error = null, retainDetails = retainDetails)
        }
        viewModelScope.launch {
            val result = connection.api.remoteConnectionCancel(ticket)
            if (!active || requestVisit != visit || !connection.isCurrent(manager)) return@launch
            when (result) {
                is RpcResult.Ok -> {
                    deadlineElapsedRealtime = 0L
                    _state.update {
                        it.copy(
                            ticket = null,
                            ticketUrl = null,
                            phase = remoteConnectionPhaseAfterCancel(result.value),
                            remainingSeconds = 0,
                            retainDetails = false,
                        )
                    }
                }
                is RpcResult.Err -> {
                    _state.update {
                        it.copy(
                            phase = RemoteConnectionPhase.Error,
                            error = RemoteConnectionError.CancelFailed,
                            retainDetails = false,
                        )
                    }
                }
            }
        }
    }

    private fun remainingSeconds(): Int {
        val remainingMs = deadlineElapsedRealtime - SystemClock.elapsedRealtime()
        if (remainingMs <= 0L) return 0
        return ((remainingMs + 999L) / 1000L).toInt()
    }

    private fun startTicketPolling() {
        ticketJob?.cancel()
        if (!active) return
        val requestVisit = visit
        ticketJob = viewModelScope.launch {
            var nextPollAt = SystemClock.elapsedRealtime() +
                remotePollDelay(_state.value.deployment?.pollIntervalMs ?: 1_000L)
            while (active && requestVisit == visit) {
                val snapshot = _state.value
                val ticket = snapshot.ticket ?: break
                if (snapshot.phase != RemoteConnectionPhase.Pending) break
                val remainingMs = deadlineElapsedRealtime - SystemClock.elapsedRealtime()
                val seconds = if (remainingMs <= 0L) 0 else ((remainingMs + 999L) / 1000L).toInt()
                if (seconds != snapshot.remainingSeconds) {
                    _state.update { if (it.ticket == ticket) it.copy(remainingSeconds = seconds) else it }
                }
                if (remainingMs <= 0L) {
                    deadlineElapsedRealtime = 0L
                    _state.update {
                        if (it.ticket != ticket) it else it.copy(
                            ticket = null,
                            ticketUrl = null,
                            phase = RemoteConnectionPhase.Expired,
                            remainingSeconds = 0,
                            retainDetails = false,
                        )
                    }
                    break
                }
                val now = SystemClock.elapsedRealtime()
                if (now >= nextPollAt) {
                    nextPollAt = now + remotePollDelay(snapshot.deployment?.pollIntervalMs ?: 1_000L)
                    val connection = manager.hostSettingsConnection()
                    if (connection == null) {
                        clearSensitiveAndReset()
                        break
                    }
                    val result = connection.api.remoteConnectionStatus(ticket)
                    if (!active || requestVisit != visit || !connection.isCurrent(manager)) break
                    when (result) {
                        is RpcResult.Ok -> {
                            val status = result.value
                            val phase = remoteConnectionPhaseAfterStatus(true, status.ticket)
                            val keepTicket = phase == RemoteConnectionPhase.Pending &&
                                status.availability == "available"
                            _state.update {
                                it.copy(
                                    deployment = status,
                                    phase = phase,
                                    ticket = if (keepTicket) ticket else null,
                                    ticketUrl = if (keepTicket) it.ticketUrl else null,
                                    remainingSeconds = if (keepTicket) it.remainingSeconds else 0,
                                    error = null,
                                )
                            }
                            maybeLoadLink(connection, status)
                            if (!keepTicket) break
                        }
                        is RpcResult.Err -> {
                            if (missingUnaryRemoteEndpoint(result.error, "remoteConnection/status")) {
                                cancelPollingJobs()
                                _state.value = RemoteConnectionUiState(
                                    unsupported = true,
                                    phase = RemoteConnectionPhase.Error,
                                )
                            } else {
                                _state.update {
                                    it.copy(
                                        phase = RemoteConnectionPhase.Error,
                                        error = RemoteConnectionError.StatusFailed,
                                        retainDetails = false,
                                    )
                                }
                            }
                            break
                        }
                    }
                }
                delay(minOf(200L, remainingMs.coerceAtLeast(1L)))
            }
        }
    }

    fun onLinkCopied(credential: Boolean) {
        _state.update { it.copy(copiedCredential = credential) }
    }

    private fun startPairingPolling() {
        pairingJob?.cancel()
        if (!active) return
        val requestVisit = visit
        pairingJob = viewModelScope.launch {
            while (active && requestVisit == visit) {
                val connection = manager.hostSettingsConnection()
                if (connection == null) {
                    _state.update { it.copy(pairingLoading = false, pairingFailed = true) }
                    break
                }
                _state.update { it.copy(pairingLoading = it.pairing == null) }
                val result = connection.api.remoteConnectionPairingRequests()
                if (!active || requestVisit != visit || !connection.isCurrent(manager)) break
                when (result) {
                    is RpcResult.Ok -> {
                        _state.update {
                            it.copy(
                                pairing = result.value,
                                pairingLoading = false,
                                pairingFailed = false,
                                pairingSupported = true,
                            )
                        }
                        delay(remotePollDelay(result.value.pollIntervalMs, 2_000L))
                    }
                    is RpcResult.Err -> {
                        if (missingUnaryRemoteEndpoint(result.error, "remoteConnection/pairingRequests")) {
                            _state.update {
                                it.copy(pairingSupported = false, pairingLoading = false, pairing = null)
                            }
                        } else {
                            _state.update { it.copy(pairingFailed = true, pairingLoading = false) }
                        }
                        break
                    }
                }
            }
        }
    }

    fun decidePairing(id: String, decision: String) {
        if (!active || _state.value.pairingBusy) return
        val connection = manager.hostSettingsConnection() ?: return
        val requestVisit = visit
        _state.update { it.copy(pairingBusy = true) }
        viewModelScope.launch {
            val result = connection.api.remoteConnectionDecidePairing(id, decision)
            if (!active || requestVisit != visit || !connection.isCurrent(manager)) return@launch
            val outcome: RemotePairingNotice
            when (result) {
                is RpcResult.Ok -> {
                    outcome = remotePairingNoticeForDecision(result.value)
                    // Any confirmed Host result removes the row locally before the next read.
                    _state.update { state ->
                        val requests = state.pairing?.requests?.filterNot { it.id == id }
                        state.copy(
                            pairing = state.pairing?.copy(requests = requests.orEmpty()),
                            pairingFailed = false,
                        )
                    }
                }
                is RpcResult.Err -> outcome = RemotePairingNotice.Failed
            }
            _state.update {
                it.copy(
                    pairingBusy = false,
                    pairingNotice = outcome,
                    pairingNoticeSequence = it.pairingNoticeSequence + 1,
                )
            }
            startPairingPolling()
        }
    }

    fun dismissPairingNotice(sequence: Long) {
        _state.update {
            if (it.pairingNoticeSequence == sequence) it.copy(pairingNotice = null) else it
        }
    }

    private fun startDevicePolling() {
        deviceJob?.cancel()
        if (!active) return
        val requestVisit = visit
        deviceJob = viewModelScope.launch {
            var lastInterval = 2_000L
            while (active && requestVisit == visit) {
                val connection = manager.hostSettingsConnection()
                if (connection == null) {
                    _state.update { it.copy(devicesLoading = false, devicesFailed = true) }
                    break
                }
                _state.update { it.copy(devicesLoading = it.devices == null) }
                val result = connection.api.deviceHubList()
                if (!active || requestVisit != visit || !connection.isCurrent(manager)) break
                when (result) {
                    is RpcResult.Ok -> {
                        val value = result.value
                        lastInterval = remotePollDelay(value.pollIntervalMs, 2_000L)
                        _state.update {
                            it.copy(
                                devices = value,
                                devicesLoading = false,
                                devicesFailed = false,
                                devicesSupported = true,
                            )
                        }
                        delay(lastInterval)
                    }
                    is RpcResult.Err -> {
                        if (missingUnaryRemoteEndpoint(result.error, "deviceHub/list")) {
                            _state.update {
                                it.copy(devicesSupported = false, devicesLoading = false, devices = null)
                            }
                            break
                        }
                        val retryDelay = deviceHubRetryDelay(result.error.code, result.error.details, lastInterval)
                        if (retryDelay != null) {
                            delay(retryDelay)
                        } else {
                            _state.update { it.copy(devicesFailed = true, devicesLoading = false) }
                            break
                        }
                    }
                }
            }
        }
    }

    fun logoutDevice(deviceId: String, displayName: String) {
        if (!active || deviceId in _state.value.logoutPending) return
        val connection = manager.hostSettingsConnection() ?: return
        val requestVisit = visit
        _state.update { it.copy(logoutPending = it.logoutPending + deviceId) }
        viewModelScope.launch {
            val result = connection.api.deviceHubRequestLogout(deviceId)
            if (!active || requestVisit != visit || !connection.isCurrent(manager)) return@launch
            val outcome = when (result) {
                is RpcResult.Ok -> remoteLogoutOutcome(result.value)
                is RpcResult.Err -> remoteLogoutOutcomeForError(result.error.code)
            }
            _state.update {
                it.copy(
                    logoutPending = it.logoutPending - deviceId,
                    logoutNotice = outcome,
                    logoutNoticeDeviceName = displayName,
                    logoutNoticeSequence = it.logoutNoticeSequence + 1,
                )
            }
            startDevicePolling()
        }
    }

    fun dismissLogoutNotice(sequence: Long) {
        _state.update {
            if (it.logoutNoticeSequence == sequence) it.copy(logoutNotice = null) else it
        }
    }
}
