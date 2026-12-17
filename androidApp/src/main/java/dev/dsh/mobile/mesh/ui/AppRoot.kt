package dev.dsh.mobile.mesh.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dsh.mobile.mesh.BuildConfig
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.components.AppDialog
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.ui.screens.connect.ConnectViewModel
import dev.dsh.mobile.mesh.ui.screens.connect.ConnectUiState
import dev.dsh.mobile.mesh.ui.screens.connect.ConnectScreen
import dev.dsh.mobile.mesh.ui.screens.connect.connectionAttemptAuthority
import dev.dsh.mobile.mesh.ui.screens.connect.ConnectionsScreen
import dev.dsh.mobile.mesh.ui.screens.main.ChatListDrawer
import dev.dsh.mobile.mesh.ui.screens.main.MainScreen
import dev.dsh.mobile.mesh.ui.screens.main.TranscriptDisclosures
import dev.dsh.mobile.mesh.ui.screens.main.TranscriptListStates
import dev.dsh.mobile.mesh.ui.screens.main.TranscriptReadingPositions
import dev.dsh.mobile.mesh.ui.screens.main.transcriptReadingPositionsSaver
import dev.dsh.mobile.mesh.ui.screens.settings.SettingsScreen
import dev.dsh.mobile.mesh.ui.rememberHostsStore
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import dev.dsh.mobile.mesh.ui.theme.ThemePreference
import dev.dsh.mobile.mesh.update.AvailableUpdate

internal fun shouldShowStartupConnections(hasConnected: Boolean, editingConnection: Boolean): Boolean =
    !hasConnected && !editingConnection

internal fun shouldRouteSelectedConnection(
    phaseConnected: Boolean,
    selectedAuthority: String?,
    activeAuthority: String?,
    editing: Boolean,
    awaitingSelectedConnection: Boolean,
): Boolean = awaitingSelectedConnection &&
    phaseConnected && !editing && selectedAuthority != null && selectedAuthority == activeAuthority

internal fun resolveEditingHostId(editingHostId: String?, availableHostIds: Collection<String>): String? =
    editingHostId?.takeIf { it in availableHostIds }

internal fun shouldShowConnectionTokenPrompt(
    showingConnections: Boolean,
    startupConnections: Boolean,
    signInOpen: Boolean,
): Boolean = signInOpen && (showingConnections || startupConnections)

