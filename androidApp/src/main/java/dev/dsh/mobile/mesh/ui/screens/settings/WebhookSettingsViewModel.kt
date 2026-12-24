package dev.dsh.mobile.mesh.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.missingUnaryRemoteEndpoint
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.dto.CredentialInfo
import dev.dsh.mobile.mesh.core.wire.dto.PluginFiberPhase
import dev.dsh.mobile.mesh.core.wire.dto.PluginInventoryEntry
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerPluginInfo
import dev.dsh.mobile.mesh.core.wire.dto.SettingsNamespaceView
import dev.dsh.mobile.mesh.core.wire.dto.SettingsPathOpView
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

internal const val WEBHOOK_RUNTIME_MODULE = "@deepseek-ai/dsh-webhook"
internal const val WEBHOOK_GITHUB_MODULE = "@deepseek-ai/dsh-webhook-github"
private val WEBHOOK_GITHUB_FIELDS = listOf("source", "path", "secretEnv", "maxBodyBytes")

/** One Webhook runtime or provider adapter joined across inventory, manager and settings views. */
internal data class WebhookModule(
    val entryId: String,
    /** Empty when only a matching settings schema identified the adapter (older Hosts). */
    val moduleName: String,
    val enabled: Boolean,
    val phase: PluginFiberPhase?,
    val diagnostic: String?,
    /** True only when a managed-profile entry reports a writable toggle target. */
    val toggleable: Boolean,
    val readOnlyReason: String?,
    val namespace: SettingsNamespaceView?,
    /** Current credential reference from the adapter config; never a secret value. */
    val secretRef: String?,
) {
    val isInferred: Boolean get() = moduleName.isEmpty()
    val isRuntime: Boolean get() = moduleName == WEBHOOK_RUNTIME_MODULE
    val isGithubAdapter: Boolean get() = moduleName == WEBHOOK_GITHUB_MODULE || isInferred
}

internal data class WebhookCatalog(
    val adapters: List<WebhookModule>,
    val runtimes: List<WebhookModule>,
)

