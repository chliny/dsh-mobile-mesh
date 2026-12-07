package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.session.JobOutputSnapshot
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewComment
import dev.dsh.mobile.mesh.ui.components.QuoteSelectionHost
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Output and review prose live in their own sheet/page; a screen-level host supplies the quote
 * toolbar while the block keeps only its selection scope.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanelQuoteTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun quoteOnJobOutputHandsTextToTheComposer() {
        val output = "build failed: missing dependency"
        var quoted: String? = null
        compose.setContent {
            DshTheme {
                QuoteSelectionHost(onQuoteText = { quoted = it }, modifier = Modifier.fillMaxSize()) {
                    JobOutputBlock(
                        output = JobOutputSnapshot(text = output),
                        errorColor = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        compose.waitForIdle()

        val text = compose.onNodeWithText(output, useUnmergedTree = true)
        text.performTouchInput { longClick() }
        compose.waitForIdle()
        val label = RuntimeEnvironment.getApplication().getString(R.string.common_quote)
        compose.onNodeWithText(label).performClick()
        compose.waitForIdle()

        assertTrue("The job-output quote must reach the composer: $quoted", quoted.orEmpty().isNotBlank())
        text.performTouchInput { click() }
        compose.waitForIdle()
    }

    @Test
    fun quoteOnReviewCommentHandsTextToTheComposer() {
        val body = "Run the migration before merging"
        var quoted: String? = null
        compose.setContent {
            DshTheme {
                QuoteSelectionHost(onQuoteText = { quoted = it }, modifier = Modifier.fillMaxSize()) {
                    ForgeThreadCommentRow(
                        comment = ForgeReviewComment(body = body),
                        editing = false,
                        editBody = "",
                        onEditBody = {},
                        onStartEdit = {},
                        onCancelEdit = {},
                        onSaveEdit = {},
                        onDelete = {},
                        onOpen = null,
                    )
                }
            }
        }
        compose.waitForIdle()

        val text = compose.onNodeWithText(body, useUnmergedTree = true)
        text.performTouchInput { longClick() }
        compose.waitForIdle()
        val label = RuntimeEnvironment.getApplication().getString(R.string.common_quote)
        compose.onNodeWithText(label).performClick()
        compose.waitForIdle()

        assertTrue("The review-comment quote must reach the composer: $quoted", quoted.orEmpty().isNotBlank())
        text.performTouchInput { click() }
        compose.waitForIdle()
    }
}
