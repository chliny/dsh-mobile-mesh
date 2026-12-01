package dev.dsh.mobile.mesh.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Paging used to append with `existing + next`, copying every loaded line on each page. The chunked
 * structure must keep the same readable list while making an append cost proportional to the number
 * of chunks, not the number of lines.
 */
class PreviewLinesTest {
    @Test
    fun `appending a page preserves order and size`() {
        val first = PreviewLines.of(listOf("a1", "a2", "a3"))
        val second = first.append(listOf("b4", "b5"))
        assertEquals(3, first.size)
        assertEquals(5, second.size)
        assertEquals(listOf("a1", "a2", "a3", "b4", "b5"), second.toList())
    }

    @Test
    fun `an incomplete last chunk is filled before a new chunk starts`() {
        val size = PreviewLines.CHUNK_LINES
        val first = PreviewLines.of((1..size).map { "a$it" })
        val second = first.append(listOf("b1"))
        assertEquals(size + 1, second.size)
        assertEquals("a1", second[0])
        assertEquals("a$size", second[size - 1])
        assertEquals("b1", second[size])
    }

    @Test
    fun `appending nothing keeps the same snapshot`() {
        val lines = PreviewLines.of(listOf("only"))
        assertSame(lines, lines.append(emptyList()))
        assertSame(PreviewLines.EMPTY, PreviewLines.EMPTY.append(emptyList()))
    }

    @Test
    fun `sublist remains a view over the loaded lines`() {
        val lines = PreviewLines.of((1..40).map { "line $it" })
        val excerpt = lines.subList(10, 13)
        assertEquals(listOf("line 11", "line 12", "line 13"), excerpt)
    }

    @Test
    fun `equality is identity so state publication does not compare every line`() {
        val first = PreviewLines.of(listOf("x"))
        val second = PreviewLines.of(listOf("x"))
        assertNotEquals(first, second)
        assertEquals(first, first)
    }
}
