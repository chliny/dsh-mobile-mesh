package dev.dsh.mobile.mesh.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.dsh.mobile.mesh.connection.AppSettings
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.connection.ConnectionUiState
import dev.dsh.mobile.mesh.connection.ConnectionTransfer
import dev.dsh.mobile.mesh.connection.ConnectionTransferCodec
import dev.dsh.mobile.mesh.connection.ConnectionTransferEntry
import dev.dsh.mobile.mesh.connection.ConnectionImportConflict
import dev.dsh.mobile.mesh.connection.findConnectionImportConflicts
import dev.dsh.mobile.mesh.connection.HostsStore
import dev.dsh.mobile.mesh.connection.SshSecretStore
import dev.dsh.mobile.mesh.connection.ZeroTierPlanetStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * App-language choices: the 11 shipped locales, plus following the system.
 *
 * A null [tag] clears the override. Without it the picker is a one-way door — once a language is
 * chosen there is no way back to whatever the device is set to.
 */
data class LanguageOption(val tag: String?, val label: String?, val labelRes: Int? = null)

val LanguageOptions = listOf(
    LanguageOption(null, null, dev.dsh.mobile.mesh.R.string.settings_language_system),
    LanguageOption("en", "English"),
    LanguageOption("zh", "中文"),
    LanguageOption("hi", "हिन्दी"),
    LanguageOption("es", "Español"),
    LanguageOption("fr", "Français"),
    LanguageOption("ar", "العربية"),
    LanguageOption("bn", "বাংলা"),
    LanguageOption("pt", "Português"),
    LanguageOption("ru", "Русский"),
    LanguageOption("ur", "اردو"),
    LanguageOption("th", "ไทย"),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val hostsStore: HostsStore,
    private val connectionManager: ConnectionManager,
    private val sessions: dev.dsh.mobile.mesh.connection.HarnessSessionStore,
    private val sshSecrets: SshSecretStore,
    private val zeroTierPlanets: ZeroTierPlanetStore,
) : ViewModel() {

    private val _state = MutableStateFlow(AppSettings())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    val connectionState: StateFlow<ConnectionUiState> = connectionManager.state.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        ConnectionUiState()
    )

    /**
     * Live origin of the Host's Web UI, offered only while a connected generation owns the link.
     *
     * For an SSH or private-network host the state keeps the configured public address, which is
     * not the DSH endpoint at all: opening it while disconnected hands the WebView a socket this
     * phone cannot reach and leaves it waiting until the load times out. A launch token from an
     * earlier generation may also be stale already, so the rule covers every transport instead of
     * special-casing relays. Recomputed per load so a rebuilt relay is followed.
     */
    fun webBaseUrl(): String? {
        val state = connectionManager.state.value
        val host = state.host ?: return null
        if (state.phase != ConnectionPhase.CONNECTED) return null
        return connectionManager.pairingBaseUrl(host)
    }

    /** Launch token of the currently effective host, or blank when there is none. */
    fun webLaunchToken(): String = connectionManager.state.value.host?.launchToken.orEmpty()

    /**
     * Resolve the Web page URL with a token that is fresh as of this open.
     *
     * The Host advertises a token-bearing login link through Remote connection even after a
     * restart rotated the process launch token. Read it before every open so the WebView always
     * opens with a working token; an older Host without that route falls back to the stored token.
     */
    suspend fun prepareWebUrl(): String? {
        val state = connectionManager.state.value
        val host = state.host ?: return null
        if (state.phase != ConnectionPhase.CONNECTED) return null
        try {
            connectionManager.refreshLaunchTokenFromHost()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // An older Host or a transient read failure falls back to the stored launch token.
        }
        val current = connectionManager.state.value
        if (current.phase != ConnectionPhase.CONNECTED) return null
        val currentHost = current.host ?: host
        return harnessWebUrl(connectionManager.pairingBaseUrl(currentHost), currentHost.launchToken)
    }

    /**
     * The stored browser session cookie, when the WebView's origin is the authority the cookie
     * was signed for. It authenticates the Web UI without the launch token; a relay origin
     * (SSH/ZeroTier local forward) has another authority, so there the token stays the only
     * credential the Host accepts.
     */
    suspend fun webSessionCookie(): String? {
        val state = connectionManager.state.value
        if (state.phase != ConnectionPhase.CONNECTED) return null
        val host = state.host ?: return null
        val baseUrl = connectionManager.pairingBaseUrl(host)
        if (!harnessCookieOriginMatches(baseUrl, host.harnessAuthority)) return null
        return sessions.cookie(host)
    }

    internal val accountConnection = merge(
        connectionManager.state.map { Unit },
        connectionManager.connectedGenerations.map { Unit },
    ).map { connectionManager.hostSettingsConnection() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), null)

    init {
        viewModelScope.launch {
            hostsStore.settings.collect { _state.value = it }
        }
    }

    fun set(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            hostsStore.setSetting(transform)
        }
    }

    fun disconnect() {
        connectionManager.disconnect()
    }

    suspend fun exportConnections(): String {
        val hosts = hostsStore.hosts.first()
        val ids = hosts.map { it.id }.toSet()
        val cookies = sessions.exportCookies(hosts)
        val credentials = sshSecrets.exportCredentials(ids)
        return ConnectionTransferCodec.encode(
            ConnectionTransfer(
                connections = hosts.map { host ->
                    ConnectionTransferEntry(host, cookies[host.id], credentials[host.id])
                },
            ),
        )
    }

    suspend fun previewConnectionImport(raw: String): List<ConnectionImportConflict> {
        val transfer = ConnectionTransferCodec.decode(raw)
        return findConnectionImportConflicts(
            imported = transfer.connections.map { it.host },
            existing = hostsStore.hosts.first(),
        )
    }

    suspend fun importConnections(raw: String, replaceExistingIds: Set<String>) {
        val transfer = ConnectionTransferCodec.decode(raw)
        val idMapping = hostsStore.importHosts(transfer.connections.map { it.host }, replaceExistingIds)
        sessions.importCookies(transfer.connections.mapNotNull { entry ->
            val importedId = idMapping[entry.host.id] ?: return@mapNotNull null
            entry.cookie?.takeIf { it.isNotBlank() }?.let { entry.host.copy(id = importedId) to it }
        }.toMap())
        transfer.connections.forEach { entry ->
            val importedId = idMapping[entry.host.id] ?: return@forEach
            entry.sshCredentials?.let { sshSecrets.put(importedId, it) }
            if (entry.host.meshTransport == dev.dsh.mobile.mesh.connection.MeshTransport.ZERO_TIER &&
                entry.host.zeroTierPlanetBase64 != null
            ) {
                val planetId = zeroTierPlanets.importBase64(entry.host.zeroTierPlanetBase64)
                hostsStore.upsertHost(entry.host.copy(id = importedId, zeroTierPlanetId = planetId))
            }
        }
    }

}
