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
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrame
import dev.dsh.mobile.mesh.core.wire.dto.SessionListValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.startCoroutine

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [28])
class SessionListBlankStateTest {
    @Test
    fun `session created blank on another client shows once its first turn runs`() = runBlocking {
        val manager = mock(ConnectionManager::class.java)
        val api = mock(DshApiClient::class.java)
        stubSessionMetadata(api)
        val control = MutableSharedFlow<JsonElement>(extraBufferCapacity = 8)
        val mux = mock(RemoteStreamMux::class.java)
        Mockito.`when`(
            mux.openStream(
                Mockito.anyString(),
                Mockito.any(JsonElement::class.java) ?: JsonObject(emptyMap()),
            ),
        ).thenAnswer { invocation ->
            if (invocation.getArgument<String>(0) == "session/control") control else emptyFlow<JsonElement>()
        }
        val generation = HostGeneration(HostDescription("/home"), "g1", mux)
        val frames = MutableSharedFlow<RemoteEventFrame>(extraBufferCapacity = 8)
        Mockito.`when`(manager.state).thenReturn(
            MutableStateFlow(
                ConnectionUiState(
                    phase = ConnectionPhase.CONNECTING,
                    host = HostConfig("host", "Host", "localhost", 3080),
                ),
            ),
        )
        Mockito.`when`(manager.generation).thenReturn(generation)
        Mockito.`when`(manager.connectedApi).thenReturn(api)
        Mockito.`when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        Mockito.`when`(manager.eventFrames).thenReturn(frames)
        Mockito.`when`(manager.harnessProtocolChanges).thenReturn(MutableStateFlow<HarnessProtocol?>(null))
        val unavailable = RpcError("capability-unavailable", "not part of this test")
        Mockito.`when`(api.scheduleCatalog()).thenReturn(RpcResult.Err(unavailable))
        Mockito.`when`(api.modelCatalog()).thenReturn(RpcResult.Err(unavailable))
        Mockito.`when`(api.agentPresetList()).thenReturn(RpcResult.Err(unavailable))

        // The list request begins before the Web turn starts, so its snapshot still says blank.
        val listEntered = CompletableDeferred<Unit>()
        val releaseList = CompletableDeferred<Unit>()
        val staleList = Json.decodeFromString(
            SessionListValue.serializer(),
            """{"items":[{"sessionId":"web-new","updatedAt":1,"running":false,"blank":true}]}""",
        )
        Mockito.`when`(api.sessionList(null)).thenAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val continuation = invocation.rawArguments.last() as Continuation<RpcResult<SessionListValue>>
            val request: suspend () -> RpcResult<SessionListValue> = {
                listEntered.complete(Unit)
                releaseList.await()
                RpcResult.Ok(staleList)
            }
            request.startCoroutine(continuation)
            COROUTINE_SUSPENDED
        }

        val store = SessionStore(manager)
        try {
            withTimeout(5_000) { frames.subscriptionCount.first { it >= 1 } }
            frames.emit(
                RemoteEventFrame.Emit(
                    event = "api-session/added",
                    args = listOf(
                        Json.parseToJsonElement(
                            """{"sessionId":"web-new","updatedAt":1,"running":false,"blank":true}""",
                        ),
                    ),
                ),
            )
            withTimeout(5_000) {
                store.sessions.first { rows -> rows.any { it.sessionId == "web-new" && it.blank } }
            }
            withTimeout(5_000) { listEntered.await() }

            frames.emit(
                RemoteEventFrame.Emit(
                    event = "api-session/status",
                    args = listOf(JsonPrimitive("web-new"), JsonPrimitive(true)),
                ),
            )
            val running = withTimeout(5_000) {
                store.sessions.first { rows ->
                    rows.any { it.sessionId == "web-new" && it.running && !it.blank }
                }.single()
            }
            assertFalse(running.blank)

            releaseList.complete(Unit)
            withTimeout(5_000) { store.sessionsBaselineLoaded.first { it } }
            val afterList = store.sessions.value.single()
            assertFalse(afterList.blank)
            assertTrue(afterList.running)

            withTimeout(5_000) { control.subscriptionCount.first { it >= 1 } }
            control.emit(
                Json.parseToJsonElement(
                    """{"type":"projection","sessionId":"web-new","seq":2,"changes":[{"key":"title","val":"Web title"}]}""",
                ),
            )
            val titled = withTimeout(5_000) {
                store.sessions.first { rows -> rows.any { it.sessionId == "web-new" && it.title == "Web title" } }
            }.single()
            assertFalse(titled.blank)
        } finally {
            releaseList.complete(Unit)
            val scope = SessionStore::class.java.getDeclaredField("scope").apply { isAccessible = true }
            (scope.get(store) as CoroutineScope).cancel()
        }
    }
}
