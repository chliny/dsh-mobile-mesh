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
import dev.dsh.mobile.mesh.core.wire.RpcError
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.WsChannel
import dev.dsh.mobile.mesh.core.wire.WsChannelSink
import dev.dsh.mobile.mesh.core.wire.dto.AgentPresetLabel
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrame
import dev.dsh.mobile.mesh.core.wire.dto.SessionListValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionResumeQueueRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionResumeQueueValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionSummary
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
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

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [28])
class SessionStoreFollowRecoveryTest {
    private class FakeChannel(private val sink: WsChannelSink) :
        WsChannel("http://stub/api/remote.mux", OkHttpClient(), sink) {
        val followIds = CopyOnWriteArrayList<String>()
        val followRequests = CopyOnWriteArrayList<JsonObject>()
        override fun start() = sink.onOpen()
        override fun send(text: String): Boolean {
            val message = Json.parseToJsonElement(text).jsonObject
            if (message["type"]?.jsonPrimitive?.content == "open" &&
                message["endpoint"]?.jsonPrimitive?.content == "session/follow"
            ) {
                followIds += message.getValue("streamId").jsonPrimitive.content
                val request = message["payload"]?.jsonObject?.get("args")?.jsonObject?.get("request") as? JsonObject
                request?.let(followRequests::add)
            }
            return true
        }
        override fun close() = Unit
        fun emit(text: String) = sink.onMessage(text)
    }

    private suspend fun awaitCondition(condition: () -> Boolean) = withTimeout(5_000) {
        while (!condition()) delay(10)
    }

    @Test
    fun `follow reopens after falling behind and applies replacement snapshot`() = runBlocking {
        withStore { store, channel ->
            store.openSession("s")
            awaitCondition { channel.followIds.size == 1 }
            val first = channel.followIds[0]
            channel.emit(snapshot(first, 1, "before"))
            awaitCondition { store.currentConversation.value?.projections?.get("recoveryTest")?.jsonPrimitive?.content == "before" }
            channel.emit(error(first, "consumer_fell_behind"))
            awaitCondition { channel.followIds.size == 2 }
            channel.emit(snapshot(channel.followIds[1], 2, "after"))
            awaitCondition { store.currentConversation.value?.projections?.get("recoveryTest")?.jsonPrimitive?.content == "after" }
            assertEquals(2, channel.followIds.size)
        }
    }

    @Test
    fun `opening an ordinary transcript asks the host to activate it`() = runBlocking {
        // 0.2.2 made background promotion opt-in through `activate`; this app was built on the
        // older unconditional promotion, so an ordinary open must keep asking for it.
        withStore { store, channel ->
            store.openSession("s")
            awaitCondition { channel.followRequests.size == 1 }
            assertEquals(true, channel.followRequests.single()["activate"]?.jsonPrimitive?.content?.toBoolean())
        }
    }

    @Test
    fun `follow header cwd updates the authoritative session row`() = runBlocking {
        withStore(configureApi = { api ->
            Mockito.`when`(api.sessionList(null)).thenReturn(RpcResult.Ok(SessionListValue(
                listOf(SessionSummary(sessionId = "s", updatedAt = 1, running = false, blank = false, cwd = "/old")),
            )))
        }) { store, channel ->
            store.refreshSessions()
            awaitCondition { store.sessions.value.singleOrNull()?.cwd == "/old" }
            store.openSession("s")
            awaitCondition { channel.followIds.size == 1 }
            channel.emit(snapshot(channel.followIds[0], 1, "first", cwd = "/new"))
            awaitCondition { store.sessions.value.single().cwd == "/new" }

            // An older Host's header omits cwd: the row keeps the directory it already knew.
            channel.emit(snapshot(channel.followIds[0], 2, "second"))
            awaitCondition {
                store.currentConversation.value?.projections?.get("recoveryTest")?.jsonPrimitive?.content == "second"
            }
            assertEquals("/new", store.sessions.value.single().cwd)
        }
    }

    @Test
    fun `resume queue calls the new route and keeps a missing-route refusal`() = runBlocking {
        withStore(configureApi = { api ->
            Mockito.`when`(api.sessionResumeQueue(SessionResumeQueueRequest("s"))).thenReturn(
                RpcResult.Ok(SessionResumeQueueValue()),
                RpcResult.Err(RpcError(
                    "gateway/invocation-unavailable",
                    "route absent",
                    JsonObject(emptyMap()),
                )),
            )
        }) { store, _ ->
            store.openSession("s")
            awaitCondition { store.currentSessionId.value == "s" }
            assertTrue(store.resumeQueue() is RpcResult.Ok)
            val missing = store.resumeQueue()
            assertTrue(missing is RpcResult.Err)
            assertEquals("gateway/invocation-unavailable", (missing as RpcResult.Err).error.code)
        }
    }

