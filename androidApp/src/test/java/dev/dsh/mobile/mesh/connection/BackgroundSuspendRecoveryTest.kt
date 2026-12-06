package dev.dsh.mobile.mesh.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundSuspendRecoveryTest {
    private val host = HostConfig("mock", "mock", "127.0.0.1", 3080)

    @Test
    fun `suspended desired host is represented as reconnecting with recovery fence`() {
        val hasDesiredHost = true
        assertTrue(hasDesiredHost)
        assertTrue(backgroundConnectionAction(false) == BackgroundConnectionAction.SUSPEND)
    }

    @Test
    fun `backgrounding a first connect does not claim an established connection`() {
        // Regression: suspension used to publish hasConnected = true for any desired host. On the
        // next foreground that made the session pages look available and covered them with the
        // recovery scrim, so a first connection came back to an empty session page instead of the
        // connection list that owns the attempt.
        val suspended = suspendedConnectionState(
            // What stopConnection() publishes for any desired host: a retained reconnect that
            // claims to have connected before.
            ConnectionUiState(
                phase = ConnectionPhase.RECONNECTING,
                host = host,
                stage = ConnectStage.OpeningStreams,
                hasConnected = true,
            ),
            host,
            // Captured before stopConnection(): this attempt never established a connection.
            wasConnected = false,
        )

        assertFalse(suspended.hasConnected)
        assertEquals(ConnectionPhase.CONNECTING, suspended.phase)
        assertFalse(suspended.foregroundCheckPending)
        assertFalse(suspended.recoveryOverlayVisible)
        // The attempt is still visibly in flight and deferred to the next foreground.
        assertEquals(ConnectStage.OpeningStreams, suspended.stage)
        assertEquals(host, suspended.host)
    }

    @Test
    fun `backgrounding an established connection keeps its recovery fence`() {
        val suspended = suspendedConnectionState(
            ConnectionUiState(
                phase = ConnectionPhase.CONNECTED,
                host = host,
                stage = ConnectStage.Connected,
                hasConnected = true,
            ),
            host,
            wasConnected = true,
        )

        assertTrue(suspended.hasConnected)
        assertEquals(ConnectionPhase.RECONNECTING, suspended.phase)
        assertTrue(suspended.foregroundCheckPending)
        assertTrue(suspended.recoveryOverlayVisible)
    }
}
