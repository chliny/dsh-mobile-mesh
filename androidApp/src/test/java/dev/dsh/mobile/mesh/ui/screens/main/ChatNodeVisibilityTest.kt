package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.session.AssistantMessageNode
import dev.dsh.mobile.mesh.core.session.ChatBlock
import dev.dsh.mobile.mesh.core.session.ContextMessageNode
import dev.dsh.mobile.mesh.core.session.CompactionNode
import dev.dsh.mobile.mesh.core.session.OtherNode
import dev.dsh.mobile.mesh.core.session.ToolCallNode
import dev.dsh.mobile.mesh.core.session.ToolResultNode
import dev.dsh.mobile.mesh.core.session.TurnEndNode
import dev.dsh.mobile.mesh.core.session.TurnStartNode
import dev.dsh.mobile.mesh.core.session.UserMessageNode
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A node that draws nothing must not reach the transcript's list.
 *
 * The list spaces its rows with `Arrangement.spacedBy`, which happily puts 4dp between two
 * zero-height items — so a turn's worth of bookkeeping events stacks into a visible white band
 * above the conversation. These pin the predicate that keeps them out.
 */
class ChatNodeVisibilityTest {

    @Test
    fun `structural nodes draw nothing`() {
        assertFalse(TurnStartNode(seq = 1, turn = 1).rendersContent())
        assertFalse(
            ToolResultNode(seq = 2, callId = "c", content = null, isError = false, turn = 1, step = 1)
                .rendersContent(),
        )
        assertFalse(TurnEndNode(seq = 3, turn = 1, reasonKind = "completed").rendersContent())
    }

    @Test
    fun `an unclean turn ending is worth a row`() {
        assertTrue(TurnEndNode(seq = 3, turn = 1, reasonKind = "interrupted").rendersContent())
        assertTrue(TurnEndNode(seq = 3, turn = 1, reasonKind = "error").rendersContent())
    }

    @Test
    fun `bookkeeping event types are filtered, unknown ones survive`() {
        // The compatibility contract keeps genuinely unknown types visible; the noise is named.
        assertFalse(OtherNode(seq = 4, type = "step/start", data = JsonNull).rendersContent())
        assertFalse(OtherNode(seq = 5, type = "assistant/chunk", data = JsonNull).rendersContent())
        assertTrue(OtherNode(seq = 6, type = "something/new", data = JsonNull).rendersContent())
    }

    /**
     * A plugin record is bookkeeping the owning panel already shows. Counting it as content left a
     * zero-height row — and, on a transcript whose opening snapshot held only these records, a
     * completely blank page instead of a loading state.
     */
    @Test
    fun `client-plugin records are not transcript content`() {
        assertFalse(OtherNode(seq = 20, type = "plugin:forge/worktree", data = JsonNull).rendersContent())
        assertFalse(OtherNode(seq = 21, type = "plugin:unknown", data = JsonNull).rendersContent())
        assertTrue(OtherNode(seq = 22, type = "pluginless/event", data = JsonNull).rendersContent())
    }

    /** An ending reason the renderer has no row for closes a turn silently, whichever it is. */
    @Test
    fun `a turn ending without a drawn reason is not content`() {
        assertFalse(TurnEndNode(seq = 23, turn = 1, reasonKind = "handoff").rendersContent())
        assertTrue(TurnEndNode(seq = 24, turn = 1, reasonKind = "max-tokens").rendersContent())
    }

    @Test
    fun `job lifecycle events do not flood transcript while unrelated events remain visible`() {
        val nodes = listOf(
            OtherNode(seq = 1, type = "job/registered", data = JsonNull),
            OtherNode(seq = 2, type = "job/settled", data = JsonNull),
            OtherNode(seq = 3, type = "job/new-event", data = JsonNull),
            ToolCallNode(seq = 4, callId = "job-list", name = "job_list", arguments = "{}", turn = 1, step = 1),
        )
        assertEquals(listOf(3L, 4L), nodes.filter { it.rendersContent() }.map { it.seq })
    }

    @Test
    fun `an assistant message of nothing but tool references draws nothing`() {
        val node = AssistantMessageNode(
            seq = 7,
            messageId = null,
            turn = 1,
            step = 1,
            blocks = listOf(
                ChatBlock(kind = "tool-call", toolCallId = "c", toolName = "bash"),
                ChatBlock(kind = "text", text = "   "),
            ),
        )
        assertFalse(node.rendersContent())
        assertTrue(node.copy(blocks = node.blocks + ChatBlock("text", "done")).rendersContent())
        assertTrue(node.copy(interrupted = true).rendersContent())
    }