internal data class WebhookSettingsUiState(
    val loading: Boolean = false,
    val busy: Boolean = false,
    val loaded: Boolean = false,
    val writable: Boolean? = null,
    val adapters: List<WebhookModule> = emptyList(),
    val runtimes: List<WebhookModule> = emptyList(),
    val credentials: Map<String, CredentialInfo> = emptyMap(),
    val credentialsLoaded: Boolean = false,
    val credentialsUnavailable: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

/** The credential reference a webhook adapter's config names, or null when unset/invalid. */
internal fun webhookSecretRef(namespace: SettingsNamespaceView): String? =
    namespace.stringValue("secretEnv")?.takeIf { it.isNotBlank() }

/**
 * Recognize the webhook-github adapter schema for Hosts that do not expose plugin inventory.
 * The four required fields are the adapter's complete published Config shape.
 */
internal fun isWebhookGithubConfigSchema(namespace: SettingsNamespaceView): Boolean = runCatching {
    val root = SettingsSchema(namespace.schema).root ?: return false
    val fields = root["dict"] as? JsonObject ?: return false
    WEBHOOK_GITHUB_FIELDS.all(fields::containsKey)
}.getOrDefault(false)

/**
 * Project the Host-owned facts into adapter and runtime rows.
 *
 * Inventory and the managed-profile plugin list identify modules by exact package name; a
 * schema-only match is a fallback for old Hosts lacking plugin inventory. No row is inferred
 * from a version string.
 */
internal fun buildWebhookCatalog(
    inventory: List<PluginInventoryEntry>,
    managed: List<PluginManagerPluginInfo>,
    namespaces: List<SettingsNamespaceView>,
): WebhookCatalog {
    val inventoryById = inventory.associateBy { it.entryId }
    val managedById = managed.associateBy { it.entryId }
    val namespacesById = namespaces.associateBy { it.ns }
    val ids = LinkedHashSet<String>().apply {
        addAll(inventory.map { it.entryId })
        addAll(managed.map { it.entryId })
    }
    val modules = ids.mapNotNull { entryId ->
        val managedRow = managedById[entryId]
        val inventoryRow = inventoryById[entryId]
        val moduleName = managedRow?.moduleName ?: inventoryRow?.moduleName ?: return@mapNotNull null
        if (moduleName != WEBHOOK_GITHUB_MODULE && moduleName != WEBHOOK_RUNTIME_MODULE) return@mapNotNull null
        val namespace = namespacesById[entryId]
        WebhookModule(
            entryId = entryId,
            moduleName = moduleName,
            enabled = managedRow?.enabled ?: inventoryRow?.enabled ?: false,
            phase = managedRow?.fiberPhase ?: inventoryRow?.fiberPhase,
            diagnostic = (managedRow?.diagnostic ?: inventoryRow?.diagnostic)?.takeIf { it.isNotBlank() },
            toggleable = managedRow?.patchId != null && managedRow.readOnlyReason == null,
            readOnlyReason = managedRow?.readOnlyReason,
            namespace = namespace,
            secretRef = namespace?.let(::webhookSecretRef),
        )
    }.toMutableList()
    // A Host may serve a webhook-github Config namespace while plugin inventory is unavailable.
    val listedIds = ids
    namespaces.forEach { namespace ->
        if (namespace.ns !in listedIds && isWebhookGithubConfigSchema(namespace)) {
            modules += WebhookModule(
                entryId = namespace.ns,
                moduleName = "",
                enabled = true,
                phase = null,
                diagnostic = null,
                toggleable = false,
                readOnlyReason = null,
                namespace = namespace,
                secretRef = webhookSecretRef(namespace),
            )
        }
    }
    return WebhookCatalog(
        adapters = modules.filter { it.isGithubAdapter }.sortedBy { it.entryId },
        runtimes = modules.filter { it.isRuntime }.sortedBy { it.entryId },
    )
}

/**
 * Host-backed Webhook management.
 *
 * The upstream runtime owns no rule or delivery API; this screen manages the active
 * `@deepseek-ai/dsh-webhook-github` adapter Config namespaces, the managed-profile entries that
 * carry them, and the Host credential reference each adapter names for its signing secret.
 */
@HiltViewModel
internal class WebhookSettingsViewModel @Inject constructor(
    private val manager: ConnectionManager,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(WebhookSettingsUiState())
    val state: StateFlow<WebhookSettingsUiState> = _state.asStateFlow()
    private val operations = Mutex()
    private var loaded: HostSettingsConnection? = null

    fun refresh() {
        viewModelScope.launch {
            operations.withLock {
                _state.update { it.copy(loading = true, error = null, message = null) }
                load()
            }
        }
    }

    private suspend fun load() {
        val connection = manager.hostSettingsConnection()
        if (connection == null) {
            loaded = null
            _state.update {
                it.copy(
                    loading = false, loaded = false, writable = null,
                    adapters = emptyList(), runtimes = emptyList(),
                    credentials = emptyMap(), credentialsLoaded = false, credentialsUnavailable = false,
                    error = context.getString(R.string.plugins_native_connection_unavailable),
                )
            }
            return
        }
        val (settingsResult, inventoryResult, managedResult) = coroutineScope {
            val settings = async { connection.api.settingsDescribe() }
            val inventory = async { connection.api.pluginInventoryList() }
            val managed = async { connection.api.listPluginManagerPlugins() }
            Triple(settings.await(), inventory.await(), managed.await())
        }
        if (!connection.isCurrent(manager)) {
            loaded = null
            _state.value = WebhookSettingsUiState()
            return
        }
        if (settingsResult is RpcResult.Err) {
            loaded = null
            _state.update {
                it.copy(
                    loading = false, loaded = false, writable = null, adapters = emptyList(),
                    runtimes = emptyList(), credentials = emptyMap(),
                    credentialsLoaded = false, credentialsUnavailable = false,
                    error = settingsResult.describeFailure(),
                )
            }
            return
        }
        val settings = (settingsResult as RpcResult.Ok).value
        val inventory = (inventoryResult as? RpcResult.Ok)?.value?.entries.orEmpty()
        val managed = (managedResult as? RpcResult.Ok)?.value.orEmpty()
        val catalog = buildWebhookCatalog(inventory, managed, settings.namespaces)
        val refs = catalog.adapters.mapNotNull { it.secretRef }.distinct()
        val credentialsResult = if (refs.isEmpty()) null else connection.api.credentialsDescribe(refs)
        if (!connection.isCurrent(manager)) {
            loaded = null
            _state.value = WebhookSettingsUiState()
            return
        }
        loaded = connection
        _state.update { state ->
            state.copy(
                loading = false, loaded = true, writable = settings.writable,
                adapters = catalog.adapters, runtimes = catalog.runtimes,
                credentials = (credentialsResult as? RpcResult.Ok)?.value.orEmpty(),
                credentialsLoaded = refs.isEmpty() || credentialsResult is RpcResult.Ok,
                credentialsUnavailable = credentialsResult is RpcResult.Err,
                error = null,
            )
        }
    }

    fun updateSetting(namespace: SettingsNamespaceView, path: List<String>, value: kotlinx.serialization.json.JsonElement) {
        mutateSettings(namespace, listOf(SettingsPathOpView.Set(path, value)))
    }

    fun resetSetting(namespace: SettingsNamespaceView, path: List<String>) {
        mutateSettings(namespace, listOf(SettingsPathOpView.Unset(path)))
    }

    private fun mutateSettings(namespace: SettingsNamespaceView, ops: List<SettingsPathOpView>) {
        viewModelScope.launch {
            operations.withLock {
                val connection = loaded
                val current = _state.value.adapters.firstOrNull { it.namespace?.ns == namespace.ns }?.namespace
                if (connection == null || !connection.isCurrent(manager) || current !== namespace ||
                    _state.value.writable != true
                ) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_config_changed)) }
                    return@withLock
                }
                _state.update { it.copy(busy = true, error = null, message = null) }
                when (val result = connection.api.settingsMutate(namespace.ns, ops, namespace.revision)) {
                    is RpcResult.Ok -> {
                        if (!connection.isCurrent(manager)) {
                            loaded = null
                            _state.value = WebhookSettingsUiState()
                            return@withLock
                        }
                        val updated = result.value
                        val ref = webhookSecretRef(updated)
                        _state.update { state ->
                            state.copy(
                                adapters = state.adapters.map { adapter ->
                                    if (adapter.entryId == updated.ns) {
                                        adapter.copy(namespace = updated, secretRef = ref)
                                    } else adapter
                                },
                                busy = false,
                                message = context.getString(R.string.plugins_native_status_applied),
                            )
                        }
                        if (ref != null) {
                            val description = connection.api.credentialsDescribe(listOf(ref))
                            if (connection.isCurrent(manager)) {
                                _state.update { state ->
                                    state.copy(
                                        credentials = (description as? RpcResult.Ok)?.value?.let {
                                            state.credentials + it
                                        } ?: state.credentials,
                                        credentialsLoaded = description is RpcResult.Ok,
                                        credentialsUnavailable = description is RpcResult.Err,
                                    )
                                }
                            }
                        }
                    }
                    is RpcResult.Err -> {
                        load()
                        _state.update { it.copy(busy = false, error = result.describeFailure()) }
                    }
                }
            }
        }
    }

    /** Store the adapter's signing secret in the Host credential store; never keep it locally. */
    fun setCredential(ref: String, value: String) {
        if (ref.isBlank() || value.isBlank()) return
        viewModelScope.launch {
            operations.withLock {
                val connection = loaded
                if (connection == null || !connection.isCurrent(manager)) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                _state.update { it.copy(busy = true, error = null, message = null) }
                when (connection.api.credentialsSet(ref, value)) {
                    is RpcResult.Ok -> {
                        if (!connection.isCurrent(manager)) {
                            loaded = null
                            _state.value = WebhookSettingsUiState()
                            return@withLock
                        }
                        val description = connection.api.credentialsDescribe(listOf(ref))
                        if (!connection.isCurrent(manager)) {
                            loaded = null
                            _state.value = WebhookSettingsUiState()
                            return@withLock
                        }
                        _state.update { state ->
                            state.copy(
                                busy = false,
                                message = context.getString(R.string.webhooks_secret_saved),
                                credentials = (description as? RpcResult.Ok)?.value?.let {
                                    state.credentials + it
                                } ?: state.credentials,
                                credentialsLoaded = description is RpcResult.Ok,
                                credentialsUnavailable = description is RpcResult.Err,
                            )
                        }
                    }
                    is RpcResult.Err -> _state.update {
                        // Deliberately avoid echoing Host/provider text that could contain input.
                        it.copy(busy = false, error = context.getString(R.string.webhooks_secret_failed))
                    }
                }
            }
        }
    }

    /** Clear the adapter's signing secret from the Host credential store. */
    fun clearCredential(ref: String) {
        if (ref.isBlank()) return
        viewModelScope.launch {
            operations.withLock {
                val connection = loaded
                if (connection == null || !connection.isCurrent(manager)) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                _state.update { it.copy(busy = true, error = null, message = null) }
                when (connection.api.credentialsUnset(ref)) {
                    is RpcResult.Ok -> {
                        if (!connection.isCurrent(manager)) {
                            loaded = null
                            _state.value = WebhookSettingsUiState()
                            return@withLock
                        }
                        val description = connection.api.credentialsDescribe(listOf(ref))
                        if (!connection.isCurrent(manager)) {
                            loaded = null
                            _state.value = WebhookSettingsUiState()
                            return@withLock
                        }
                        _state.update { state ->
                            state.copy(
                                busy = false,
                                message = context.getString(R.string.webhooks_secret_cleared),
                                credentials = (description as? RpcResult.Ok)?.value?.let {
                                    state.credentials + it
                                } ?: state.credentials,
                                credentialsLoaded = description is RpcResult.Ok,
                                credentialsUnavailable = description is RpcResult.Err,
                            )
                        }
                    }
                    is RpcResult.Err -> _state.update {
                        it.copy(busy = false, error = context.getString(R.string.webhooks_secret_clear_failed))
                    }
                }
            }
        }
    }

    /** Toggle one Webhook runtime or adapter through the managed-profile plugin manager. */
    fun togglePlugin(module: WebhookModule) {
        if (!module.toggleable) return
        viewModelScope.launch {
            operations.withLock {
                val connection = loaded
                if (connection == null || !connection.isCurrent(manager)) {
                    _state.update { it.copy(error = context.getString(R.string.plugins_native_connection_unavailable)) }
                    return@withLock
                }
                _state.update { it.copy(busy = true, error = null, message = null) }
                when (val result = connection.api.setPluginManagerPluginEnabled(module.entryId, !module.enabled)) {
                    is RpcResult.Ok -> {
                        if (!connection.isCurrent(manager)) {
                            loaded = null
                            _state.value = WebhookSettingsUiState()
                            return@withLock
                        }
                        val message = describePluginChange(context, result.value)
                        load()
                        _state.update { it.copy(busy = false, message = message) }
                    }
                    is RpcResult.Err -> _state.update {
                        if (missingUnaryRemoteEndpoint(result.error, "pluginManager/setPluginEnabled")) {
                            it.copy(busy = false, error = context.getString(R.string.webhooks_toggle_unavailable))
                        } else {
                            it.copy(busy = false, error = result.describeFailure())
                        }
                    }
                }
            }
        }
    }
}
