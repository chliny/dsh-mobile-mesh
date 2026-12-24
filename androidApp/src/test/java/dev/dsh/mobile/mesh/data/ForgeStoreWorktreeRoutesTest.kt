package dev.dsh.mobile.mesh.data

import android.app.Application
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.connection.ConnectionUiState
import dev.dsh.mobile.mesh.connection.HarnessProtocol
import dev.dsh.mobile.mesh.connection.HostConfig
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.HostGeneration
import dev.dsh.mobile.mesh.core.wire.RemoteStreamMux
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.WsChannel
import dev.dsh.mobile.mesh.core.wire.WsChannelSink
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrame
import dev.dsh.mobile.mesh.core.wire.dto.WorktreeBaseBranch
import dev.dsh.mobile.mesh.core.wire.dto.WorktreeBases
import dev.dsh.mobile.mesh.core.wire.dto.WorktreeRemoteBranches
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Worktree split selection: new worktreeUi when present, legacy forgePanel only on proof. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [28])
class ForgeStoreWorktreeRoutesTest {
    private class FakeChannel(private val sink: WsChannelSink) :
        WsChannel("http://stub/api/remote.mux", OkHttpClient(), sink) {
        val streams = mutableMapOf<String, MutableList<String>>()
        override fun start() = sink.onOpen()
        override fun send(text: String): Boolean {
            val message = Json.parseToJsonElement(text).jsonObject
            if (message["type"]?.jsonPrimitive?.content == "open") {
                val endpoint = message["endpoint"]?.jsonPrimitive?.content ?: return true
                streams.getOrPut(endpoint) { CopyOnWriteArrayList() }
                    .add(message.getValue("streamId").jsonPrimitive.content)
            }
            return true
        }
        override fun close() = Unit
        fun emit(text: String) = sink.onMessage(text)
        fun ids(endpoint: String): List<String> = streams[endpoint].orEmpty()
    }

    private suspend fun awaitCondition(condition: () -> Boolean) = withTimeout(5_000) {
        while (!condition()) delay(10)
    }