/** Application root: theme + locale-aware shell, connect vs. main routing. */
@Composable
fun AppRoot(viewModel: AppViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val hostsStore = rememberHostsStore()
    val hosts by hostsStore.hosts.collectAsStateWithLifecycle(initialValue = emptyList())
    val connectViewModel: ConnectViewModel = hiltViewModel()
    val connectUiState by connectViewModel.state.collectAsStateWithLifecycle()
    val sessionStore = rememberSessionStore()
    val navigationState = rememberAppNavigationState()
    val context = LocalContext.current
    val sessionRoute by navigationState.sessionRoute.collectAsStateWithLifecycle()
    val themePreference = remember(settings.themePreference) {
        runCatching { ThemePreference.valueOf(settings.themePreference.uppercase()) }
            .getOrDefault(ThemePreference.SYSTEM)
    }

    val update by viewModel.availableUpdate.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.checkForUpdate(BuildConfig.VERSION_NAME) }

    DshTheme(preference = themePreference) {
        var showSettings by rememberSaveable { mutableStateOf(false) }
        var showSessionList by rememberSaveable { mutableStateOf(true) }
        var showConnectPage by rememberSaveable { mutableStateOf(false) }
        var showConnections by rememberSaveable { mutableStateOf(false) }
        var connectionListOrigin by rememberSaveable { mutableStateOf(ConnectionListOrigin.STARTUP) }
        // Settings hides the connection list when it is opened from there; closing settings must
        // bring that list back instead of falling through to the session pages.
        var settingsOpenedFromConnections by rememberSaveable { mutableStateOf(false) }
        var returnToConnections by rememberSaveable { mutableStateOf(false) }
        // Preserve an in-flight user selection across process death. If Android kills the app while
        // the first connection is handshaking, the selected-host success must still own navigation
        // when the process is recreated; otherwise the default session-list flag wins on recovery.
        var awaitingSelectedConnection by rememberSaveable { mutableStateOf(false) }
        var editingHostId by rememberSaveable { mutableStateOf<String?>(null) }
        val editingHost = resolveEditingHostId(editingHostId, hosts.map { it.id })
            ?.let { id -> hosts.firstOrNull { it.id == id } }
        var connectFormInstance by rememberSaveable { mutableIntStateOf(0) }
        var renderedConnectedHostId by rememberSaveable { mutableStateOf<String?>(null) }
        // The session list and file pages remove MainScreen from composition. Owning this state
        // here keeps each session's reading coordinate across those navigation transitions.
        // Retain it during a reconnect, but never use another host's session identifiers.
        val activeHostKey = connection.host?.id ?: renderedConnectedHostId
        val readingPositions = rememberSaveable(activeHostKey, saver = transcriptReadingPositionsSaver) {
            TranscriptReadingPositions()
        }
        // Unlike the saved semantic anchors, LazyListState is kept in memory while another
        // session is selected. Its holder stays above the page switch that removes MainScreen.
        val transcriptListStates = remember(activeHostKey) { TranscriptListStates() }
        // Keep "load more" counts when a session opens and the list leaves composition. Folding
        // a workspace resets its count; switching hosts starts a separate list.
        val visiblePageByWorkspace = remember(activeHostKey) { mutableStateMapOf<String, Int>() }
        // Which transcript rows the reader has expanded is intent, not render state: opening a full
        // diff, a file preview or the terminal removes MainScreen entirely, and a row that reopened
        // collapsed would drop that intent on every visit.
        val transcriptDisclosures = remember(activeHostKey) { TranscriptDisclosures() }
        if (connection.hasConnected) {
            renderedConnectedHostId = connection.host?.id ?: renderedConnectedHostId
        }
        // Only a live connection owns the session pages. The manager keeps `hasConnected` while it
        // rebuilds a carrier, so a reconnect keeps the current transcript behind the recovery
        // scrim; a cold start, a process-death restore, or an explicit disconnect falls back to the
        // connection list rather than reopening remembered session content.
        val sessionPagesAvailable = shouldShowSessionPages(connection.hasConnected, connection.host?.id)
        val showConnect = showConnectPage
        val showStartupConnections = shouldShowStartupConnections(sessionPagesAvailable, editingHost != null) &&
            !showSettings && !showConnectPage
        val showingConnectionList = showConnections || showStartupConnections
        // Back during the recovery scrim opens the connection list, which suppresses the scrim while
        // the attempt keeps running. This value is what keeps Back swallowed on that list until the
        // recovery settles: every page behind it is one the scrim would cover again, so leaving only
        // traps the user in a bounce between the two.
        val connectionRecoveryInFlight = connection.hasConnected && isConnectionRecoveryInFlight(
            phase = connection.phase,
            foregroundCheckPending = connection.foregroundCheckPending,
            recoveryOverlayVisible = connection.recoveryOverlayVisible,
        )
        // One value decides both what renders and what identity owns the scrim's Back gesture;
        // an unconnected app cannot resolve to a session page here no matter which flags survived
        // process death.
        val rootPage = resolveAppRootPage(
            connectionsVisible = showingConnectionList,
            settingsVisible = showSettings,
            connectFormVisible = showConnect,
            sessionPagesAvailable = sessionPagesAvailable,
            sessionListRequested = showSessionList,
        )
        // The native login URL is the authoritative signal for showing authorization. A fast
        // state emission must not leave the user on the connection form with a valid URL pending.
        val showTailscaleLogin = connectUiState.tailscaleLoginUrl?.isNotBlank() == true
        LaunchedEffect(sessionRoute, connection.host?.id, connection.hasConnected) {
            val route = sessionRoute ?: return@LaunchedEffect
            when (notificationRouteDecision(route.hostId, connection.host?.id, connection.hasConnected)) {
                NotificationRouteDecision.WAIT -> return@LaunchedEffect
                NotificationRouteDecision.DIFFERENT_CONNECTION -> {
                    navigationState.consume(route)
                    Toast.makeText(context, R.string.notif_session_connection_changed, Toast.LENGTH_LONG).show()
                    return@LaunchedEffect
                }
                NotificationRouteDecision.OPEN -> Unit
            }
            sessionStore.openSession(route.sessionId)
            showSettings = false
            showConnectPage = false
            showConnections = false
            showSessionList = false
            navigationState.consume(route)
        }
        LaunchedEffect(connection.phase, connection.host?.id, connectUiState.attempted) {
            val selectedConnectionIsReady = shouldRouteSelectedConnection(
                phaseConnected = connection.phase == ConnectionPhase.CONNECTED,
                selectedAuthority = connectUiState.attempted,
                activeAuthority = connection.host?.let { host ->
                    connectionAttemptAuthority(host.host, host.port, host.sshEnabled, host.sshPort)
                },
                editing = editingHost != null,
                awaitingSelectedConnection = awaitingSelectedConnection || showConnectPage,
            )
            // Recovery republishes the same active host; it must not route an existing detail page
            // through the session list. Only an explicit selection/form flow should do that.
            // An explicit connection-list selection owns its route even if recovery overlays were
            // previously set, so use the latest selected authority and clear that intent on success.
            if (selectedConnectionIsReady && editingHost == null &&
                (shouldRouteAfterRecovery(sessionPagesAvailable, awaitingSelectedConnection))) {
                awaitingSelectedConnection = false
                showConnectPage = false
                showConnections = false
                // The success owns the route even when the user watched the attempt from settings:
                // leaving that page open would strand them on a page whose session content is now
                // ready behind it.
                showSettings = false
                showSessionList = true
            }
        }
        when (rootPage) {
            AppRootPage.CONNECTIONS -> ConnectionsScreen(
                onClose = {
                    // A connect attempt owns the list, but the settings page is a safe place to
                    // wait: the attempt keeps running in the background and the recovery scrim
                    // (not this list) is what prevents walking on into the session pages.
                    if (shouldAllowConnectionListBack(
                            connecting = connectUiState.connecting,
                            origin = connectionListOrigin,
                            recoveryInFlight = connectionRecoveryInFlight,
                        )
                    ) {
                        showConnections = false
                        showConnectPage = false
                        editingHostId = null
                        when (connectionListBackTarget(connectionListOrigin)) {
                            ConnectionListOrigin.SETTINGS -> showSettings = true
                            ConnectionListOrigin.SESSION -> showSessionList = true
                            ConnectionListOrigin.CONNECT_FORM, ConnectionListOrigin.STARTUP -> Unit
                        }
                    }
                },
                onConnectAttempt = { connectViewModel.cancelConnect() },
                onConnectHost = { host ->
                    if (connection.phase == ConnectionPhase.CONNECTED && connection.host?.id == host.id) {
                        // Settings -> connection list is also a navigation surface. Selecting the
                        // already-live host must not tear down its carrier and start a duplicate
                        // handshake; return directly to the session list.
                        showConnections = false
                        showConnectPage = false
                        showSettings = false
                        showSessionList = true
                    } else {
                        awaitingSelectedConnection = true
                        showSessionList = false
                        showConnections = true
                        sessionStore.prepareForConnection(host.id)
                        // Selecting another row is an explicit handover: forget the old active
                        // connection immediately, even if the replacement later fails.
                        connectViewModel.selectHost(host)
                    }
                },
                onUpdateToken = connectViewModel::requestTokenUpdate,
                onEditHost = { host ->
                    editingHostId = host.id
                    returnToConnections = true
                    connectFormInstance++
                    showConnectPage = true
                    showConnections = false
                },
                onDisconnect = connectViewModel::cancelConnect,
                onDeleteHost = { host ->
                    connectViewModel.forget(host)
                    if (host.id == connection.host?.id) viewModel.reconnect()
                },
                onAdd = {
                    connectViewModel.cancelConnect()
                    editingHostId = null
                    returnToConnections = true
                    connectFormInstance++
                    showConnectPage = true
                    showConnections = false
                },
                onOpenSettings = {
                    settingsOpenedFromConnections = true
                    showConnections = false
                    showSettings = true
                },
                settingsEnabled = shouldEnableConnectionSettings(connectUiState.connecting, connectionRecoveryInFlight),
                connectedHostId = connection.host?.id,
                // The ViewModel marks the selected row as connecting immediately, before the
                // manager publishes CONNECTING. Keep feedback attached to the tapped connection.
                connectingHostId = connectUiState.attempted
                    ?.let { attempted -> hosts.firstOrNull {
                        connectionAttemptAuthority(it.host, it.port, it.sshEnabled, it.sshPort) == attempted
                    }?.id }
                    ?.takeIf { connectUiState.connecting }
                    ?: connection.host?.id?.takeIf {
                        connection.phase == ConnectionPhase.CONNECTING || connection.phase == ConnectionPhase.RECONNECTING
                    }
                    ?: connection.host?.takeIf {
                        connection.phase == ConnectionPhase.CONNECTING || connection.phase == ConnectionPhase.RECONNECTING
                    }?.id,
                connectionPhase = connection.phase,
                connectionState = connectUiState,
                onCancelConnection = connectViewModel::cancelConnect,
                onRequestToken = { connectViewModel.setSignInOpen(true) },
            )
            AppRootPage.SETTINGS -> SettingsScreen(
                onClose = {
                    showSettings = false
                    if (settingsOpenedFromConnections) {
                        settingsOpenedFromConnections = false
                        showConnections = true
                    }
                },
                onOpenConnections = {
                    // The list opened from settings is a forward navigation of its own; closing
                    // settings after coming back from it must not restore a second list.
                    settingsOpenedFromConnections = false
                    connectionListOrigin = ConnectionListOrigin.SETTINGS
                    showSettings = false
                    showConnections = true
                    showSessionList = false
                },
            )
            AppRootPage.CONNECT_FORM -> key(editingHost?.id ?: "new", connectFormInstance) {
                ConnectScreen(
                    onClose = if (connection.hasConnected) ({ showConnectPage = false }) else null,
                    onOpenConnections = if (returnToConnections) ({
                        showConnectPage = false
                        editingHostId = null
                        showConnections = true
                    }) else null,
                    initialHost = editingHost,
                    connectedHostId = connection.host?.id,
                    connectionPhase = connection.phase,
                    restoreDraft = false,
                )
            }
            AppRootPage.SESSION_LIST -> ChatListDrawer(
                visiblePageByWorkspace = visiblePageByWorkspace,
                connectionPhase = connection.phase,
                onClose = { showSessionList = false },
                onOpenSettings = {
                    settingsOpenedFromConnections = false
                    connectionListOrigin = ConnectionListOrigin.SESSION
                    showSettings = true
                },
            )
            AppRootPage.MAIN -> MainScreen(
                readingPositions = readingPositions,
                transcriptListStates = transcriptListStates,
                disclosures = transcriptDisclosures,
                connectionPhase = connection.phase,
                reconnectAttempt = connection.attempts,
                onReconnect = viewModel::reconnect,
                onOpenSessionList = { showSessionList = true },
            )
            AppRootPage.NONE -> Unit
        }

        // The remembered-connection list has no form on screen, so it owns the token-update dialog
        // for a host selected from its long-press menu. The same ViewModel then saves the token and
        // reconnects that exact host.
        if (shouldShowConnectionTokenPrompt(showConnections, showStartupConnections, connectUiState.signInOpen)) {
            dev.dsh.mobile.mesh.ui.screens.connect.ConnectionSignInDialog(
                signingIn = connectUiState.signingIn,
                error = connectUiState.signInError,
                pairing = connectUiState.pairingSignIn,
                onDismiss = { connectViewModel.setSignInOpen(false) },
                onSubmitToken = connectViewModel::signIn,
                onStartPairing = connectViewModel::startPairingSignIn,
                onCancelPairing = connectViewModel::cancelPairingSignIn,
                onQrScanned = connectViewModel::signInWithQr,
            )
        }

        if (showTailscaleLogin) {
            dev.dsh.mobile.mesh.ui.screens.connect.TailscaleLoginDialog(
                loginUrl = connectUiState.tailscaleLoginUrl!!,
                onDismiss = connectViewModel::cancelTailscaleLogin,
            )
        }

        // Offered over whatever is on screen, and only once per release: dismissing records the
        // version, so the next launch is quiet until there is a newer one.
        update?.let { UpdateDialog(it, onDismiss = { viewModel.dismissUpdate(it.version) }) }

        // A connected session must not accept taps while its carrier is being verified or rebuilt.
        // The scrim consumes input at the root, preventing session switches and writes from racing
        // ConnectionManager's transport teardown/reconnect sequence.
        val recoveryOverlayVisible = shouldShowConnectionRecoveryOverlay(
            connection.hasConnected,
            connection.phase,
            connection.foregroundCheckPending,
            recoveryOverlayVisible = connection.recoveryOverlayVisible,
            showingConnectionList = showingConnectionList,
        )
        // An expired harness session surfaces as a 401 during recovery, but the failure block that
        // offers "Sign in" and the launch-token prompt live on the connection list alone. Behind the
        // scrim there is no way to enter a token while the loop keeps retrying, so hand the screen
        // to the list exactly as Back does; the attempt stays owned by the list.
        val recoveryNeedsSignIn = shouldShowConnectionListForRecoveryLogin(
            recoveryOverlayVisible = recoveryOverlayVisible,
            failure = connectUiState.failure,
        )
        LaunchedEffect(recoveryNeedsSignIn) {
            if (recoveryNeedsSignIn) showConnections = true
        }
        ConnectionRecoveryScrim(
            visible = recoveryOverlayVisible,
            // Re-registers the Back handler when the page behind the scrim changes; see the scrim.
            pageIdentity = rootPage,
            onBack = {
                // Back during recovery is a request for the connection list, not a dismissal of the
                // attempt: the reconnect keeps retrying, and the list is where another remembered
                // host can be chosen or the attempt stopped outright. The scrim disappears on its
                // own because the list suppresses it; its Back stays swallowed there meanwhile.
                showConnections = true
            },
        )
    }
}

