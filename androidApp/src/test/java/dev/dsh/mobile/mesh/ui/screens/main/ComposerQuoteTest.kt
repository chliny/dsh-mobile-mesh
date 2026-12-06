package dev.dsh.mobile.mesh.ui.screens.main

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A quoted transcript selection becomes a Markdown blockquote in the composer, with the same
 * encoding the Web uses: one `> ` prefix per line after normalizing line endings.
 */
class ComposerQuoteTest {

    @Test
    fun `quote text prefixes every line after normalizing line endings`() {
        assertEquals(
            "> first\n> second\n> \n> third",
            formatQuoteText("first\r\nsecond\r\n\rthird"),
        )
    }

    @Test
    fun `a quote follows an existing draft after one blank line`() {
        assertEquals(
            "Explain this:\n\n> line one\n> line two\n\n",
            appendQuoteToDraft("Explain this:\n", "line one\nline two"),
        )
    }

    @Test
    fun `a blank draft becomes the quote`() {
        assertEquals("> hello\n\n", appendQuoteToDraft("", "hello"))
    }

    @Test
    fun `a blank selection leaves the draft unchanged`() {
        assertEquals("draft", appendQuoteToDraft("draft", "  \n"))
    }
}
