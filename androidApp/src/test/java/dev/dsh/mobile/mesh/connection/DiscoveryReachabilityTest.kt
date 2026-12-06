package dev.dsh.mobile.mesh.connection

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import dev.dsh.mobile.mesh.mockharness.MockHarness
import dev.dsh.mobile.mesh.ui.screens.connect.HostProbe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import dev.dsh.mobile.mesh.ui.screens.connect.hostProbeFromOutcome
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryReachabilityTest {
    @Test
    fun `anonymous successful probe retains reachability without home`() = runBlocking {
        val harness = MockHarness()
        val port = harness.start()
        try {
            val unusedSessions = object : DataStore<Preferences> {
                override val data: Flow<Preferences> = flowOf(emptyPreferences())
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                    error("anonymous probe must not read or write sessions")
            }
            val http = OkHttpClient()
            val discovery = DiscoveryEngine(HarnessClientFactory(http, HarnessSessionStore(unusedSessions, http)))
            val outcome = discovery.probeOutcome("127.0.0.1", port, ProbeTimeouts.Manual)
            assertTrue(outcome is ProbeOutcome.Reachable)
            assertNull((outcome as ProbeOutcome.Reachable).description)
            assertTrue(discoveredHostFromOutcome("127.0.0.1", port, outcome)!!.trusted)
        } finally {
            harness.stop()
        }
    }

    @Test
    fun `successful protocol probe is trusted even when home was not queried`() {
        val found = discoveredHostFromOutcome("192.168.1.2", 3080, ProbeOutcome.Reachable(null))!!
        assertTrue(found.trusted)
        assertNull(found.description)
        assertFalse(discoveredHostFromOutcome("192.168.1.3", 3080, ProbeOutcome.TrustFence)!!.trusted)
    }

    @Test
    fun `remembered host keeps reachable status without a directory caption`() {
        val status = hostProbeFromOutcome(ProbeOutcome.Reachable(null))
        assertTrue(status is HostProbe.Reachable)
        assertNull((status as HostProbe.Reachable).description)
    }

    /**
     * Harness 0.2.3 removed `session/canOpenWorkspacePath`; a Host of that generation answers
     * only `desktopFiles/canOpen`. Reading the old route's 404 as "not a harness" would have
     * reported every current Host as the wrong server at the point the user is choosing one.
     */
    @Test
    fun `a host that only serves the current probe route is still reachable`() = runBlocking {
        val harness = MockHarness()
        harness.missingRoutes.add("session/canOpenWorkspacePath")
        val port = harness.start()
        try {
            assertTrue(probe(harness, port) is ProbeOutcome.Reachable)
        } finally {
            harness.stop()
        }
    }

    @Test
    fun `a host that serves neither probe route is not a harness`() = runBlocking {
        val harness = MockHarness()
        harness.missingRoutes.add("session/canOpenWorkspacePath")
        harness.missingRoutes.add("desktopFiles/canOpen")
        val port = harness.start()
        try {
            assertTrue(probe(harness, port) is ProbeOutcome.NotAHarness)
        } finally {
            harness.stop()
        }
    }

    private suspend fun probe(harness: MockHarness, port: Int): ProbeOutcome {
        val http = OkHttpClient()
        val discovery = DiscoveryEngine(HarnessClientFactory(http, HarnessSessionStore(unusedPreferences(), http)))
        return discovery.probeOutcome("127.0.0.1", port, ProbeTimeouts.Manual)
    }

    private fun unusedPreferences(): DataStore<Preferences> = object : DataStore<Preferences> {
        override val data: Flow<Preferences> = flowOf(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            error("anonymous probe must not read or write sessions")
    }
}
