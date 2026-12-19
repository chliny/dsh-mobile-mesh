package dev.dsh.mobile.mesh.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * User-visible contract: long-pressing transcript text shows the Web's quote action, and choosing
 * it hands the selected text to the composer without touching the platform clipboard.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuoteSelectionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun longPressThenQuoteReportsTheSelectedText() {
        var quoted: String? = null
        compose.setContent {
            DshTheme {
                QuoteSelectionContainer(onQuoteText = { quoted = it }) {
                    Box(Modifier.fillMaxSize()) {
                        Text("quoted phrase", Modifier.testTag("source"))
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("source").performTouchInput { longClick(Offset(10f, center.y)) }
        compose.waitForIdle()

        val label = RuntimeEnvironment.getApplication().getString(R.string.common_quote)
        compose.onNodeWithText(label).performClick()
        compose.waitForIdle()

        assertNotNull("The quote action must hand text to the composer", quoted)
        assertTrue("The whole selected word must be quoted: $quoted", quoted.orEmpty().contains("quoted"))
    }

    @Test
    fun theToolbarCanNameTheCommentAction() {
        var quoted: String? = null
        val label = RuntimeEnvironment.getApplication().getString(R.string.forge_comment_action)
        compose.setContent {
            DshTheme {
                QuoteSelectionHost(onQuoteText = { quoted = it }, actionLabel = label) {
                    SelectionContainer {
                        Box(Modifier.fillMaxSize()) {
                            Text("comment phrase", Modifier.testTag("source"))
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("source").performTouchInput { longClick(Offset(10f, center.y)) }
        compose.waitForIdle()
        compose.onNodeWithText(label).performClick()
        compose.waitForIdle()

        assertNotNull("The comment action must hand text to the comment sheet", quoted)
        assertTrue("The whole selected word must reach the comment sheet: $quoted", quoted.orEmpty().contains("comment"))
    }

    @Test
    fun theToolbarOmitsQuoteWithoutAWritableComposer() {
        compose.setContent {
            DshTheme {
                QuoteSelectionContainer(onQuoteText = null) {
                    Box(Modifier.fillMaxSize()) {
                        Text("read only phrase", Modifier.testTag("source"))
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("source").performTouchInput { longClick(Offset(10f, center.y)) }
        compose.waitForIdle()

        val label = RuntimeEnvironment.getApplication().getString(R.string.common_quote)
        compose.onNodeWithText(label).assertDoesNotExist()

        // End with no live selection so its disposal cannot schedule work in a later test.
        compose.onNodeWithTag("source").performTouchInput { click(Offset(10f, center.y)) }
        compose.waitForIdle()
    }

    @Test
    fun `editable text inside the quote host keeps the platform editor toolbar`() {
        val outer = RecordingToolbar()
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(LocalTextToolbar provides outer) {
                    QuoteSelectionHost(onQuoteText = {}) {
                        Box(Modifier.fillMaxSize()) {
                            TextField(
                                value = TextFieldValue("hello world", TextRange(0, 5)),
                                onValueChange = {},
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).performTouchInput { longClick(Offset(30f, center.y)) }
        compose.waitForIdle()

        // The composer's long-press menu must be the platform editor toolbar (its own window,
        // carrying cut/paste/autofill), not the quote row drawn over the docks in this window.
        assertTrue("The editor menu must reach the platform toolbar", outer.requests.contains("editor"))
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.common_quote))
            .assertDoesNotExist()
    }

    private class RecordingToolbar : TextToolbar {
        val requests = mutableListOf<String>()
        override val status: TextToolbarStatus = TextToolbarStatus.Hidden
        override fun hide() {}
        override fun showMenu(
            rect: Rect,
            onCopyRequested: (() -> Unit)?,
            onPasteRequested: (() -> Unit)?,
            onCutRequested: (() -> Unit)?,
            onSelectAllRequested: (() -> Unit)?,
        ) {
            requests += "selection"
        }
        override fun showMenu(
            rect: Rect,
            onCopyRequested: (() -> Unit)?,
            onPasteRequested: (() -> Unit)?,
            onCutRequested: (() -> Unit)?,
            onSelectAllRequested: (() -> Unit)?,
            onAutofillRequested: (() -> Unit)?,
        ) {
            val editable = onPasteRequested != null || onCutRequested != null || onAutofillRequested != null
            requests += if (editable) "editor" else "selection"
        }
    }
}
