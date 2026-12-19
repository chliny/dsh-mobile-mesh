package dev.dsh.mobile.mesh.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.dsh.mobile.mesh.R
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.connection.HostConfig
import dev.dsh.mobile.mesh.connection.harnessEndpointKey
import dev.dsh.mobile.mesh.connection.missingRemoteEndpoint
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.HostGeneration
import dev.dsh.mobile.mesh.core.wire.RemoteStreamException
import dev.dsh.mobile.mesh.core.wire.RpcError
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.remoteConnectionLoginUrl
import dev.dsh.mobile.mesh.core.wire.remoteConnectionStatus
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountEntry
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsCustomServer
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportPick
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportResult
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportSource
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsServerDraft
import dev.dsh.mobile.mesh.core.wire.dto.McpProbeResult
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerBundleInfo
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerChangeResult
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerPluginInfo
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerInstallOptions
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerSpecInspection
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerVersionList
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerVersionExemptions
import dev.dsh.mobile.mesh.core.wire.dto.CredentialInfo
import dev.dsh.mobile.mesh.core.wire.dto.ModelCatalog
import dev.dsh.mobile.mesh.core.wire.dto.SettingsDescribeValue
import dev.dsh.mobile.mesh.core.wire.dto.SettingsNamespaceView
import dev.dsh.mobile.mesh.core.wire.dto.SettingsPathOpView
import dev.dsh.mobile.mesh.core.wire.dto.WebProviderList
import dev.dsh.mobile.mesh.core.wire.dto.CotTranslationSnapshot
import dev.dsh.mobile.mesh.core.wire.dto.ReadAloudStatus
import dev.dsh.mobile.mesh.core.wire.dto.SpeechCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import javax.inject.Inject
import java.util.UUID