    @Test
    fun `an assistant reasoning block without text draws no row`() {
        val node = AssistantMessageNode(
            seq = 12,
            messageId = null,
            turn = 1,
            step = 1,
            blocks = listOf(ChatBlock(kind = "reasoning", text = "  ")),
        )
        assertFalse(node.rendersContent())
        assertTrue(node.copy(blocks = listOf(ChatBlock(kind = "reasoning", text = "thinking"))).rendersContent())
    }

    @Test
    fun `only replacement checkpoint compaction node is visible`() {
        val lifecycle = CompactionNode(1, "compaction/summary", kotlinx.serialization.json.JsonNull)
        val checkpoint = CompactionNode(2, "checkpoint", kotlinx.serialization.json.JsonNull)
        assertFalse(lifecycle.rendersContent())
        assertTrue(checkpoint.rendersContent())
    }

    @Test
    fun `a file-only user message renders its attachment chip without text`() {
        val node = UserMessageNode(
            seq = 8,
            messageId = "file-only",
            blocks = listOf(ChatBlock("file", text = "notes.txt")),
            sourceKind = "user",
        )
        assertTrue(node.rendersContent())
        assertEquals("", node.displayText())
        assertTrue(node.copy(blocks = listOf(ChatBlock("image"))).rendersContent())
    }

    @Test
    fun `an empty user message draws nothing`() {
        val node = UserMessageNode(seq = 8, messageId = null, blocks = emptyList(), sourceKind = "user")
        assertFalse(node.rendersContent())
        assertTrue(node.copy(blocks = listOf(ChatBlock("text", "hello"))).rendersContent())
    }

    /**
     * A harness that labels a block something this client has not seen should still put the user's
     * words on screen. The predicate and the renderer share [displayText] so they cannot disagree
     * about it — a node judged renderable that then draws nothing costs a gap, and one judged empty
     * that holds text loses the message.
     */
    @Test
    fun `injected context is renderable without becoming a user message`() {
        val node = ContextMessageNode(
            seq = 9,
            messageId = null,
            blocks = listOf(ChatBlock("text", text = "runtime instructions")),
            sourceKind = "plugin",
        )
        assertTrue(node.rendersContent())
        assertEquals("runtime instructions", node.displayText())
    }

    @Test
    fun `a developer message is renderable as context without a user bubble`() {
        val node = ContextMessageNode(
            seq = 9,
            messageId = "dev-1",
            blocks = listOf(ChatBlock("text", text = "New session tools")),
            sourceKind = "developer",
        )
        assertTrue(node.rendersContent())
        assertEquals("New session tools", node.displayText())
    }

    @Test
    fun `an unknown block carrying text still counts as a user message`() {
        val node = UserMessageNode(
            seq = 9,
            messageId = null,
            blocks = listOf(ChatBlock("unknown", text = "typed this")),
            sourceKind = "user",
        )
        assertTrue(node.rendersContent())
        assertEquals("typed this", node.displayText())
    }

    @Test
    fun `an unknown block with no text is still nothing to draw`() {
        val node = UserMessageNode(
            seq = 10,
            messageId = null,
            blocks = listOf(ChatBlock("unknown", text = null)),
            sourceKind = "user",
        )
        assertFalse(node.rendersContent())
        assertEquals("", node.displayText())
    }

    @Test
    fun `multiple text blocks join in order`() {
        val node = UserMessageNode(
            seq = 11,
            messageId = null,
            blocks = listOf(ChatBlock("text", "one"), ChatBlock("text", "two")),
            sourceKind = "user",
        )
        assertEquals("one\ntwo", node.displayText())
    }

    @Test
    fun `a turn of tool work collapses to just its calls`() {
        val nodes = listOf(
            TurnStartNode(seq = 1, turn = 1),
            OtherNode(seq = 2, type = "step/start", data = JsonNull),
            OtherNode(seq = 3, type = "request/header", data = JsonNull),
            OtherNode(seq = 4, type = "request/context", data = JsonNull),
            ToolCallNode(seq = 5, callId = "c1", name = "bash", arguments = "{}", turn = 1, step = 1),
            ToolResultNode(seq = 6, callId = "c1", content = null, isError = false, turn = 1, step = 1),
            OtherNode(seq = 7, type = "step/end", data = JsonNull),
            TurnEndNode(seq = 8, turn = 1, reasonKind = "completed"),
        )
        assertEquals(listOf(5L), nodes.filter { it.rendersContent() }.map { it.seq })
    }
}
