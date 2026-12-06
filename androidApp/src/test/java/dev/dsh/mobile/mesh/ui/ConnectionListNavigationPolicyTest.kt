package dev.dsh.mobile.mesh.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionListNavigationPolicyTest {
    @Test
    fun `back preserves the page that opened connection list`() {
        assertEquals(ConnectionListOrigin.SESSION, connectionListBackTarget(ConnectionListOrigin.SESSION))
        assertEquals(ConnectionListOrigin.SETTINGS, connectionListBackTarget(ConnectionListOrigin.SETTINGS))
    }

    @Test
    fun `an active connect attempt leaves the list only toward settings`() {
        // Regression: Back was swallowed for every origin while connecting, so a user who opened
        // the list from settings could not get back to settings to watch the attempt continue.
        assertTrue(shouldAllowConnectionListBack(connecting = true, origin = ConnectionListOrigin.SETTINGS))
        // Otherwise Back must not reach a session page before the connection exists.
        assertFalse(shouldAllowConnectionListBack(connecting = true, origin = ConnectionListOrigin.SESSION))
        assertFalse(shouldAllowConnectionListBack(connecting = true, origin = ConnectionListOrigin.STARTUP))
    }

    @Test
    fun `back is unrestricted once the attempt has ended`() {
        assertTrue(shouldAllowConnectionListBack(connecting = false, origin = ConnectionListOrigin.SESSION))
        assertTrue(shouldAllowConnectionListBack(connecting = false, origin = ConnectionListOrigin.SETTINGS))
        assertTrue(shouldAllowConnectionListBack(connecting = false, origin = ConnectionListOrigin.STARTUP))
    }

    @Test
    fun `the connection list Back opened during recovery keeps Back swallowed until recovery settles`() {
        // Back during the global recovery scrim opens the connection list, and the reconnect keeps
        // running there. Until it settles, every page behind the list is one the scrim would cover
        // again — including settings — so leaving only bounces the user back to the same scrim.
        assertFalse(shouldAllowConnectionListBack(
            connecting = false,
            origin = ConnectionListOrigin.SESSION,
            recoveryInFlight = true,
        ))
        assertFalse(shouldAllowConnectionListBack(
            connecting = true,
            origin = ConnectionListOrigin.SETTINGS,
            recoveryInFlight = true,
        ))
        assertFalse(shouldAllowConnectionListBack(
            connecting = false,
            origin = ConnectionListOrigin.STARTUP,
            recoveryInFlight = true,
        ))
        // Once the recovery has settled the list is ordinary again.
        assertTrue(shouldAllowConnectionListBack(
            connecting = false,
            origin = ConnectionListOrigin.SESSION,
            recoveryInFlight = false,
        ))
    }

    @Test
    fun `settings entry is disabled for every stage of an attempt`() {
        // Regression: the entry was gated only on the manager's recovery state, so it was enabled
        // while the ViewModel was still probing/validating a selected host (manager phase still
        // DISCONNECTED) and grayed once the handshake published CONNECTING. The same attempt thus
        // offered settings first and refused it moments later.
        assertFalse(shouldEnableConnectionSettings(connecting = true, recoveryInFlight = false))
        assertFalse(shouldEnableConnectionSettings(connecting = true, recoveryInFlight = true))
        assertFalse(shouldEnableConnectionSettings(connecting = false, recoveryInFlight = true))
        // With no attempt running the list is an ordinary page again.
        assertTrue(shouldEnableConnectionSettings(connecting = false, recoveryInFlight = false))
    }
}
