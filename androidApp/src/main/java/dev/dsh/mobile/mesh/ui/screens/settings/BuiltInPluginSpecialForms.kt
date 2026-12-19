package dev.dsh.mobile.mesh.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.ModelCatalog
import dev.dsh.mobile.mesh.core.wire.dto.SettingsNamespaceView
import dev.dsh.mobile.mesh.core.wire.dto.WebProviderInfo
import dev.dsh.mobile.mesh.ui.components.SelectDropdownField
import dev.dsh.mobile.mesh.ui.components.ToggleRow
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Hosts with the provider picker edit `web` selection; hosts without it keep the API-mode switch. */
@Composable
internal fun WebSearchSpecialForm(sections: List<SettingsNamespaceView>, readOnly: Boolean,
    viewModel: PluginManagerViewModel,
) {
    val snapshot by viewModel.state.collectAsStateWithLifecycle()
    when (snapshot.webProviderForm) {
        true -> WebSearchProviderForm(sections, readOnly, snapshot, viewModel)
        false -> LegacyWebSearchSpecialForm(sections, readOnly, viewModel)
        null -> Text(stringResource(R.string.plugins_native_loading),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val WEB_LEGACY_SEARCH_PROVIDER = "deepseek-official"
private const val WEB_LOCAL_FETCH_PROVIDER = "http"
private const val WEB_FETCH_API_PROVIDER = "deepseek-fetch-api"
private val WEB_BILLINGS = listOf("auto", "account", "api-key")

private enum class WebSearchKind { None, DeepSeek, Legacy, Plugin }
private enum class WebFetchKind { None, Local, DeepSeek, Plugin }

internal fun jsonStringValue(element: JsonElement?, name: String): String? =
    ((element as? JsonObject)?.get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun orderedWebProviders(providers: List<WebProviderInfo>, official: List<String>): List<WebProviderInfo> =
    official.flatMap { id -> providers.filter { it.id == id } } + providers.filter { it.id !in official }

private fun webProviderLabel(id: String, providers: List<WebProviderInfo>?, known: Map<String, String>,
    missingFormat: String,
): String {
    val info = providers?.firstOrNull { it.id == id }
    val name = known[id] ?: info?.title?.takeIf { it.isNotBlank() } ?: id
    return if (providers != null && info == null) String.format(missingFormat, name) else name
}

@Composable
private fun WebSearchProviderForm(sections: List<SettingsNamespaceView>, readOnly: Boolean,
    snapshot: PluginManagerUiState, viewModel: PluginManagerViewModel,
) {
    val selection = sections.firstOrNull { it.ns == WEB_SETTINGS } ?: return
    val apiSection = sections.firstOrNull { it.ns == WEB_API_SETTINGS }
    val legacySection = sections.firstOrNull { it.ns == WEB_MESSAGES_SETTINGS }
    val searchSelected = jsonStringValue(selection.value, "searchProvider").orEmpty()
    val fetchSelected = jsonStringValue(selection.value, "fetchProvider").orEmpty()
    val searchBase = jsonStringValue(selection.base, "searchProvider")?.takeIf { it.isNotBlank() }
    val fetchBase = jsonStringValue(selection.base, "fetchProvider")?.takeIf { it.isNotBlank() }
    val providers = snapshot.webProviders
    val loaded = providers != null
    val failed = snapshot.webProvidersFailed
    val searchProviders = providers?.search
    val fetchProviders = providers?.fetch
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.ENGLISH
    val autoLabel = stringResource(R.string.plugins_native_web_provider_auto)
    val known = mapOf(
        DEEPSEEK_SEARCH_API to stringResource(R.string.plugins_native_web_provider_deepseek),
        WEB_LEGACY_SEARCH_PROVIDER to stringResource(R.string.plugins_native_web_provider_legacy),
        WEB_LOCAL_FETCH_PROVIDER to stringResource(R.string.plugins_native_web_provider_local),
        WEB_FETCH_API_PROVIDER to stringResource(R.string.plugins_native_web_provider_deepseek_fetch),
    )
    val missingFormat = stringResource(R.string.plugins_native_web_provider_missing)
    fun labelOf(id: String, list: List<WebProviderInfo>?): String =
        if (id.isEmpty()) autoLabel else webProviderLabel(id, list, known, missingFormat)
    fun descriptionOf(id: String, list: List<WebProviderInfo>?): String? =
        list?.firstOrNull { it.id == id }?.description?.resolve(locale.toLanguageTag())?.takeIf { it.isNotBlank() }

    val searchKind = when {
        searchSelected.isEmpty() -> WebSearchKind.None
        searchSelected == DEEPSEEK_SEARCH_API ->
            if (apiSection != null) WebSearchKind.DeepSeek else WebSearchKind.None
        searchSelected == WEB_LEGACY_SEARCH_PROVIDER ->
            if (legacySection != null) WebSearchKind.Legacy else WebSearchKind.None
        loaded && searchProviders.orEmpty().none { it.id == searchSelected } -> WebSearchKind.None
        loaded -> WebSearchKind.Plugin
        else -> WebSearchKind.None
    }
    val fetchKind = when {
        fetchSelected.isEmpty() -> WebFetchKind.None
        fetchSelected == WEB_FETCH_API_PROVIDER ->
            if (apiSection != null) WebFetchKind.DeepSeek else WebFetchKind.None
        fetchSelected == WEB_LOCAL_FETCH_PROVIDER -> WebFetchKind.Local
        loaded && fetchProviders.orEmpty().none { it.id == fetchSelected } -> WebFetchKind.None
        loaded -> WebFetchKind.Plugin
        else -> WebFetchKind.None
    }
    val searchOptions = buildList {
        if (searchBase == null) add("" to autoLabel)
        orderedWebProviders(searchProviders.orEmpty(),
            listOf(DEEPSEEK_SEARCH_API, WEB_LEGACY_SEARCH_PROVIDER)).forEach {
            add(it.id to webProviderLabel(it.id, searchProviders, known, missingFormat))
        }
        if (loaded && searchSelected.isNotEmpty() && searchProviders.orEmpty().none { it.id == searchSelected }) {
            add(searchSelected to webProviderLabel(searchSelected, searchProviders, known, missingFormat))
        }
    }
    val fetchOptions = buildList {
        if (fetchBase == null) add("" to autoLabel)
        orderedWebProviders(fetchProviders.orEmpty(),
            listOf(WEB_LOCAL_FETCH_PROVIDER, WEB_FETCH_API_PROVIDER)).forEach {
            add(it.id to webProviderLabel(it.id, fetchProviders, known, missingFormat))
        }
        if (loaded && fetchSelected.isNotEmpty() && fetchProviders.orEmpty().none { it.id == fetchSelected }) {
            add(fetchSelected to webProviderLabel(fetchSelected, fetchProviders, known, missingFormat))
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
        Text(stringResource(R.string.plugins_native_web_provider_desc),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (failed) {
            Text(stringResource(R.string.plugins_native_web_providers_failed),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { viewModel.retryWebProviders() }, enabled = !readOnly) {
                Text(stringResource(R.string.common_retry))
            }
        }
        SelectDropdownField(
            label = stringResource(R.string.plugins_native_web_search_provider),
            value = labelOf(searchSelected, searchProviders),
            options = searchOptions,
            onSelect = { id ->
                if (id.isEmpty() || id == searchBase) viewModel.resetSetting(selection, listOf("searchProvider"))
                else viewModel.updateSetting(selection, listOf("searchProvider"), JsonPrimitive(id))
            },
            enabled = !readOnly && loaded && !failed,
            supportingText = if (searchBase == null && searchSelected.isEmpty())
                stringResource(R.string.plugins_native_web_search_auto_hint)
            else descriptionOf(searchSelected, searchProviders),
            modifier = Modifier.fillMaxWidth(),
        )
        if (searchKind == WebSearchKind.Plugin) {
            Text(stringResource(R.string.plugins_native_web_provider_plugin_hint),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (searchKind == WebSearchKind.DeepSeek && apiSection != null) {
            SchemaFields(apiSection, readOnly, viewModel::updateSetting, viewModel::resetSetting,
                allowedFields = setOf("count"),
                labels = mapOf("count" to R.string.plugins_native_web_count))
            WebBillingField("search", apiSection, readOnly, viewModel)
        }
        if (searchKind == WebSearchKind.Legacy && legacySection != null) {
            WebLegacyPanel(legacySection, readOnly, snapshot, viewModel)
        }
        SelectDropdownField(
            label = stringResource(R.string.plugins_native_web_fetch_provider),
            value = labelOf(fetchSelected, fetchProviders),
            options = fetchOptions,
            onSelect = { id ->
                if (id.isEmpty() || id == fetchBase) viewModel.resetSetting(selection, listOf("fetchProvider"))
                else viewModel.updateSetting(selection, listOf("fetchProvider"), JsonPrimitive(id))
            },
            enabled = !readOnly && loaded && !failed,
            supportingText = descriptionOf(fetchSelected, fetchProviders),
            modifier = Modifier.fillMaxWidth(),
        )
        if (fetchKind == WebFetchKind.Plugin) {
            Text(stringResource(R.string.plugins_native_web_provider_plugin_hint),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (fetchKind == WebFetchKind.DeepSeek && apiSection != null) {
            WebBillingField("fetch", apiSection, readOnly, viewModel)
        }
    }
}

@Composable
private fun WebBillingField(capability: String, section: SettingsNamespaceView, readOnly: Boolean,
    viewModel: PluginManagerViewModel,
) {
    val fields = remember(section.schema) { settingsFieldNames(section) }
    val field = "${capability}Billing"
    if (field !in fields) return
    val current = jsonStringValue(section.value, field)?.takeIf { it in WEB_BILLINGS } ?: "auto"
    val composed = jsonStringValue(section.base, field)?.takeIf { it in WEB_BILLINGS } ?: "auto"
    val labels = mapOf(
        "auto" to stringResource(R.string.plugins_native_web_billing_auto),
        "account" to stringResource(R.string.plugins_native_web_billing_account),
        "api-key" to stringResource(R.string.plugins_native_web_billing_api_key),
    )
    val hints = mapOf(
        "auto" to stringResource(R.string.plugins_native_web_billing_auto_hint),
        "account" to stringResource(R.string.plugins_native_web_billing_account_hint),
        "api-key" to stringResource(R.string.plugins_native_web_billing_api_key_hint),
    )
    val overrides = listOf("${capability}BaseURL", "${capability}ApiKeyEnv")
        .filter { name -> jsonStringValue(section.value, name)?.isNotBlank() == true }
    val overrideFormat = stringResource(R.string.plugins_native_web_billing_advanced_override)
    SelectDropdownField(
        label = stringResource(R.string.plugins_native_web_billing),
        value = labels.getValue(current),
        options = WEB_BILLINGS.map { it to labels.getValue(it) },
        onSelect = { selected ->
            if (selected == composed) viewModel.resetSetting(section, listOf(field))
            else viewModel.updateSetting(section, listOf(field), JsonPrimitive(selected))
        },
        enabled = !readOnly && overrides.isEmpty(),
        supportingText = hints.getValue(current),
        modifier = Modifier.fillMaxWidth(),
    )
    if (overrides.isNotEmpty()) {
        Text(String.format(overrideFormat, overrides.joinToString(", ")),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WebLegacyPanel(section: SettingsNamespaceView, readOnly: Boolean,
    snapshot: PluginManagerUiState, viewModel: PluginManagerViewModel,
) {
    val ref = jsonStringValue(section.value, "apiKeyEnv")?.takeIf { it.isNotBlank() } ?: "DEEPSEEK_API_KEY"
    Text(String.format(stringResource(R.string.plugins_native_web_legacy_key_hint), ref),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    WebApiKeyControl(section, readOnly, snapshot, viewModel)
    SchemaFields(section, readOnly, viewModel::updateSetting, viewModel::resetSetting,
        allowedFields = setOf("baseURL", "maxUses"),
        labels = mapOf("baseURL" to R.string.plugins_native_web_base_url,
            "maxUses" to R.string.plugins_native_web_max_uses))
}

@Composable
private fun WebApiKeyControl(section: SettingsNamespaceView, readOnly: Boolean,
    snapshot: PluginManagerUiState, viewModel: PluginManagerViewModel,
) {
    val ref = jsonStringValue(section.value, "apiKeyEnv")?.takeIf { it.isNotBlank() } ?: "DEEPSEEK_API_KEY"
    val info = snapshot.webCredential.takeIf { snapshot.webCredentialRef == ref }
    val label = stringResource(R.string.plugins_native_web_key_status)
    val canEdit = !readOnly && info?.writable == true
    var lease by remember(snapshot.target, section, ref, canEdit) { mutableStateOf<WebCredentialLease?>(null) }
    var input by remember(lease) { mutableStateOf("") }
    fun dismiss() { input = ""; lease = null }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpacing.tiny),
        verticalAlignment = Alignment.CenterVertically) {
        Text("$label: " + stringResource(when {
            info == null -> R.string.plugins_native_loading
            info.configured -> R.string.plugins_native_web_key_configured
            else -> R.string.plugins_native_web_key_missing
        }), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        SettingRowButton(if (lease == null) R.string.plugins_native_modify else R.string.plugins_native_save, label,
            enabled = canEdit && (lease == null || input.isNotBlank())) {
            val current = lease
            if (current == null) lease = viewModel.webCredentialLease(section)
            else {
                val submitted = input
                dismiss()
                viewModel.setWebSearchCredential(submitted, current)
            }
        }
    }
    if (info?.writable == false) Text(stringResource(R.string.plugins_native_web_key_readonly),
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (lease != null) {
        OutlinedTextField(value = input, onValueChange = { input = it },
            label = { Text(stringResource(R.string.plugins_native_web_key_input)) },
            visualTransformation = PasswordVisualTransformation(), singleLine = true,
            modifier = Modifier.fillMaxWidth())
        SettingRowButton(R.string.plugins_native_cancel, label, enabled = !readOnly) { dismiss() }
    }
}

/** Only the selected provider's fields are shown; the API key is not a settings value. */
@Composable
private fun LegacyWebSearchSpecialForm(sections: List<SettingsNamespaceView>, readOnly: Boolean,
    viewModel: PluginManagerViewModel,
) {
    val snapshot by viewModel.state.collectAsStateWithLifecycle()
    val selection = sections.firstOrNull { it.ns == WEB_SETTINGS }
    val apiMode = ((selection?.value as? JsonObject)?.get("searchProvider") as? JsonPrimitive)?.content == DEEPSEEK_SEARCH_API
    val active = sections.firstOrNull { it.ns == if (apiMode) WEB_API_SETTINGS else WEB_MESSAGES_SETTINGS }
    selection?.let { scope ->
        ToggleRow(stringResource(R.string.plugins_native_builtin_web_api), checked = apiMode, enabled = !readOnly) {
            viewModel.setBuiltInWebSearchApi(scope, !apiMode)
        }
    }
    Text(stringResource(if (apiMode) R.string.plugins_native_web_search_api_mode else R.string.plugins_native_web_messages_mode),
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (active != null) {
        // Hide the credential reference and inactive provider's settings; only this mode's
        // endpoint and request limit belong on the built-in Web search form.
        SchemaFields(active, readOnly, viewModel::updateSetting, viewModel::resetSetting,
            allowedFields = setOf("baseURL", if (apiMode) "count" else "maxUses"),
            labels = mapOf("baseURL" to R.string.plugins_native_web_base_url,
                "count" to R.string.plugins_native_web_count, "maxUses" to R.string.plugins_native_web_max_uses))
        WebApiKeyControl(active, readOnly, snapshot, viewModel)
    }
}

/** Host catalog candidates plus saved entries missing from the current catalog. */
@Composable
internal fun SubagentModelSpecialForm(namespace: SettingsNamespaceView, readOnly: Boolean,
    viewModel: PluginManagerViewModel,
) {
    val snapshot by viewModel.state.collectAsStateWithLifecycle()
    val value = namespace.value as? JsonObject
    val enabled = (value?.get("enabled") as? JsonPrimitive)?.booleanOrNull == true
    val saved = (value?.get("allowedModels") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        .mapNotNull { route ->
            val provider = (route["provider"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val model = (route["model"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (provider.isNullOrBlank() || model.isNullOrBlank()) null else provider to model
        }.toSet()
    // A local picker can be open while the Host still has selection disabled. The first check
    // enables it atomically; clearing the last check leaves the picker open but disables it on Host.
    var pickingWhileDisabled by remember(snapshot.target, namespace.ns) { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (enabled) pickingWhileDisabled = false }
    val pickerOpen = enabled || pickingWhileDisabled
    val allowedModels = value?.get("allowedModels")
    val validSelection = allowedModels == null || (allowedModels is JsonArray && allowedModels.hasUniqueModelRoutes())
    val canEdit = !readOnly && validSelection
    val schemaFields = remember(namespace.schema) { settingsFieldNames(namespace) }
    if ("defaultModel" in schemaFields || value?.containsKey("defaultModel") == true) {
        SubagentDefaultModelRow(
            current = modelRoute(value?.get("defaultModel")),
            deploymentDefault = modelRoute((namespace.base as? JsonObject)?.get("defaultModel")),
            catalog = snapshot.modelCatalog,
            catalogUnavailable = snapshot.modelCatalogUnavailable,
            readOnly = readOnly,
            onSelect = { viewModel.setSubagentDefaultModel(namespace, it) },
        )
    }
    ToggleRow(stringResource(R.string.plugins_native_builtin_subagent_model_selection), checked = pickerOpen,
        hint = if (pickingWhileDisabled && !enabled) stringResource(R.string.plugins_native_builtin_subagent_models_required) else null,
        enabled = !readOnly && (enabled || validSelection)) {
        when {
            enabled -> {
                pickingWhileDisabled = false
                viewModel.setBuiltInSubagentModelSelection(namespace, false)
            }
            pickingWhileDisabled -> pickingWhileDisabled = false
            saved.isNotEmpty() -> viewModel.setBuiltInSubagentModelSelection(namespace, true)
            else -> pickingWhileDisabled = true
        }
    }
    if (!pickerOpen) return

    fun update(next: Set<Pair<String, String>>) {
        if (next.isEmpty()) pickingWhileDisabled = true
        viewModel.setSubagentModels(namespace, next)
    }

    Text(stringResource(R.string.plugins_native_subagent_models), style = MaterialTheme.typography.titleSmall)
    val catalog = snapshot.modelCatalog
    val status = when {
        !validSelection -> R.string.plugins_native_builtin_subagent_models_invalid
        snapshot.modelCatalogUnavailable -> R.string.plugins_native_subagent_models_unavailable
        catalog == null -> R.string.plugins_native_loading
        catalog.failures.isNotEmpty() -> R.string.plugins_native_subagent_models_partial
        else -> null
    }
    status?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    val advertised = catalog?.groups.orEmpty().flatMap { group ->
        group.models.map { model -> (group.id to model.id) to "${group.name} / ${model.name} (${model.id})" }
    }.toMap()
    val unavailable = saved - advertised.keys
    val candidates = advertised + unavailable.associateWith { (provider, model) -> "$provider / $model" }
    var search by remember(snapshot.target, namespace.ns) { mutableStateOf("") }
    if (candidates.isEmpty()) {
        if (status == null) Text(stringResource(R.string.common_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val unknownModelHint = stringResource(R.string.plugins_native_subagent_unknown_model)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
        OutlinedButton(onClick = { update(saved + advertised.keys) }, modifier = Modifier.weight(1f),
            enabled = canEdit && !saved.containsAll(advertised.keys)) {
            Text(stringResource(R.string.host_models_select_all))
        }
        OutlinedButton(onClick = { update(emptySet()) }, modifier = Modifier.weight(1f), enabled = canEdit && saved.isNotEmpty()) {
            Text(stringResource(R.string.host_models_deselect_all))
        }
    }
    OutlinedTextField(value = search, onValueChange = { search = it }, singleLine = true,
        label = { Text(stringResource(R.string.common_search)) }, modifier = Modifier.fillMaxWidth())
    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
        val query = search.trim()
        candidates.forEach { (route, title) ->
            if (!title.contains(query, ignoreCase = true) && !route.first.contains(query, ignoreCase = true)) return@forEach
            val checked = route in saved
            Row(Modifier.fillMaxWidth().toggleable(value = checked, enabled = canEdit, role = Role.Checkbox) { select ->
                update(if (select) saved + route else saved - route)
            }.heightIn(min = DsSpacing.touchTarget).padding(horizontal = DsSpacing.tiny), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = null, enabled = canEdit)
                Column(Modifier.padding(start = DsSpacing.small)) {
                    Text(title, style = MaterialTheme.typography.bodySmall)
                    if (route in unavailable) Text(unknownModelHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Schema-declared object fields; a Host that predates the field hides the setting that would edit it. */
internal fun settingsFieldNames(namespace: SettingsNamespaceView): Set<String> {
    val dict = SettingsSchema(namespace.schema).root?.get("dict") as? JsonObject
    return dict?.keys ?: (namespace.value as? JsonObject)?.keys.orEmpty()
}

private fun modelRoute(element: JsonElement?): Pair<String, String>? {
    val route = element as? JsonObject ?: return null
    val provider = (route["provider"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    val model = (route["model"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    return if (provider.isNullOrBlank() || model.isNullOrBlank()) null else provider to model
}

private fun modelRouteLabel(route: Pair<String, String>, catalog: ModelCatalog?): String {
    val group = catalog?.groups?.firstOrNull { it.id == route.first } ?: return "${route.first}/${route.second}"
    val model = group.models.firstOrNull { it.id == route.second } ?: return "${route.first}/${route.second}"
    return "${model.name} · ${group.name}"
}

@Composable
private fun SubagentDefaultModelRow(current: Pair<String, String>?, deploymentDefault: Pair<String, String>?,
    catalog: ModelCatalog?, catalogUnavailable: Boolean, readOnly: Boolean,
    onSelect: (Pair<String, String>?) -> Unit,
) {
    var picker by remember { mutableStateOf(false) }
    val fieldLabel = stringResource(R.string.plugins_native_builtin_subagent_default_model)
    val editLabel = stringResource(R.string.plugins_native_modify)
    val currentLabel = current?.let { modelRouteLabel(it, catalog) }
        ?: stringResource(R.string.plugins_native_builtin_subagent_default_model_inherit)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpacing.small),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(fieldLabel, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.plugins_native_builtin_subagent_default_model_hint),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(currentLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        OutlinedButton(onClick = { picker = true }, enabled = !readOnly,
            modifier = Modifier.semantics { contentDescription = "$editLabel: $fieldLabel" }) {
            Text(editLabel)
        }
    }
    if (!picker) return
    SubagentDefaultModelDialog(current, deploymentDefault, catalog, catalogUnavailable,
        onDismiss = { picker = false },
        onSelect = { selected ->
            picker = false
            if (selected != current) onSelect(selected)
        })
}

@Composable
private fun SubagentDefaultModelDialog(current: Pair<String, String>?, deploymentDefault: Pair<String, String>?,
    catalog: ModelCatalog?, catalogUnavailable: Boolean, onDismiss: () -> Unit,
    onSelect: (Pair<String, String>?) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val query = search.trim()
    val groups = catalog?.groups.orEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.plugins_native_builtin_subagent_default_model)) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = search, onValueChange = { search = it }, singleLine = true,
                    label = { Text(stringResource(R.string.common_search)) }, modifier = Modifier.fillMaxWidth())
                // A deployment default cannot be cleared, so "inherit" would be a failed write.
                if (deploymentDefault == null) {
                    ModelRouteOption(
                        label = stringResource(R.string.plugins_native_builtin_subagent_default_model_inherit),
                        hint = null, selected = current == null,
                    ) { onSelect(null) }
                }
                groups.forEach { group ->
                    val models = group.models.filter { model ->
                        query.isEmpty() || model.name.contains(query, ignoreCase = true) ||
                            model.id.contains(query, ignoreCase = true) ||
                            group.name.contains(query, ignoreCase = true) || group.id.contains(query, ignoreCase = true)
                    }
                    if (models.isNotEmpty()) {
                        Text(group.name, style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = DsSpacing.small))
                        models.forEach { model ->
                            ModelRouteOption(label = "${model.name} · ${group.name}",
                                hint = "${group.id}/${model.id}",
                                selected = current == (group.id to model.id)) { onSelect(group.id to model.id) }
                        }
                    }
                }
                if (current != null && groups.none { group ->
                        group.id == current.first && group.models.any { it.id == current.second }
                    }) {
                    ModelRouteOption(label = "${current.first}/${current.second}",
                        hint = stringResource(R.string.plugins_native_subagent_unknown_model),
                        selected = true) { onSelect(current) }
                }
                when {
                    catalog == null && catalogUnavailable ->
                        Text(stringResource(R.string.plugins_native_subagent_models_unavailable),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    catalog == null ->
                        Text(stringResource(R.string.plugins_native_loading),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    catalog.failures.isNotEmpty() ->
                        Text(stringResource(R.string.plugins_native_subagent_models_partial),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    groups.isEmpty() && current == null && query.isEmpty() ->
                        Text(stringResource(R.string.common_none),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        },
    )
}

@Composable
private fun ModelRouteOption(label: String, hint: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .heightIn(min = DsSpacing.touchTarget).padding(horizontal = DsSpacing.tiny),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = DsSpacing.small)) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Computer Use preferences; the enable switch lives on the card so it also works while collapsed. */
@Composable
internal fun ComputerUseSpecialForm(namespace: SettingsNamespaceView, readOnly: Boolean,
    viewModel: PluginManagerViewModel,
) {
    val value = namespace.value as? JsonObject
    val fields = remember(namespace.schema) { settingsFieldNames(namespace) }
    Text(stringResource(R.string.plugins_native_builtin_computer_use_desc),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ComputerUsePreference(namespace, value, fields, "blockSystemInput",
        R.string.plugins_native_builtin_computer_use_allow_input,
        R.string.plugins_native_builtin_computer_use_allow_input_hint, readOnly, viewModel)
    ComputerUsePreference(namespace, value, fields, "blockPreview",
        R.string.plugins_native_builtin_computer_use_preview,
        R.string.plugins_native_builtin_computer_use_preview_hint, readOnly, viewModel)
    ComputerUsePreference(namespace, value, fields, "blockAnimations",
        R.string.plugins_native_builtin_computer_use_animations,
        R.string.plugins_native_builtin_computer_use_animations_hint, readOnly, viewModel)
}

@Composable
private fun ComputerUsePreference(namespace: SettingsNamespaceView, value: JsonObject?, fields: Set<String>,
    field: String, label: Int, hint: Int, readOnly: Boolean, viewModel: PluginManagerViewModel,
) {
    if (field !in fields) return
    val blocked = (value?.get(field) as? JsonPrimitive)?.booleanOrNull == true
    ToggleRow(label = stringResource(label), checked = !blocked, hint = stringResource(hint), enabled = !readOnly) {
        viewModel.updateSetting(namespace, listOf(field), JsonPrimitive(!blocked))
    }
}