    @Test
    fun `follow header preset reads one label and caches it by preset id`() = runBlocking {
        val calls = AtomicInteger()
        withStore(configureApi = { api ->
            Mockito.`when`(api.agentPresetLabel("s")).thenAnswer { invocation ->
                calls.incrementAndGet()
                RpcResult.Ok(AgentPresetLabel("custom", "Custom preset", "Description"))
            }
        }) { store, channel ->
            store.openSession("s")
            awaitCondition { channel.followIds.size == 1 }
            val streamId = channel.followIds.single()
            channel.emit(snapshot(streamId, 1, "first", agentPreset = "custom"))
            awaitCondition { store.remoteAgentPresetLabels.value["custom"]?.name == "Custom preset" }
            channel.emit(snapshot(streamId, 2, "second", agentPreset = "custom"))
            awaitCondition {
                store.currentConversation.value?.projections?.get("recoveryTest")?.jsonPrimitive?.content == "second"
            }
            assertEquals(1, calls.get())
        }
    }

    @Test
    fun `missing label route is remembered for the generation instead of probed again`() = runBlocking {
        val calls = AtomicInteger()
        withStore(configureApi = { api ->
            Mockito.`when`(api.agentPresetLabel("s")).thenAnswer { invocation ->
                calls.incrementAndGet()
                RpcResult.Err(RpcError(
                    "gateway/invocation-unavailable",
                    "route absent",
                    JsonObject(mapOf("endpoint" to kotlinx.serialization.json.JsonPrimitive("agentPresets/label"))),
                ))
            }
        }) { store, channel ->
            store.openSession("s")
            awaitCondition { channel.followIds.size == 1 }
            val streamId = channel.followIds.single()
            channel.emit(snapshot(streamId, 1, "first", agentPreset = "custom"))
            awaitCondition { calls.get() == 1 }
            val unsupported = SessionStore::class.java
                .getDeclaredField("agentPresetLabelUnsupportedGeneration")
                .apply { isAccessible = true }
            awaitCondition { unsupported.get(store) == "g1" }
            channel.emit(snapshot(streamId, 2, "second", agentPreset = "another"))
            awaitCondition {
                store.currentConversation.value?.projections?.get("recoveryTest")?.jsonPrimitive?.content == "second"
            }
            assertEquals(1, calls.get())
            assertTrue(store.remoteAgentPresetLabels.value.isEmpty())
        }
    }

    @Test
    fun `follow business failure is reported without retry`() = runBlocking {
        withStore { store, channel ->
            store.openSession("s")
            awaitCondition { channel.followIds.size == 1 }
            channel.emit(error(channel.followIds[0], "invalid_request"))
            awaitCondition { store.connectionError.value == "stream failed" }
            // A terminal rejection ends the follow loop. Waiting for that job to finish is the
            // deterministic proof that no retry is pending: any further attempt would have to come
            // from this coroutine.
            val followJob = followJobOf(store)
            withTimeout(5_000) { while (followJob != null && !followJob.isCompleted) delay(10) }
            assertEquals(1, channel.followIds.size)
            assertEquals("stream failed", store.connectionError.value)
        }
    }

    private fun followJobOf(store: SessionStore): kotlinx.coroutines.Job? =
        SessionStore::class.java.getDeclaredField("followJob").apply { isAccessible = true }.get(store)
            as kotlinx.coroutines.Job?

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
            block(store, channel)
        } finally {
            val scope = SessionStore::class.java.getDeclaredField("scope").apply { isAccessible = true }
            (scope.get(store) as CoroutineScope).cancel()
            mux.close()
        }
    }

    private fun snapshot(
        id: String,
        cursor: Int,
        value: String,
        cwd: String? = null,
        agentPreset: String? = null,
    ): String {
        val header = buildList {
            add("\"version\":2")
            add("\"id\":\"s\"")
            add("\"createdAt\":1")
            add("\"isSeeded\":false")
            cwd?.let { add("\"cwd\":\"$it\"") }
            agentPreset?.let { add("\"agentPreset\":\"$it\"") }
        }.joinToString(",", prefix = "{", postfix = "}")
        return """{"type":"item","streamId":"$id","value":{"type":"snapshot","header":$header,"cursor":$cursor,"records":[],"hasMore":false,"projections":{"asOfSeq":$cursor,"values":{"recoveryTest":"$value"}}}}"""
    }

    private fun error(id: String, code: String) =
        """{"type":"error","streamId":"$id","error":{"code":"$code","message":"stream failed"}}"""
}
