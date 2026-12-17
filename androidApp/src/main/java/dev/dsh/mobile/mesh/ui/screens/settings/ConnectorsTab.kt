package dev.dsh.mobile.mesh.ui.screens.settings

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountButton
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountConfirmation
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountEntry
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsCustomServer
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsDraftRow
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportPick
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportSource
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsServerDraft
import dev.dsh.mobile.mesh.core.wire.dto.McpProbeResult
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerBundleInfo
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import java.util.Locale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The Connectors tab: official connector bundles managed through the plugin manager, then the
 * custom MCP servers and connector accounts the Host publishes.
 *
 * The custom-server and account sections are drawn only when the Host's own stream has answered;
 * a Host without the experimental connectors bundle answers the stream with a structured
 * missing-route error and the sections are hidden (no enable guidance is shown).
 */
@Composable
internal fun ConnectorsTabContent(
    state: PluginManagerUiState,
    viewModel: PluginManagerViewModel,
    locale: Locale,
    onInstall: (String) -> Unit,
) {
    val language = locale.toLanguageTag()
    val busy = state.busy || state.loading
    var deleting by remember { mutableStateOf<ConnectorsCustomServer?>(null) }
    var pendingConfirm by remember {
        mutableStateOf<Pair<ConnectorAccountConfirmation, () -> Unit>?>(null)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(DsSpacing.medium),
    ) {
        Text(
            stringResource(R.string.connectors_official),
            style = MaterialTheme.typography.titleMedium,
        )
        OFFICIAL_CONNECTORS.forEach { connector ->
            val bundle = state.bundles.firstOrNull { it.name == connector.packageName }
            OfficialConnectorRow(
                connector = connector,
                bundle = bundle,
                locale = locale,
                busy = busy,
                onInstall = { onInstall(bundle?.installTarget?.spec ?: connector.packageName) },
                onToggle = { bundle?.let(viewModel::toggleBundle) },
            )
        }

        if (state.connectorsAvailable == true) {
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.connectors_custom),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { viewModel.openConnectorServerForm() }) {
                    Text(stringResource(R.string.connectors_add_server))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.scanConnectorImports() },
                    enabled = !state.importBusy && !busy,
                ) { Text(stringResource(R.string.connectors_import)) }
            }
            state.connectorsError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (state.customServers.isEmpty()) {
                Text(
                    stringResource(R.string.connectors_no_servers),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            state.customServers.forEach { server ->
                ConnectorServerRow(
                    server = server,
                    state = state,
                    viewModel = viewModel,
                    disabled = busy,
                    onDelete = { deleting = server },
                )
            }
        }

        if (state.accountsAvailable == true && state.connectorAccounts.isNotEmpty()) {
            HorizontalDivider()
            Text(
                stringResource(R.string.connectors_accounts),
                style = MaterialTheme.typography.titleMedium,
            )
            state.accountsError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            state.connectorAccounts.forEach { entry ->
                ConnectorAccountCard(
                    entry = entry,
                    language = language,
                    disabled = busy,
                    viewModel = viewModel,
                    onConfirm = { confirmation, action -> pendingConfirm = confirmation to action },
                )
            }
        }
    }

    deleting?.let { server ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.connectors_delete_server)) },
            text = { Text(stringResource(R.string.connectors_delete_server_body, server.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    viewModel.removeConnectorServer(server)
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    pendingConfirm?.let { (confirmation, action) ->
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = { Text(confirmation.title.resolve(language)) },
            text = { Text(confirmation.body.resolve(language)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingConfirm = null
                    action()
                }) { Text(confirmation.label.resolve(language)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    state.serverForm?.let { form ->
        ConnectorServerFormDialog(
            form = form,
            onUpdate = viewModel::updateConnectorDraft,
            onSave = viewModel::saveConnectorServer,
            onDismiss = viewModel::closeConnectorServerForm,
        )
    }

    state.importSources?.let { sources ->
        ConnectorImportDialog(
            sources = sources,
            results = state.importResults,
            busy = state.importBusy,
            onImport = viewModel::importConnectorServers,
            onDismiss = viewModel::closeConnectorImports,
        )
    }
}

@Composable
private fun OfficialConnectorRow(
    connector: OfficialConnector,
    bundle: PluginManagerBundleInfo?,
    locale: Locale,
    busy: Boolean,
    onInstall: () -> Unit,
    onToggle: () -> Unit,
) {
    val title = bundle?.meta.localizedMetaText("title", locale)?.takeIf { it.isNotBlank() } ?: connector.id
    val description = bundle?.meta.localizedMetaText("description", locale)?.takeIf { it.isNotBlank() }
        ?: bundle?.description
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ConnectorBundleIcon(bundle?.meta as? JsonObject)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    connector.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                description?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val status = when {
                    bundle == null -> R.string.plugins_native_not_installed
                    bundle.installed && bundle.enabled -> R.string.plugins_native_enabled
                    bundle.installed -> R.string.plugins_native_installed
                    else -> R.string.plugins_native_not_installed
                }
                Text(
                    stringResource(status),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                bundle?.error?.let { error ->
                    Text(
                        error.code,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (bundle != null && bundle.installed) {
                Switch(
                    checked = bundle.enabled,
                    onCheckedChange = { onToggle() },
                    enabled = !busy && bundle.readOnlyReason == null,
                )
            }
        }
        if (bundle != null && !bundle.installed && bundle.availability == "missing" &&
            bundle.installTarget != null && bundle.readOnlyReason == null &&
            bundle.error?.code != "unsupported-platform"
        ) {
            OutlinedButton(onClick = onInstall, enabled = !busy) {
                Text(stringResource(R.string.plugins_native_install))
            }
        }
    }
    HorizontalDivider()
}

/** The bundle's own icon (a base64 data URL in `meta.icon`), or a generic glyph when absent. */
@Composable
private fun ConnectorBundleIcon(meta: JsonObject?) {
    val icon = (meta?.get("icon") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    val bitmap = remember(icon) {
        icon?.let { dataUrl ->
            val markdown = dataUrl.substringAfter("base64,", missingDelimiterValue = "")
            if (markdown.isEmpty()) null else runCatching {
                val bytes = Base64.decode(markdown, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(28.dp))
    } else {
        Icon(
            Icons.Filled.Extension,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
private fun ConnectorServerRow(
    server: ConnectorsCustomServer,
    state: PluginManagerUiState,
    viewModel: PluginManagerViewModel,
    disabled: Boolean,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(DsSpacing.small),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(server.name, style = MaterialTheme.typography.titleSmall)
                    val status = when (server.state) {
                        "on" -> stringResource(R.string.connectors_state_running)
                        "failed" -> listOfNotNull(
                            stringResource(R.string.plugins_native_status_failed),
                            server.error?.takeIf { it.isNotBlank() },
                        ).joinToString(": ")
                        else -> stringResource(R.string.plugins_native_disabled)
                    }
                    Text(
                        status,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (server.state == "failed") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (server.inherited) {
                        Text(
                            stringResource(R.string.connectors_inherited),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = server.state != "off",
                    onCheckedChange = { viewModel.setConnectorServerEnabled(server, it) },
                    enabled = !disabled,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.openConnectorServerForm(server) },
                    enabled = !disabled && server.raw != null,
                ) { Text(stringResource(R.string.common_edit)) }
                OutlinedButton(
                    onClick = { viewModel.probeConnectorServer(server) },
                    enabled = !disabled && !state.probeBusy,
                ) {
                    Text(stringResource(
                        if (state.probeServer == server.name && state.probeBusy) R.string.common_loading
                        else R.string.connectors_test,
                    ))
                }
                if (!server.inherited) {
                    OutlinedButton(onClick = onDelete, enabled = !disabled) {
                        Text(stringResource(R.string.common_delete))
                    }
                }
            }
            if (state.probeServer == server.name) {
                state.probeResult?.let { ProbeOutcome(it) }
            }
        }
    }
}

@Composable
private fun ProbeOutcome(result: McpProbeResult) {
    if (result.ok) {
        Text(
            stringResource(
                R.string.connectors_probe_ok,
                result.toolNames.size,
                result.durationMs ?: 0L,
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (result.truncated) {
            Text(
                stringResource(R.string.connectors_probe_truncated),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        result.cleanupError?.takeIf { it.isNotBlank() }?.let {
            Text(
                stringResource(R.string.connectors_probe_cleanup_failed, it),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    } else {
        Text(
            stringResource(R.string.connectors_probe_failed, result.stage.orEmpty(), result.message.orEmpty()),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun ConnectorAccountCard(
    entry: ConnectorAccountEntry,
    language: String,
    disabled: Boolean,
    viewModel: PluginManagerViewModel,
    onConfirm: (ConnectorAccountConfirmation, () -> Unit) -> Unit,
) {
    val display = entry.display
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(DsSpacing.small),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(entry.copy.title.resolve(language), style = MaterialTheme.typography.titleSmall)
            display.status.resolve(language).takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            display.badge?.resolve(language)?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            entry.copy.hint.resolve(language).takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            display.detail?.resolve(language)?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            display.notes.forEach { note ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        note.text.resolve(language),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f),
                    )
                    note.button?.let { button ->
                        AccountButton(entry, button, language, disabled, viewModel, onConfirm)
                    }
                }
            }
            display.failure?.let { failure ->
                Text(
                    failure.text.resolve(language),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                failure.details.forEach {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (display.buttons.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    display.buttons.forEach { button ->
                        AccountButton(entry, button, language, disabled, viewModel, onConfirm)
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountButton(
    entry: ConnectorAccountEntry,
    button: ConnectorAccountButton,
    language: String,
    disabled: Boolean,
    viewModel: PluginManagerViewModel,
    onConfirm: (ConnectorAccountConfirmation, () -> Unit) -> Unit,
) {
    val action: () -> Unit = {
        when (button.command.kind) {
            "start" -> button.command.operation?.takeIf { it.isNotBlank() }?.let {
                viewModel.startConnectorAccount(entry.key, it)
            }
            "cancel" -> entry.operation?.id?.let { viewModel.cancelConnectorAccount(entry.key, it) }
            "open" -> viewModel.openConnectorAuthorization(entry.operation?.authorizationUrl)
            else -> Unit
        }
    }
    val onClick = {
        val confirm = button.confirm
        if (confirm != null) onConfirm(confirm) { action() } else action()
    }
    val label = button.label.resolve(language)
    if (button.variant == "primary") {
        Button(onClick = onClick, enabled = !disabled) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick, enabled = !disabled) { Text(label) }
    }
}

@Composable
private fun ConnectorServerFormDialog(
    form: ConnectorServerForm,
    onUpdate: (ConnectorsServerDraft) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val draft = form.draft
    var argsText by remember(form.editingId) {
        mutableStateOf(draft.args.joinToString("\n"))
    }
    AlertDialog(
        onDismissRequest = { if (!form.busy) onDismiss() },
        title = {
            Text(stringResource(
                if (form.editingId == null) R.string.connectors_add_server else R.string.connectors_edit_server,
            ))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { onUpdate(draft.copy(name = it)) },
                    label = { Text(stringResource(R.string.connectors_field_name)) },
                    singleLine = true,
                    enabled = !form.busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.connectors_field_transport), style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceButton(
                        label = stringResource(R.string.connectors_transport_http),
                        selected = draft.transport != "stdio",
                        enabled = !form.busy,
                    ) { onUpdate(draft.copy(transport = "streamable-http")) }
                    ChoiceButton(
                        label = stringResource(R.string.connectors_transport_stdio),
                        selected = draft.transport == "stdio",
                        enabled = !form.busy,
                    ) { onUpdate(draft.copy(transport = "stdio")) }
                }
                if (draft.transport != "stdio") {
                    OutlinedTextField(
                        value = draft.url,
                        onValueChange = { onUpdate(draft.copy(url = it)) },
                        label = { Text(stringResource(R.string.connectors_field_url)) },
                        singleLine = true,
                        enabled = !form.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DraftRowsEditor(
                        label = stringResource(R.string.connectors_field_headers),
                        rows = draft.headers,
                        enabled = !form.busy,
                        onChange = { onUpdate(draft.copy(headers = it)) },
                    )
                    Text(stringResource(R.string.connectors_field_auth), style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChoiceButton(
                            label = stringResource(R.string.common_none),
                            selected = draft.auth == "none",
                            enabled = !form.busy,
                        ) { onUpdate(draft.copy(auth = "none", token = "", tokenRef = null)) }
                        ChoiceButton(
                            label = stringResource(R.string.connectors_auth_token),
                            selected = draft.auth == "token",
                            enabled = !form.busy,
                        ) { onUpdate(draft.copy(auth = "token")) }
                        ChoiceButton(
                            label = stringResource(R.string.connectors_auth_oauth),
                            selected = draft.auth == "oauth",
                            enabled = !form.busy,
                        ) { onUpdate(draft.copy(auth = "oauth")) }
                    }
                    if (draft.auth == "token") {
                        OutlinedTextField(
                            value = draft.token,
                            onValueChange = { onUpdate(draft.copy(token = it)) },
                            label = { Text(stringResource(R.string.connectors_field_token)) },
                            singleLine = true,
                            enabled = !form.busy,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (draft.tokenRef != null) {
                            Text(
                                stringResource(R.string.connectors_field_token_kept),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (draft.auth == "oauth") {
                        OutlinedTextField(
                            value = draft.clientId,
                            onValueChange = { onUpdate(draft.copy(clientId = it)) },
                            label = { Text(stringResource(R.string.connectors_field_client_id)) },
                            singleLine = true,
                            enabled = !form.busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = draft.scope,
                            onValueChange = { onUpdate(draft.copy(scope = it)) },
                            label = { Text(stringResource(R.string.connectors_field_scope)) },
                            singleLine = true,
                            enabled = !form.busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = draft.command,
                        onValueChange = { onUpdate(draft.copy(command = it)) },
                        label = { Text(stringResource(R.string.connectors_field_command)) },
                        singleLine = true,
                        enabled = !form.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = argsText,
                        onValueChange = {
                            argsText = it
                            onUpdate(draft.copy(args = it.lines().filter { line -> line.isNotEmpty() }))
                        },
                        label = { Text(stringResource(R.string.connectors_field_args)) },
                        enabled = !form.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    DraftRowsEditor(
                        label = stringResource(R.string.connectors_field_env),
                        rows = draft.env,
                        enabled = !form.busy,
                        onChange = { onUpdate(draft.copy(env = it)) },
                    )
                    OutlinedTextField(
                        value = draft.cwd,
                        onValueChange = { onUpdate(draft.copy(cwd = it)) },
                        label = { Text(stringResource(R.string.connectors_field_cwd)) },
                        singleLine = true,
                        enabled = !form.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                form.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = !form.busy) {
                Text(stringResource(if (form.busy) R.string.common_loading else R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !form.busy) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
private fun ChoiceButton(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, enabled = enabled) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled) { Text(label) }
    }
}

@Composable
private fun DraftRowsEditor(
    label: String,
    rows: List<ConnectorsDraftRow>,
    enabled: Boolean,
    onChange: (List<ConnectorsDraftRow>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        rows.forEachIndexed { index, row ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedTextField(
                    value = row.key,
                    onValueChange = { value ->
                        onChange(rows.mapIndexed { at, old ->
                            if (at == index) old.copy(key = value) else old
                        })
                    },
                    label = { Text(stringResource(R.string.connectors_row_key)) },
                    singleLine = true,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = row.value,
                    onValueChange = { value ->
                        onChange(rows.mapIndexed { at, old ->
                            if (at == index) old.copy(value = value) else old
                        })
                    },
                    label = {
                        Text(stringResource(
                            if (row.secret) R.string.connectors_row_secret else R.string.connectors_row_value,
                        ))
                    },
                    singleLine = true,
                    enabled = enabled,
                    visualTransformation = if (row.secret) PasswordVisualTransformation() else VisualTransformation.None,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.connectors_row_secret),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Switch(
                        checked = row.secret,
                        enabled = enabled,
                        onCheckedChange = { secret ->
                            onChange(rows.mapIndexed { at, old ->
                                if (at == index) old.copy(secret = secret, ref = if (secret) old.ref else null) else old
                            })
                        },
                    )
                }
                TextButton(onClick = { onChange(rows.filterIndexed { at, _ -> at != index }) }, enabled = enabled) {
                    Text(stringResource(R.string.common_remove))
                }
            }
        }
        OutlinedButton(
            onClick = { onChange(rows + ConnectorsDraftRow()) },
            enabled = enabled,
        ) { Text(stringResource(R.string.connectors_add_row)) }
    }
}

@Composable
private fun ConnectorImportDialog(
    sources: List<ConnectorsImportSource>,
    results: List<dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportResult>?,
    busy: Boolean,
    onImport: (List<ConnectorsImportPick>) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember(sources) { mutableStateOf(emptyMap<String, String>()) }
    val importable = sources.flatMap { source ->
        if (source.state != "read") emptyList() else source.servers.filter { it.blocked == null }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.connectors_import_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (results != null) {
                    results.forEach { result ->
                        val status = when (result.status) {
                            "imported" -> stringResource(R.string.connectors_import_imported)
                            "skipped" -> stringResource(R.string.connectors_import_skipped)
                            else -> stringResource(R.string.connectors_import_failed, result.message.orEmpty())
                        }
                        Text(
                            "$status · ${result.id}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (result.status == "failed") MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                } else {
                    if (importable.isEmpty()) {
                        Text(
                            stringResource(R.string.connectors_import_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    sources.forEach { source ->
                        Text(
                            source.kind,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            source.path,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        when (source.state) {
                            "missing" -> Text(
                                stringResource(R.string.connectors_import_missing),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            "unreadable" -> Text(
                                stringResource(R.string.connectors_import_unreadable, source.reason.orEmpty()),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            else -> {
                                if (source.held > 0) {
                                    Text(
                                        stringResource(R.string.connectors_import_held, source.held),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                source.servers.forEach { item ->
                                    val blocked = item.blocked
                                    val label = buildString {
                                        append(item.name)
                                        item.project?.let { append(" · ").append(it) }
                                        item.command?.let { append(" · ").append(it) }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        androidx.compose.material3.Checkbox(
                                            checked = item.id in selected,
                                            enabled = !busy && blocked == null,
                                            onCheckedChange = { checked ->
                                                selected = if (checked) selected + (item.id to item.digest)
                                                else selected - item.id
                                            },
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(label, style = MaterialTheme.typography.bodySmall)
                                            if (item.disabled) {
                                                Text(
                                                    stringResource(R.string.connectors_import_disabled),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            blocked?.let {
                                                Text(
                                                    stringResource(
                                                        R.string.connectors_import_blocked,
                                                        it.detail?.takeIf { detail -> detail.isNotBlank() } ?: it.kind,
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            if (results == null) {
                TextButton(
                    onClick = {
                        onImport(selected.map { (id, digest) -> ConnectorsImportPick(id, digest) })
                    },
                    enabled = !busy && selected.isNotEmpty(),
                ) {
                    Text(stringResource(R.string.connectors_import_confirm, selected.size))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.common_close))
            }
        },
    )
}
