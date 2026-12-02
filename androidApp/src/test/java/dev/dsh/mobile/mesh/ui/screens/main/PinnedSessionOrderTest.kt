package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.data.SessionRow
import org.junit.Assert.assertEquals
import org.junit.Test

class PinnedSessionOrderTest {
    private fun session(id: String, updatedAt: Long = 0L) = SessionRow(
        sessionId = id, title = id, running = false, blank = false,
        parentSessionId = null, origin = null, cwd = null, agentPreset = null,
        updatedAt = updatedAt, pendingInteraction = null,
    )

    @Test fun `only the single list hoists pins into a global section`() {
        assertEquals(false, hoistsPinsToGlobalSection(SessionGrouping.WORKSPACE))
        assertEquals(false, hoistsPinsToGlobalSection(SessionGrouping.WORKSPACE_TREE))
        assertEquals(true, hoistsPinsToGlobalSection(SessionGrouping.FLAT))
    }

    @Test fun `pinned section follows server order and omits nested or invisible rows`() {
        assertEquals(
            listOf("b", "a"),
            pinnedRootIds(listOf("b", "missing", "child", "a"), setOf("a", "b", "child"), setOf("child")),
        )
    }

    @Test fun `a workspace keeps its pinned session unless the single list hoists it`() {
        val rows = listOf(session("plain"), session("pinned"), session("child"))
        val byId = rows.associateBy { it.sessionId }
        val workspaceIds = listOf("plain", "pinned", "child")
        // Workspace grouping: the pin ranks inside the workspace and must not leave the listing.
        assertEquals(
            listOf("plain", "pinned"),
            workspaceRootRows(workspaceIds, byId, setOf("child"), hoistedPins = emptySet()).map { it.sessionId },
        )
        // Single list: the pin renders in its own section above the list.
        assertEquals(
            listOf("plain"),
            workspaceRootRows(workspaceIds, byId, setOf("child"), hoistedPins = setOf("pinned")).map { it.sessionId },
        )
    }

    @Test fun `workspace pins lead their group in server order`() {
        val rows = listOf(session("a"), session("b"), session("c"), session("d"))
        // The Host list is most recently pinned first, so this group renders b then d.
        assertEquals(
            listOf("b", "d", "a", "c"),
            orderedPinnedFirst(rows, listOf("b", "d"), byRecency = false).map { it.sessionId },
        )
    }

    @Test fun `recency reorders only the unpinned tail`() {
        val rows = listOf(session("a", 1), session("b", 4), session("c", 3), session("d", 2))
        assertEquals(
            listOf("c", "a", "b", "d"),
            orderedPinnedFirst(rows, listOf("c", "a"), byRecency = true).map { it.sessionId },
        )
    }

    @Test fun `a pin owned by another group leaves this group untouched`() {
        val rows = listOf(session("a"), session("b"))
        assertEquals(
            listOf("a", "b"),
            orderedPinnedFirst(rows, listOf("pinned-elsewhere"), byRecency = false).map { it.sessionId },
        )
    }
}
