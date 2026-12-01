package dev.dsh.mobile.mesh.ui.screens.main

import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opening search from the session list is a request to type, not to reveal a field. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HiltTestApplication::class, qualifiers = "en")
class SessionListSearchFocusTest {
    @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createComposeRule()

    @Test
    fun `tapping the search action puts the caret in the search field`() {
        val pages = mutableMapOf<String, Int>()
        compose.setContent {
            DshTheme {
                ChatListDrawer(
                    visiblePageByWorkspace = pages,
                    connectionPhase = ConnectionPhase.DISCONNECTED,
                    onClose = {},
                    onOpenSettings = {},
                )
            }
        }

        compose.onNodeWithContentDescription("Search").performClick()

        compose.onNode(hasSetTextAction()).assertIsFocused()
    }
}
