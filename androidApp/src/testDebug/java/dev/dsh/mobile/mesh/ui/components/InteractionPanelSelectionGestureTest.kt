package dev.dsh.mobile.mesh.ui.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionOption
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import kotlin.math.roundToInt
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * User-visible regression: the approval card's reason and the plan-review card's plan are
 * model-written text a reader has to copy out before deciding. Both used to render as plain
 * `Text`/Markdown with no selection scope, so a long press did nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InteractionPanelSelectionGestureTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun longPressOnTheApprovalReasonSelectsIt() {
        compose.setContent {
            DshTheme {
                ApprovalPanel(
                    toolName = "Bash",
                    reason = "run `rm -rf /tmp/cache` outside the workspace",
                    onAllow = {},
                    onReject = {},
                )
            }
        }
        compose.waitForIdle()

        assertLongPressSelects(compose.onNodeWithTag("approval_reason", useUnmergedTree = true), "approval_reason")
    }

    @Test
    fun longPressOnThePlanSelectsIt() {
        compose.setContent {
            DshTheme {
                PlanReviewPanel(
                    review = PlanReview(
                        id = "plan",
                        question = "Approve this plan?",
                        plan = "## Plan\n\n1. Edit `Main.kt`\n2. Run the tests",
                        approve = AskUserQuestionOption("Approve"),
                        decline = AskUserQuestionOption("Decline"),
                    ),
                    busy = false,
                    onApprove = {},
                    onDecline = {},
                    onDiscuss = {},
                )
            }
        }
        compose.waitForIdle()

        // The Markdown root carries padding around the lines; long-press a real line of text.
        assertLongPressSelects(
            compose.onNodeWithText("Run the tests", substring = true, useUnmergedTree = true),
            "plan_review_body",
        )
    }

    /** API 27 keeps touch-mode selection off the platform Magnifier, which Robolectric cannot back. */
    private fun assertLongPressSelects(node: SemanticsNodeInteraction, tag: String) {
        val before = node.captureNode().asImageBitmap().toPixelMap()

        node.performTouchInput { longClick() }
        compose.waitForIdle()

        val after = node.captureNode().asImageBitmap().toPixelMap()
        assertTrue(
            "A long press on `$tag` must paint a selection highlight",
            changedPixels(before, after) > 0,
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
