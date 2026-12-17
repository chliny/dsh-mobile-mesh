package dev.dsh.mobile.mesh.ui.screens.connect

import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.connection.ConnectStage
import dev.dsh.mobile.mesh.connection.ConnectionDraft
import dev.dsh.mobile.mesh.connection.DiscoveredHost
import dev.dsh.mobile.mesh.connection.HostConfig
import dev.dsh.mobile.mesh.connection.MeshTransport
import dev.dsh.mobile.mesh.connection.SshAuthentication
import dev.dsh.mobile.mesh.connection.parseHostInput
import dev.dsh.mobile.mesh.connection.withHttpsScheme
import dev.dsh.mobile.mesh.core.wire.parseQrLoginLink
import dev.dsh.mobile.mesh.ui.components.AppToastHost
import dev.dsh.mobile.mesh.ui.components.rememberAppToast
import dev.dsh.mobile.mesh.ui.components.ToggleRow
import dev.dsh.mobile.mesh.ui.components.MeshMark
import dev.dsh.mobile.mesh.ui.components.SectionHeader
import dev.dsh.mobile.mesh.ui.components.AppDialog
import dev.dsh.mobile.mesh.ui.components.StateDot
import dev.dsh.mobile.mesh.ui.components.StateDotState
import dev.dsh.mobile.mesh.ui.components.relativeTime
import dev.dsh.mobile.mesh.ui.theme.statusColors
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun shouldRestoreConnectionDraft(editingHost: HostConfig?, restoreDraft: Boolean, draftAvailable: Boolean): Boolean =
    editingHost == null && restoreDraft && draftAvailable

internal fun shouldEnableConnectButton(connectInFlight: Boolean, formValid: Boolean): Boolean =
    !connectInFlight && formValid

/**
 * Choose how to reach a harness, then reach one.
 *
 */
internal fun connectionSaveFeedback(error: Throwable?, success: String, failurePrefix: String): String =
    error?.let {
        val detail = it.message?.trim().takeUnless { message -> message.isNullOrEmpty() }
            ?: it.javaClass.simpleName
        "$failurePrefix: $detail"
    } ?: success

