package dev.dsh.mobile.mesh.ui.screens.main

/**
 * Encode a transcript selection the way the Web composer sends it: one Markdown blockquote line
 * per source line, with Windows and legacy Mac line endings normalized first.
 */
internal fun formatQuoteText(text: String): String =
    text.replace("\r\n", "\n").replace('\r', '\n').split('\n').joinToString("\n") { line -> "> $line" }

/**
 * Append a quoted selection to the Session composer.
 *
 * A quote is a block, not a suffix of the user's sentence, so it is separated from the existing
 * draft by one blank line and leaves a blank line for the reply. A blank selection is ignored.
 */
internal fun appendQuoteToDraft(draft: String, selectedText: String): String {
    if (selectedText.isBlank()) return draft
    return mergePendingComposerText(draft, formatQuoteText(selectedText)) + "\n\n"
}
