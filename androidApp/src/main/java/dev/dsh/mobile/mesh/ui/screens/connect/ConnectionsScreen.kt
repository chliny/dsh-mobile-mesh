package dev.dsh.mobile.mesh.ui.screens.connect

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.connection.ConnectionTrace
import dev.dsh.mobile.mesh.connection.HostConfig
import dev.dsh.mobile.mesh.ui.components.StateDot
import dev.dsh.mobile.mesh.ui.components.StateDotState
import dev.dsh.mobile.mesh.ui.components.AppDialog
import dev.dsh.mobile.mesh.ui.components.SectionHeader
import dev.dsh.mobile.mesh.ui.rememberHostsStore
import dev.dsh.mobile.mesh.ui.screens.main.SheetRow
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import dev.dsh.mobile.mesh.connection.ConnectionPhase

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun ConnectionsScreen(
    onClose: () -> Unit,
    onConnectAttempt: () -> Unit = {},
    onConnectHost: (HostConfig) -> Unit,
    onUpdateToken: (HostConfig) -> Unit,
    onEditHost: (HostConfig) -> Unit,
    onDeleteHost: (HostConfig) -> Unit,
    onDisconnect: () -> Unit = {},
    onAdd: () -> Unit,
    onOpenSettings: () -> Unit,
    // A recovery in flight owns this list: settings would only reappear behind the recovery scrim,
    // so the entry is disabled until it settles. An explicit attempt may leave for settings.
    settingsEnabled: Boolean = true,
    connectedHostId: String?,
    connectingHostId: String? = null,
    connectionPhase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    connectionState: ConnectUiState = ConnectUiState(),
    onCancelConnection: () -> Unit = {},
    onRequestToken: () -> Unit = {},
    onDismissToken: () -> Unit = {},
    onSubmitToken: (String) -> Unit = {},
) {
    val hostsStore = rememberHostsStore()
    val hosts by hostsStore.hosts.collectAsStateWithLifecycle(initialValue = emptyList())
    var tokenHost by remember { mutableStateOf<HostConfig?>(null) }
    var menuHost by remember { mutableStateOf<HostConfig?>(null) }
    var deleteHost by remember { mutableStateOf<HostConfig?>(null) }
    // Both the system Back gesture and the app-bar arrow close through `onClose`; the root decides
    // whether an in-flight attempt may leave the list (toward settings while an explicit attempt
    // runs, never while an established connection is still being recovered).
    BackHandler(onBack = onClose)

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = DsSpacing.comfortable, vertical = DsSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.medium),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                modifier = Modifier.size(20.dp),
            )
        }
                Text(
                    stringResource(R.string.connect_connections),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onAdd,
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.connect_add_connection),
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    enabled = settingsEnabled,
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.settings_title),
                    )
                }
            }
            SectionHeader(stringResource(R.string.connect_remembered))
            if (hosts.isEmpty()) {
                Text(
                    stringResource(R.string.connect_remembered_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(DsSpacing.small),
                ) {
                    items(hosts, key = HostConfig::id) { host ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        // Journaled so a disconnect/connect pair in the manager's
                                        // trace can be attributed to this surface, or ruled out.
                                        ConnectionTrace.record(
                                            "ui-input",
                                            "action=row-select connecting=${connectionState.connecting}" +
                                                " current=${host.id == connectedHostId} phase=$connectionPhase",
                                        )
                                        if (shouldOpenSessionsForCurrentHost(host.id, connectedHostId, connectionPhase)) {
                                            onConnectHost(host)
                                        } else {
                                            if (shouldResetBeforeSelectingHost(connectionState.connecting)) onConnectAttempt()
                                            onConnectHost(host)
                                        }
                                    },
                                    onLongClick = { menuHost = host },
                                )
                                .padding(vertical = DsSpacing.small),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(host.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Text(host.displayAddress, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (host.id == connectingHostId) {
                                CircularProgressIndicator(
                                    modifier = Modifier.padding(end = DsSpacing.small),
                                    strokeWidth = 2.dp,
                                )
                            }
                            when (connectionRowStatus(host.id, connectedHostId, connectingHostId, connectionPhase, host.isLoopback)) {
                                ConnectionRowStatus.CONNECTING -> Text(
                                    stringResource(R.string.connect_connecting),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                ConnectionRowStatus.CONNECTED -> Text(
                                    stringResource(R.string.connect_current),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                ConnectionRowStatus.SAME_DEVICE -> Text(
                                    stringResource(R.string.connect_same_device),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                ConnectionRowStatus.NONE -> Unit
                            }
                        }
                    }
                }
            }
            // Connection progress is shown on the selected row. Keeping a second, page-level
            // progress panel here makes every connection look globally busy and duplicates the
            // spinner that identifies which host is actually being connected.
            val activeConnectedHost = hosts.firstOrNull { it.id == connectedHostId }
            if (connectionState.sessionTokenStale &&
                connectionPhase == ConnectionPhase.CONNECTED &&
                activeConnectedHost != null
            ) {
                // The cookie still works, but the harness rotated the token that renews it. Offer
                // the replacement now rather than at the 401 that would otherwise sign the user out.
                ConnectSessionTokenStaleBlock(onUpdateToken = { onUpdateToken(activeConnectedHost) })
            }
            connectionState.authorizationPending?.let { message -> ConnectAuthorizationPendingBlock(message) }
            connectionState.failure?.let { failure ->
                ConnectFailureBlock(
                    failure = failure,
                    attempted = connectionState.attempted,
                    sshEnabled = connectionState.remembered.firstOrNull { host ->
                        connectionAttemptAuthority(host.host, host.port, host.sshEnabled, host.sshPort) == connectionState.attempted
                    }?.sshEnabled == true,
                    sshPort = connectionState.remembered.firstOrNull { host ->
                        connectionAttemptAuthority(host.host, host.port, host.sshEnabled, host.sshPort) == connectionState.attempted
                    }?.sshPort,
                    retrying = connectionState.retrying,
                    onCancel = onCancelConnection,
                    onSignIn = onRequestToken,
                )
            }
        }
    }
    menuHost?.let { host ->
        AppDialog(title = host.name, onDismiss = { menuHost = null }) {
            val disconnectEnabled = canDisconnectConnectionRow(
                hostId = host.id,
                connectedHostId = connectedHostId,
                connectingHostId = connectingHostId,
                phase = connectionPhase,
            )
            SheetRow(
                title = stringResource(R.string.connect_disconnect),
                enabled = disconnectEnabled,
                onClick = { menuHost = null; onDisconnect() },
            )
            SheetRow(
                title = stringResource(R.string.connect_update_token),
                onClick = { menuHost = null; onUpdateToken(host) },
            )
            val mutationEnabled = canMutateConnectionRow(
                hostId = host.id,
                connectedHostId = connectedHostId,
                connectingHostId = connectingHostId,
                phase = connectionPhase,
            )
            SheetRow(
                title = stringResource(R.string.common_edit),
                enabled = mutationEnabled,
                onClick = { menuHost = null; onEditHost(host) },
            )
            SheetRow(
                title = stringResource(R.string.common_delete),
                enabled = mutationEnabled,
                onClick = { menuHost = null; deleteHost = host },
            )
        }
    }
    if (connectionState.signInOpen) {
        LaunchTokenDialog(
            signingIn = connectionState.signingIn,
            error = connectionState.signInError,
            onDismiss = { onDismissToken() },
            onSubmit = onSubmitToken,
        )
    }
    deleteHost?.let { host ->
        AppDialog(
            title = stringResource(R.string.connect_delete_title),
            onDismiss = { deleteHost = null },
        ) {
            Text(
                stringResource(R.string.connect_delete_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { deleteHost = null }) {
            Text(
                stringResource(R.string.common_cancel),
                style = MaterialTheme.typography.labelLarge,
            )
        }
                Button(onClick = { deleteHost = null; onDeleteHost(host) },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) {
            Text(
                stringResource(R.string.common_delete),
                style = MaterialTheme.typography.labelLarge,
            )
        }
            }
        }
    }
}
