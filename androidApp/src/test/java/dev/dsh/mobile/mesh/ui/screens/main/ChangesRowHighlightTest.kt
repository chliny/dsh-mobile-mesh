package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.wire.dto.ChangesDiffHunk
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression guard: expanded turn-change rows pass source text and file path to syntax highlighting. */
class ChangesRowHighlightTest {
    @Test
    fun `expanded changed-file preview highlights source lines with the file grammar`() {
        val source = File("src/main/java/dev/dsh/mobile/mesh/ui/screens/main/ChangesRow.kt").readText()
        assertTrue(source.contains("textMateGrammarAsset(path)"))
        assertTrue(source.contains("rememberSharedTextMateHighlighter(grammarAsset, themeAsset)"))
        assertTrue(source.contains("KodeViewCode("))
        assertTrue(source.contains("code = line.source"))
        assertTrue(source.contains("path = value.path"))
        assertTrue(source.contains("pathOrLanguage = path"))
        assertTrue(source.contains("textMate = textMate"))
        assertTrue(source.contains("chunks = plan.chunks"))
        assertTrue(source.contains("chunkIndex = line.chunkIndex"))
        assertTrue(source.contains("resetAt = plan.resetAt"))
        assertTrue(source.contains("diffMarkers = plan.markers"))
    }

    @Test
    fun `shared highlighter loads the file grammar with its scope lookup`() {
        val source = File("src/main/java/dev/dsh/mobile/mesh/ui/components/HighlightedCode.kt").readText()
        assertTrue(source.contains("TextMateCodeHighlighter(assets.open(grammarAsset), assets.open(themeAsset))"))
        assertTrue(source.contains("textMateGrammarAssetForScope(scope)"))
        assertTrue(source.contains("sharedHighlighters"))
    }

    @Test fun `complete diff plan is not capped at compact preview line limit`() {
        val lines = (1..25).map { "+line $it" }
        val hunk = ChangesDiffHunk(1, 25, 1, 25, lines)
        assertEquals(12, buildDiffHighlightPlan(listOf(hunk)).lines.size)
        val complete = buildDiffHighlightPlan(listOf(hunk), Int.MAX_VALUE)
        assertEquals(25, complete.lines.size)
        assertEquals("line 25", complete.lines.last().source)
    }

    @Test fun `changed-file diff retains unified line order and only resets across hunks`() {
        val hunks = listOf(
            ChangesDiffHunk(1, 2, 1, 2, listOf("-val old = \"\"\"", "+val new = 42", " return new")),
            ChangesDiffHunk(20, 1, 20, 1, listOf(" val next = 7")),
        )
        val plan = buildDiffHighlightPlan(hunks)
        assertEquals(listOf('-', '+', ' ', ' '), plan.lines.map { it.marker })
        assertEquals("val old = \"\"\"", plan.chunks[plan.lines[0].chunkIndex])
        assertEquals("val new = 42", plan.chunks[plan.lines[1].chunkIndex])
        assertEquals(listOf(0, 1, 2, 3), plan.lines.map { it.chunkIndex })
        assertEquals(listOf('-', '+', ' ', ' '), plan.markers)
        assertEquals(setOf(0, 3), plan.resetAt)
        assertEquals("return new", plan.chunks[plan.lines[2].chunkIndex])
    }
}