/**
 * The global blocking scrim shown while an established connection is verified or rebuilt.
 *
 * The scrim owns the system Back gesture and turns it into a request for the connection list
 * ([onBack]): the recovery keeps running, and the list — which suppresses this scrim — is where
 * the user can pick another remembered host or stop the attempt.
 *
 * The handler is registered *inside* the scrim, after whatever page is behind it.
 * `OnBackPressedDispatcher` dispatches the most recently added callback first, and pages that enter
 * composition after the root's first pass (settings, the connect form, the session content page,
 * …) add their callback later than an eager root-level handler would — so an always-present root
 * blocker loses to them, and Back used to navigate behind the scrim. [pageIdentity] re-registers
 * the handler whenever the page behind the scrim changes, so a page opened during recovery cannot
 * steal the gesture either.
 */
@Composable
internal fun ConnectionRecoveryScrim(visible: Boolean, pageIdentity: Any?, onBack: () -> Unit) {
    if (!visible) return
    key(pageIdentity) {
        BackHandler(enabled = true, onBack = onBack)
    }
    ConnectionRecoveryOverlay()
}

@Composable
private fun ConnectionRecoveryOverlay() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.18f))
            .testTag("connection-recovery-overlay")
            .semantics { contentDescription = "connection-recovery-overlay" }
            .clickable(enabled = true, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}

/** "There is a newer release" — a link out, not an installer; the app cannot update itself. */
@Composable
private fun UpdateDialog(update: AvailableUpdate, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AppDialog(title = stringResource(R.string.update_available_title), onDismiss = onDismiss) {
        Text(
            stringResource(R.string.update_available_body, update.version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = DsSpacing.medium),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
            Button(onClick = {
                    runCatching { uriHandler.openUri(update.url) }
                    onDismiss()
                }) {
            Text(
                stringResource(R.string.update_open),
                style = MaterialTheme.typography.labelLarge,
            )
        }
            TextButton(onClick = onDismiss) {
            Text(
                stringResource(R.string.update_later),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        }
    }
}