    private suspend fun withStore(
        block: suspend (ForgeStore, FakeChannel, DshApiClient) -> Unit,
    ) {
        lateinit var channel: FakeChannel
        val mux = RemoteStreamMux { sink -> FakeChannel(sink).also { channel = it } }
        mux.start()
        mux.awaitOpen()
        val manager = Mockito.mock(ConnectionManager::class.java)
        val api = Mockito.mock(DshApiClient::class.java)
        val generation = HostGeneration(HostDescription("/home"), "g1", mux)
        Mockito.`when`(manager.state).thenReturn(MutableStateFlow(ConnectionUiState(
            phase = ConnectionPhase.CONNECTED, host = HostConfig("host", "Host", "localhost", 3080),
        )))
        Mockito.`when`(manager.generation).thenReturn(generation)
        Mockito.`when`(manager.connectedApi).thenReturn(api)
        Mockito.`when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        Mockito.`when`(manager.eventFrames).thenReturn(MutableSharedFlow<RemoteEventFrame>())
        Mockito.`when`(manager.harnessProtocolChanges).thenReturn(MutableStateFlow<HarnessProtocol?>(null))
        val store = ForgeStore(manager, ChatDraftStore())
        try {
            val token = store.observe("s")
            awaitCondition {
                channel.ids("forgePanel/follow").size == 1 && channel.ids("worktreeUi/follow").size == 1
            }
            block(store, channel, api)
            store.release(token)
        } finally {
            val scope = ForgeStore::class.java.getDeclaredField("scope").apply { isAccessible = true }
            (scope.get(store) as CoroutineScope).cancel()
            mux.close()
        }
    }

    @Test
    fun `worktreeUi stream selects the new worktree methods and branch refs`() = runBlocking {
        withStore { store, channel, api ->
            val forgeId = channel.ids("forgePanel/follow").single()
            val worktreeId = channel.ids("worktreeUi/follow").single()
            channel.emit(
                """{"type":"item","streamId":"$forgeId","value":{"directory":"/work/repo","checkout":{"state":"ready","checkout":{"root":"/work/repo","branch":"main"}}}}""",
            )
            channel.emit(
                """{"type":"item","streamId":"$worktreeId","value":{"directory":"/work/repo","checkout":{"state":"ready","checkout":{"branch":"main","commit":"abc"}},"worktree":{"editable":true,"namePrefix":"team-","request":{"from":"refs/heads/main","name":null}}}}""",
            )
            awaitCondition { store.state.value.worktreeBackend == WorktreeBackend.WORKTREE_UI }
            assertEquals("team-", store.state.value.worktreeUi?.worktree?.namePrefix)
            assertEquals("abc", store.state.value.worktreeUi?.checkout?.checkout?.commit)

            val bases = WorktreeBases(
                current = WorktreeBaseBranch("refs/heads/main", "main"),
                local = listOf(WorktreeBaseBranch("refs/heads/dev", "dev")),
                remotes = listOf(WorktreeRemoteBranches(
                    name = "origin",
                    repository = "owner/repo",
                    branches = listOf(WorktreeBaseBranch("refs/remotes/origin/dev", "origin/dev")),
                )),
            )
            Mockito.`when`(api.worktreeUiBases("s", "")).thenReturn(RpcResult.Ok(bases))
            Mockito.`when`(api.worktreeUiRequestWorktree("s", "refs/heads/main", null))
                .thenReturn(RpcResult.Ok(JsonObject(emptyMap())))
            Mockito.`when`(api.worktreeUiRetryWorktree("s", true))
                .thenReturn(RpcResult.Ok(JsonObject(emptyMap())))

            val choices = store.branches("s") as RpcResult.Ok
            assertEquals("main", choices.value.current)
            assertEquals(
                listOf("refs/heads/main", "refs/heads/dev", "refs/remotes/origin/dev"),
                choices.value.branches.map { it.ref },
            )
            assertTrue(store.requestWorktree("s", "refs/heads/main") is RpcResult.Ok)
            assertTrue(store.retryWorktree("s") is RpcResult.Ok)

            Mockito.verify(api).worktreeUiRequestWorktree("s", "refs/heads/main", null)
            Mockito.verify(api).worktreeUiRetryWorktree("s", true)
            Mockito.verify(api, Mockito.never()).forgePanelRequestWorktree("s", "refs/heads/main")
            Mockito.verify(api, Mockito.never()).forgePanelBranches("s")
        }
    }

    @Test
    fun `missing worktreeUi route falls back to legacy forgePanel only on structured proof`() = runBlocking {
        withStore { store, channel, api ->
            val forgeId = channel.ids("forgePanel/follow").single()
            val worktreeId = channel.ids("worktreeUi/follow").single()
            channel.emit(
                """{"type":"item","streamId":"$forgeId","value":{"directory":"/work/repo","checkout":{"state":"ready","checkout":{"root":"/work/repo","branch":"main"}},"worktree":{"editable":true,"request":{"from":"main"},"creation":{"phase":"prepare","branch":"dsh-1","held":true},"waiting":"creation"}}}""",
            )
            channel.emit(
                """{"type":"error","streamId":"$worktreeId","error":{"code":"gateway/invocation-unavailable","message":"route absent","details":{"endpoint":"worktreeUi/follow"}}}""",
            )
            awaitCondition { store.state.value.worktreeBackend == WorktreeBackend.LEGACY }
            awaitCondition { store.state.value.panel?.worktree?.request?.from == "main" }
            assertEquals("main", store.state.value.panel?.worktree?.request?.from)

            Mockito.`when`(api.forgePanelRequestWorktree("s", "main"))
                .thenReturn(RpcResult.Ok(JsonObject(emptyMap())))
            assertTrue(store.requestWorktree("s", "main") is RpcResult.Ok)
            Mockito.verify(api).forgePanelRequestWorktree("s", "main")
            Mockito.verify(api, Mockito.never()).worktreeUiRequestWorktree("s", "main", null)
        }
    }

    @Test
    fun `inconclusive worktreeUi failure keeps the backend unknown rather than calling legacy methods`() = runBlocking {
        withStore { store, channel, api ->
            val forgeId = channel.ids("forgePanel/follow").single()
            val worktreeId = channel.ids("worktreeUi/follow").single()
            channel.emit(
                """{"type":"item","streamId":"$forgeId","value":{"directory":"/work/repo","checkout":{"state":"ready"}}}""",
            )
            channel.emit(
                """{"type":"error","streamId":"$worktreeId","error":{"code":"gateway/internal","message":"timed out"}}""",
            )
            awaitCondition { store.state.value.panel?.checkout?.state == "ready" }
            delay(50)
            assertEquals(WorktreeBackend.UNKNOWN, store.state.value.worktreeBackend)

            val result = store.requestWorktree("s", "refs/heads/main")
            assertTrue(result is RpcResult.Err)
            Mockito.verify(api, Mockito.never()).worktreeUiRequestWorktree("s", "refs/heads/main", null)
            Mockito.verify(api, Mockito.never()).forgePanelRequestWorktree("s", "refs/heads/main")
        }
    }
}
