package dev.dsh.mobile.mesh.core.forge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileCommentTest {
    @Test
    fun `file content comment keeps file range and selected excerpt`() {
        val text = formatFileLineComment(
            FileLineComment(
                path = "src/App.kt",
                startLine = 12,
                endLine = 14,
                excerpt = "val name = input.name\nrequire(name.isNotBlank())",
                body = "Handle the blank name here.",
            ),
            index = 1,
        )

        assertTrue(text.startsWith("## File Comment 1\nFile: src/App.kt\nLines: 12-14\nContent:\n```text\n"))
        assertTrue(text.contains("val name = input.name\nrequire(name.isNotBlank())\n```\nComment:\nHandle the blank name here."))
    }

    @Test
    fun `rendered markdown selection has file and content but no invented lines`() {
        val text = formatFileSelectionComment(
            FileSelectionComment(
                path = "docs/guide.md",
                excerpt = "The quick guide\nuses a blockquote.",
                body = "Clarify this paragraph.",
            ),
            index = 2,
        )

        assertEquals(
            "## File Comment 2\nFile: docs/guide.md\nContent:\n```text\n" +
                "The quick guide\nuses a blockquote.\n```\nComment:\nClarify this paragraph.",
            text,
        )
    }

    @Test
    fun `rendered selection fences grow past backticks in the excerpt`() {
        val text = formatFileSelectionComment(
            FileSelectionComment("docs/example.md", "```kotlin\nval fence = \"```\"\n```", "Keep the sample."),
            index = 3,
        )

        assertTrue(text.contains("Content:\n````text\n```kotlin\nval fence = \"```\"\n```\n````\nComment:\n"))
    }

    @Test
    fun `excerpt markdown fences stay inside the quoted block`() {
        val excerpt = "```kotlin\nval fence = \"```\"\n```"
        val text = formatFileLineComment(
            FileLineComment("docs/example.md", 7, 7, excerpt, "Keep the sample."),
            index = 3,
        )

        assertEquals(
            "## File Comment 3\nFile: docs/example.md\nLines: 7\nContent:\n````text\n" +
                "$excerpt\n````\nComment:\nKeep the sample.",
            text,
        )
    }
}
