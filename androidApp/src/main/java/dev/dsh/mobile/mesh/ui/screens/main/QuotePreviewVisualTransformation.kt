package dev.dsh.mobile.mesh.ui.screens.main

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Collapse a Markdown quote block in the composer into the Web's short quote preview.
 *
 * The draft keeps the complete `> ...` block so the model receives every selected line. Only the
 * presentation is shortened: each contiguous quote block becomes one muted `“first words…”`
 * line, while the surrounding editable text and the draft itself stay untouched.
 */
internal class QuotePreviewVisualTransformation(
    private val quoteColor: Color,
    private val maxPreviewChars: Int = DEFAULT_PREVIEW_CHARS,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val spans = quoteSpans(text.text)
        if (spans.isEmpty()) return TransformedText(text, OffsetMapping.Identity)

        val transformed = buildAnnotatedString {
            var cursor = 0
            spans.forEach { span ->
                append(text.text, cursor, span.start)
                val previewStart = length
                append(span.preview)
                addStyle(SpanStyle(color = quoteColor), previewStart, length)
                cursor = span.end
            }
            append(text.text, cursor, text.text.length)
        }
        return TransformedText(transformed, QuotePreviewOffsetMapping(spans))
    }

    private fun quoteSpans(text: String): List<QuoteSpan> {
        val spans = mutableListOf<QuoteSpan>()
        var lineStart = 0
        var blockStart = -1
        val blockLines = mutableListOf<String>()

        fun flush(end: Int, terminator: String) {
            if (blockStart < 0) return
            // The separator after the last quoted line belongs to the atomic preview, so typing
            // at the quote's visible edge keeps the blank line the sent Markdown needs to end it.
            spans += QuoteSpan(blockStart, end, previewOf(blockLines) + terminator)
            blockStart = -1
            blockLines.clear()
        }

        while (lineStart <= text.length) {
            val newline = text.indexOf('\n', lineStart)
            val lineEnd = if (newline < 0) text.length else newline
            val quotedLine = quoteLineText(text.substring(lineStart, lineEnd))
            if (quotedLine != null) {
                if (blockStart < 0) blockStart = lineStart
                blockLines += quotedLine
            } else if (blockStart >= 0) {
                // A Markdown blockquote needs a blank line to end: with a single line break the
                // following paragraph is a lazy continuation and is still quoted on screen.
                // Consume the entire line-break run so the blank separator stays inside the
                // atomic preview and cannot be filled by typing at its edge.
                var end = lineStart
                while (end < text.length && text[end] == '\n') end++
                flush(end, text.substring(lineStart - 1, end))
            }
            if (newline < 0) break
            lineStart = newline + 1
        }
        flush(text.length, "")
        return spans
    }

    private fun previewOf(lines: List<String>): String {
        val joined = lines.joinToString(" ").replace(WHITESPACE, " ").trim()
        val codePoints = joined.codePointCount(0, joined.length)
        val clipped = if (codePoints <= maxPreviewChars) {
            joined
        } else {
            joined.substring(0, joined.offsetByCodePoints(0, maxPreviewChars)).trimEnd() + "…"
        }
        return "“$clipped”"
    }

    private companion object {
        const val DEFAULT_PREVIEW_CHARS = 40
        val WHITESPACE = Regex("\\s+")
    }
}

/** One collapsed quote block in the editable draft. */
private data class QuoteSpan(val start: Int, val end: Int, val preview: String)

/**
 * Map the original draft offsets to the collapsed preview and back.
 *
 * The preview is atomic: a caret inside it maps after the blank-line separator that ends the
 * quote, so typing continues outside the blockquote instead of entering its hidden text.
 */
private class QuotePreviewOffsetMapping(private val spans: List<QuoteSpan>) : OffsetMapping {
    override fun originalToTransformed(offset: Int): Int {
        var shift = 0
        for (span in spans) {
            if (offset <= span.start) return offset + shift
            if (offset < span.end) return span.start + shift + span.preview.length
            shift += span.preview.length - (span.end - span.start)
        }
        return offset + shift
    }

    override fun transformedToOriginal(offset: Int): Int {
        var shift = 0
        for (span in spans) {
            val previewStart = span.start + shift
            val previewEnd = previewStart + span.preview.length
            if (offset <= previewStart) return offset - shift
            if (offset < previewEnd) return span.end
            shift += span.preview.length - (span.end - span.start)
        }
        return offset - shift
    }
}

/** Decode one explicitly quoted Markdown line, or null when the line is not a quote. */
private fun quoteLineText(line: String): String? {
    var index = 0
    while (index < line.length && index < 3 && line[index] == ' ') index++
    if (index >= line.length || line[index] != '>') return null
    index++
    if (index < line.length && (line[index] == ' ' || line[index] == '\t')) index++
    return line.substring(index)
}
