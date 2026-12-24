package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.connection.ConnectionUiState
import dev.dsh.mobile.mesh.connection.HarnessProtocol
import dev.dsh.mobile.mesh.connection.HostConfig
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.HostGeneration
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrame
import dev.dsh.mobile.mesh.core.wire.dto.SessionCreateRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionCreateValue
import dev.dsh.mobile.mesh.data.NewSessionDraftScope
import dev.dsh.mobile.mesh.data.SessionStore
import dev.dsh.mobile.mesh.data.stubSessionMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A new-session draft belongs to the workspace it was typed for.
 *
 * The chat screen resolves a blank session to a [NewSessionDraftScope] and reads that scope's draft
 * only, so opening a new session in another workspace must find nothing — even when the Host hands
 * back the very same blank session id.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [28])
class NewSessionDraftIsolationTest {
    @Test
    fun `a draft typed for one workspace never appears in another`() = runBlocking {
        val api = Mockito.mock(DshApiClient::class.java)
        stubSessionMetadata(api)
        Mockito.`when`(api.sessionCreate(SessionCreateRequest(workspaceId = "workspace-a")))
            .thenReturn(
                RpcResult.Ok(SessionCreateValue(sessionId = "blank-a-1")),
                RpcResult.Ok(SessionCreateValue(sessionId = "blank-a-2")),
            )
        Mockito.`when`(api.sessionCreate(SessionCreateRequest(workspaceId = "workspace-b")))
            .thenReturn(RpcResult.Ok(SessionCreateValue(sessionId = "blank-b-1")))
        val store = SessionStore(mockConnectionManager(api))
        val drafts = NewSessionDraftStore()
        try {
            store.createSession(workspaceId = "workspace-a")
            val scopeA = scopeOf(store, "blank-a-1")
            drafts.set(scopeA, NewSessionDraft(text = "draft A", attachments = emptyList(), sessionId = "blank-a-1"))

            store.createSession(workspaceId = "workspace-b")
            val scopeB = scopeOf(store, "blank-b-1")
            assertEquals(NewSessionDraftScope(hostId = "host-a", workspaceId = "workspace-a"), scopeA)
            assertEquals(NewSessionDraftScope(hostId = "host-a", workspaceId = "workspace-b"), scopeB)
            assertNull("workspace B must not inherit workspace A's draft", drafts.get(scopeB))

            store.createSession(workspaceId = "workspace-a")
            assertEquals(scopeA, scopeOf(store, "blank-a-2"))
            assertEquals("draft A", drafts.get(scopeA)?.text)
            assertNull(drafts.get(scopeB))
        } finally {
            cancelStoreScope(store)
        }
    }

    @Test
    fun `a blank session id reused across workspaces keeps the drafts apart`() = runBlocking {
        val api = Mockito.mock(DshApiClient::class.java)
        stubSessionMetadata(api)
        // The Host is free to answer both workspaces with the same reusable blank session.
        Mockito.`when`(api.sessionCreate(SessionCreateRequest(workspaceId = "workspace-a")))
            .thenReturn(RpcResult.Ok(SessionCreateValue(sessionId = "shared-blank")))
        Mockito.`when`(api.sessionCreate(SessionCreateRequest(workspaceId = "workspace-b")))
            .thenReturn(RpcResult.Ok(SessionCreateValue(sessionId = "shared-blank")))
        val store = SessionStore(mockConnectionManager(api))
        val drafts = NewSessionDraftStore()
        try {
            store.createSession(workspaceId = "workspace-a")
            val scopeA = scopeOf(store, "shared-blank")
            drafts.set(scopeA, NewSessionDraft(text = "draft A", attachments = emptyList(), sessionId = "shared-blank"))

            store.createSession(workspaceId = "workspace-b")
            val scopeB = scopeOf(store, "shared-blank")
            assertEquals(NewSessionDraftScope(hostId = "host-a", workspaceId = "workspace-b"), scopeB)
            assertNull("the reused session must resolve to workspace B's draft", drafts.get(scopeB))
            assertEquals("draft A", drafts.get(scopeA)?.text)
        } finally {
            cancelStoreScope(store)
        }
    }

    private fun scopeOf(store: SessionStore, sessionId: String): NewSessionDraftScope =
        requireNotNull(store.newSessionDraftScopes.value[sessionId]) {
            "blank session $sessionId has no workspace scope"
        }

    private fun mockConnectionManager(api: DshApiClient): ConnectionManager {
        val manager = Mockito.mock(ConnectionManager::class.java)
        Mockito.`when`(manager.state).thenReturn(
            MutableStateFlow(
                ConnectionUiState(
                    phase = ConnectionPhase.CONNECTED,
                    host = HostConfig(id = "host-a", name = "Host A", host = "localhost", port = 3080),
                ),
            ),
        )
        Mockito.`when`(manager.generation).thenReturn(null)
        Mockito.`when`(manager.connectedApi).thenReturn(api)
        Mockito.`when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        Mockito.`when`(manager.eventFrames).thenReturn(MutableSharedFlow<RemoteEventFrame>())
        Mockito.`when`(manager.harnessProtocolChanges).thenReturn(MutableStateFlow<HarnessProtocol?>(null))
        return manager
    }

    private fun cancelStoreScope(store: SessionStore) {
        val field = SessionStore::class.java.getDeclaredField("scope").apply { isAccessible = true }
        (field.get(store) as CoroutineScope).cancel()
    }
}
