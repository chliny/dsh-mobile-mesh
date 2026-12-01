package dev.dsh.mobile.mesh.data

import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFileText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class MarkdownSourceLinePreviewTest {
    @Test
    fun `markdown opened at a line keeps its source lines`() = runBlocking {
        val api = mock(DshApiClient::class.java)
        `when`(api.workspaceFilesRead("session-1", "README.md", 1, 400)).thenReturn(
            RpcResult.Ok(WorkspaceFileText("/repo/README.md", "v1", 12, 1, "# Title\n\nBody", 3, true)),
        )
        val manager = mock(ConnectionManager::class.java)
        `when`(manager.connectedApi).thenReturn(api)
        val store = WorkspaceFilesStore(manager)
        store.reset("workspace")
        store.readText("workspace", "session-1", "README.md", sourceLines = true)
        val preview = withTimeout(5_000) {
            store.state.first { it.preview is PreviewState.Text }.preview as PreviewState.Text
        }
        assertEquals(3, preview.displayLines.size)
        assertEquals("# Title", preview.displayLines[0])
    }
}
