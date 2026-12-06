package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import dev.dsh.mobile.mesh.core.session.JobOutputSnapshot
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewComment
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
 * Host output and review prose are read to copy a command, an error or a path out of them. Both
 * panels are their own window (a bottom sheet or the details page), so neither inherits the
 * transcript's selection scope and each needs its own.
 *
 * Regression: the jobs output block and the review comment body were rendered as plain text, so a
 * long press never painted a selection and nothing could be copied.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanelTextSelectionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun longPressOnJobOutputSelectsText() {
        val output = "build failed: missing dependency"
        compose.setContent {
            DshTheme {
                JobOutputBlock(
                    output = JobOutputSnapshot(text = output),
                    errorColor = MaterialTheme.colorScheme.error,
                )
            }
        }
        compose.waitForIdle()
        assertLongPressSelects(compose.onNodeWithText(output, useUnmergedTree = true), "jobs output")
    }

    @Test
    fun longPressOnReviewCommentSelectsText() {
        val body = "Run the migration before merging"
        compose.setContent {
            DshTheme {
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
        compose.waitForIdle()
        assertLongPressSelects(compose.onNodeWithText(body, useUnmergedTree = true), "review comment")
    }

    private fun assertLongPressSelects(text: SemanticsNodeInteraction, panel: String) {
        val before = text.captureNode().asImageBitmap().toPixelMap()
        text.performTouchInput { longClick(Offset(10f, center.y)) }
        compose.waitForIdle()
        val after = text.captureNode().asImageBitmap().toPixelMap()
        assertTrue(
            "A long press on the $panel text must paint a selection highlight",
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