@Composable
fun ConnectScreen(
    onClose: (() -> Unit)? = null,
    onOpenConnections: (() -> Unit)? = null,
    initialHost: HostConfig? = null,
    connectedHostId: String? = null,
    connectionPhase: dev.dsh.mobile.mesh.connection.ConnectionPhase = dev.dsh.mobile.mesh.connection.ConnectionPhase.DISCONNECTED,
    restoreDraft: Boolean = true,
    viewModel: ConnectViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val persistedDraft by viewModel.draft.collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    // Saveable: a rotation mid-connect used to wipe a hand-typed address.
    var connectionName by rememberSaveable { mutableStateOf("") }
    var host by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf("3080") }
    var useTls by rememberSaveable { mutableStateOf(false) }
    var meshTransportKey by rememberSaveable { mutableStateOf("direct") }
    val meshTransport = MeshTransport.of(meshTransportKey)
    var zeroTierNetworkId by rememberSaveable { mutableStateOf("") }
    var zeroTierPlanetId by rememberSaveable { mutableStateOf<String?>(null) }
    var zeroTierPlanetBase64 by rememberSaveable { mutableStateOf("") }
    var zeroTierPlanetError by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var tailscaleHostname by rememberSaveable { mutableStateOf("") }
    // Direct Harness endpoints speak HTTP/WebSocket, not SSH. SSH is opt-in so a new connection
    // to the Harness port (usually 3080) cannot accidentally start an SSH identification exchange.
    var sshEnabled by rememberSaveable { mutableStateOf(false) }
    var sshPort by rememberSaveable { mutableStateOf("22") }
    var sshUsername by rememberSaveable { mutableStateOf("") }
    var sshAuthenticationKey by rememberSaveable { mutableStateOf("password") }
    val sshAuthentication = if (sshAuthenticationKey == "key") SshAuthentication.PRIVATE_KEY else SshAuthentication.PASSWORD
    var sshPassword by rememberSaveable { mutableStateOf("") }
    var sshPrivateKey by rememberSaveable { mutableStateOf("") }
    var sshPrivateKeyPassphrase by rememberSaveable { mutableStateOf("") }
    var launchToken by rememberSaveable { mutableStateOf("") }
    var sshDshHost by rememberSaveable { mutableStateOf("127.0.0.1") }
    var restoredForKey by remember { mutableStateOf<String?>(null) }
    // This is ephemeral UI feedback, not connection state; never restore a stale disabled button
    // after the activity/process is recreated.
    var connectInFlight by remember { mutableStateOf(false) }
    var qrScannerOpen by remember { mutableStateOf(false) }
    val editingHost = initialHost
    val formKey = editingHost?.id ?: "new"
    val editingActive = editingHost != null && shouldLockConnectionEditor(
        isEditingCurrentConnection = editingHost.id == connectedHostId,
        isEditingAttemptedConnection = state.connecting && state.attempted == connectionAttemptAuthority(
            editingHost.host,
            editingHost.port,
            editingHost.sshEnabled,
            editingHost.sshPort,
        ),
        phase = connectionPhase,
    )
    val editingThisAttempt = editingHost != null && state.connecting &&
        state.attempted == connectionAttemptAuthority(
            editingHost.host,
            editingHost.port,
            editingHost.sshEnabled,
            editingHost.sshPort,
        )
    val editingConnectionActive = editingHost?.id == connectedHostId &&
        connectionPhase in setOf(
            dev.dsh.mobile.mesh.connection.ConnectionPhase.CONNECTED,
            dev.dsh.mobile.mesh.connection.ConnectionPhase.RECONNECTING,
        )
    val mutationEnabled = shouldAllowConnectionMutation(
        editingHost?.id,
        connectedHostId,
        editingThisAttempt || editingConnectionActive,
        if (editingConnectionActive) connectionPhase else dev.dsh.mobile.mesh.connection.ConnectionPhase.DISCONNECTED,
    )
    val fieldsEnabled = !editingActive
    val newConnectionAction = shouldShowConnectAction(editingHost?.id, connectedHostId)
    LaunchedEffect(
        state.attempted,
        state.failure,
        state.authorizationPending,
        state.signInError,
        state.signInOpen,
        state.pairingSignIn.phase,
    ) {
        val pairingActive = state.pairingSignIn.phase == PairingSignInPhase.Requesting ||
            state.pairingSignIn.phase == PairingSignInPhase.Waiting
        val pairingFinished = state.pairingSignIn.phase != PairingSignInPhase.Idle && !pairingActive
        if (state.attempted == null || state.failure != null || state.signInError != null ||
            (state.signInOpen && !pairingActive) || pairingFinished
        ) {
            connectInFlight = false
        }
    }
    val formValid = isConnectFormValid(
        host = host,
        port = port,
        sshEnabled = sshEnabled,
        sshUsername = sshUsername,
        sshPort = sshPort,
        sshDshHost = sshDshHost,
        secret = if (sshAuthentication == SshAuthentication.PASSWORD) sshPassword else sshPrivateKey,
        tailscaleHostname = if (meshTransport == MeshTransport.TAILSCALE) tailscaleHostname else "",
    )
    val connectEnabled = fieldsEnabled && shouldEnableConnectButton(connectInFlight, formValid)
    fun launchConnect(login: ConnectLoginSpec) {
        if (connectInFlight) return
        connectInFlight = true
        val transport = meshTransport
        android.util.Log.d(
            "ConnectScreen",
            "Connect clicked transport=${transport?.storedValue} host=$host valid=$connectEnabled login=$login",
        )
        if (!connectEnabled) {
            connectInFlight = false
            android.util.Log.w("ConnectScreen", "Connect rejected by form validation")
        } else if (transport == null) {
            viewModel.connectManual(
                connectionName, host, port, useTls, sshEnabled, sshPort, sshUsername, sshAuthentication,
                sshPassword, sshPrivateKey, sshPrivateKeyPassphrase, sshDshHost, launchToken, login = login,
            )
        } else {
            viewModel.connectMesh(
                connectionName, host, port, useTls, transport, zeroTierNetworkId, tailscaleHostname,
                sshEnabled, sshPort, sshUsername, sshAuthentication,
                sshPassword, sshPrivateKey, sshPrivateKeyPassphrase,
                sshDshHost, zeroTierPlanetId, zeroTierPlanetBase64, launchToken, login = login,
            )
        }
    }
    onOpenConnections?.let { openConnections ->
        BackHandler { openConnections() }
    }

    LaunchedEffect(persistedDraft, editingHost, formKey) {
        if (restoredForKey != formKey) {
            val saved = editingHost
            if (saved == null && !shouldRestoreConnectionDraft(editingHost, restoreDraft, persistedDraft != null)) {
                restoredForKey = formKey
                return@LaunchedEffect
            }
            if (saved != null) {
                connectionName = saved.name
                host = saved.host
                port = saved.port.toString()
                useTls = saved.useTls
                meshTransportKey = saved.meshTransport?.storedValue ?: "direct"
                zeroTierNetworkId = saved.zeroTierNetworkId.orEmpty()
                zeroTierPlanetId = saved.zeroTierPlanetId
                zeroTierPlanetBase64 = saved.zeroTierPlanetBase64.orEmpty()
                withContext(Dispatchers.IO) { viewModel.savedSshCredentials(saved.id) }?.let { credentials ->
                    sshPassword = credentials.password.orEmpty()
                    sshPrivateKey = credentials.privateKey.orEmpty()
                    sshPrivateKeyPassphrase = credentials.privateKeyPassphrase.orEmpty()
                }
                tailscaleHostname = saved.tailscaleHostname.orEmpty()
                sshEnabled = saved.sshEnabled
                sshPort = saved.sshPort.toString()
                sshUsername = saved.sshUsername.orEmpty()
                sshAuthenticationKey = if (saved.sshAuthentication == SshAuthentication.PRIVATE_KEY) "key" else "password"
                sshDshHost = saved.sshDshHost
                launchToken = saved.launchToken
            } else if (persistedDraft != null) {
                val draft = persistedDraft ?: return@LaunchedEffect
                connectionName = draft.name
                host = draft.host
                port = draft.port
                // An older draft may carry a scheme but no switch value; the scheme still counts.
                useTls = parseHostInput(draft.host)?.useTls ?: draft.useTls
                meshTransportKey = draft.meshTransport
                zeroTierNetworkId = draft.zeroTierNetworkId
                zeroTierPlanetId = draft.zeroTierPlanetId
                zeroTierPlanetBase64 = draft.zeroTierPlanetBase64
                tailscaleHostname = draft.tailscaleHostname
                sshEnabled = draft.sshEnabled
                sshPort = draft.sshPort
                sshUsername = draft.sshUsername
                sshAuthenticationKey = if (draft.sshAuthentication == SshAuthentication.PRIVATE_KEY) "key" else "password"
                sshPassword = draft.sshPassword
                sshPrivateKey = draft.sshPrivateKey
                sshPrivateKeyPassphrase = draft.sshPrivateKeyPassphrase
                launchToken = draft.launchToken
                sshDshHost = draft.sshDshHost
            }
            restoredForKey = formKey
        }
    }

    LaunchedEffect(
        restoredForKey, connectionName, host, port, useTls, meshTransportKey, zeroTierNetworkId, zeroTierPlanetId, zeroTierPlanetBase64,
        tailscaleHostname, sshEnabled, sshPort, sshUsername, sshAuthentication,
        sshPassword, sshPrivateKey, sshPrivateKeyPassphrase, launchToken,
        sshDshHost,
    ) {
        if (restoredForKey == formKey) viewModel.saveDraft(
            ConnectionDraft(
                name = connectionName,
                host = host,
                port = port,
                useTls = useTls,
                meshTransport = meshTransportKey,
                zeroTierNetworkId = zeroTierNetworkId,
                zeroTierPlanetId = zeroTierPlanetId,
                zeroTierPlanetBase64 = zeroTierPlanetBase64,
                tailscaleHostname = tailscaleHostname,
                sshEnabled = sshEnabled,
                sshPort = sshPort,
                sshUsername = sshUsername,
                sshAuthentication = sshAuthentication,
                sshPassword = sshPassword,
                sshPrivateKey = sshPrivateKey,
                sshPrivateKeyPassphrase = sshPrivateKeyPassphrase,
                launchToken = launchToken,
                sshDshHost = sshDshHost,
            ),
        )
    }
    val scope = rememberCoroutineScope()
    val toast = rememberAppToast()
    val planetPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            viewModel.importZeroTierPlanet(uri).fold(
                onSuccess = { zeroTierPlanetId = it; zeroTierPlanetError = null },
                onFailure = { zeroTierPlanetError = it.message },
            )
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DsSpacing.xlarge, vertical = DsSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.comfortable),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                onOpenConnections?.let { openConnections ->
                    IconButton(onClick = openConnections) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                modifier = Modifier.size(20.dp),
            )
        }
                } ?: onClose?.let { close ->
                    IconButton(onClick = close) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                modifier = Modifier.size(20.dp),
            )
        }
                }
            }

            ConnectHeader()

            Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
                    TextField(
                        value = connectionName,
                        onValueChange = { connectionName = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.connect_name_hint), style = MaterialTheme.typography.bodyMedium) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.connect_name_label)) },
                        colors = connectFieldColors(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextField(
                            value = host,
                            onValueChange = { value ->
                                host = value
                                // A typed scheme is an explicit choice; mirror it in the switch so
                                // the two controls never disagree.
                                parseHostInput(value)?.useTls?.let { useTls = it }
                            },
                            modifier = Modifier.weight(1f),
                            placeholder = {
                                Text(stringResource(R.string.connect_host_hint), style = MaterialTheme.typography.bodyMedium)
                            },
                            singleLine = true,
                            label = { Text(stringResource(R.string.connect_host_label)) },
                             enabled = fieldsEnabled,
                           colors = connectFieldColors(),
                        )
                        Spacer(Modifier.width(DsSpacing.compact))
                        TextField(
                            value = port,
                            onValueChange = { port = it.filter { c -> c.isDigit() } },
                            modifier = Modifier.width(92.dp),
                            singleLine = true,
                            label = { Text(stringResource(R.string.connect_port_label)) },
                             enabled = fieldsEnabled,
                           colors = connectFieldColors(),
                        )
                    }
                    ToggleRow(
                        label = stringResource(R.string.connect_https_enabled),
                        checked = useTls,
                        hint = stringResource(R.string.connect_https_hint),
                        enabled = fieldsEnabled,
                    ) {
                        if (fieldsEnabled) {
                            useTls = !useTls
                            host = withHttpsScheme(host, useTls)
                        }
                    }
                    val transportChoices = listOf(
                        "direct" to stringResource(R.string.connect_transport_direct),
                        MeshTransport.ZERO_TIER.storedValue to stringResource(R.string.connect_transport_zerotier),
                        MeshTransport.TAILSCALE.storedValue to stringResource(R.string.connect_transport_tailscale),
                    )
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        transportChoices.forEachIndexed { index, (key, label) ->
                            SegmentedButton(
                                selected = (meshTransport?.storedValue ?: "direct") == key,
                                onClick = { meshTransportKey = key },
                                enabled = fieldsEnabled,
                                shape = SegmentedButtonDefaults.itemShape(index, transportChoices.size),
                                modifier = Modifier.weight(1f),
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                    when (meshTransport) {
                        MeshTransport.ZERO_TIER -> Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
                            TextField(
                                value = zeroTierNetworkId,
                                onValueChange = { zeroTierNetworkId = it.filter(Char::isLetterOrDigit) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.connect_zerotier_network_id)) },
                                singleLine = true,
                               enabled = fieldsEnabled,
                            colors = connectFieldColors(),
                            )
                             Button(onClick = { planetPicker.launch(arrayOf("*/*")) },
            enabled = fieldsEnabled) {
            Text(
                if (zeroTierPlanetId == null) stringResource(R.string.connect_zerotier_planet_import)
                                 else stringResource(R.string.connect_zerotier_planet_replace),
                style = MaterialTheme.typography.labelLarge,
            )
        }
                            TextField(
                                value = zeroTierPlanetBase64,
                                onValueChange = { zeroTierPlanetBase64 = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.connect_zerotier_planet_base64)) },
                                minLines = 3,
                                maxLines = 5,
                               enabled = fieldsEnabled,
                            colors = connectFieldColors(),
                            )
                            Button(onClick = {
                                    scope.launch {
                                        viewModel.importZeroTierPlanetBase64(zeroTierPlanetBase64).fold(
                                            onSuccess = {
                                                zeroTierPlanetId = it
                                                zeroTierPlanetError = null
                                            },
                                            onFailure = { zeroTierPlanetError = it.message },
                                        )
                                    }
                                },
            enabled = fieldsEnabled && zeroTierPlanetBase64.isNotBlank()) {
            Text(
                stringResource(R.string.connect_zerotier_planet_base64_import),
                style = MaterialTheme.typography.labelLarge,
            )
        }
                            zeroTierPlanetId?.let {
                                Text(
                                    stringResource(R.string.connect_zerotier_planet_id, it.take(12)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            zeroTierPlanetError?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        MeshTransport.TAILSCALE -> TextField(
                            value = tailscaleHostname,
                            onValueChange = { tailscaleHostname = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.connect_tailscale_hostname)) },
                             enabled = fieldsEnabled,
                            singleLine = true,
                           colors = connectFieldColors(),
                        )
                        null -> Unit
                    }
                    if (meshTransport != null) Text(
                        stringResource(R.string.connect_mesh_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ToggleRow(
                        label = stringResource(R.string.connect_ssh_enabled),
                        checked = sshEnabled,
                         enabled = fieldsEnabled,
                    ) { if (fieldsEnabled) sshEnabled = !sshEnabled }
                    if (sshEnabled) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextField(
                                value = sshUsername,
                                onValueChange = { sshUsername = it },
                                modifier = Modifier.weight(1f),
                                label = { Text(stringResource(R.string.connect_ssh_username)) },
                                singleLine = true,
                               enabled = fieldsEnabled,
                            colors = connectFieldColors(),
                            )
                            Spacer(Modifier.width(DsSpacing.compact))
                            TextField(
                                value = sshPort,
                                onValueChange = { sshPort = it.filter(Char::isDigit) },
                                modifier = Modifier.width(92.dp),
                                label = { Text(stringResource(R.string.connect_ssh_port)) },
                                singleLine = true,
                               enabled = fieldsEnabled,
                            colors = connectFieldColors(),
                            )
                        }
                        val sshChoices = listOf(
                            "password" to stringResource(R.string.connect_ssh_password_auth),
                            "key" to stringResource(R.string.connect_ssh_key_auth),
                        )
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            sshChoices.forEachIndexed { index, (key, label) ->
                                SegmentedButton(
                                    selected = sshAuthenticationKey == key,
                                    onClick = { if (fieldsEnabled) sshAuthenticationKey = key },
                                    enabled = fieldsEnabled,
                                    shape = SegmentedButtonDefaults.itemShape(index, sshChoices.size),
                                    modifier = Modifier.weight(1f),
                                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                        if (sshAuthentication == SshAuthentication.PASSWORD) {
                            TextField(
                                value = sshPassword,
                                onValueChange = { sshPassword = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.connect_ssh_password)) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                               enabled = fieldsEnabled,
                            colors = connectFieldColors(),
                            )
                        } else {
                            TextField(
                                value = sshPrivateKey,
                                onValueChange = { sshPrivateKey = it },
                                modifier = Modifier.fillMaxWidth().height(160.dp),
                                label = { Text(stringResource(R.string.connect_ssh_private_key)) },
                               enabled = fieldsEnabled,
                            colors = connectFieldColors(),
                            )
                            TextField(
                                value = sshPrivateKeyPassphrase,
                                onValueChange = { sshPrivateKeyPassphrase = it },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.connect_ssh_key_passphrase)) },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                               enabled = fieldsEnabled,
                            colors = connectFieldColors(),
                            )
                        }
                        TextField(
                            value = sshDshHost,
                            onValueChange = { sshDshHost = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.connect_ssh_dsh_host)) },
                             enabled = fieldsEnabled,
                            singleLine = true,
                           colors = connectFieldColors(),
                        )
                    }
                    TextField(
                        value = launchToken,
                        onValueChange = { launchToken = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.connect_launch_token)) },
                        placeholder = { Text(stringResource(R.string.connect_launch_token_hint)) },
                         enabled = fieldsEnabled,
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        colors = connectFieldColors(),
                    )
                    if (editingHost == null) {
                        state.signInError?.takeIf { !state.signInOpen }?.let { error ->
                            Text(
                                signInErrorText(error),
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColors.warningText,
                            )
                        }
                        OutlinedButton(
                            onClick = { launchConnect(ConnectLoginSpec.Pairing) },
                            enabled = connectEnabled,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(R.string.connect_login_pair),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        OutlinedButton(
                            onClick = { qrScannerOpen = true },
                            enabled = fieldsEnabled && !connectInFlight,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(R.string.connect_login_qr),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    if (editingHost != null) {
                        Button(onClick = { confirmDelete = true },
            enabled = mutationEnabled,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) {
            Text(
                stringResource(R.string.common_delete),
                style = MaterialTheme.typography.labelLarge,
            )
        }
                    }
                    OutlinedButton(onClick = {
                            viewModel.saveConnection(
                                existing = editingHost, name = connectionName, host = host, port = port,
                                httpsEnabled = useTls,
                                transport = meshTransport, networkId = zeroTierNetworkId,
                                planetId = zeroTierPlanetId, planetBase64 = zeroTierPlanetBase64,
                                tailscaleHostname = tailscaleHostname, sshEnabled = sshEnabled,
                                sshPort = sshPort, sshUsername = sshUsername,
                                sshAuthentication = sshAuthentication, sshPassword = sshPassword,
                                sshPrivateKey = sshPrivateKey, sshPrivateKeyPassphrase = sshPrivateKeyPassphrase,
                                sshDshHost = sshDshHost, launchToken = launchToken,
                                onSaved = {
                                    toast.second(context.getString(R.string.connect_save_success))
                                    if (shouldReturnToConnectionsAfterSave(editingHost == null, onOpenConnections != null)) {
                                        onOpenConnections?.invoke()
                                    }
                                },
                                onFailed = { error ->
                                    toast.second(connectionSaveFeedback(error, context.getString(R.string.connect_save_success), context.getString(R.string.connect_save_failed, "").removeSuffix(": ")))
                                },
                            )
                        },
            enabled = shouldEnableConnectionSave(
                            editingHost?.id,
                            connectedHostId,
                            editingThisAttempt || editingConnectionActive,
                            if (editingConnectionActive) connectionPhase else dev.dsh.mobile.mesh.connection.ConnectionPhase.DISCONNECTED,
                        ),
            modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.connect_save),
                style = MaterialTheme.typography.labelLarge,
            )
        }
                    if (editingHost == null) Button(
                        onClick = { launchConnect(ConnectLoginSpec.Token) },
                        enabled = connectEnabled,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(R.string.connect_button),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
            }

            if (connectInFlight) {
                ConnectProgressRow(state.stage, state.attempted)
            }
            // Only the new-connection form starts attempts of its own. Editing a remembered
            // connection only saves it, so pending authorization and failures still in the shared
            // state belong to the connection list and must not be carried in here.
            if (editingHost == null) {
                state.authorizationPending?.let { message -> ConnectAuthorizationPendingBlock(message) }
                state.failure?.let { failure ->
                    ConnectFailureBlock(
                        failure = failure,
                        attempted = state.attempted,
                        sshEnabled = sshEnabled,
                        sshPort = sshPort.toIntOrNull(),
                        retrying = state.retrying,
                        onCancel = viewModel::cancelConnect,
                        onSignIn = { viewModel.setSignInOpen(true) },
                    )
                }
            }
            Spacer(Modifier.height(DsSpacing.large))
        }
    }
    val pendingDeletion = editingHost
    AppToastHost(toast, modifier = Modifier.fillMaxWidth())
    if (confirmDelete && pendingDeletion != null && mutationEnabled) {
        AppDialog(
            title = stringResource(R.string.connect_delete_title),
            onDismiss = { confirmDelete = false },
        ) {
            Text(stringResource(R.string.connect_delete_message), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { confirmDelete = false }) {
            Text(
                stringResource(R.string.common_cancel),
                style = MaterialTheme.typography.labelLarge,
            )
        }
                Spacer(Modifier.width(DsSpacing.small))
                Button(onClick = {
                        viewModel.forget(pendingDeletion)
                        confirmDelete = false
                        onOpenConnections?.invoke() ?: onClose?.invoke()
                    },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) {
            Text(
                stringResource(R.string.common_delete),
                style = MaterialTheme.typography.labelLarge,
            )
        }
            }
        }
    }
    if (qrScannerOpen) {
        QrScannerDialog(
            onDismiss = { qrScannerOpen = false },
            onScanned = { raw ->
                qrScannerOpen = false
                val link = parseQrLoginLink(raw)
                if (link == null) {
                    viewModel.connectQrLink(raw)
                } else if (host.isNotBlank() && connectEnabled) {
                    launchConnect(ConnectLoginSpec.Qr(link))
                } else if (viewModel.connectQrLink(raw)) {
                    connectInFlight = true
                }
            },
        )
    }
    if (state.signInOpen) {
        ConnectionSignInDialog(
            signingIn = state.signingIn,
            error = state.signInError,
            pairing = state.pairingSignIn,
            onDismiss = { viewModel.setSignInOpen(false) },
            onSubmitToken = viewModel::signIn,
            onStartPairing = viewModel::startPairingSignIn,
            onCancelPairing = viewModel::cancelPairingSignIn,
            onQrScanned = viewModel::signInWithQr,
        )
    }
}

