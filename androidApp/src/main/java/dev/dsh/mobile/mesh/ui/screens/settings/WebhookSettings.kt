package dev.dsh.mobile.mesh.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.CredentialInfo
import dev.dsh.mobile.mesh.core.wire.dto.SettingsNamespaceView
import dev.dsh.mobile.mesh.ui.theme.DsSpacing

/**
 * Settings → Harness → Webhooks.
 *
 * Upstream has no Remote for webhook rules or delivery history, so this page manages what the
 * Host does expose: the active `@deepseek-ai/dsh-webhook-github` adapter Config namespaces, their
 * managed-profile enable switches, and the signing credential each adapter names. Rules remain
 * trusted Host-profile modules and Harness keeps no delivery log; the page states that instead
 * of inventing client-side state.
 */
@Composable
internal fun WebhookSettingsPage(
    onClose: () -> Unit,
    viewModel: WebhookSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy = state.busy || state.loading
    LaunchedEffect(viewModel) { viewModel.refresh() }
    HostSettingsPage(
        title = stringResource(R.string.webhooks_title),
        onClose = onClose,
        action = {
            IconButton(onClick = viewModel::refresh, enabled = !busy) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.plugins_native_refresh),
                )
            }
        },
    ) {
        if (state.loading && !state.loaded) {
            Text(stringResource(R.string.common_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        state.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        if (state.writable == false) {
            Text(
                stringResource(R.string.plugins_native_read_only),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.loaded) {
            SettingsBlock {
                Text(
                    stringResource(R.string.webhooks_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.webhooks_rules_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.runtimes.forEach { runtime ->
                WebhookRuntimeCard(runtime, busy, viewModel)
            }
            if (state.runtimes.isEmpty() && state.adapters.isNotEmpty()) {
                SettingsBlock {
                    Text(
                        stringResource(R.string.webhooks_runtime_missing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.adapters.isEmpty()) {
                SettingsBlock {
                    Text(stringResource(R.string.webhooks_empty), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.webhooks_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                state.adapters.forEach { adapter ->
                    WebhookAdapterCard(adapter, state, busy, viewModel)
                }
            }
        }
    }
}

@Composable
private fun WebhookRuntimeCard(
    runtime: WebhookModule,
    busy: Boolean,
    viewModel: WebhookSettingsViewModel,
) {
    SettingsBlock {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.small),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.webhooks_runtime_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    runtime.entryId,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                runtime.phase?.let {
                    Text(
                        stringResource(pluginPhaseLabel(it)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (runtime.toggleable) {
                val label = stringResource(R.string.webhooks_runtime_title)
                Switch(
                    checked = runtime.enabled,
                    onCheckedChange = { viewModel.togglePlugin(runtime) },
                    modifier = Modifier.semantics { contentDescription = label },
                    enabled = !busy,
                )
            }
        }
        if (!runtime.toggleable && runtime.readOnlyReason == null) {
            Text(
                stringResource(R.string.webhooks_toggle_unavailable),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        runtime.readOnlyReason?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        runtime.diagnostic?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun WebhookAdapterCard(
    adapter: WebhookModule,
    state: WebhookSettingsUiState,
    busy: Boolean,
    viewModel: WebhookSettingsViewModel,
) {
    val editable = state.writable == true && !busy
    SettingsBlock {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.small),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(
                        if (adapter.isInferred) R.string.webhooks_adapter_generic_title
                        else R.string.webhooks_github_adapter_title,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    adapter.entryId,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                adapter.phase?.let {
                    Text(
                        stringResource(pluginPhaseLabel(it)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (adapter.toggleable) {
                val label = stringResource(
                    if (adapter.isInferred) R.string.webhooks_adapter_generic_title
                    else R.string.webhooks_github_adapter_title,
                )
                Switch(
                    checked = adapter.enabled,
                    onCheckedChange = { viewModel.togglePlugin(adapter) },
                    modifier = Modifier.semantics { contentDescription = label },
                    enabled = !busy,
                )
            }
        }
        if (!adapter.toggleable && adapter.readOnlyReason == null) {
            Text(
                stringResource(R.string.webhooks_toggle_unavailable),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        adapter.readOnlyReason?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        adapter.diagnostic?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
        val namespace = adapter.namespace
        if (namespace != null) {
            WebhookConfigFields(namespace, editable, viewModel)
            val ref = adapter.secretRef
            if (ref != null) {
                WebhookSecretControl(
                    ref = ref,
                    info = state.credentials[ref],
                    credentialsLoaded = state.credentialsLoaded,
                    credentialsUnavailable = state.credentialsUnavailable,
                    editable = editable,
                    busy = busy,
                    viewModel = viewModel,
                )
            } else {
                Text(
                    stringResource(R.string.webhooks_secret_reference_missing),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Text(
                stringResource(
                    if (adapter.enabled) R.string.webhooks_adapter_no_config
                    else R.string.webhooks_adapter_disabled_config,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun WebhookConfigFields(
    namespace: SettingsNamespaceView,
    editable: Boolean,
    viewModel: WebhookSettingsViewModel,
) {
    SchemaFields(
        namespace,
        busy = !editable,
        onUpdate = viewModel::updateSetting,
        onReset = viewModel::resetSetting,
        labels = mapOf(
            "source" to R.string.webhooks_field_source,
            "path" to R.string.webhooks_field_path,
            "secretEnv" to R.string.webhooks_field_secret_env,
            "maxBodyBytes" to R.string.webhooks_field_max_body,
        ),
    )
}

@Composable
private fun WebhookSecretControl(
    ref: String,
    info: CredentialInfo?,
    credentialsLoaded: Boolean,
    credentialsUnavailable: Boolean,
    editable: Boolean,
    busy: Boolean,
    viewModel: WebhookSettingsViewModel,
) {
    var editing by remember(ref) { mutableStateOf(false) }
    var input by remember(ref) { mutableStateOf("") }
    var confirmClear by remember(ref) { mutableStateOf(false) }
    val configured = info?.configured == true
    val canWrite = editable && !busy && info?.writable == true
    val status = when {
        credentialsUnavailable -> R.string.webhooks_secret_unavailable
        !credentialsLoaded -> R.string.common_loading
        configured -> R.string.webhooks_secret_configured
        else -> R.string.webhooks_secret_missing
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = DsSpacing.small),
        verticalArrangement = Arrangement.spacedBy(DsSpacing.tiny),
    ) {
        Text(stringResource(R.string.webhooks_secret_title), style = MaterialTheme.typography.titleSmall)
        Text(ref, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.small),
        ) {
            Text(
                stringResource(status),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = if (credentialsUnavailable) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (canWrite) {
                OutlinedButton(
                    onClick = {
                        if (editing) {
                            val value = input
                            if (value.isNotBlank()) {
                                editing = false
                                input = ""
                                viewModel.setCredential(ref, value)
                            }
                        } else {
                            input = ""
                            editing = true
                        }
                    },
                    enabled = !editing || input.isNotBlank(),
                ) {
                    Text(
                        stringResource(
                            when {
                                editing -> R.string.common_save
                                configured -> R.string.webhooks_secret_change
                                else -> R.string.webhooks_secret_set
                            },
                        ),
                    )
                }
                if (configured) {
                    TextButton(onClick = { confirmClear = true }, enabled = !busy) {
                        Text(stringResource(R.string.webhooks_secret_clear))
                    }
                }
            }
        }
        if (editing) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.webhooks_secret_input)) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                enabled = !busy,
            )
            TextButton(
                onClick = {
                    editing = false
                    input = ""
                },
                enabled = !busy,
            ) { Text(stringResource(R.string.common_cancel)) }
        }
        if (info?.writable == false) {
            Text(
                stringResource(R.string.webhooks_secret_readonly),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.webhooks_secret_clear_confirm_title)) },
            text = { Text(stringResource(R.string.webhooks_secret_clear_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    viewModel.clearCredential(ref)
                }) { Text(stringResource(R.string.webhooks_secret_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}
