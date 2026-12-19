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
import dev.dsh.mobile.mesh.core.wire.RpcHttpResponse
import dev.dsh.mobile.mesh.core.wire.RpcTransport
import dev.dsh.mobile.mesh.core.wire.WsChannel
import dev.dsh.mobile.mesh.core.wire.WsChannelSink
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrame
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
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
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Execution-host option selection between its two wire generations.
 *
 * The rc.4 Host removed `execHostOption/state` and serves `watchHosts` / `createWorkspace`
 * instead. Only the structured missing-route answer of the safe `state` read may select the new
 * generation, and the new generation must register the returned placeholder as a workspace.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [28])
class SessionStoreExecHostRoutesTest {
    private class FakeChannel(private val sink: WsChannelSink) :
        WsChannel("http://stub/api/remote.mux", OkHttpClient(), sink) {
        val streams = ConcurrentHashMap<String, String>()

        override fun start() = sink.onOpen()

        override fun send(text: String): Boolean {
            val frame = Json.parseToJsonElement(text).jsonObject
            if (frame["type"]?.jsonPrimitive?.content == "open") {
                streams[frame.getValue("endpoint").jsonPrimitive.content] =
                    frame.getValue("streamId").jsonPrimitive.content
            }
            return true
        }

        override fun close() = Unit

        fun snapshot() {
            val stream = streams.getValue("session/follow")
            sink.onMessage(
                """{"type":"item","streamId":"$stream","value":{"type":"snapshot","header":{"version":2,"id":"s","createdAt":1,"isSeeded":false},"cursor":5,"records":[{"type":"event","event":{"type":"user/message","seq":5,"time":1,"data":{"content":[{"type":"text","text":"Current"}]}}}],"hasMore":true,"projections":{"asOfSeq":5,"values":{}}}}""",
            )
        }

        /** Send one stream item, as the Host would. */
        fun emit(endpoint: String, value: String) {
            sink.onMessage(
                """{"type":"item","streamId":"${streams.getValue(endpoint)}","value":$value}""",
            )
        }
    }

    private class ExecHostTransport : RpcTransport {
        val calls = CopyOnWriteArrayList<String>()
        val workspacePaths = CopyOnWriteArrayList<String>()

        override suspend fun post(path: String, body: String): RpcHttpResponse {
            val envelope = Json.parseToJsonElement(body).jsonObject
            val id = envelope.getValue("rpcId").jsonPrimitive.content
            val endpoint = path.removePrefix("/api/")
            calls += endpoint
            fun ok(value: String) =
                RpcHttpResponse(200, """{"type":"server-response","rpcId":"$id","result":{"ok":true,"value":$value}}""")
            return when (endpoint) {
                // The rc.4 Host no longer exports this method: the gateway names the endpoint.
                "execHostOption/state" -> RpcHttpResponse(
                    200,
                    """{"type":"server-response","rpcId":"$id","result":{"ok":false,"error":{"code":"gateway/invocation-unavailable","message":"missing","details":{"endpoint":"execHostOption/state"}}}}""",
                )
                "execHostOption/createWorkspace" ->
                    ok("""{"path":"/store/0123456789abcdef/app"}""")
                "workspace/create" -> {
                    workspacePaths += envelope.getValue("payload").jsonObject
                        .getValue("args").jsonObject.getValue("request").jsonObject
                        .getValue("path").jsonPrimitive.content
                    ok(
                        """{"workspace":{"workspaceId":"w1","path":"/store/0123456789abcdef/app","title":"app","sessionIds":[],"createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z"},"created":true}""",
                    )
                }
                "session/list" -> ok("{}")
                "agentPreset/list" -> ok("{}")
                else -> RpcHttpResponse(
                    200,
                    """{"type":"server-response","rpcId":"$id","result":{"ok":false,"error":{"code":"gateway/invocation-unavailable","message":"missing","details":{"endpoint":"$endpoint"}}}}""",
                )
            }
        }

        override suspend fun <T> download(path: String, consume: (String?, String?, InputStream) -> T): T =
            error("unexpected download")

        override suspend fun upload(
            path: String,
            contentType: String,
            contentLength: Long,
            body: InputStream,
            onProgress: ((Long) -> Unit)?,
        ): RpcHttpResponse = error("unexpected upload")
    }

    private suspend fun exercise(block: suspend (SessionStore, ExecHostTransport, FakeChannel) -> Unit) {
        lateinit var channel: FakeChannel
        val mux = RemoteStreamMux { sink -> FakeChannel(sink).also { channel = it } }
        mux.start()
        mux.awaitOpen()
        val transport = ExecHostTransport()
        val manager = Mockito.mock(ConnectionManager::class.java)
        Mockito.`when`(manager.state).thenReturn(
            MutableStateFlow(
                ConnectionUiState(
                    phase = ConnectionPhase.CONNECTED,
                    host = HostConfig("host", "Host", "localhost", 3080),
                ),
            ),
        )
        Mockito.`when`(manager.generation).thenReturn(HostGeneration(HostDescription("/home"), "g1", mux))
        Mockito.`when`(manager.connectedApi).thenReturn(DshApiClient(transport))
        Mockito.`when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        Mockito.`when`(manager.eventFrames).thenReturn(MutableSharedFlow<RemoteEventFrame>())
        Mockito.`when`(manager.harnessProtocolChanges).thenReturn(MutableStateFlow<HarnessProtocol?>(null))
        val store = SessionStore(manager)
        try {
            store.openSession("s")
            withTimeout(5_000) { while (!channel.streams.containsKey("session/follow")) delay(10) }
            channel.snapshot()
            withTimeout(5_000) { while (!channel.streams.containsKey("execHostOption/watchHosts")) delay(10) }
            block(store, transport, channel)
        } finally {
            val scope = SessionStore::class.java.getDeclaredField("scope").apply { isAccessible = true }
            (scope.get(store) as CoroutineScope).cancel()
            mux.close()
        }
    }

    @Test
    fun `missing state route selects the rc4 host stream and lists its hosts`() = runBlocking {
        exercise { store, transport, channel ->
            channel.emit("execHostOption/watchHosts", """[{"handle":"dev","displayName":"dev"}]""")
            withTimeout(5_000) {
                while (store.execHostOption.value?.apiMode != ExecHostApiMode.REMOTE_WORKSPACE) delay(10)
            }
            val view = store.execHostOption.value!!
            assertEquals(listOf("dev"), view.hosts.map { it.handle })
            // rc.4 has no per-Session selection to change or clear.
            assertNull(view.selection)
            assertEquals(
                listOf("execHostOption/state"),
                transport.calls.filter { it == "execHostOption/state" },
            )
        }
    }

    @Test
    fun `creating a remote workspace registers the placeholder the Host returned`() = runBlocking {
        exercise { store, transport, channel ->
            channel.emit("execHostOption/watchHosts", """[{"handle":"dev","displayName":"dev"}]""")
            withTimeout(5_000) {
                while (store.execHostOption.value?.apiMode != ExecHostApiMode.REMOTE_WORKSPACE) delay(10)
            }
            val workspace = store.createRemoteWorkspace("dev", "/srv/app")
            assertEquals("w1", workspace?.workspaceId)
            assertEquals("/store/0123456789abcdef/app", workspace?.path)
            assertEquals(listOf("/store/0123456789abcdef/app"), transport.workspacePaths)
            assertEquals(
                listOf("execHostOption/createWorkspace", "workspace/create"),
                transport.calls.filter { it == "execHostOption/createWorkspace" || it == "workspace/create" },
            )
        }
    }
}
