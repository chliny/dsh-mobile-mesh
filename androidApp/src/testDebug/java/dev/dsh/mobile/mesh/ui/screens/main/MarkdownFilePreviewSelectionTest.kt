package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import dev.dsh.mobile.mesh.ui.components.MarkdownText
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import kotlin.math.roundToInt
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Guards the reader-facing behavior: Markdown content in a file preview must respond to long press. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkdownFilePreviewSelectionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun longPressOnRenderedMarkdownSelectsText() {
        compose.setContent {
            DshTheme {
                SelectionContainer {
                    MarkdownText("## Copyable preview\n\nSelect this rendered paragraph")
                }
            }
        }
        compose.waitForIdle()

        val text = compose.onNodeWithText("Select this rendered paragraph", useUnmergedTree = true)
        val before = text.captureNode().asImageBitmap().toPixelMap()
        text.performTouchInput { longClick() }
        compose.waitForIdle()
        val after = text.captureNode().asImageBitmap().toPixelMap()

        assertTrue(
            "A long press on rendered Markdown in a file preview must paint a selection highlight",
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
