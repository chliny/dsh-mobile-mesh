package dev.dsh.mobile.mesh.ui.components

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionItem
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionOption
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A blocking question's Host deadline (harness 0.3.0-rc.2) must show its countdown and let the
 * person keep the question alive; the Host, not this client, rejects it when the countdown ends.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
class QuestionDeadlineCardTest {
    @get:Rule val compose = createComposeRule()

    private val question = AskUserQuestionItem(
        id = "q",
        question = "Allow access?",
        options = listOf(AskUserQuestionOption("Allow")),
    )

    @Test
    fun `blocking deadline shows a countdown and the hold action disables it`() {
        val remaining = mutableStateOf<Long?>(5000)
        val held = mutableStateOf(false)
        var holds = 0
        compose.setContent {
            DshTheme {
                QuestionsPanel(
                    requestKey = "deadline-1",
                    questions = listOf(question),
                    onSubmit = { null },
                    onDismiss = { null },
                    remainingMs = remaining.value,
                    deadlineHeld = held.value,
                    onHoldDeadline = {
                        holds++
                        remaining.value = null
                        held.value = true
                    },
                )
            }
        }

        compose.onNodeWithText("Rejecting in 5s").assertIsDisplayed()
        compose.onNodeWithText("Keep waiting").performClick()
        compose.waitForIdle()
        assertEquals(1, holds)
        // Once held the Host sends no deadline frame; the countdown and its action are gone.
        assertTrue(compose.onAllNodesWithText("Rejecting in 5s").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Keep waiting").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a question without a host deadline shows no countdown or hold action`() {
        compose.setContent {
            DshTheme {
                QuestionsPanel(
                    requestKey = "indefinite",
                    questions = listOf(question),
                    onSubmit = { null },
                    onDismiss = { null },
                )
            }
        }
        compose.onNodeWithText("Allow").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Keep waiting").fetchSemanticsNodes().isEmpty())
    }
}
