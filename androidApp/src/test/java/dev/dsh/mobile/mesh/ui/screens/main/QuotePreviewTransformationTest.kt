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
        val previewEnd = previewStart + "“first second”".length

        assertEquals(previewStart, transformed.offsetMapping.originalToTransformed(quoteStart))
        assertEquals(quoteEnd, transformed.offsetMapping.transformedToOriginal(previewStart + 3))
        assertEquals(previewEnd, transformed.offsetMapping.originalToTransformed(quoteEnd))
        assertEquals(transformed.text.text.length, transformed.offsetMapping.originalToTransformed(sourceText.length))
        assertEquals(sourceText.length, transformed.offsetMapping.transformedToOriginal(transformed.text.text.length))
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
