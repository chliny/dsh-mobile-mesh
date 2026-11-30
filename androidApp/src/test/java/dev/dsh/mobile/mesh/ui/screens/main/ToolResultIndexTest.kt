package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.session.OtherNode
import dev.dsh.mobile.mesh.core.session.ToolCallNode
import dev.dsh.mobile.mesh.core.session.ToolResultNode
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The transcript hands every tool card one result index instead of letting each card scan the
 * whole node list. These pin the index's shape: only results, keyed by call id, first one wins.
 */
class ToolResultIndexTest {
    private fun result(seq: Long, callId: String) =
        ToolResultNode(seq = seq, callId = callId, content = null, isError = false, turn = 1, step = 1)

    @Test
    fun `only tool results are indexed`() {
        val nodes = listOf(
            ToolCallNode(seq = 1, callId = "c1", name = "bash", arguments = "{}", turn = 1, step = 1),
            OtherNode(seq = 2, type = "step/start", data = JsonNull),
            result(seq = 3, callId = "c1"),
        )
        val index = toolResultsByCallId(nodes)
        assertEquals(setOf("c1"), index.keys)
        assertEquals(3L, index.getValue("c1").seq)
    }

    @Test
    fun `a repeated call id keeps the first result`() {
        val nodes = listOf(result(seq = 3, callId = "c1"), result(seq = 4, callId = "c1"))
        assertEquals(3L, toolResultsByCallId(nodes).getValue("c1").seq)
    }

    @Test
    fun `calls without a result are absent`() {
        val index = toolResultsByCallId(
            listOf(
                ToolCallNode(seq = 1, callId = "c1", name = "bash", arguments = "{}", turn = 1, step = 1),
                result(seq = 3, callId = "c2"),
            ),
        )
        assertNull(index["c1"])
        assertTrue(index.containsKey("c2"))
    }

    @Test
    fun `an empty transcript indexes nothing`() {
        assertTrue(toolResultsByCallId(emptyList()).isEmpty())
    }
}
