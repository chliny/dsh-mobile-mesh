package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.session.ChatNode
import dev.dsh.mobile.mesh.core.session.ToolResultNode
import dev.dsh.mobile.mesh.core.session.UserMessageNode
import dev.dsh.mobile.mesh.core.session.ChatBlock
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The transcript passes one `ChatNodeContext` down to every row, and Compose decides whether a row
 * may skip recomposition by comparing that parameter. The node list is a fresh instance after every
 * streaming fold; comparing it element by element made every visible row recompose on each rebuild.
 * These pin the replacement contract: list identity is ignored, the window boundaries and the tool
 * result index are not.
 */
class ChatNodeContextEqualityTest {
    // One holder, as AppRoot keeps it: ChatScreen recreates the scope wrapper every composition but
    // the underlying store identity is stable.
    private val disclosures = DisclosureScope(TranscriptDisclosures(), "session-1")

    private fun node(seq: Long) = UserMessageNode(
        seq = seq,
        messageId = "m$seq",
        blocks = listOf(ChatBlock("text", "message $seq")),
        sourceKind = "user",
    )

    private fun context(
        nodes: List<ChatNode> = listOf(node(1), node(2)),
        lastNodeSeq: Long? = 2,
        oldestEventSeq: Long? = 1,
        running: Boolean = false,
        toolResultsByCallId: Map<String, ToolResultNode>? = emptyMap(),
        onOpenFile: ((String, String) -> Unit)? = null,
    ) = ChatNodeContext(
        nodes = nodes,
        sessionId = "session-1",
        disclosures = disclosures,
        running = running,
        cwd = "/work",
        lastNodeSeq = lastNodeSeq,
        oldestEventSeq = oldestEventSeq,
        toolResultsByCallId = toolResultsByCallId,
        onOpenSubagent = {},
        onBranchFrom = {},
        onFeedback = { _, _ -> },
        onOpenFile = onOpenFile,
    )

    @Test
    fun `a fresh list with the same window does not force a row to recompose`() {
        assertEquals(context(nodes = listOf(node(1), node(2))), context(nodes = listOf(node(1), node(2))))
    }

    @Test
    fun `the window boundaries are compared`() {
        assertNotEquals(context(lastNodeSeq = 2), context(lastNodeSeq = 3))
        assertNotEquals(context(oldestEventSeq = 1), context(oldestEventSeq = 0))
    }

    @Test
    fun `the tool result index is compared`() {
        val first = context(toolResultsByCallId = emptyMap())
        val withResult = context(
            toolResultsByCallId = mapOf(
                "c1" to ToolResultNode(seq = 5, callId = "c1", content = null, isError = false, turn = 1, step = 1),
            ),
        )
        assertNotEquals(first, withResult)
        assertEquals(withResult, withResult.copy(nodes = listOf(node(1))))
    }

    @Test
    fun `run state and callbacks are handled as input, not identity`() {
        assertNotEquals(context(running = false), context(running = true))
        // The page recreates its callbacks on every composition; an identical one must not defeat
        // the skip check.
        assertEquals(
            context(onOpenFile = { _, _ -> }),
            context(onOpenFile = { _, _ -> }),
        )
    }

    @Test
    fun `hash code follows the same fields as equality`() {
        assertEquals(
            context(nodes = listOf(node(1), node(2))).hashCode(),
            context(nodes = listOf(node(2), node(3))).hashCode(),
        )
    }
}
