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
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResource
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResourcesCheckValue
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentUpdateRequest
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentValue
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentView
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrame
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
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

/** Workspace environment follow frames and the safe check/update routes on the Host. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [28])
class SessionStoreWorkspaceEnvironmentTest {
    private class FakeChannel(private val sink: WsChannelSink) :
        WsChannel("http://stub/api/remote.mux", OkHttpClient(), sink) {
        val workspaceStreamIds = CopyOnWriteArrayList<String>()

        override fun start() = sink.onOpen()

        override fun send(text: String): Boolean {
            val message = Json.parseToJsonElement(text).jsonObject
            if (message["type"]?.jsonPrimitive?.content == "open" &&
                message["endpoint"]?.jsonPrimitive?.content == "workspace/follow"
            ) {
                workspaceStreamIds += message.getValue("streamId").jsonPrimitive.content
            }
            return true
        }

        override fun close() = Unit

        fun emit(text: String) = sink.onMessage(text)
    }

    private suspend fun awaitCondition(condition: () -> Boolean) = withTimeout(5_000) {
        while (!condition()) delay(10)
    }

    private suspend fun withStore(
        configureApi: suspend (DshApiClient) -> Unit = {},
        block: suspend (SessionStore, FakeChannel) -> Unit,
    ) {
        lateinit var channel: FakeChannel
        val mux = RemoteStreamMux { sink -> FakeChannel(sink).also { channel = it } }
        mux.start()
        mux.awaitOpen()
        val manager = Mockito.mock(ConnectionManager::class.java)
        val api = Mockito.mock(DshApiClient::class.java)
        stubSessionMetadata(api)
        val generation = HostGeneration(HostDescription("/home"), "g1", mux)
        Mockito.`when`(manager.state).thenReturn(MutableStateFlow(ConnectionUiState(
            phase = ConnectionPhase.CONNECTING, host = HostConfig("host", "Host", "localhost", 3080),
        )))
        Mockito.`when`(manager.generation).thenReturn(generation)
        Mockito.`when`(manager.connectedApi).thenReturn(api)
        Mockito.`when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        Mockito.`when`(manager.eventFrames).thenReturn(MutableSharedFlow<RemoteEventFrame>())
        Mockito.`when`(manager.harnessProtocolChanges).thenReturn(MutableStateFlow<HarnessProtocol?>(null))
        configureApi(api)
        val store = SessionStore(manager)
        try {
            val start = SessionStore::class.java
                .getDeclaredMethod("startHostStreams", HostGeneration::class.java)
                .apply { isAccessible = true }
            start.invoke(store, generation)
            block(store, channel)
        } finally {
            val scope = SessionStore::class.java.getDeclaredField("scope").apply { isAccessible = true }
            (scope.get(store) as CoroutineScope).cancel()
            mux.close()
        }
    }

    @Test
    fun `baseline environment frames and removal stay authoritative per environment id`() = runBlocking {
        withStore { store, channel ->
            awaitCondition { channel.workspaceStreamIds.size == 1 }
            val streamId = channel.workspaceStreamIds.single()
            channel.emit(
                """{"type":"item","streamId":"$streamId","value":{"type":"baseline","value":{"items":[{"workspaceId":"w1","defaultEnvironmentId":"e1","path":"/repo","title":"Repo","createdAt":"","updatedAt":"2026-01-01T00:00:00Z"}],"environments":[{"environmentId":"e1","resources":[{"kind":"dir","path":"/repo"}],"createdAt":"","updatedAt":"2026-01-01T00:00:00Z"}],"archivedSessionIds":[]}}}""",
            )
            awaitCondition {
                store.workspaces.value.singleOrNull()?.workspaceId == "w1" &&
                    store.workspaceEnvironments.value["e1"]?.resources?.single()?.path == "/repo"
            }
            assertEquals("e1", store.workspaces.value.single().defaultEnvironmentId)

            channel.emit(
                """{"type":"item","streamId":"$streamId","value":{"type":"environment","environment":{"environmentId":"e1","resources":[{"kind":"dir","path":"/repo2"},{"kind":"dir","path":"/extra"}],"updatedAt":"2026-01-02T00:00:00Z"}}}""",
            )
            awaitCondition { store.workspaceEnvironments.value["e1"]?.resources?.size == 2 }
            // The Host also upserts the Workspace for a main-directory move; the row converges
            // even before that frame arrives.
            assertEquals("/repo2", store.workspaces.value.single().path)

            channel.emit(
                """{"type":"item","streamId":"$streamId","value":{"type":"environmentRemoved","environmentId":"e1"}}""",
            )
            awaitCondition { "e1" !in store.workspaceEnvironments.value }
        }
    }

    @Test
    fun `workspace environment update and resource check call the new routes with the live generation`() = runBlocking {
        val resources = listOf(EnvironmentResource("dir", "/repo2"), EnvironmentResource("dir", "/extra"))
        val environment = EnvironmentView("e1", resources, updatedAt = "2026-01-02T00:00:00Z")
        withStore(configureApi = { api ->
            Mockito.`when`(api.workspaceUpdateEnvironment(EnvironmentUpdateRequest("e1", resources)))
                .thenReturn(RpcResult.Ok(EnvironmentValue(environment)))
            Mockito.`when`(api.workspaceCheckResources(
                dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResourcesCheckRequest(resources),
            )).thenReturn(RpcResult.Ok(EnvironmentResourcesCheckValue(listOf(resources.last()))))
        }) { store, _ ->
            assertTrue(store.updateWorkspaceEnvironment("e1", resources) is RpcResult.Ok)
            assertEquals(resources, store.workspaceEnvironments.value.getValue("e1").resources)
            assertTrue(store.checkWorkspaceResources(resources) is RpcResult.Ok)
            assertEquals(setOf("/extra"), store.unavailableWorkspaceDirectories.value)
        }
    }
}
