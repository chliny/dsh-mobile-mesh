package dev.dsh.mobile.mesh.ui.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionAnswer
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionItem
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionOption
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * User-visible regression: a long press on the pending question card's prompt used to do nothing —
 * the card rendered plain `Text`/Markdown without a selection scope, so the model-written prompt
 * and its options could not be copied. The card must select them while still letting a tap pick
 * an option.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuestionCardSelectionGestureTest {
    @get:Rule val compose = createComposeRule()

    private val prompt = "Should the archive keep a plain-text copy of every message"

    private fun card() = AskUserQuestionItem(
        id = "archive",
        question = prompt,
        header = "Archive",
        detail = "Plain text is searchable on the device",
        options = listOf(AskUserQuestionOption("Keep plain text", "Searchable but larger")),
    )

    @Test
    fun longPressOnThePromptSelectsIt() {
        compose.setContent {
            DshTheme {
                QuestionsPanel(
                    requestKey = "request",
                    questions = listOf(card()),
                    onSubmit = { null },
                    onDismiss = { null },
                )
            }
        }
        compose.waitForIdle()

        val promptNode = compose.onNodeWithTag("question_prompt")
        val before = promptNode.captureNode().asImageBitmap().toPixelMap()

        // API 27 keeps touch-mode selection off the platform Magnifier, which Robolectric cannot
        // back with a real surface, exactly as the inline-code selection test does.
        promptNode.performTouchInput { longClick() }
        compose.waitForIdle()

        val after = promptNode.captureNode().asImageBitmap().toPixelMap()
        assertTrue(
            "A long press on the question prompt must paint a selection highlight",
            changedPixels(before, after) > 0,
        )
    }

    @Test
    fun theQuestionQuoteTargetWritesIntoTheCustomAnswerField() {
        val target = QuestionQuoteTarget()
        compose.setContent {
            DshTheme {
                QuestionsPanel(
                    requestKey = "request",
                    questions = listOf(card()),
                    onSubmit = { null },
                    onDismiss = { null },
                    quoteTarget = target,
                )
            }
        }
        compose.waitForIdle()

        compose.runOnIdle { target.handler?.invoke("a quoted requirement") }
        compose.waitForIdle()

        compose.onNodeWithTag("question_custom_answer")
            .assertTextContains("quoted requirement", substring = true)
        compose.onNodeWithTag("question_custom_answer")
            .assertTextContains(">", substring = true)
    }

    @Test
    fun tappingAnOptionStillChoosesIt() {
        val submitted = AtomicReference<AskUserQuestionAnswer?>(null)
        compose.setContent {
            DshTheme {
                QuestionsPanel(
                    requestKey = "request",
                    questions = listOf(card()),
                    onSubmit = {
                        submitted.set(it)
                        null
                    },
                    onDismiss = { null },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Keep plain text", substring = true, useUnmergedTree = true).performClick()
        compose.onNodeWithText("Submit").assertIsEnabled().performClick()

        compose.waitUntil(timeoutMillis = 5_000) { submitted.get() != null }
        assertEquals(
            listOf("Keep plain text"),
            submitted.get()!!.answers.single().selected,
        )
    }

    private fun changedPixels(before: PixelMap, after: PixelMap): Int {
        var changed = 0
        for (y in 0 until minOf(before.height, after.height)) {
            for (x in 0 until minOf(before.width, after.width)) {
                if (before[x, y] != after[x, y]) changed++
            }
        }
        return changed
    }

    /** Draws the node's window through a software canvas; Robolectric cannot PixelCopy a window. */
    private fun SemanticsNodeInteraction.captureNode(): Bitmap {
        val node = fetchSemanticsNode()
        val view = (node.root as ViewRootForTest).view
        val bounds = node.boundsInWindow
        val bitmap = Bitmap.createBitmap(
            bounds.width.roundToInt(),
            bounds.height.roundToInt(),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.translate(-bounds.left, -bounds.top)
        view.draw(canvas)
        return bitmap
    }
}
