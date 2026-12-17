package dev.dsh.mobile.mesh.ui.screens.settings

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountButton
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountCommand
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountCopy
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountDisplay
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountEntry
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsCustomServer
import dev.dsh.mobile.mesh.core.wire.dto.LocalizedText
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Connectors tab hides the custom-server and account sections when the Host answered the
 * structured missing-route error, and shows the Host-published rows when it did not.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ConnectorsTabTest {
    @get:Rule val compose = createComposeRule()

    private fun viewModel() = Mockito.mock(PluginManagerViewModel::class.java)

    @Test
    fun `custom and account sections are hidden when the host has no connectors route`() {
        compose.setContent {
            DshTheme {
                ConnectorsTabContent(
                    state = PluginManagerUiState(connectorsAvailable = false, accountsAvailable = false),
                    viewModel = viewModel(),
                    locale = Locale.ENGLISH,
                    onInstall = {},
                )
            }
        }
        compose.onNodeWithText("Official connectors").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Custom MCP servers").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Accounts").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `custom server rows and account cards render when the host publishes them`() {
        val state = PluginManagerUiState(
            connectorsAvailable = true,
            connectorsRevision = "rev-1",
            customServers = listOf(ConnectorsCustomServer(id = "mcp-1", name = "notes", state = "on")),
            accountsAvailable = true,
            connectorAccounts = listOf(
                ConnectorAccountEntry(
                    key = "feishu",
                    copy = ConnectorAccountCopy(title = LocalizedText("Feishu")),
                    display = ConnectorAccountDisplay(
                        phase = "disconnected",
                        status = LocalizedText("Signed out"),
                        buttons = listOf(
                            ConnectorAccountButton(
                                label = LocalizedText("Sign in"),
                                command = ConnectorAccountCommand(kind = "start", operation = "sign-in"),
                            ),
                        ),
                    ),
                ),
            ),
        )
        compose.setContent {
            DshTheme {
                ConnectorsTabContent(
                    state = state,
                    viewModel = viewModel(),
                    locale = Locale.ENGLISH,
                    onInstall = {},
                )
            }
        }
        compose.onNodeWithText("Custom MCP servers").assertExists()
        compose.onNodeWithText("notes").assertExists()
        compose.onNodeWithText("Accounts").assertExists()
        compose.onNodeWithText("Feishu").assertExists()
        compose.onNodeWithText("Signed out").assertExists()
        compose.onNodeWithText("Sign in").assertExists()
    }
}
