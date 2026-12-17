package dev.dsh.mobile.mesh.ui.screens.settings

import android.app.Application
import dev.dsh.mobile.mesh.connection.AppSettings
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.connection.ConnectionUiState
import dev.dsh.mobile.mesh.connection.HarnessSessionStore
import dev.dsh.mobile.mesh.connection.HostConfig
import dev.dsh.mobile.mesh.connection.HostsStore
import dev.dsh.mobile.mesh.connection.SshSecretStore
import dev.dsh.mobile.mesh.connection.ZeroTierPlanetStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SettingsWebOriginTest {
    // A disconnected host keeps its configured public address in the state. Offering that address
    // to the WebView makes it dial a socket the phone cannot reach and leaves a black page; the
    // origin must only be exposed while a live generation owns the relay.
    @Test fun `the Web origin is only offered while the connection is live`() {
        val host = HostConfig(id = "test", name = "Test", host = "example.test", port = 3080)
        val state = MutableStateFlow(ConnectionUiState(phase = ConnectionPhase.DISCONNECTED, host = host))
        val manager = Mockito.mock(ConnectionManager::class.java)
        Mockito.`when`(manager.state).thenReturn(state)
        Mockito.`when`(manager.connectedGenerations).thenReturn(MutableSharedFlow())
        Mockito.`when`(manager.pairingBaseUrl(host)).thenReturn("http://127.0.0.1:4444")
        val hosts = Mockito.mock(HostsStore::class.java)
        Mockito.`when`(hosts.settings).thenReturn(MutableStateFlow(AppSettings()))
        val viewModel = SettingsViewModel(
            hosts,
            manager,
            Mockito.mock(HarnessSessionStore::class.java),
            Mockito.mock(SshSecretStore::class.java),
            Mockito.mock(ZeroTierPlanetStore::class.java),
        )

        assertNull(viewModel.webBaseUrl())

        state.value = ConnectionUiState(phase = ConnectionPhase.CONNECTED, host = host)

        assertEquals("http://127.0.0.1:4444", viewModel.webBaseUrl())
    }

    @Test fun `opening the Web page refreshes the launch token first`() = runBlocking {
        val host = HostConfig(id = "test", name = "Test", host = "example.test", port = 3080, launchToken = "old-token")
        val state = MutableStateFlow(ConnectionUiState(phase = ConnectionPhase.CONNECTED, host = host))
        val manager = Mockito.mock(ConnectionManager::class.java)
        Mockito.`when`(manager.state).thenReturn(state)
        Mockito.`when`(manager.connectedGenerations).thenReturn(MutableSharedFlow())
        Mockito.`when`(manager.pairingBaseUrl(Mockito.any(HostConfig::class.java) ?: host))
            .thenReturn("http://127.0.0.1:4444")
        Mockito.`when`(manager.refreshLaunchTokenFromHost()).thenAnswer {
            state.value = state.value.copy(host = state.value.host?.copy(launchToken = "fresh-token"))
            "fresh-token"
        }
        val hosts = Mockito.mock(HostsStore::class.java)
        Mockito.`when`(hosts.settings).thenReturn(MutableStateFlow(AppSettings()))
        val viewModel = SettingsViewModel(
            hosts,
            manager,
            Mockito.mock(HarnessSessionStore::class.java),
            Mockito.mock(SshSecretStore::class.java),
            Mockito.mock(ZeroTierPlanetStore::class.java),
        )

        assertEquals("http://127.0.0.1:4444/?token=fresh-token", viewModel.prepareWebUrl())
        Mockito.verify(manager).refreshLaunchTokenFromHost()
        Unit
    }
}
