package dev.dsh.mobile.mesh.connection

internal enum class BackgroundConnectionAction {
    RETAIN,
    SUSPEND,
}

/** Without background retention, Android lifecycle owns a hard transport suspension boundary. */
internal fun backgroundConnectionAction(
    keepConnectedInBackground: Boolean,
    activeFileTransfer: Boolean = false,
): BackgroundConnectionAction =
    if (keepConnectedInBackground || activeFileTransfer) BackgroundConnectionAction.RETAIN else BackgroundConnectionAction.SUSPEND

/** Keep the process-pinning service alive while a retained background carrier is being renewed. */
internal fun shouldStopConnectionServiceOnRetire(
    reconnecting: Boolean,
    keepConnectedInBackground: Boolean,
): Boolean = !reconnecting || !keepConnectedInBackground

/**
 * State published when backgrounding suspends the carrier and defers the attempt to the next
 * foreground.
 *
 * Only an already established connection keeps `hasConnected`. Claiming it for a first connect
 * makes the session pages look available and puts the recovery scrim over them, so returning from
 * the background lands on an empty session page instead of the connection list that owns the
 * attempt. A never-connected attempt also stays in [ConnectionPhase.CONNECTING] rather than
 * masquerading as a retained reconnect.
 */
internal fun suspendedConnectionState(
    previous: ConnectionUiState,
    host: HostConfig,
    wasConnected: Boolean,
): ConnectionUiState {
    return previous.copy(
        phase = foregroundRestartPhase(wasConnected),
        host = host,
        stage = ConnectStage.OpeningStreams,
        hasConnected = wasConnected,
        foregroundCheckPending = wasConnected,
        recoveryOverlayVisible = wasConnected,
    )
}
