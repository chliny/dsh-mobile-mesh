package dev.dsh.mobile.mesh.connection

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import dev.dsh.mobile.mesh.core.wire.HostGeneration
import dev.dsh.mobile.mesh.mockharness.MockHarness
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo

/** Exercises the real manager and loop over HTTP/WebSocket, not a simulated connection policy. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ConnectionManagerBackgroundRecoveryTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun `connecting refreshes the stored launch token from the Host login link`() = runBlocking {
        lateinit var hostsStore: HostsStore
        withConnectedHarness(
            onHostsReady = { hostsStore = it },
            onHarnessStarted = { harness, port ->
                harness.remote("remoteConnection", "loginUrl", emptySet()) {
                    JsonPrimitive("http://127.0.0.1:$port/?token=fresh-token")
                }
                hostsStore.upsertHost(
                    HostConfig("mock", "mock", "127.0.0.1", port, launchToken = "stale-token"),
                )
            },
        ) { manager, _, _, _, _ ->
            await { manager.state.value.host?.launchToken == "fresh-token" }
            assertEquals("fresh-token", hostsStore.hosts.first().single().launchToken)
        }
    }

    @Test
    fun `connecting holds a device presence stream for the directory`() = runBlocking {
        withConnectedHarness { _, harness, _, _, _ ->
            await { harness.openStreamEndpoints().contains("deviceHub/presence") }
        }
    }

    @Test
    fun `device presence reports this app's display fields`() = runBlocking {
        val reported = CompletableDeferred<JsonObject>()
        withConnectedHarness(
            onHarnessStarted = { harness, _ ->
                harness.remote("deviceHub", "reportBrowserDetails", setOf("details")) { args ->
                    reported.complete(args["details"] as JsonObject)
                    JsonNull
                }
            },
        ) { _, harness, _, _, _ ->
            await { harness.openStreamEndpoints().contains("deviceHub/presence") }
            harness.pushStream(
                "deviceHub/presence",
                buildJsonObject {
                    put("hostId", "mock-host")
                    put("recognition", JsonNull)
                },
            )
            val details = withTimeout(5_000) { reported.await() }
            assertEquals("Android", details["platform"]!!.jsonPrimitive.content)
            val browser = details["browser"]!!.jsonObject
            assertEquals("DSH Mobile Mesh", browser["name"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun `retained connection restores a replaced generation before returning to foreground`() = runBlocking {
        withConnectedHarness { manager, harness, published, probes, original ->
            manager.onAppBackgrounded()
            harness.closeMuxSockets()
            await { manager.generation != null && manager.generation !== original }
            val replacement = requireNotNull(manager.generation)
            assertNotSame(original, replacement)
            await { manager.state.value.phase == ConnectionPhase.CONNECTED && manager.connectedApi != null }
            assertSame("The replacement must be published for session streams", replacement, withTimeout(10_000) { published.receive() })

            val beforeResume = probes.get()
            manager.recoverForForeground(forceCheck = true)
            await { probes.get() > beforeResume && manager.state.value.phase == ConnectionPhase.CONNECTED && manager.connectedApi != null }
            assertSame("A healthy retained generation must not be replaced on foreground", replacement, manager.generation)
            assertTrue(!manager.state.value.foregroundCheckPending && !manager.state.value.recoveryOverlayVisible)
        }
    }

    @Test
    fun `foreground verification fences the retained connection until the host responds`() = runBlocking {
        val probeStarted = CompletableDeferred<Unit>()
        val finishProbe = CompletableDeferred<Unit>()
        try {
            withConnectedHarness(onProbe = {
                probeStarted.complete(Unit)
                finishProbe.await()
            }, onBeforeClose = { finishProbe.complete(Unit) }) { manager, _, _, _, original ->
                manager.onAppBackgrounded()
                assertNotNull("Background retention must not fence a healthy carrier", manager.connectedApi)

                manager.recoverForForeground(forceCheck = true)
                withTimeout(5_000) { probeStarted.await() }
                assertTrue("Foreground recovery must block input while verification is pending", manager.state.value.foregroundCheckPending)
                assertNull("The live API must not be exposed while verification is pending", manager.connectedApi)
                assertSame(original, manager.generation)

                finishProbe.complete(Unit)
                await { manager.state.value.phase == ConnectionPhase.CONNECTED && manager.connectedApi != null }
                assertSame("A successful probe must keep the live generation", original, manager.generation)
                assertTrue(!manager.state.value.foregroundCheckPending && !manager.state.value.recoveryOverlayVisible)
            }
        } finally {
            finishProbe.complete(Unit)
        }
    }

    @Test
    fun `failed foreground probe marks the retained ZeroTier path stale before recovery dials`() = runBlocking {
        val relayFailing = AtomicBoolean(false)
        val events = CopyOnWriteArrayList<String>()
        withConnectedHarness(
            meshTransport = MeshTransport.ZERO_TIER,
            relayAttempt = { port ->
                if (relayFailing.get()) {
                    events += "renew"
                    throw MeshNotReady("test path unavailable")
                }
                MeshRelay("127.0.0.1", port)
            },
            onZeroTierReady = { zeroTier ->
                Mockito.doAnswer {
                    events += "stale"
                    null
                }.`when`(zeroTier).noteRetainedPathStale()
            },
        ) { manager, harness, _, _, _ ->
            // Hold the real probe request past its 6s ZeroTier timeout; a server-side error would
            // still prove the host was reached and would not fail the probe.
            harness.sessionHistory("settings/describe") {
                delay(60_000)
                JsonNull
            }
            relayFailing.set(true)
            // Ignore any earlier handover notification from the setup phase; only the events
            // after this marker belong to the failed foreground probe.
            events.add("trigger")
            val triggerIndex = events.indexOf("trigger")
            manager.onAppBackgrounded()
            manager.recoverForForeground(forceCheck = true)

            await {
                val after = events.drop(triggerIndex)
                "stale" in after && "renew" in after
            }
            val after = events.drop(triggerIndex)
            assertTrue(
                "A failed foreground probe must mark the retained path stale before the first recovery dial",
                after.indexOf("stale") < after.indexOf("renew"),
            )
        }
    }

    @Test
    fun `background generation failure marks the retained ZeroTier path stale before recovery dials`() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        withConnectedHarness(
            meshTransport = MeshTransport.ZERO_TIER,
            relayAttempt = { port ->
                events += "renew"
                MeshRelay("127.0.0.1", port)
            },
            onZeroTierReady = { zeroTier ->
                Mockito.doAnswer {
                    events += "stale"
                    null
                }.`when`(zeroTier).noteRetainedPathStale()
            },
        ) { manager, harness, _, _, original ->
            manager.onAppBackgrounded()
            // Ignore the setup-phase dial; only failures after this marker belong to the test.
            events.add("trigger")
            val triggerIndex = events.indexOf("trigger")
            var previous: HostGeneration = original
            harness.closeMuxSockets()
            await { "stale" in events.drop(triggerIndex) }
            assertFalse(
                "The first generation failure must mark the stale path before carrier renewal",
                "renew" in events.drop(triggerIndex),
            )
            await { manager.generation != null && manager.generation !== previous }
            previous = requireNotNull(manager.generation)
            repeat(2) {
                harness.closeMuxSockets()
                await { manager.generation != null && manager.generation !== previous }
                previous = requireNotNull(manager.generation)
            }

            await {
                val after = events.drop(triggerIndex)
                "stale" in after && "renew" in after
            }
            val after = events.drop(triggerIndex)
            assertTrue(
                "A background generation failure must mark the retained path stale before the recovery dial",
                after.indexOf("stale") < after.indexOf("renew"),
            )
        }
    }

    @Test
    fun `an old foreground probe cannot strand the replacement generation`() = runBlocking {
        val oldProbeStarted = CompletableDeferred<Unit>()
        val finishOldProbe = CompletableDeferred<Unit>()
        try {
            withConnectedHarness(onProbe = { probeNumber ->
                if (probeNumber == 1) {
                    oldProbeStarted.complete(Unit)
                    finishOldProbe.await()
                }
            }, onBeforeClose = { finishOldProbe.complete(Unit) }) { manager, harness, published, _, original ->
                manager.onAppBackgrounded()
                manager.recoverForForeground(forceCheck = true)
                withTimeout(5_000) { oldProbeStarted.await() }

                harness.closeMuxSockets()
                // The foreground probe times out after five seconds; observe the replacement
                // before that timeout rather than accidentally testing an ordinary retry.
                withTimeout(3_000) { await { manager.generation != null && manager.generation !== original } }
                val replacement = requireNotNull(manager.generation)
                finishOldProbe.complete(Unit)

                await { manager.state.value.phase == ConnectionPhase.CONNECTED && manager.connectedApi != null }
                assertSame("The stale probe must not retire the replacement", replacement, manager.generation)
                assertSame("The replacement must be published without another lifecycle transition", replacement, withTimeout(10_000) { published.receive() })
                assertTrue(!manager.state.value.foregroundCheckPending && !manager.state.value.recoveryOverlayVisible)
            }
        } finally {
            finishOldProbe.complete(Unit)
        }
    }

    @Test
    fun `foreground resume resets a retained handover retry to its fast first step`() = runBlocking {
        val handover = AtomicBoolean(false)
        val relayAttempts = AtomicInteger()
        val failedAttemptTimesNanos = CopyOnWriteArrayList<Long>()
        val thirdFailureStarted = CountDownLatch(1)
        val releaseThirdFailure = CountDownLatch(1)
        lateinit var networkCallback: ConnectivityManager.NetworkCallback

        withConnectedHarness(
            meshTransport = MeshTransport.ZERO_TIER,
            relayAttempt = { port ->
                if (handover.get()) {
                    val attempt = relayAttempts.incrementAndGet()
                    failedAttemptTimesNanos += System.nanoTime()
                    if (attempt == 3) {
                        thirdFailureStarted.countDown()
                        check(releaseThirdFailure.await(10, TimeUnit.SECONDS)) {
                            "Timed out waiting for the foreground handover flow to release the third relay attempt"
                        }
                    }
                    throw MeshNotReady("handover path temporarily unavailable")
                }
                MeshRelay("127.0.0.1", port)
            },
            onManagerCallbacks = { callbacks -> networkCallback = callbacks.single() },
        ) { manager, _, _, _, original ->
            val context = RuntimeEnvironment.getApplication()
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val shadow = shadowOf(connectivity)
            val oldNetwork = requireNotNull(connectivity.activeNetwork)

            manager.onAppBackgrounded()
            handover.set(true)
            networkCallback.onLost(oldNetwork)
            val replacement = ShadowNetwork.newInstance(ConnectivityManager.TYPE_MOBILE)
            val replacementInfo = ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_MOBILE, 0, true, true,
            )
            shadow.addNetwork(replacement, replacementInfo)
            shadow.setNetworkCapabilities(replacement, ShadowNetworkCapabilities.newInstance().also {
                shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            })
            shadow.setActiveNetworkInfo(replacementInfo)
            networkCallback.onAvailable(requireNotNull(connectivity.activeNetwork))

            // Pause the third background relay operation while it is in flight. The lifecycle call
            // then overlaps a real owned recovery operation, rather than racing an unobserved timer.
            withTimeout(15_000) { while (thirdFailureStarted.count > 0L) delay(20) }
            val observedBackgroundIntervalMs = TimeUnit.NANOSECONDS.toMillis(
                failedAttemptTimesNanos[2] - failedAttemptTimesNanos[1],
            )
            assertTrue("Background failure attempts must be distinct", observedBackgroundIntervalMs > 0L)
            try {
                manager.recoverForForeground(forceCheck = true)
            } finally {
                releaseThirdFailure.countDown()
            }

            // The operation that was already running now fails. Its following real relay attempt
            // must use the fresh foreground interval, not the inherited background attempt number.
            withTimeout(8_000) { while (failedAttemptTimesNanos.size < 4) delay(20) }
            val resumedRetryElapsedMs = TimeUnit.NANOSECONDS.toMillis(
                failedAttemptTimesNanos[3] - failedAttemptTimesNanos[2],
            )
            assertTrue(
                "After returning to foreground, retry should be faster than the observed background interval: " +
                    "foreground=${resumedRetryElapsedMs}ms background=${observedBackgroundIntervalMs}ms",
                resumedRetryElapsedMs < observedBackgroundIntervalMs,
            )

            // The following real attempt should restore the session over the mock HTTP/WebSocket host.
            handover.set(false)
            withTimeout(8_000) {
                while (manager.state.value.phase != ConnectionPhase.CONNECTED || manager.connectedApi == null ||
                    manager.generation === original
                ) delay(20)
            }
        }
    }

    @Test
    fun `foreground recovery keeps attempting during a prolonged relay outage`() = runBlocking {
        val carrierUnavailable = AtomicBoolean(false)
        val failureTimesNanos = CopyOnWriteArrayList<Long>()
        lateinit var networkCallback: ConnectivityManager.NetworkCallback

        withConnectedHarness(
            meshTransport = MeshTransport.ZERO_TIER,
            relayAttempt = { port ->
                if (carrierUnavailable.get()) {
                    failureTimesNanos += System.nanoTime()
                    throw MeshNotReady("foreground relay remains unavailable")
                }
                MeshRelay("127.0.0.1", port)
            },
            onManagerCallbacks = { callbacks -> networkCallback = callbacks.single() },
        ) { manager, _, _, _, original ->
            val context = RuntimeEnvironment.getApplication()
            val connectivity = context.getSystemService(ConnectivityManager::class.java)
            val shadow = shadowOf(connectivity)
            val oldNetwork = requireNotNull(connectivity.activeNetwork)

            carrierUnavailable.set(true)
            networkCallback.onLost(oldNetwork)
            val replacement = ShadowNetwork.newInstance(ConnectivityManager.TYPE_MOBILE)
            val replacementInfo = ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_MOBILE, 0, true, true,
            )
            shadow.addNetwork(replacement, replacementInfo)
            shadow.setNetworkCapabilities(replacement, ShadowNetworkCapabilities.newInstance().also {
                shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            })
            shadow.setActiveNetworkInfo(replacementInfo)
            networkCallback.onAvailable(requireNotNull(connectivity.activeNetwork))

            // A real continued outage should keep the foreground overlay from waiting through the
            // background's longer interval. Observe the sixth-to-seventh actual carrier failures:
            // by then the retry is at its cap, so this measures the user-facing foreground bound.
            withTimeout(55_000) { while (failureTimesNanos.size < 7) delay(20) }
            val cappedIntervalMs = TimeUnit.NANOSECONDS.toMillis(
                failureTimesNanos[6] - failureTimesNanos[5],
            )
            assertTrue(
                "Foreground recovery should keep retrying within a visible wait budget; interval=${cappedIntervalMs}ms",
                cappedIntervalMs < 12_000L,
            )

            carrierUnavailable.set(false)
            withTimeout(12_000) {
                while (manager.state.value.phase != ConnectionPhase.CONNECTED || manager.connectedApi == null ||
                    manager.generation === original
                ) delay(20)
            }
        }
    }

    @Test
    fun `backgrounding during replacement probe publishes the ready generation`() = runBlocking {
        val oldProbeStarted = CompletableDeferred<Unit>()
        val replacementProbeStarted = CompletableDeferred<Unit>()
        val finishOldProbe = CompletableDeferred<Unit>()
        val finishReplacementProbe = CompletableDeferred<Unit>()
        withConnectedHarness(
            onProbe = { probeNumber ->
                when (probeNumber) {
                    1 -> {
                        oldProbeStarted.complete(Unit)
                        finishOldProbe.await()
                    }
                    2 -> {
                        replacementProbeStarted.complete(Unit)
                        finishReplacementProbe.await()
                    }
                }
            },
            onBeforeClose = {
                finishOldProbe.complete(Unit)
                finishReplacementProbe.complete(Unit)
            },
        ) { manager, harness, published, _, original ->
            manager.onAppBackgrounded()
            manager.recoverForForeground(forceCheck = true)
            withTimeout(5_000) { oldProbeStarted.await() }

            harness.closeMuxSockets()
            withTimeout(3_000) { await { manager.generation != null && manager.generation !== original } }
            val replacement = requireNotNull(manager.generation)
            // B's probe is really in flight, rather than merely assuming a ready callback occurred.
            withTimeout(3_000) { replacementProbeStarted.await() }
            manager.onAppBackgrounded()

            await { manager.generation === replacement && manager.state.value.phase == ConnectionPhase.CONNECTED && manager.connectedApi != null }
            assertSame("The ready replacement must be published in the background", replacement, withTimeout(10_000) { published.receive() })

            // Release the remote handlers before fixture teardown; the observable invariant of
            // this test is publication and availability while still backgrounded.
            finishOldProbe.complete(Unit)
            finishReplacementProbe.complete(Unit)
            assertSame(replacement, manager.generation)
            assertNotNull(manager.connectedApi)
        }
    }

    @Test
    fun `slow recovery warnings stop in background and restart their timer on foreground`() = runBlocking {
        // Use a distinct network identity so unrelated managers or older singleton records cannot
        // satisfy the assertions. Robolectric maps the active NetworkInfo type to this netId.
        val networkId = (System.nanoTime().toInt() and 0x3fffffff) + 10_000
        withConnectedHarness(networkId = networkId) { manager, harness, _, _, _ ->
            val connectivity = RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java)
            val activeNetwork = requireNotNull(connectivity.activeNetwork).toString()
            val rangeStart = System.currentTimeMillis() - 1_000
            fun slowEvents(): Set<String> = ConnectionTrace.snapshot(rangeStart, Long.MAX_VALUE)
                .lineSequence()
                .filter { it.contains("ConnectionTrace: recovery-slow ") && it.contains("network=$activeNetwork ") }
                .toSet()

            val beforeIncident = slowEvents()
            manager.onAppBackgrounded()
            harness.stop() // A real unreachable host keeps recovery blocked without a test-only hook.
            manager.recoverForForeground(forceCheck = true)
            withTimeout(25_000) {
                while (slowEvents().subtract(beforeIncident).isEmpty()) delay(100)
            }

            manager.onAppBackgrounded()
            val backgroundBaseline = slowEvents()
            // The real watchdog repeats after 30s; it must stay quiet for longer than that while
            // retention keeps trying in the background. No virtual clock or internal API is used.
            delay(32_000)
            assertTrue("background recovery must not emit recurring slow warnings", slowEvents().subtract(backgroundBaseline).isEmpty())

            val beforeResume = slowEvents()
            val resumedAt = System.nanoTime()
            manager.recoverForForeground(forceCheck = true)
            withTimeout(25_000) {
                while (slowEvents().subtract(beforeResume).isEmpty()) delay(100)
            }
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - resumedAt)
            assertTrue("a new foreground warning must start a fresh ten-second timer", elapsedMs >= 9_000)
        }
    }

    /** Owns an isolated preferences store and real mock host for each business-flow test. */
    private suspend fun withConnectedHarness(
        onProbe: suspend (Int) -> Unit = {},
        networkId: Int = ConnectivityManager.TYPE_WIFI,
        onStoreReady: (DataStore<Preferences>) -> Unit = {},
        onHostsReady: (HostsStore) -> Unit = {},
        onHarnessStarted: suspend (MockHarness, Int) -> Unit = { _, _ -> },
        onBeforeClose: () -> Unit = {},
        meshTransport: MeshTransport? = null,
        relayAttempt: ((Int) -> MeshRelay)? = null,
        onManagerCallbacks: (Set<ConnectivityManager.NetworkCallback>) -> Unit = {},
        onZeroTierReady: (ZeroTierConnector) -> Unit = {},
        block: suspend (ConnectionManager, MockHarness, Channel<HostGeneration>, AtomicInteger, HostGeneration) -> Unit,
    ) {
        val context = RuntimeEnvironment.getApplication()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val shadowConnectivity = shadowOf(connectivity)
        val network = ShadowNetwork.newInstance(networkId)
        // Robolectric resolves activeNetwork by NetworkInfo.type; both must use the same ID.
        val networkInfo = ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.CONNECTED, networkId, 0, true, true,
        )
        shadowConnectivity.addNetwork(network, networkInfo)
        shadowConnectivity.setActiveNetworkInfo(networkInfo)
        shadowConnectivity.setDefaultNetworkActive(true)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowConnectivity.setNetworkCapabilities(network, capabilities)

        val dataScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefs = PreferenceDataStoreFactory.create(scope = dataScope) { files.newFile("settings.preferences_pb") }
        val hosts = HostsStore(prefs, context)
        hosts.setSetting { it.copy(keepConnectedInBackground = true) }
        onStoreReady(prefs)
        onHostsReady(hosts)
        val http = OkHttpClient()
        val sessions = HarnessSessionStore(prefs, http)
        val clientFactory = HarnessClientFactory(http, sessions)
        val zeroTier = Mockito.mock(ZeroTierConnector::class.java)
        onZeroTierReady(zeroTier)
        val tailscale = Mockito.mock(TailscaleConnector::class.java)
        val mesh = MeshTransportManager(zeroTier, tailscale)
        val ssh = SshTunnelManager(context, Mockito.mock(SshSecretStore::class.java))
        val callbacksBefore = shadowConnectivity.networkCallbacks.toSet()
        val manager = ConnectionManager(context, clientFactory, hosts, mesh, ssh, sessions)
        val managerCallbacks = shadowConnectivity.networkCallbacks - callbacksBefore
        onManagerCallbacks(managerCallbacks)
        val harness = MockHarness()
        val probes = AtomicInteger()
        harness.sessionHistory("settings/describe") {
            onProbe(probes.incrementAndGet())
            JsonNull
        }
        val port = harness.start()
        onHarnessStarted(harness, port)
        relayAttempt?.let { attempt ->
            val matchConfig = HostConfig("mock", "mock", "127.0.0.1", port, meshTransport = meshTransport)
            Mockito.doAnswer { attempt(port) }.`when`(zeroTier)
                .start(Mockito.any(HostConfig::class.java) ?: matchConfig)
            Mockito.doAnswer { attempt(port) }.`when`(zeroTier)
                .renewRelay(Mockito.any(HostConfig::class.java) ?: matchConfig)
        }
        val published = Channel<HostGeneration>(Channel.UNLIMITED)
        val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val collector = collectorScope.launch(start = CoroutineStart.UNDISPATCHED) {
            manager.connectedGenerations.collect { published.send(it) }
        }
        try {
            manager.recoverForForeground()
            manager.connect(HostConfig(
                "mock", "mock", "127.0.0.1", port, meshTransport = meshTransport,
                lastProtocol = HarnessProtocol.PARENT_CATALOG,
            )) { }
            await { manager.state.value.phase == ConnectionPhase.CONNECTED && manager.generation != null }
            val original = requireNotNull(manager.generation)
            assertSame(original, withTimeout(10_000) { published.receive() })
            // Do not background until retention is enabled and the initial connection is persisted.
            await { shadowOf(context).getNextStartedService() != null }
            withTimeout(10_000) { while (hosts.activeConnectionId() != "mock") delay(20) }
            block(manager, harness, published, probes, original)
        } finally {
            onBeforeClose()
            collector.cancel()
            collectorScope.cancel()
            published.close()
            manager.disconnect()
            managerCallbacks.forEach { connectivity.unregisterNetworkCallback(it) }
            harness.stop()
            dataScope.cancel()
            http.dispatcher.executorService.shutdownNow()
            http.connectionPool.evictAll()
        }
    }

    private suspend fun await(condition: () -> Boolean) {
        withTimeout(10_000) { while (!condition()) delay(20) }
    }
}
