package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.session.ChatBlock
import dev.dsh.mobile.mesh.core.session.ChatNode
import dev.dsh.mobile.mesh.core.session.ContextMessageNode
import dev.dsh.mobile.mesh.core.session.ConversationSnapshot
import dev.dsh.mobile.mesh.core.session.UserMessageNode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A new session retires its workspace-scoped draft only after the user sends a message.
 *
 * A fresh session's journal is not empty — the Host records its system prompt and preset before the
 * first turn — so the folded conversation clears `blank` right away. Treating that as "started"
 * discarded the draft on the first composition, and reopening a new session restored nothing.
 */
class NewSessionDraftRetirementTest {
    private fun conversation(vararg nodes: ChatNode, blank: Boolean = nodes.isEmpty()) =
        ConversationSnapshot(sessionId = "session-a", nodes = nodes.toList(), blank = blank)

    private fun text(value: String) = listOf(ChatBlock(kind = "text", text = value))

    @Test
    fun `injected workspace instructions do not start the session`() {
        val conversation = conversation(
            ContextMessageNode(
                seq = 0,
                messageId = "message-0",
                blocks = text("workspace instructions"),
                sourceKind = "agent-instructions",
            ),
            blank = false,
        )

        assertFalse(conversationStartedByUser(conversation))
    }

    @Test
    fun `a user message starts the session`() {
        val conversation = conversation(
            UserMessageNode(seq = 1, messageId = "message-1", blocks = text("hello"), sourceKind = "user"),
            blank = false,
        )

        assertTrue(conversationStartedByUser(conversation))
    }

    @Test
    fun `a session with no projection has not started`() {
        assertFalse(conversationStartedByUser(null))
        assertFalse(conversationStartedByUser(conversation()))
    }
}