/**
 * The screen's own masthead.
 *
 * Deliberately not [EmptyHero], which is the *chat's* empty state: it carries a "Preview" pill that
 * means nothing here, centres 32dp of padding around a 64dp mark, and pushed the mode chooser and
 * the one button on this screen below the fold on a normal phone.
 */
@Composable
private fun ConnectHeader() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.medium),
    ) {
        MeshMark(Modifier.size(40.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.app_long_name),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.connect_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


@Composable
internal fun connectFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    focusedIndicatorColor = MaterialTheme.colorScheme.primary,
    unfocusedIndicatorColor = MaterialTheme.colorScheme.outline,
    cursorColor = MaterialTheme.colorScheme.primary,
)

@Composable
private fun RecentHarnessCard(
    host: HostConfig,
    probe: HostProbe?,
    onConnect: () -> Unit,
    onForget: () -> Unit,
) {
    val reachable = probe as? HostProbe.Reachable
    val title = if (host.isLoopback) stringResource(R.string.connect_same_device) else host.name
    // 0.1.2 publishes only the host home. The harness version, its working directory and its
    // attached-session count all came from `host.describe`, which no longer exists.
    val home = reachable?.description?.home ?: host.lastHome

    OutlinedCard(
        onClick = onConnect,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(
                horizontal = DsSpacing.medium,
                vertical = DsSpacing.small,
            ),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.tiny),
        ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateDot(
                when (probe) {
                    is HostProbe.Reachable -> StateDotState.Done
                    HostProbe.Probing -> StateDotState.Running
                    HostProbe.Unreachable -> StateDotState.Idle
                    null -> StateDotState.Idle
                },
                size = 8.dp,
            )
            Spacer(Modifier.width(DsSpacing.compact))
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (host.lastConnectedAt > 0L) {
                    relativeTime(host.lastConnectedAt)
                } else {
                    stringResource(R.string.connect_never)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Text(
            listOfNotNull(
                host.displayAddress,
                home?.let { basename(it) },
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                statusLine(probe, home),
                style = MaterialTheme.typography.labelSmall,
                color = if (probe is HostProbe.Unreachable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onForget) {
            Text(
                stringResource(R.string.common_delete),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        }
            }
    }
}

/**
 * The third line: what the harness is, or why it has nothing to say.
 *
 * Through 0.1.1 this named the harness version and its attached-session count, both from
 * `host.describe`. Neither is published any more, so a reachable host shows the home directory it
 * reported — the only host fact 0.1.2 carries — and says so plainly when even that is unknown.
 */
@Composable
private fun statusLine(probe: HostProbe?, home: String?): String = when {
    probe is HostProbe.Probing -> stringResource(R.string.connect_checking)
    probe is HostProbe.Unreachable -> stringResource(R.string.connect_unreachable)
    home != null -> stringResource(R.string.connect_harness_home, home)
    probe is HostProbe.Reachable -> stringResource(R.string.connect_reachable)
    else -> stringResource(R.string.common_loading)
}

/**
 * What the connect attempt is doing, named.
 *
 * A greyed-out button is the same picture whether the handshake is a second from finishing or the
 * packets are being dropped by a firewall. Naming the stage costs one line and turns a wait into a
 * progress report — and when it stops, the stage it stopped on is itself a clue.
 */
@Composable
internal fun ConnectProgressRow(stage: ConnectStage, attempted: String?) {
    val label = when (stage) {
        ConnectStage.Validating -> stringResource(R.string.connect_stage_validating)
        ConnectStage.Reaching -> stringResource(R.string.connect_stage_reaching, attempted.orEmpty())
        ConnectStage.OpeningStreams -> stringResource(R.string.connect_stage_streams)
        ConnectStage.Verifying -> stringResource(R.string.connect_stage_verifying)
        ConnectStage.Connected -> stringResource(R.string.connect_stage_connected)
        ConnectStage.Idle -> return
    }
    val detail = when (stage) {
        ConnectStage.Validating -> stringResource(R.string.connect_stage_validating_detail)
        ConnectStage.Reaching -> stringResource(R.string.connect_stage_reaching_detail)
        ConnectStage.OpeningStreams -> stringResource(R.string.connect_stage_streams_detail)
        ConnectStage.Verifying -> stringResource(R.string.connect_stage_verifying_detail)
        ConnectStage.Connected -> stringResource(R.string.connect_stage_connected_detail)
        ConnectStage.Idle -> return
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(DsSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.xsmall),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateDot(StateDotState.Running, size = 8.dp)
                Spacer(Modifier.width(DsSpacing.xsmall))
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(
                progress = { stage.ordinal / (ConnectStage.entries.size - 1).toFloat() },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

/**
 * Why it did not connect, and what to do about it.
 *
 * Deliberately one sentence of cause and one of action, with no commands: the device that failed is
 * the phone, and the fix almost always happens on the computer. `harness/README.md` carries the
 * PowerShell.
 */
@Composable
internal fun ConnectFailureBlock(
    failure: ConnectFailure,
    attempted: String?,
    sshEnabled: Boolean,
    sshPort: Int?,
    retrying: Boolean,
    onCancel: () -> Unit,
    onSignIn: () -> Unit,
) {
    val authority = failureDisplayAuthority(
        attempted,
        sshEnabled = sshEnabled,
        sshPort = sshPort,
    ).orEmpty()
    val port = authority.substringAfterLast(':', "").toIntOrNull() ?: 0
    // `connect_failed` is formatted from the two halves so it reads as one address; feeding it the
    // whole authority plus an empty port left a trailing colon. Blank means there was nothing to
    // attempt (bad input), and a headline naming no address would say nothing.
    val missingSshCredentials = failure is ConnectFailure.Other &&
        failure.detail.contains("SSH credentials are missing", ignoreCase = true)
    val title = when {
        missingSshCredentials -> stringResource(
            R.string.connect_fail_ssh_credentials_title,
            authority.substringBeforeLast(':', authority),
        )
        failure is ConnectFailure.TrustFence -> stringResource(R.string.connect_fail_fence_title)
        authority.isBlank() -> null
        else -> stringResource(
            R.string.connect_failed,
            authority.substringBeforeLast(':', authority),
            port.toString(),
        )
    }
    val body = when (failure) {
        ConnectFailure.InvalidInput -> stringResource(R.string.connect_fail_invalid)
        is ConnectFailure.Other -> if (missingSshCredentials) {
            stringResource(R.string.connect_fail_ssh_credentials_body)
        } else {
            stringResource(R.string.connect_fail_other, authority, failure.detail)
        }
        is ConnectFailure.DifferentSubnet -> stringResource(
            R.string.connect_fail_subnet,
            authority,
            failure.localPrefix ?: stringResource(R.string.connect_unreachable),
        )
        ConnectFailure.Timeout -> stringResource(R.string.connect_fail_timeout, authority, port)
        ConnectFailure.Refused -> stringResource(R.string.connect_fail_refused, authority)
        ConnectFailure.TrustFence -> stringResource(R.string.connect_failed_fence)
        ConnectFailure.Unauthenticated -> stringResource(R.string.connect_fail_unauthenticated, authority)
        ConnectFailure.DnsFailure -> stringResource(R.string.connect_fail_dns, authority)
        ConnectFailure.NotAHarness -> stringResource(R.string.connect_fail_not_harness, authority)
        ConnectFailure.TlsFailure -> stringResource(R.string.connect_fail_tls, authority)
        ConnectFailure.StreamsBlocked -> stringResource(R.string.connect_fail_streams, authority)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(DsSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.xsmall),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateDot(StateDotState.Error, size = 8.dp)
                Spacer(Modifier.width(DsSpacing.xsmall))
                Text(
                    title ?: body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            // With no headline the body has already been shown beside the dot.
            if (title != null) Text(body, style = MaterialTheme.typography.bodySmall, color = statusColors.warningText)
            // A harness that has not signed this phone in is fixed here rather than on the
            // harness: it wants a launch token, and retrying without one only repeats the 401.
            if (failure is ConnectFailure.Unauthenticated) {
                TextButton(onClick = onSignIn) {
            Text(
                stringResource(R.string.connect_sign_in),
                style = MaterialTheme.typography.labelLarge,
            )
        }
            }
            // The loop backs off and retries forever; without this there is no way to stop it.
            if (retrying) {
                TextButton(onClick = onCancel) {
            Text(
                stringResource(R.string.connect_cancel),
                style = MaterialTheme.typography.labelLarge,
            )
        }
            }
        }
    }
}

/**
 * The connection works, but its stored launch token is no longer the harness's current one.
 *
 * Renewing the session needs that token, so the cookie will expire without a replacement. The notice
 * is shown while the connection is still up, so the user can replace the token now instead of being
 * signed out when the session finally needs renewing.
 */
@Composable
internal fun ConnectSessionTokenStaleBlock(onUpdateToken: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(DsSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.xsmall),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StateDot(StateDotState.Warning, size = 8.dp)
                Spacer(Modifier.width(DsSpacing.xsmall))
                Text(
                    stringResource(R.string.connect_session_token_stale),
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColors.warningText,
                )
            }
            TextButton(onClick = onUpdateToken) {
                Text(
                    stringResource(R.string.connect_update_token),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
internal fun ConnectAuthorizationPendingBlock(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(DsSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.xsmall),
        ) {
            StateDot(StateDotState.Warning, size = 8.dp)
            Text(message, style = MaterialTheme.typography.bodySmall, color = statusColors.warningText)
        }
    }
}

/**
 * tsnet keeps the device identity alive while this page authenticates it. Polling the retained
 * node closes the full-screen system WebView only after the original connection is ready.
 */
@Composable
internal fun TailscaleLoginDialog(
    loginUrl: String,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = true, onBack = onDismiss)
    AppDialog(
        title = stringResource(R.string.connect_tailscale_login_title),
        onDismiss = onDismiss,
        // The embedded browser needs a real viewport. A wrap-content dialog can measure the
        // AndroidView to zero height, which leaves the pending authorization with no visible page.
        fullScreen = true,
    ) {
        TailscaleLoginView(loginUrl)
    }
}

/** Determinate sweep feedback: a /24 takes long enough that a static label reads as a hang. */
@Composable
private fun ScanProgressRow(progress: ScanProgress?, onCancel: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.xsmall)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (progress == null) {
                    stringResource(R.string.connect_scanning)
                } else {
                    stringResource(R.string.connect_scan_progress, progress.probed, progress.total)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCancel) {
            Text(
                stringResource(R.string.common_cancel),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        }
        if (progress != null && progress.total > 0) {
            LinearProgressIndicator(
                progress = { progress.probed.toFloat() / progress.total },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        } else {
            Box(Modifier.fillMaxWidth().height(4.dp))
        }
    }
}

/** Last path segment of a host cwd, so a card can name the project rather than print a full path. */
private fun basename(path: String): String =
    path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { path }
