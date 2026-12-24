package dev.dsh.mobile.mesh.data

import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFileBytes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class WorkspaceFilesStoreDownloadTest {
    @Test
    fun `download prefers the host file route`() = runBlocking {
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val manager = mock(ConnectionManager::class.java)
        `when`(manager.readWorkspaceFile("/repo/shot.png")).thenReturn(bytes)
        val store = WorkspaceFilesStore(manager)

        assertArrayEquals(bytes, store.readDownloadBytes("s1", "shot.png", "/repo/shot.png"))
    }

    @Test
    fun `download falls back to the complete-file rpc when the route is unavailable`() = runBlocking {
        val bytes = byteArrayOf(1, 2, 3)
        val manager = mock(ConnectionManager::class.java)
        val api = mock(DshApiClient::class.java)
        `when`(manager.readWorkspaceFile("/repo/shot.png")).thenReturn(null)
        `when`(manager.connectedApi).thenReturn(api)
        `when`(api.workspaceFilesReadAll("s1", "shot.png")).thenReturn(
            RpcResult.Ok(WorkspaceFileBytes("/repo/shot.png", "v1", 3, 0, bytes, true)),
        )
        val store = WorkspaceFilesStore(manager)

        assertArrayEquals(bytes, store.readDownloadBytes("s1", "shot.png", "/repo/shot.png"))
    }

    @Test
    fun `an empty file returned by the route stays a successful download`() = runBlocking {
        val manager = mock(ConnectionManager::class.java)
        `when`(manager.readWorkspaceFile("/repo/empty.bin")).thenReturn(ByteArray(0))
        val store = WorkspaceFilesStore(manager)

        assertArrayEquals(ByteArray(0), store.readDownloadBytes("s1", "empty.bin", "/repo/empty.bin"))
    }

    @Test
    fun `download fails when no route or api answers`() = runBlocking {
        val manager = mock(ConnectionManager::class.java)
        `when`(manager.readWorkspaceFile("/repo/shot.png")).thenReturn(null)
        `when`(manager.connectedApi).thenReturn(null)
        val store = WorkspaceFilesStore(manager)

        assertNull(store.readDownloadBytes("s1", "shot.png", "/repo/shot.png"))
    }
}
