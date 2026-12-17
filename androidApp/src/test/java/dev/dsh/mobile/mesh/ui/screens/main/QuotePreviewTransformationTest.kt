package dev.dsh.mobile.mesh.ui.screens.main

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The composer keeps the full quote in its draft but shows the Web's compact preview. These tests
 * pin both the visible shortening and the offset mapping that keeps the caret outside the hidden
 * quote text.
 */
class QuotePreviewTransformationTest {

    @Test
    fun `a short quote becomes one preview line`() {
        val source = AnnotatedString("hello\n\n> first line\n> second line\n\nworld")
        val transformed = QuotePreviewVisualTransformation(Color.Black).filter(source)

        assertEquals("hello\n\n“first line second line”\n\nworld", transformed.text.text)
    }

    @Test
    fun `a long quote is clipped with an ellipsis`() {
        val source = AnnotatedString("> " + "a".repeat(100))
        val transformed = QuotePreviewVisualTransformation(Color.Black).filter(source)

        assertEquals("“" + "a".repeat(40) + "…”", transformed.text.text)
    }

    @Test
    fun `each quote block collapses independently`() {
        val source = AnnotatedString("> one\n\nmiddle\n\n> two")
        val transformed = QuotePreviewVisualTransformation(Color.Black).filter(source)

        assertEquals("“one”\n\nmiddle\n\n“two”", transformed.text.text)
    }

    @Test
    fun `blank quoted lines do not leave gaps in the preview`() {
        val source = AnnotatedString("> a\n> \n> b")
        val transformed = QuotePreviewVisualTransformation(Color.Black).filter(source)

        assertEquals("“a b”", transformed.text.text)
    }

    @Test
    fun `the caret stays outside the hidden quote text`() {
        val sourceText = "hello\n\n> first\n> second\n\nworld"
        val source = AnnotatedString(sourceText)
        val transformed = QuotePreviewVisualTransformation(Color.Black).filter(source)
        val previewStart = transformed.text.text.indexOf('“')
        val quoteStart = sourceText.indexOf("> first")
        val quoteEnd = sourceText.indexOf("\n\nworld")
        val replyStart = sourceText.indexOf("world")
        val previewEnd = transformed.text.text.indexOf('”') + 3

        assertEquals(previewStart, transformed.offsetMapping.originalToTransformed(quoteStart))
        assertEquals(replyStart, transformed.offsetMapping.transformedToOriginal(previewStart + 3))
        assertEquals(previewEnd, transformed.offsetMapping.originalToTransformed(quoteEnd))
        assertEquals(previewEnd, transformed.offsetMapping.originalToTransformed(replyStart))
        assertEquals(replyStart, transformed.offsetMapping.transformedToOriginal(previewEnd))
        assertEquals(transformed.text.text.length, transformed.offsetMapping.originalToTransformed(sourceText.length))
        assertEquals(sourceText.length, transformed.offsetMapping.transformedToOriginal(transformed.text.text.length))
    }

    @Test
    fun `typing after the visible quote edge stays outside the blockquote`() {
        val sourceText = "> quoted\n\n"
        val source = AnnotatedString(sourceText)
        val transformed = QuotePreviewVisualTransformation(Color.Black).filter(source)
        val caret = transformed.offsetMapping.transformedToOriginal(
            transformed.text.text.indexOf('”') + 1,
        )

        assertEquals(sourceText.length, caret)
        val typedSpace = sourceText.substring(0, caret) + " " + sourceText.substring(caret)
        assertEquals(
            "“quoted”\n\n ",
            QuotePreviewVisualTransformation(Color.Black).filter(AnnotatedString(typedSpace)).text.text,
        )
        val typedNewline = sourceText.substring(0, caret) + "\n" + sourceText.substring(caret)
        assertEquals(
            "“quoted”\n\n\n",
            QuotePreviewVisualTransformation(Color.Black).filter(AnnotatedString(typedNewline)).text.text,
        )
        val typedReply = sourceText.substring(0, caret) + "hello" + sourceText.substring(caret)
        assertEquals("> quoted\n\nhello", typedReply)
        assertEquals(
            "“quoted”\n\nhello",
            QuotePreviewVisualTransformation(Color.Black).filter(AnnotatedString(typedReply)).text.text,
        )
    }

    @Test
    fun `text without a quote is untouched`() {
        val source = AnnotatedString("plain text")
        val transformed = QuotePreviewVisualTransformation(Color.Black).filter(source)

        assertEquals("plain text", transformed.text.text)
        assertEquals(5, transformed.offsetMapping.originalToTransformed(5))
        assertEquals(5, transformed.offsetMapping.transformedToOriginal(5))
    }
}