/** Match the model-policy invariant the Host checks when it creates a session. */
internal fun JsonArray.hasUniqueModelRoutes(): Boolean {
    val seen = hashSetOf<String>()
    return all { entry ->
        val route = entry as? JsonObject ?: return@all false
        val provider = (route["provider"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@all false
        val model = (route["model"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@all false
        provider.isNotEmpty() && model.isNotEmpty() && seen.add("$provider\u0000$model")
    }
}

/** The exact settings and Host generation visible when the credential editor opened. */
internal data class WebCredentialLease(
    val generation: HostGeneration,
    val namespace: String,
    val ref: String,
    val revision: Long,
    val section: SettingsNamespaceView,
)

/**
 * The server form's in-progress draft. Secret values live only in this in-memory state; the Host
 * stores them under the credential references it keeps.
 */
data class ConnectorServerForm(
    /** The row id when editing an existing server, null for a new one. */
    val editingId: String? = null,
    val draft: ConnectorsServerDraft = ConnectorsServerDraft(),
    val busy: Boolean = false,
    val error: String? = null,
)

/** The authorization page the app's WebView should open for one connector operation. */
data class ConnectorAuthLaunch(
    val authorizationUrl: String,
    /** The Host web origin and the app's reachable base, for the origin-rewriting WebView. */
    val route: ConnectorAuthRoute?,
    /** Host Web URL on the reachable base, loaded once to establish the browser session. */
    val webLoginUrl: String?,
)

/** Every read and write uses the live DSH API, which already carries SSH/Mesh relay and identity. */
data class PluginManagerUiState(
    val bundles: List<PluginManagerBundleInfo> = emptyList(),
    val plugins: List<PluginManagerPluginInfo> = emptyList(),
    val settings: SettingsDescribeValue? = null,
    val modelCatalog: ModelCatalog? = null,
    val modelCatalogUnavailable: Boolean = false,
    val webCredentialRef: String? = null,
    val webCredential: CredentialInfo? = null,
    /** Registered search and fetch providers for the provider-menu Web search page. */
    val webProviders: WebProviderList? = null,
    val webProvidersFailed: Boolean = false,
    /** True for the provider-menu page, false for the legacy API switch; null until a Host answer. */
    val webProviderForm: Boolean? = null,
    /** Accepted reasoning translation providers and preferences for the CoT settings page. */
    val cotTranslation: CotTranslationSnapshot? = null,
    val cotTranslationFailed: Boolean = false,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val inspection: PluginManagerSpecInspection? = null,
    val inspectionSpec: String? = null,
    val pendingBuilds: List<String> = emptyList(),
    val pendingInstallSpec: String? = null,
    val activeInstallRequestId: String? = null,
    val versionList: PluginManagerVersionList? = null,
    val versionListBundleName: String? = null,
    val versionExemptions: PluginManagerVersionExemptions? = null,
    /**
     * Custom MCP server capability: null unknown, false hidden, true shown. Only the structured
     * missing-route response hides it; other failures keep the last state.
     */
    val connectorsAvailable: Boolean? = null,
    val connectorsRevision: String? = null,
    val customServers: List<ConnectorsCustomServer> = emptyList(),
    val connectorsError: String? = null,
    val serverForm: ConnectorServerForm? = null,
    val probeServer: String? = null,
    val probeBusy: Boolean = false,
    val probeResult: McpProbeResult? = null,
    val importSources: List<ConnectorsImportSource>? = null,
    val importBusy: Boolean = false,
    val importResults: List<ConnectorsImportResult>? = null,
    /** Connector account capability: null unknown, false hidden, true shown. */
    val accountsAvailable: Boolean? = null,
    val connectorAccounts: List<ConnectorAccountEntry> = emptyList(),
    val accountsError: String? = null,
    /** The authorization page currently shown in the app's WebView, if any. */
    val connectorAuth: ConnectorAuthLaunch? = null,
    internal val target: Pair<String, String>? = null,
)

@HiltViewModel
class PluginManagerViewModel @Inject constructor(
    private val connectionManager: ConnectionManager,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(PluginManagerUiState())
    val state: StateFlow<PluginManagerUiState> = combine(_state, connectionManager.state) { snapshot, connection ->
        if (snapshot.target == connection.host?.targetKey()) snapshot else PluginManagerUiState()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PluginManagerUiState())
    private val operations = Mutex()
    private var hostLoaded = false
    private var settingsGeneration: HostGeneration? = null

    private var connectorsStream: Job? = null
    private var accountsStream: Job? = null
    private var connectorsGeneration: HostGeneration? = null
    /** The account operation this client started; only it opens the page the operation waits on. */
    private var followedAccount: Pair<String, String>? = null
    private var openedAuthorization: String? = null

    private fun webCredentialNamespace(settings: SettingsDescribeValue?,
        providerForm: Boolean? = _state.value.webProviderForm,
    ): String {
        // The provider-menu page edits only the legacy Messages key; the DeepSeek API keys
        // follow the Models page's account or key selection.
        if (providerForm == true) return WEB_MESSAGES_SETTINGS
        val selection = settings?.namespaces?.firstOrNull { it.ns == WEB_SETTINGS }?.value as? JsonObject
        return if ((selection?.get("searchProvider") as? JsonPrimitive)?.content == DEEPSEEK_SEARCH_API)
            WEB_API_SETTINGS else WEB_MESSAGES_SETTINGS
    }

    private fun webCredentialRef(settings: SettingsDescribeValue?,
        providerForm: Boolean? = _state.value.webProviderForm,
    ): String? {
        val selected = settings?.namespaces?.firstOrNull {
            it.ns == webCredentialNamespace(settings, providerForm)
        } ?: return null
        return (selected.value as? JsonObject)?.get("apiKeyEnv")
            ?.let { it as? JsonPrimitive }?.takeIf { it.isString }?.content
            ?.takeIf { it.isNotBlank() } ?: "DEEPSEEK_API_KEY"
    }

    private fun HostConfig.targetKey() = id to harnessEndpointKey()
    private fun currentTarget() = connectionManager.state.value.host?.targetKey()
    private fun sameHost(): Boolean = hostLoaded && _state.value.target == currentTarget() &&
        connectionManager.connectedApi != null

    fun refresh() {
        viewModelScope.launch {
            operations.withLock {
                stopConnectorStreams()
                hostLoaded = false
                _state.value = PluginManagerUiState(loading = true, target = currentTarget())
                loadFromHost()
                _state.update { it.copy(loading = false) }
            }
        }
    }

    /** The live speech recognition readiness stream for the current Host generation. */
    internal fun speechFollow(): Flow<SpeechCatalog>? =
        connectionManager.generation?.mux?.speechFollow()

    /** The live read-aloud status stream for the current Host generation. */
    internal fun readAloudFollow(): Flow<ReadAloudStatus>? =
        connectionManager.generation?.mux?.readAloudFollow()

    /** Persist the recognition provider or language preference. */
    fun configureSpeech(providerId: String? = null, language: String? = null) {
        if (providerId == null && language == null) return
        pluginSettingsCall { it.speechConfigure(providerId, language) }
    }

    /** Start or join the Host-owned preparation task for one recognition provider. */
    fun prepareSpeech(providerId: String) {
        pluginSettingsCall { it.speechPrepare(providerId) }
    }

    /** Cancel a recognition provider's preparation task. */
    fun cancelSpeechPreparation(providerId: String) {
        pluginSettingsCall { it.speechCancelPreparation(providerId) }
    }

    /** Save the voice later read-aloud readings use. */
    fun configureReadAloud(voice: String) {
        pluginSettingsCall { it.readAloudConfigure(voice) }
    }

    private fun pluginSettingsCall(block: suspend (DshApiClient) -> RpcResult<JsonElement>) {
        viewModelScope.launch {
            val api = connectionManager.connectedApi ?: return@launch
            val generation = connectionManager.generation ?: return@launch
            if (!sameHost()) return@launch
            val result = block(api)
            if (result is RpcResult.Err && api === connectionManager.connectedApi &&
                generation == connectionManager.generation
            ) _state.update { it.copy(error = context.getString(R.string.plugins_native_settings_failed)) }
        }
    }

    fun toggleBundle(bundle: PluginManagerBundleInfo) {
        if (bundle.readOnlyReason != null) return
        change { connectionManager.connectedApi?.setPluginManagerBundleEnabled(bundle.name, !bundle.enabled) }
    }

    fun togglePlugin(plugin: PluginManagerPluginInfo) {
        if (plugin.patchId == null || plugin.readOnlyReason != null) return
        change { connectionManager.connectedApi?.setPluginManagerPluginEnabled(plugin.entryId, !plugin.enabled) }
    }

    fun removeBundle(bundle: PluginManagerBundleInfo) {
        if (!bundle.removable || bundle.readOnlyReason != null) return
        change { connectionManager.connectedApi?.removePluginManagerBundle(bundle.name) }
    }

    fun loadVersions(name: String) {
        viewModelScope.launch {
            operations.withLock {
                if (!sameHost()) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                _state.update { it.copy(busy = true, error = null, versionList = null, versionListBundleName = name) }
                when (val result = connectionManager.connectedApi?.listPluginManagerVersions(name)) {
                    is RpcResult.Ok -> _state.update { it.copy(versionList = result.value) }
                    is RpcResult.Err -> _state.update { it.copy(error = "${result.error.code}: ${result.error.message}") }
                    null -> _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                }
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun updateBundle(bundle: PluginManagerBundleInfo, version: String, registry: String? = null) {
        if (!bundle.supportsRegistryUpdate || bundle.readOnlyReason != null) return
        viewModelScope.launch {
            operations.withLock {
                if (!sameHost()) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                val listing = _state.value.versionList?.takeIf {
                    _state.value.versionListBundleName == bundle.name && it.status == "listed"
                }
                val target = listing?.versions?.firstOrNull { it.version == version && it.bundle && it.incompatible == null }
                if (target == null) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_config_changed)) }
                    return@withLock
                }
                val requestId = UUID.randomUUID().toString()
                _state.update { it.copy(busy = true, error = null, message = null,
                    activeInstallRequestId = requestId) }
                val selectedRegistry = registry ?: listing.registry
                when (val result = connectionManager.connectedApi?.updatePluginManagerBundle(
                    bundle.name, version, selectedRegistry, requestId,
                    usePnpmRegistry = selectedRegistry == null,
                )) {
                    is RpcResult.Ok -> {
                        val update = result.value
                        val restore = update.restore
                        _state.update { it.copy(message = listOfNotNull(
                            describeChange(update.result),
                            restore?.let { outcome ->
                                when (outcome.application) {
                                    "applied", "restart-required" -> context.getString(R.string.plugins_native_update_restored)
                                    else -> context.getString(R.string.plugins_native_update_restore_failed)
                                }
                            },
                        ).joinToString(" · "), versionList = null, versionListBundleName = null) }
                        loadFromHost()
                    }
                    is RpcResult.Err -> {
                        _state.update { it.copy(error = "${result.error.code}: ${result.error.message} · " +
                            context.getString(R.string.plugins_native_update_unknown)) }
                        loadFromHost()
                    }
                    null -> _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                }
                _state.update { it.copy(busy = false, activeInstallRequestId = null) }
            }
        }
    }

    fun setVersionExemption(packageVersion: String, runtimeVersion: String, enabled: Boolean, acceptRisk: Boolean = false) {
        if (packageVersion.isBlank() || runtimeVersion.isBlank() || (enabled && !acceptRisk)) return
        change { connectionManager.connectedApi?.setPluginManagerVersionExemption(
            packageVersion, runtimeVersion, enabled, acceptRisk = enabled && acceptRisk,
        ) }
    }

    fun inspectBundle(spec: String) {
        val target = spec.trim()
        if (target.isEmpty()) return
        viewModelScope.launch {
            operations.withLock {
                if (!sameHost()) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                _state.update { it.copy(busy = true, error = null, inspection = null, inspectionSpec = null,
                    pendingBuilds = emptyList(), pendingInstallSpec = null) }
                when (val result = connectionManager.connectedApi?.inspectPluginManagerBundle(target)) {
                    is RpcResult.Ok -> {
                        if (sameHost()) {
                            _state.update { it.copy(inspection = result.value, inspectionSpec = target) }
                        }
                    }
                    is RpcResult.Err -> _state.update { it.copy(error = "${result.error.code}: ${result.error.message}") }
                    null -> _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                }
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun installBundle(spec: String, approvedBuilds: List<String> = emptyList()) {
        val target = spec.trim()
        if (target.isEmpty()) return
        viewModelScope.launch {
            operations.withLock {
                val current = _state.value
                val confirmed = current.inspection
                if (!sameHost() ||
                    current.inspectionSpec != target || confirmed?.status != "accepted" ||
                    confirmed.bundle == false) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_inspection_changed)) }
                    return@withLock
                }
                if (approvedBuilds.isNotEmpty() && (current.pendingInstallSpec != target ||
                    approvedBuilds.distinct().size != approvedBuilds.size ||
                    approvedBuilds.any { it !in current.pendingBuilds }
                )) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_config_changed)) }
                    return@withLock
                }
                _state.update { it.copy(busy = true, error = null, message = null,
                    pendingInstallSpec = null, pendingBuilds = emptyList()) }
                val api = connectionManager.connectedApi
                if (api == null) {
                    _state.update { it.copy(busy = false, error = context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                when (val inspection = api.inspectPluginManagerBundle(target)) {
                    is RpcResult.Err -> {
                        _state.update { it.copy(busy = false, error = "${inspection.error.code}: ${inspection.error.message}") }
                        return@withLock
                    }
                    is RpcResult.Ok -> if (inspection.value.status != "accepted" || inspection.value != current.inspection) {
                        _state.update { it.copy(busy = false, inspection = null, inspectionSpec = null,
                            error = context.getString(R.string.plugins_native_inspection_changed)) }
                        return@withLock
                    }
                }
                if (!sameHost()) {
                    _state.update { it.copy(busy = false, error = context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                val requestId = UUID.randomUUID().toString()
                _state.update { it.copy(activeInstallRequestId = requestId) }
                val exact = confirmed.kind == "registry" && confirmed.name != null && confirmed.version != null
                val installSpec = if (exact) "${confirmed.name}@${confirmed.version}" else target
                val installed = api.installPluginManagerBundle(installSpec, PluginManagerInstallOptions(
                    enabled = false, saveExact = true.takeIf { exact }, requestId = requestId,
                    approvedBuilds = approvedBuilds.takeIf { it.isNotEmpty() },
                    registry = confirmed.registry, usePnpmRegistry = confirmed.registry == null,
                ))
                val result = if (installed is RpcResult.Err && installed.error.code == "internal") {
                    // A reconnect may replace the SSH/Mesh relay. Look up the request on the
                    // current client for this same target; never submit installBundle again.
                    val recovery = connectionManager.connectedApi.takeIf { currentTarget() == current.target }
                    val recovered = recovery?.waitForPluginManagerInstall(requestId)
                    if (recovered is RpcResult.Ok) recovered else {
                        val reconnected = withTimeoutOrNull(15_000L) {
                            connectionManager.state.first {
                                it.host?.targetKey() != current.target ||
                                    connectionManager.connectedApi?.let { client -> client !== recovery } == true
                            }
                            connectionManager.connectedApi.takeIf { currentTarget() == current.target && it !== recovery }
                        }
                        reconnected?.waitForPluginManagerInstall(requestId) ?: recovered ?: installed
                    }
                } else installed
                when (result) {
                    is RpcResult.Ok -> {
                        val outcome = result.value
                        if (outcome == null) {
                            _state.update { it.copy(error = context.getString(R.string.plugins_native_install_unknown)) }
                        } else {
                            _state.update { it.copy(
                                message = describeChange(outcome),
                                pendingBuilds = outcome.pendingBuilds,
                                pendingInstallSpec = target.takeIf { outcome.pendingBuilds.isNotEmpty() },
                            ) }
                            loadFromHost()
                        }
                    }
                    is RpcResult.Err -> _state.update { it.copy(error =
                        "${result.error.code}: ${result.error.message}" +
                            (if (installed is RpcResult.Err && installed.error.code == "internal")
                                " · ${context.getString(R.string.plugins_native_install_unknown)}" else "")) }
                }
                _state.update { it.copy(activeInstallRequestId = null, busy = false) }
            }
        }
    }

    /** Cancellation must bypass the install mutex: installBundle is itself waiting for the Host. */
    fun cancelInstall() {
        val snapshot = _state.value
        val requestId = snapshot.activeInstallRequestId ?: return
        viewModelScope.launch {
            if (snapshot.target != currentTarget()) return@launch
            val result = connectionManager.connectedApi?.cancelPluginManagerInstall(requestId)
            if (_state.value.activeInstallRequestId != requestId || currentTarget() != snapshot.target) return@launch
            when (result) {
                is RpcResult.Ok -> _state.update { it.copy(message = context.getString(when (result.value.status) {
                    "cancelled" -> R.string.plugins_native_install_cancelled
                    "too-late" -> R.string.plugins_native_install_cancel_too_late
                    else -> R.string.plugins_native_install_cancel_not_running
                })) }
                is RpcResult.Err -> _state.update { it.copy(error = "${result.error.code}: ${result.error.message}") }
                null -> _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
            }
        }
    }

    private fun describeChange(change: PluginManagerChangeResult): String = listOfNotNull(
        when (change.application) {
            "applied" -> context.getString(R.string.plugins_native_status_applied)
            "failed" -> context.getString(R.string.plugins_native_status_failed)
            "overridden" -> context.getString(R.string.plugins_native_status_overridden)
            "restart-required" -> context.getString(R.string.plugins_native_status_restart)
            "cancelled" -> context.getString(R.string.plugins_native_install_cancelled)
            else -> change.application
        },
        change.restartReason,
        change.error?.diagnostic ?: change.error?.code,
        change.packageResult?.kind,
        *change.warnings.toTypedArray(),
    ).joinToString(" · ")

    private fun change(request: suspend () -> RpcResult<PluginManagerChangeResult>?) {
        viewModelScope.launch {
            operations.withLock {
                if (!sameHost()) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                _state.update { it.copy(busy = true, error = null, message = null) }
                when (val result = request()) {
                    is RpcResult.Ok -> {
                        val change = result.value
                        _state.update { it.copy(message = describeChange(change)) }
                        loadFromHost()
                    }
                    is RpcResult.Err -> _state.update { it.copy(error = "${result.error.code}: ${result.error.message}") }
                    null -> _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                }
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** A path edit preserves unrelated fields and never resubmits redacted secrets. */
    fun updateSetting(namespace: SettingsNamespaceView, path: List<String>, value: JsonElement) {
        if (allowsSubagentSettingEdit(namespace, path, value)) mutateSettings(namespace, listOf(SettingsPathOpView.Set(path, value)))
    }

    fun resetSetting(namespace: SettingsNamespaceView, path: List<String>) {
        if (allowsSubagentSettingEdit(namespace, path, null)) mutateSettings(namespace, listOf(SettingsPathOpView.Unset(path)))
    }

    private fun allowsSubagentSettingEdit(namespace: SettingsNamespaceView, path: List<String>, replacement: JsonElement?): Boolean {
        val field = path.firstOrNull() ?: return true
        if (namespace.ns != SUBAGENT_MODEL_SETTINGS || field !in setOf("enabled", "allowedModels")) return true
        val current = namespace.value as? JsonObject
        val base = namespace.base as? JsonObject
        val next = replacement ?: base?.get(field)
        val enabled = ((if (field == "enabled") next else current?.get("enabled")) as? JsonPrimitive)?.booleanOrNull == true
        val models = (if (field == "allowedModels") next else current?.get("allowedModels")) ?: JsonArray(emptyList())
        // The Host validates these together when a new session starts, not on each path write.
        val error = when {
            path.size != 1 || models !is JsonArray || !models.hasUniqueModelRoutes() -> R.string.plugins_native_builtin_subagent_models_invalid
            enabled && models.isEmpty() -> R.string.plugins_native_builtin_subagent_models_required
            else -> return true
        }
        _state.update { it.copy(error = context.getString(error)) }
        return false
    }

    // The Web switch changes providers, not whether the search plugin is mounted.
    fun setBuiltInWebSearchApi(namespace: SettingsNamespaceView, enabled: Boolean) {
        if (namespace.ns != WEB_SETTINGS) return
        val search = if (enabled) DEEPSEEK_SEARCH_API else "deepseek-official"
        val fetch = if (enabled) "deepseek-fetch-api" else "http"
        val base = namespace.base as? JsonObject
        val edits = listOf("searchProvider" to search, "fetchProvider" to fetch).map { (field, provider) ->
            val value = JsonPrimitive(provider)
            if (base?.get(field) == value) SettingsPathOpView.Unset(listOf(field))
            else SettingsPathOpView.Set(listOf(field), value)
        }
        mutateSettings(namespace, edits)
    }

    fun setBuiltInSubagentModelSelection(namespace: SettingsNamespaceView, enabled: Boolean) {
        if (namespace.ns != SUBAGENT_MODEL_SETTINGS) return
        val allowedModels = (namespace.value as? JsonObject)?.get("allowedModels") as? JsonArray
        if (enabled && (allowedModels.isNullOrEmpty() || !allowedModels.hasUniqueModelRoutes())) return
        mutateSettings(namespace, listOf(
            SettingsPathOpView.Set(listOf("enabled"), JsonPrimitive(enabled)),
            SettingsPathOpView.Set(listOf("allowedModels"), allowedModels ?: JsonArray(emptyList())),
        ))
    }

    /** Set the route a Subagent uses when its delegation names none; absent inherits the parent route. */
    fun setSubagentDefaultModel(namespace: SettingsNamespaceView, route: Pair<String, String>?) {
        if (namespace.ns != SUBAGENT_MODEL_SETTINGS) return
        if (route != null && (route.first.isBlank() || route.second.isBlank())) return
        val value = route?.let { (provider, model) ->
            JsonObject(mapOf("provider" to JsonPrimitive(provider), "model" to JsonPrimitive(model)))
        }
        val base = (namespace.base as? JsonObject)?.get("defaultModel")
        // A route equal to the deployment default needs no user-layer entry.
        val op = when {
            value == null || value == base -> SettingsPathOpView.Unset(listOf("defaultModel"))
            else -> SettingsPathOpView.Set(listOf("defaultModel"), value)
        }
        mutateSettings(namespace, listOf(op))
    }

    /** Commit the allowance and its mode together; an empty selection must turn the mode off. */
    fun setSubagentModels(namespace: SettingsNamespaceView, selected: Set<Pair<String, String>>) {
        if (namespace.ns != SUBAGENT_MODEL_SETTINGS || selected.any { (provider, model) -> provider.isBlank() || model.isBlank() }) return
        val current = (namespace.value as? JsonObject)?.get("allowedModels") ?: JsonArray(emptyList())
        if (current !is JsonArray || !current.hasUniqueModelRoutes()) return
        val existing = current.associateBy { route ->
            val fields = route as JsonObject
            (fields.getValue("provider") as JsonPrimitive).content to (fields.getValue("model") as JsonPrimitive).content
        }
        val advertised = _state.value.modelCatalog?.groups.orEmpty().flatMap { group ->
            group.models.map { group.id to it.id }
        }.toSet()
        val additions = selected - existing.keys
        if (!advertised.containsAll(additions)) return
        val next = JsonArray(existing.filterKeys { it in selected }.values.toList() + additions.map { (provider, model) ->
            JsonObject(mapOf("provider" to JsonPrimitive(provider), "model" to JsonPrimitive(model)))
        })
        mutateSettings(namespace, listOf(
            SettingsPathOpView.Set(listOf("enabled"), JsonPrimitive(next.isNotEmpty())),
            SettingsPathOpView.Set(listOf("allowedModels"), next),
        ))
    }

    internal fun webCredentialLease(section: SettingsNamespaceView): WebCredentialLease? {
        val settings = _state.value.settings
        val generation = settingsGeneration ?: return null
        val ref = webCredentialRef(settings) ?: return null
        if (!sameHost() || generation !== connectionManager.generation ||
            settings?.writable != true || webCredentialNamespace(settings) != section.ns ||
            settings.namespaces.firstOrNull { it.ns == section.ns } !== section ||
            _state.value.webCredentialRef != ref || _state.value.webCredential?.writable != true) return null
        return WebCredentialLease(generation, section.ns, ref, section.revision, section)
    }

    /** A literal is accepted only as an input to the Host credential API; never publish it. */
    internal fun setWebSearchCredential(value: String, lease: WebCredentialLease) {
        if (value.isBlank()) return
        viewModelScope.launch {
            operations.withLock {
                val api = connectionManager.connectedApi
                val snapshot = _state.value
                val ref = webCredentialRef(snapshot.settings)
                if (!sameHost() || api == null || ref == null ||
                    webCredentialNamespace(snapshot.settings) != lease.namespace || ref != lease.ref ||
                    snapshot.settings?.namespaces?.firstOrNull { it.ns == lease.namespace } !== lease.section ||
                    lease.section.revision != lease.revision || snapshot.webCredentialRef != ref ||
                    snapshot.webCredential?.writable != true || snapshot.settings?.writable != true ||
                    settingsGeneration !== lease.generation || lease.generation !== connectionManager.generation
                ) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_config_changed)) }
                    return@withLock
                }
                _state.update { it.copy(busy = true, error = null) }
                val result = api.credentialsSet(ref, value)
                // Never include server-supplied error text: a provider may include submitted material.
                if (result is RpcResult.Err) _state.update {
                    it.copy(error = context.getString(R.string.plugins_native_config_changed))
                }
                if (sameHost() && api === connectionManager.connectedApi &&
                    settingsGeneration === connectionManager.generation &&
                    webCredentialRef(_state.value.settings) == ref &&
                    webCredentialNamespace(_state.value.settings) == lease.namespace &&
                    _state.value.settings?.namespaces?.firstOrNull { it.ns == lease.namespace } === lease.section &&
                    settingsGeneration === lease.generation
                ) {
                    val description = api.credentialsDescribe(listOf(ref))
                    if (description is RpcResult.Ok && webCredentialRef(_state.value.settings) == ref &&
                        webCredentialNamespace(_state.value.settings) == lease.namespace &&
                        _state.value.settings?.namespaces?.firstOrNull { it.ns == lease.namespace } === lease.section &&
                        settingsGeneration === lease.generation &&
                        api === connectionManager.connectedApi && settingsGeneration === connectionManager.generation
                    ) _state.update { it.copy(webCredentialRef = ref, webCredential = description.value[ref]) }
                }
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private fun mutateSettings(namespace: SettingsNamespaceView, ops: List<SettingsPathOpView>) {
        viewModelScope.launch {
            operations.withLock {
                _state.update { it.copy(busy = true, error = null, message = null) }
                val api = connectionManager.connectedApi
                val current = _state.value.settings?.namespaces?.firstOrNull { it.ns == namespace.ns }
                // A restarted Host can reuse a settings revision from its previous process.
                if (!sameHost() || api == null || current !== namespace || settingsGeneration == null ||
                    settingsGeneration !== connectionManager.generation ||
                    _state.value.settings?.writable != true
                ) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_config_changed)) }
                } else {
                    when (val result = api.settingsMutate(namespace.ns, ops, namespace.revision)) {
                        is RpcResult.Ok -> {
                            _state.update { state ->
                                state.copy(settings = state.settings?.copy(namespaces = state.settings.namespaces.map {
                                    if (it.ns == namespace.ns) result.value else it
                                }), message = context.getString(R.string.plugins_native_status_applied))
                            }
                            loadFromHost()
                        }
                        is RpcResult.Err -> {
                            _state.update { it.copy(error = "${result.error.code}: ${result.error.message}") }
                            // A conflict requires a fresh snapshot and a new explicit user action.
                            val fresh = api.settingsDescribe()
                            if (fresh is RpcResult.Ok && sameHost() &&
                                settingsGeneration === connectionManager.generation && api === connectionManager.connectedApi
                            ) {
                                _state.update { it.copy(settings = fresh.value, webCredentialRef = null, webCredential = null) }
                                refreshSpecialSettings(api, settingsGeneration ?: return@withLock, fresh.value)
                            }
                        }
                    }
                }
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** Whether the served settings declare the provider-menu billing fields; older Hosts keep the API switch. */
    private fun webProviderSchemaCurrent(settings: SettingsDescribeValue?): Boolean {
        val api = settings?.namespaces?.firstOrNull { it.ns == WEB_API_SETTINGS } ?: return false
        val fields = (SettingsSchema(api.schema).root?.get("dict") as? JsonObject)?.keys.orEmpty()
        return "searchBilling" in fields || "fetchBilling" in fields
    }

    private suspend fun refreshSpecialSettings(api: dev.dsh.mobile.mesh.core.wire.DshApiClient, generation: HostGeneration, settings: SettingsDescribeValue?) {
        val webServed = settings?.namespaces?.any { it.ns == WEB_SETTINGS } == true
        val providers = if (webServed) api.webListProviders() else null
        val providerList = (providers as? RpcResult.Ok)?.value
        // The provider menu needs the Host list. A failed read on a provider-menu Host keeps
        // that page with a retry; a Host without the route keeps the legacy API switch.
        val providerForm = when {
            !webServed -> false
            providerList != null -> true
            else -> webProviderSchemaCurrent(settings)
        }
        val ref = webCredentialRef(settings, providerForm)
        val catalog = if (settings?.namespaces?.any { it.ns == SUBAGENT_MODEL_SETTINGS } == true)
            api.modelCatalog() else null
        val cotServed = settings?.namespaces?.any { it.ns == COT_TRANSLATION_SETTINGS } == true
        val cot = if (cotServed) api.cotTranslationLimits() else null
        val credential = ref?.let { api.credentialsDescribe(listOf(it)) }
        if (!sameHost() || api !== connectionManager.connectedApi ||
            settingsGeneration !== generation || generation !== connectionManager.generation ||
            _state.value.settings !== settings) return
        _state.update { it.copy(
            modelCatalog = (catalog as? RpcResult.Ok)?.value,
            modelCatalogUnavailable = catalog is RpcResult.Err,
            webCredentialRef = ref,
            webCredential = (credential as? RpcResult.Ok)?.value?.get(ref),
            webProviders = providerList,
            webProvidersFailed = providerForm && providers is RpcResult.Err,
            webProviderForm = providerForm,
            cotTranslation = (cot as? RpcResult.Ok)?.value,
            cotTranslationFailed = cotServed && cot is RpcResult.Err,
        ) }
    }

    /** Re-read the provider list and credential after a failed Web search settings read. */
    fun retryWebProviders() {
        viewModelScope.launch {
            val api = connectionManager.connectedApi ?: return@launch
            val generation = connectionManager.generation ?: return@launch
            if (!sameHost() || settingsGeneration != generation) return@launch
            refreshSpecialSettings(api, generation, _state.value.settings)
        }
    }

    private suspend fun loadFromHost() {
        hostLoaded = false
        settingsGeneration = null
        val generation = connectionManager.generation
        val target = _state.value.target
        val unavailable = context.getString(R.string.plugins_native_connection_unavailable)
        fun clearSnapshot(error: String) {
            _state.update { it.copy(bundles = emptyList(), plugins = emptyList(), settings = null,
                modelCatalog = null, modelCatalogUnavailable = false, webCredentialRef = null, webCredential = null,
                webProviders = null, webProvidersFailed = false, webProviderForm = null,
                cotTranslation = null, cotTranslationFailed = false,
                versionExemptions = null, inspection = null, inspectionSpec = null,
                pendingBuilds = emptyList(), pendingInstallSpec = null,
                versionList = null, versionListBundleName = null,
                connectorsAvailable = null, connectorsRevision = null, customServers = emptyList(),
                connectorsError = null, serverForm = null, probeServer = null, probeBusy = false, probeResult = null,
                importSources = null, importBusy = false, importResults = null,
                accountsAvailable = null, connectorAccounts = emptyList(), accountsError = null, connectorAuth = null,
                error = error) }
        }
        val api = connectionManager.connectedApi
        if (api == null || generation == null || target == null || target != currentTarget()) {
            clearSnapshot(unavailable)
            return
        }
        val bundles = api.listPluginManagerBundles()
        if (bundles is RpcResult.Err) {
            clearSnapshot("${bundles.error.code}: ${bundles.error.message}")
            return
        }
        val plugins = api.listPluginManagerPlugins()
        val settings = api.settingsDescribe()
        val exemptions = api.listPluginManagerVersionExemptions()
        if (target != currentTarget() || api !== connectionManager.connectedApi || generation !== connectionManager.generation) {
            clearSnapshot(unavailable)
            return
        }
        hostLoaded = true
        settingsGeneration = generation
        _state.update { it.copy(
            bundles = (bundles as RpcResult.Ok).value,
            plugins = (plugins as? RpcResult.Ok)?.value.orEmpty(),
            settings = (settings as? RpcResult.Ok)?.value,
            modelCatalog = null, modelCatalogUnavailable = false, webCredentialRef = null, webCredential = null,
            webProviders = null, webProvidersFailed = false, webProviderForm = null,
            cotTranslation = null, cotTranslationFailed = false,
            versionExemptions = (exemptions as? RpcResult.Ok)?.value,
            error = it.error ?: (plugins as? RpcResult.Err)?.error?.let { error -> "${error.code}: ${error.message}" },
        ) }
        refreshSpecialSettings(api, generation, (settings as? RpcResult.Ok)?.value)
        startConnectorStreams(generation, target)
    }

    // ------------------------------------------------------------------ connectors / MCP servers

    /**
     * Watch the custom MCP server rows and connector accounts for one connection generation.
     *
     * Only the structured missing-route evidence (`gateway/invocation-unavailable` naming the
     * endpoint) marks a capability absent and hides its section; any other failure leaves the last
     * state alone. Both streams are replaced on refresh and when the generation changes.
     */
    private fun startConnectorStreams(generation: HostGeneration, target: Pair<String, String>) {
        if (connectorsGeneration === generation) return
        connectorsStream?.cancel()
        accountsStream?.cancel()
        connectorsGeneration = generation
        connectorsStream = viewModelScope.launch {
            try {
                generation.mux.connectorsWatchServers().collect { list ->
                    if (connectionManager.generation !== generation || _state.value.target != target) return@collect
                    _state.update { state ->
                        state.copy(
                            connectorsAvailable = list.available,
                            connectorsRevision = list.revision,
                            customServers = if (list.available) list.servers else emptyList(),
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (connectionManager.generation !== generation) return@launch
                val error = (failure as? RemoteStreamException)?.error
                if (error != null && missingRemoteEndpoint(error.code, error.details, "connectors/watchServers")) {
                    _state.update { it.copy(connectorsAvailable = false, customServers = emptyList()) }
                }
            }
        }
        accountsStream = viewModelScope.launch {
            try {
                generation.mux.connectorAccountsWatch().collect { view ->
                    if (connectionManager.generation !== generation || _state.value.target != target) return@collect
                    _state.update { it.copy(accountsAvailable = true, connectorAccounts = view.accounts) }
                    followAccountOperations(view.accounts)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (connectionManager.generation !== generation) return@launch
                val error = (failure as? RemoteStreamException)?.error
                if (error != null && missingRemoteEndpoint(error.code, error.details, "connectorAccounts/watch")) {
                    _state.update { it.copy(accountsAvailable = false, connectorAccounts = emptyList()) }
                }
            }
        }
    }

    private fun stopConnectorStreams() {
        connectorsStream?.cancel()
        connectorsStream = null
        accountsStream?.cancel()
        accountsStream = null
        connectorsGeneration = null
        followedAccount = null
        openedAuthorization = null
    }

    /** Open the authorization page once for the operation this client started; report its result notice. */
    private fun followAccountOperations(accounts: List<ConnectorAccountEntry>) {
        val followed = followedAccount ?: return
        val entry = accounts.firstOrNull { it.key == followed.first }
        val operation = entry?.operation?.takeIf { it.id == followed.second }
        if (operation != null) {
            val url = operation.authorizationUrl
            if (url != null && openedAuthorization != operation.id) {
                openedAuthorization = operation.id
                viewModelScope.launch { prepareConnectorAuth(url) }
            }
        }
        val result = entry?.result?.takeIf { it.id == followed.second }
        if (result != null) {
            followedAccount = null
            result.notice?.let { notice ->
                _state.update { it.copy(message = notice.resolve(java.util.Locale.getDefault().toLanguageTag())) }
            }
        }
    }

    /** A confused or refused connector write: conflict is the list moved on, refused is the Host's text. */
    private fun connectorError(error: RpcError): String = when (error.code) {
        "connectors/conflict" -> context.getString(R.string.connectors_conflict)
        "connectors/refused" -> error.message
        else -> "${error.code}: ${error.message}"
    }

    fun openConnectorServerForm(server: ConnectorsCustomServer? = null) {
        val draft = if (server == null) {
            ConnectorsServerDraft()
        } else {
            connectorDraftFromServer(server) ?: run {
                _state.update { it.copy(connectorsError = context.getString(R.string.connectors_server_not_editable)) }
                return
            }
        }
        _state.update { it.copy(serverForm = ConnectorServerForm(editingId = server?.id, draft = draft),
            connectorsError = null) }
    }

    fun updateConnectorDraft(draft: ConnectorsServerDraft) {
        _state.update { state -> state.copy(serverForm = state.serverForm?.copy(draft = draft, error = null)) }
    }

    fun closeConnectorServerForm() {
        _state.update { it.copy(serverForm = null) }
    }

    fun saveConnectorServer() {
        val form = _state.value.serverForm ?: return
        if (form.busy) return
        viewModelScope.launch {
            operations.withLock {
                val api = connectionManager.connectedApi
                if (!sameHost() || api == null) {
                    _state.update { it.copy(serverForm = it.serverForm?.copy(
                        error = context.getString(R.string.plugins_native_connection_unavailable))) }
                    return@withLock
                }
                val revision = _state.value.connectorsRevision
                if (revision == null) {
                    _state.update { it.copy(serverForm = it.serverForm?.copy(
                        error = context.getString(R.string.connectors_conflict))) }
                    return@withLock
                }
                _state.update { it.copy(serverForm = it.serverForm?.copy(busy = true, error = null)) }
                when (val result = api.connectorsSaveServer(form.draft, revision, form.editingId)) {
                    is RpcResult.Ok -> _state.update { it.copy(serverForm = null, connectorsError = null) }
                    is RpcResult.Err -> _state.update { it.copy(serverForm = it.serverForm?.copy(
                        busy = false, error = connectorError(result.error))) }
                    null -> _state.update { it.copy(serverForm = it.serverForm?.copy(
                        busy = false, error = context.getString(R.string.plugins_native_connection_unavailable))) }
                }
                _state.update { if (it.serverForm != null) it.copy(serverForm = it.serverForm!!.copy(busy = false)) else it }
            }
        }
    }

    fun removeConnectorServer(server: ConnectorsCustomServer) {
        connectorMutation({ api, revision -> api.connectorsRemoveServer(server.id, revision) })
    }

    fun setConnectorServerEnabled(server: ConnectorsCustomServer, enabled: Boolean) {
        connectorMutation({ api, revision -> api.connectorsSetServerEnabled(server.id, enabled, revision) })
    }

    private fun connectorMutation(request: suspend (DshApiClient, String) -> RpcResult<JsonElement>) {
        viewModelScope.launch {
            operations.withLock {
                val api = connectionManager.connectedApi
                if (!sameHost() || api == null) {
                    _state.update { it.copy(connectorsError =
                        context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                val revision = _state.value.connectorsRevision
                if (revision == null) {
                    _state.update { it.copy(connectorsError = context.getString(R.string.connectors_conflict)) }
                    return@withLock
                }
                _state.update { it.copy(connectorsError = null) }
                when (val result = request(api, revision)) {
                    is RpcResult.Ok -> _state.update { it.copy(connectorsError = null) }
                    is RpcResult.Err -> _state.update { it.copy(connectorsError = connectorError(result.error)) }
                    null -> _state.update { it.copy(connectorsError =
                        context.getString(R.string.plugins_native_connection_unavailable)) }
                }
            }
        }
    }

    fun probeConnectorServer(server: ConnectorsCustomServer) {
        viewModelScope.launch {
            operations.withLock {
                val api = connectionManager.connectedApi
                if (!sameHost() || api == null) {
                    _state.update { it.copy(connectorsError =
                        context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                _state.update { it.copy(probeBusy = true, probeServer = server.name, probeResult = null,
                    connectorsError = null) }
                when (val result = api.mcpManagerProbe(server.name)) {
                    is RpcResult.Ok -> _state.update { it.copy(probeResult = result.value, probeBusy = false) }
                    is RpcResult.Err -> _state.update { it.copy(probeBusy = false,
                        connectorsError = "${result.error.code}: ${result.error.message}") }
                    null -> _state.update { it.copy(probeBusy = false) }
                }
            }
        }
    }

    fun scanConnectorImports() {
        viewModelScope.launch {
            operations.withLock {
                val api = connectionManager.connectedApi
                if (!sameHost() || api == null) {
                    _state.update { it.copy(connectorsError =
                        context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                _state.update { it.copy(importBusy = true, importSources = null, importResults = null,
                    connectorsError = null) }
                when (val result = api.connectorsScanImports()) {
                    is RpcResult.Ok -> _state.update { it.copy(importSources = result.value, importBusy = false) }
                    is RpcResult.Err -> _state.update { it.copy(importBusy = false,
                        connectorsError = "${result.error.code}: ${result.error.message}") }
                    null -> _state.update { it.copy(importBusy = false) }
                }
            }
        }
    }

    fun importConnectorServers(picks: List<ConnectorsImportPick>) {
        if (picks.isEmpty()) return
        viewModelScope.launch {
            operations.withLock {
                val api = connectionManager.connectedApi
                if (!sameHost() || api == null) {
                    _state.update { it.copy(connectorsError =
                        context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                _state.update { it.copy(importBusy = true, importResults = null, connectorsError = null) }
                when (val result = api.connectorsImportServers(picks)) {
                    is RpcResult.Ok -> _state.update { it.copy(importResults = result.value, importBusy = false) }
                    is RpcResult.Err -> _state.update { it.copy(importBusy = false,
                        connectorsError = "${result.error.code}: ${result.error.message}") }
                    null -> _state.update { it.copy(importBusy = false) }
                }
            }
        }
    }

    fun closeConnectorImports() {
        _state.update { it.copy(importSources = null, importResults = null, importBusy = false) }
    }

    fun startConnectorAccount(key: String, operation: String) {
        viewModelScope.launch {
            operations.withLock {
                val api = connectionManager.connectedApi
                if (!sameHost() || api == null) {
                    _state.update { it.copy(accountsError =
                        context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                when (val result = api.connectorAccountsStart(key, operation)) {
                    is RpcResult.Ok -> {
                        followedAccount = key to result.value
                        openedAuthorization = null
                        _state.update { it.copy(accountsError = null) }
                        followAccountOperations(_state.value.connectorAccounts)
                    }
                    is RpcResult.Err -> _state.update { it.copy(accountsError =
                        "${result.error.code}: ${result.error.message}") }
                    null -> _state.update { it.copy(accountsError =
                        context.getString(R.string.plugins_native_connection_unavailable)) }
                }
            }
        }
    }

    fun cancelConnectorAccount(key: String, id: String) {
        viewModelScope.launch {
            operations.withLock {
                val api = connectionManager.connectedApi
                if (!sameHost() || api == null) {
                    _state.update { it.copy(accountsError =
                        context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                when (val result = api.connectorAccountsCancel(key, id)) {
                    is RpcResult.Ok -> _state.update { it.copy(accountsError = null) }
                    is RpcResult.Err -> _state.update { it.copy(accountsError =
                        "${result.error.code}: ${result.error.message}") }
                    null -> _state.update { it.copy(accountsError =
                        context.getString(R.string.plugins_native_connection_unavailable)) }
                }
            }
        }
    }

    /** Open one connector authorization page in the app's origin-rewriting WebView. */
    fun openConnectorAuthorization(url: String?) {
        if (url.isNullOrBlank()) return
        viewModelScope.launch { prepareConnectorAuth(url) }
    }

    private suspend fun prepareConnectorAuth(authorizationUrl: String) {
        val hostState = connectionManager.state.value
        val host = hostState.host
        if (hostState.phase != ConnectionPhase.CONNECTED || host == null || connectionManager.connectedApi == null) {
            _state.update { it.copy(accountsError = context.getString(R.string.plugins_native_connection_unavailable)) }
            return
        }
        try {
            connectionManager.refreshLaunchTokenFromHost()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A Host without token login, or a transient failure, keeps the stored launch token.
        }
        val current = connectionManager.state.value
        val currentHost = current.host ?: host
        if (current.phase != ConnectionPhase.CONNECTED) {
            _state.update { it.copy(accountsError = context.getString(R.string.plugins_native_connection_unavailable)) }
            return
        }
        val base = connectionManager.pairingBaseUrl(currentHost)
        val loginUrl = harnessWebUrl(base, currentHost.launchToken)
        val api = connectionManager.connectedApi
        var hostOrigin: String? = null
        if (api != null) {
            (api.remoteConnectionStatus(null) as? RpcResult.Ok)?.value?.url?.let { hostOrigin = originOf(it) }
            if (hostOrigin == null) {
                (api.remoteConnectionLoginUrl() as? RpcResult.Ok)?.value?.let { hostOrigin = originOf(it) }
            }
        }
        val route = ConnectorAuthRoute(hostOrigin.orEmpty(), base)
        _state.update { it.copy(
            connectorAuth = ConnectorAuthLaunch(authorizationUrl, route, loginUrl),
            accountsError = null,
        ) }
    }

    fun closeConnectorAuth() {
        _state.update { it.copy(connectorAuth = null) }
    }

    fun clearMessage() { _state.update { it.copy(message = null, error = null) } }
}
