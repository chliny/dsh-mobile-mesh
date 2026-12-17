package dev.dsh.mobile.mesh.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionLifecycleCoordinatorTest {
    @Test
    fun `latest target invalidates previous startup`() {
        val coordinator = foregroundCoordinator()
        val first = coordinator.request("A")
        val second = coordinator.request("B")
        assertFalse(coordinator.accepts(first.token))
        assertTrue(coordinator.accepts(second.token))
    }

    @Test
    fun `background suspension preserves target but invalidates operation`() {
        val coordinator = foregroundCoordinator()
        val startup = coordinator.request("A")
        val suspended = coordinator.background()
        assertFalse(coordinator.accepts(startup.token))
        assertFalse(coordinator.accepts(suspended!!.token))
        val resumed = coordinator.foreground()
        assertTrue(coordinator.accepts(resumed!!.token))
    }

    @Test
    fun `background retention keeps operation eligible`() {
        val coordinator = foregroundCoordinator()
        coordinator.setRetainInBackground(true)
        val startup = coordinator.request("A")
        coordinator.background()
        assertTrue(coordinator.accepts(startup.token))
    }

    @Test
    fun `duplicate foreground signal does not invalidate active startup`() {
        val coordinator = foregroundCoordinator()
        val startup = coordinator.request("A")
        coordinator.foreground()
        assertTrue(coordinator.accepts(startup.token))
    }

    @Test
    fun `disconnect prevents foreground auto restart`() {
        val coordinator = foregroundCoordinator()
        coordinator.request("A")
        coordinator.background()
        coordinator.disconnect()
        assertNull(coordinator.foreground())
    }

    @Test
    fun `foreground exposes pending target after request made while backgrounded`() {
        val coordinator = ConnectionLifecycleCoordinator<String>()
        val requested = coordinator.request("tailscale-harness.example")
        assertFalse(coordinator.accepts(requested.token))
        val resumed = coordinator.foreground()
        assertTrue(resumed!!.value == "tailscale-harness.example")
        assertTrue(coordinator.accepts(resumed.token))
    }

    @Test
    fun `authorization pause can resume once lifecycle foregrounds without being generally runnable`() {
        val coordinator = foregroundCoordinator()
        coordinator.request("A")
        coordinator.pauseForAuthorization()
        assertFalse(coordinator.mayRun())
        assertTrue(coordinator.mayResumeAuthorization())
        val resumed = coordinator.resumeAfterAuthorization()
        assertTrue(coordinator.mayRun())
        assertTrue(coordinator.accepts(resumed!!.token))
    }

    @Test
    fun `authorization cannot resume while backgrounded without retention`() {
        val coordinator = foregroundCoordinator()
        coordinator.request("A")
        coordinator.pauseForAuthorization()
        coordinator.background()
        assertFalse(coordinator.mayResumeAuthorization())
    }

    @Test
    fun `retry invalidates failed operation without changing target`() {
        val coordinator = foregroundCoordinator()
        val failed = coordinator.request("A")
        val retry = coordinator.retryToken()
        assertFalse(coordinator.accepts(failed.token))
        assertTrue(coordinator.accepts(retry!!.token))
        assertTrue(retry.value == "A")
    }

    @Test
    fun `updating the credential keeps the current target valid`() {
        val coordinator = foregroundCoordinator()
        val active = coordinator.request("old-token")
        coordinator.update { if (it == "old-token") "new-token" else it }
        assertTrue(coordinator.accepts(active.token))
        assertEquals("new-token", coordinator.current()!!.value)
        assertEquals("new-token", coordinator.retryToken()!!.value)
    }

    private fun foregroundCoordinator() = ConnectionLifecycleCoordinator<String>().apply { foreground() }
}
