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
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleCatalogEntry
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleTarget
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The session-list clock marks read the Host task catalog, never a Session log: one catalog read
 * answers every row, `schedule/changed` replaces it, and a Host without the schedule Remote has
 * nothing to mark.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [28])
class SessionScheduleMarksTest {
    private val frames = MutableSharedFlow<RemoteEventFrame>()
    private val api = Mockito.mock(DshApiClient::class.java)
    private val catalogReads = AtomicInteger()
    @Volatile private var catalogResult: RpcResult<List<ScheduleCatalogEntry>> = RpcResult.Ok(emptyList())
    private var store: SessionStore? = null

    private suspend fun newStore(): SessionStore {
        val manager = Mockito.mock(ConnectionManager::class.java)
        Mockito.`when`(manager.state).thenReturn(
            MutableStateFlow(
                ConnectionUiState(
                    phase = ConnectionPhase.CONNECTING,
                    host = HostConfig("host", "Host", "localhost", 3080),
                ),
            ),
        )
        Mockito.`when`(manager.generation).thenReturn(
            HostGeneration(HostDescription("/home"), "g1", Mockito.mock(RemoteStreamMux::class.java)),
        )
        Mockito.`when`(manager.connectedApi).thenReturn(api)
        Mockito.`when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        Mockito.`when`(manager.eventFrames).thenReturn(frames)
        Mockito.`when`(manager.harnessProtocolChanges).thenReturn(MutableStateFlow<HarnessProtocol?>(null))
        stubSessionMetadata(api)
        Mockito.`when`(api.scheduleCatalog()).thenAnswer {
            catalogReads.incrementAndGet()
            catalogResult
        }
        return SessionStore(manager).also { store = it }
    }

    @After
    fun tearDown() {
        store?.let { instance ->
            val scope = SessionStore::class.java.getDeclaredField("scope").apply { isAccessible = true }
            (scope.get(instance) as CoroutineScope).cancel()
        }
        store = null
    }

    private suspend fun announceCatalogChange() {
        withTimeout(5_000) { frames.subscriptionCount.first { it > 0 } }
        frames.emit(RemoteEventFrame.Emit(event = "schedule/changed"))
    }

    private suspend fun awaitCatalogReads(count: Int) = withTimeout(5_000) {
        while (catalogReads.get() < count) delay(10)
    }

    private suspend fun awaitCounts(expected: Map<String, Int>) = withTimeout(5_000) {
        while (store?.scheduledTaskCounts?.value != expected) delay(10)
    }

    private fun task(
        id: String,
        status: String,
        target: ScheduleTarget? = null,
        legacySessionId: String? = null,
    ) = ScheduleCatalogEntry(
        id = id,
        kind = "daily",
        title = id,
        prompt = "Run",
        scheduledAt = "2026-11-10T00:00:00.000Z",
        sessionId = legacySessionId,
        status = status,
        target = target,
    )

    private fun deliveredTo(sessionId: String) = ScheduleTarget(kind = "session", sessionId = sessionId)

    @Test
    fun `a catalog change publishes the sessions the host delivers tasks into`() = runBlocking {
        catalogResult = RpcResult.Ok(
            listOf(
                task("first", "active", target = deliveredTo("s-1")),
                task("second", "active", target = deliveredTo("s-1")),
                task("paused", "paused", target = deliveredTo("s-1")),
                task("elsewhere", "active", target = deliveredTo("s-2")),
                // Hosts before 0.2.2 name the delivery Session on the row itself.
                task("legacy", "active", legacySessionId = "legacy-1"),
                // A reserved `new_once` task already owns the Session it will reuse.
                task("reserved", "active", target = ScheduleTarget(kind = "new_once", sessionId = "reserved-1")),
            ),
        )
        newStore()

        announceCatalogChange()

        awaitCatalogReads(1)
        awaitCounts(mapOf("s-1" to 2, "s-2" to 1, "legacy-1" to 1, "reserved-1" to 1))
    }

    @Test
    fun `a host without the schedule remote marks nothing`() = runBlocking {
        catalogResult = RpcResult.Ok(listOf(task("first", "active", target = deliveredTo("s-1"))))
        newStore()
        announceCatalogChange()
        awaitCounts(mapOf("s-1" to 1))

        // The Host degraded or never composed the schedule service: the mark has nothing to say.
        catalogResult = RpcResult.Err(RpcError("capability-unavailable", "carrier returned HTTP 404"))
        announceCatalogChange()
        awaitCatalogReads(2)

        awaitCounts(emptyMap())
    }
}
