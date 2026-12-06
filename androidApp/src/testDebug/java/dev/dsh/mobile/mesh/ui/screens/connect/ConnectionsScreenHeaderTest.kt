package dev.dsh.mobile.mesh.ui.screens.connect

import android.content.Context
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The connection list header owns the two shortcuts that used to live on the connection form:
 * adding a connection is an icon action now, and settings is reachable from the list itself.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class)
class ConnectionsScreenHeaderTest {
    @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createComposeRule()

    private val addLabel: String
        get() = ApplicationProvider.getApplicationContext<Context>().getString(R.string.connect_add_connection)
    private val settingsLabel: String
        get() = ApplicationProvider.getApplicationContext<Context>().getString(R.string.settings_title)

    private var adds = 0
    private var settingsOpens = 0

    @Test
    fun `adding a connection is a plus icon instead of a text button`() {
        render()

        compose.onNodeWithText(addLabel).assertDoesNotExist()
        compose.onNodeWithContentDescription(addLabel).performClick()

        assertEquals(1, adds)
    }

    @Test
    fun `the header opens settings`() {
        render()

        compose.onNodeWithContentDescription(settingsLabel).performClick()

        assertEquals(1, settingsOpens)
    }

    @Test
    fun `the settings shortcut is disabled while a connection is in progress`() {
        render(settingsEnabled = false)

        compose.onNodeWithContentDescription(settingsLabel).assertIsNotEnabled()
        compose.onNodeWithContentDescription(settingsLabel).performClick()

        assertEquals(0, settingsOpens)
    }

    private fun render(settingsEnabled: Boolean = true) {
        compose.setContent {
            DshTheme {
                ConnectionsScreen(
                    onClose = {},
                    onConnectHost = {},
                    onUpdateToken = {},
                    onEditHost = {},
                    onDeleteHost = {},
                    onAdd = { adds++ },
                    onOpenSettings = { settingsOpens++ },
                    settingsEnabled = settingsEnabled,
                    connectedHostId = null,
                )
            }
        }
        compose.waitForIdle()
    }
}
