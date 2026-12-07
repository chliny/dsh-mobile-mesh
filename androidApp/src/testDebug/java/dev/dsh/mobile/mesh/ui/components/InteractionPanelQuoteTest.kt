package dev.dsh.mobile.mesh.ui.components

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The approval reason is selectable; its quote action must reach the Session composer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InteractionPanelQuoteTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun quoteOnApprovalReasonHandsTextToTheComposer() {
        var quoted: String? = null
        compose.setContent {
            DshTheme {
                QuoteSelectionHost(onQuoteText = { quoted = it }, modifier = Modifier.fillMaxSize()) {
                    ApprovalPanel(
                        toolName = "Bash",
                        reason = "run `rm -rf /tmp/cache` outside the workspace",
                        onAllow = {},
                        onReject = {},
                    )
                }
            }
        }
        compose.waitForIdle()

        val reason = compose.onNodeWithTag("approval_reason", useUnmergedTree = true)
        reason.performTouchInput { longClick() }
        compose.waitForIdle()

        val label = RuntimeEnvironment.getApplication().getString(R.string.common_quote)
        compose.onNodeWithText(label).performClick()
        compose.waitForIdle()

        assertTrue("The approval quote must reach the composer: $quoted", quoted.orEmpty().isNotBlank())

        // End with no live selection so its disposal cannot schedule work in a later test.
        reason.performTouchInput { click() }
        compose.waitForIdle()
    }
}
