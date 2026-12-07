package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import dev.dsh.mobile.mesh.core.forge.ForgeDiffRow
import dev.dsh.mobile.mesh.core.wire.dto.ChangesDiffHunk
import dev.dsh.mobile.mesh.ui.theme.DshTheme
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
 * A changed file's diff is read to copy a line out of it: both diff pages must respond to long
 * press with a visible selection, exactly like the file preview does.
 *
 * Regression: the changed-files diff (full-diff page) and the forge diff page rendered their code
 * as plain text with no SelectionContainer, so a long press never painted a selection and nothing
 * could be copied. The press lands on the first word rather than the middle of the row: Compose
 * starts a selection from the word under the finger, and the middle of a wide diff row is often
 * whitespace.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiffTextSelectionTest {
    @get:Rule val compose = createComposeRule()

    private val codeLine = "val copyable = true"

    @Test
    fun longPressOnChangedDiffLineSelectsCode() {
        val plan = buildDiffHighlightPlan(
            listOf(
                ChangesDiffHunk(oldStart = 1, oldLines = 0, newStart = 1, newLines = 1, lines = listOf("+$codeLine")),
            ),
        )
        compose.setContent {
            DshTheme {
                ChangedDiffLines(
                    plan = plan,
                    path = "Sample.kt",
                    textMate = null,
                    darkMode = false,
                    sourceVersion = null,
                )
            }
        }
        compose.waitForIdle()
        assertLongPressSelects(compose.onNodeWithText(codeLine, useUnmergedTree = true), "full-diff page")
    }

    @Test
    fun longPressOnForgeDiffLineSelectsCode() {
        compose.setContent {
            DshTheme {
                // The page hosts every diff line in a LazyColumn; the row must stay selectable there.
                LazyColumn(Modifier.fillMaxWidth()) {
                    item {
                        ForgeDiffLineRow(
                            row = ForgeDiffRow(hunkIndex = 0, marker = '+', text = codeLine, oldLine = null, newLine = 1),
                            code = codeLine,
                            path = "Sample.kt",
                            selection = null,
                            onSelectLine = { _, _, _ -> },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        assertLongPressSelects(compose.onNodeWithText(codeLine, useUnmergedTree = true), "forge diff page")
    }

    @Test
    fun textSelectionCommentsOnTheNewSideAndFallsBackToTheOldSide() {
        assertEquals(
            "R" to 7,
            forgeDiffCommentLine(ForgeDiffRow(hunkIndex = 0, marker = '+', text = "added", oldLine = null, newLine = 7)),
        )
        assertEquals(
            "L" to 4,
            forgeDiffCommentLine(ForgeDiffRow(hunkIndex = 2, marker = '-', text = "removed", oldLine = 4, newLine = null)),
        )
        assertEquals(
            "R" to 9,
            forgeDiffCommentLine(ForgeDiffRow(hunkIndex = 1, marker = ' ', text = "same", oldLine = 8, newLine = 9)),
        )
        assertEquals(null, forgeDiffCommentLine(ForgeDiffRow(hunkIndex = -1, marker = ' ', text = "file", oldLine = null, newLine = null)))
    }

    private fun assertLongPressSelects(code: SemanticsNodeInteraction, page: String) {
        val before = code.captureNode().asImageBitmap().toPixelMap()
        code.performTouchInput { longClick(Offset(10f, center.y)) }
        compose.waitForIdle()
        val after = code.captureNode().asImageBitmap().toPixelMap()
        assertTrue(
            "A long press on a diff line of the $page must paint a selection highlight",
            changedPixels(before, after) > 0,
        )
        // End with no live selection so its disposal cannot schedule work in a later test.
        code.performTouchInput { click(Offset(10f, center.y)) }
        compose.waitForIdle()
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
