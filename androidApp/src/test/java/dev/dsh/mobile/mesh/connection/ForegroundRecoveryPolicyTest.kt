package dev.dsh.mobile.mesh.connection

import dev.dsh.mobile.mesh.core.wire.ConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundRecoveryPolicyTest {
    @Test
    fun `transient DNS failure on resumed initial connection is retried`() {
        val dns = java.net.UnknownHostException("name lookup temporarily unavailable")
        assertTrue(shouldRetryConnectionOperation(false, false, true, dns))
        assertFalse(shouldRetryConnectionOperation(false, false, false, dns))
        assertTrue(shouldRetryConnectionOperation(true, true, true, java.io.IOException("relay down")))
        assertFalse(shouldRetryConnectionOperation(false, false, true, IllegalArgumentException("bad settings")))
        assertFalse(
            shouldRetryConnectionOperation(
                reconnect = false,
                hasConnected = true,
                lifecycleMayRun = true,
                failure = ConnectionSignInAbortedException("pairing denied"),
            ),
        )
    }

    @Test
    fun `obsolete operation completion cannot clear successor recovery state`() {
        val oldJob = Any()
        val newJob = Any()
        assertFalse(mayCompleteRecoveryOperation(oldJob, newJob))
        assertFalse(mayCompleteRecoveryOperation(oldJob, null))
        assertTrue(mayCompleteRecoveryOperation(newJob, newJob))
    }

    @Test
    fun `loop connected callback cannot publish through pending foreground probe`() {
        assertEquals(ConnectionPhase.RECONNECTING, publishedLoopPhase(ConnectionState.CONNECTED, hasConnected = true, probePending = true))
        assertEquals(ConnectionPhase.CONNECTED, publishedLoopPhase(ConnectionState.CONNECTED, hasConnected = true, probePending = false))
        assertEquals(ConnectionPhase.CONNECTING, publishedLoopPhase(ConnectionState.RECONNECTING, hasConnected = false, probePending = false))
        assertEquals(ConnectionPhase.RECONNECTING, publishedLoopPhase(ConnectionState.RECONNECTING, hasConnected = true, probePending = false))
    }

    @Test
    fun `connected generation publishes only after live generation and lifecycle checks`() {
        assertTrue(shouldPublishConnectedGeneration(true, true))
        assertFalse(shouldPublishConnectedGeneration(false, true))
        assertFalse(shouldPublishConnectedGeneration(true, false))
    }

    @Test
    fun `brief healthy task switch skips the foreground probe`() {
        assertEquals(ForegroundRecoveryAction.NONE, action(ConnectionPhase.CONNECTED, 0))
        assertEquals(ForegroundRecoveryAction.NONE, action(ConnectionPhase.CONNECTED, 4_999))
    }

    @Test
    fun `long background replaces only genuinely stale in flight operations`() {
        assertFalse(shouldRestartStaleForegroundOperation(
            4_999, operationInFlight = true, operationAgeMs = 10_000,
        ))
        assertFalse(shouldRestartStaleForegroundOperation(
            60_000, operationInFlight = true, operationAgeMs = 1,
        )) // onStart replacement must survive the immediately following onResume callback
        assertTrue(shouldRestartStaleForegroundOperation(
            60_000, operationInFlight = true, operationAgeMs = 5_000,
        ))
        assertFalse(shouldRestartStaleForegroundOperation(
            60_000, operationInFlight = false, operationAgeMs = 60_000,
        ))
    }

    @Test
    fun `longer healthy background stay verifies without teardown`() {
        assertEquals(ForegroundRecoveryAction.VERIFY, action(ConnectionPhase.CONNECTED, 5_000))
        assertEquals(ForegroundRecoveryAction.VERIFY, action(ConnectionPhase.CONNECTED, 15_000))
    }

    @Test
    fun `long retained background verifies an established carrier before renewal`() {
        assertEquals(ForegroundRecoveryAction.VERIFY, action(ConnectionPhase.CONNECTED, 30_000))
        assertEquals(ForegroundRecoveryAction.VERIFY, action(ConnectionPhase.CONNECTED, 120_000))
    }

    @Test
    fun `network handover or non-connected state recovers immediately`() {
        assertEquals(ForegroundRecoveryAction.RECOVER, action(ConnectionPhase.CONNECTED, 10, networkChanged = true))
        assertEquals(ForegroundRecoveryAction.RECOVER, action(ConnectionPhase.RECONNECTING, 10))
    }

    @Test
    fun `duplicate resume is coalesced while probe or recovery runs`() {
        assertEquals(ForegroundRecoveryAction.NONE, action(ConnectionPhase.CONNECTED, 5_000, inFlight = true))
    }

    @Test
    fun `stale presentation can be cleared when no recovery remains`() {
        assertFalse(effectiveForegroundCheckPending(presentationPending = true, recoveryInFlight = false))
    }

    @Test
    fun `pending foreground check does not start a second recovery`() {
        assertEquals(ForegroundRecoveryAction.NONE, foregroundRecoveryAction(ForegroundRecoveryFacts(ConnectionPhase.RECONNECTING, true, false, 5_000, true, true)))
    }

    @Test
    fun `stale pending latch can be cleared for a healthy connected carrier`() {
        assertTrue(shouldClearConnectedRecoveryPresentation(ConnectionPhase.CONNECTED, false, false))
        assertFalse(shouldClearConnectedRecoveryPresentation(ConnectionPhase.RECONNECTING, false, false))
        assertFalse(shouldClearConnectedRecoveryPresentation(ConnectionPhase.CONNECTED, true, false))
        assertFalse(shouldClearConnectedRecoveryPresentation(ConnectionPhase.CONNECTED, false, true))
    }

    @Test
    fun `rearmed probe waits for active recovery before verifying generation`() {
        assertFalse(shouldVerifyRearmedGeneration(true, true, true))
        assertTrue(shouldVerifyRearmedGeneration(true, true, false))
        assertFalse(shouldVerifyRearmedGeneration(true, false, false))
        assertFalse(shouldVerifyRearmedGeneration(false, true, false))
    }

    @Test
    fun `known offline handover recovers before waiting on foreground probe`() {
        assertTrue(shouldRecoverBeforeForegroundProbe(
            handoverPending = true, activeNetworkInternetCapable = false, recoveryInFlight = false,
        ))
        assertTrue(shouldRecoverBeforeForegroundProbe(
            handoverPending = false, activeNetworkInternetCapable = false, recoveryInFlight = false,
        ))
        assertFalse(shouldRecoverBeforeForegroundProbe(
            handoverPending = false, activeNetworkInternetCapable = true, recoveryInFlight = false,
        ))
        assertFalse(shouldRecoverBeforeForegroundProbe(
            handoverPending = true, activeNetworkInternetCapable = false, recoveryInFlight = true,
        ))
    }

    @Test
    fun `retry tick retains retry intent while failed operation cleanup owns slot`() {
        assertTrue(shouldDeferRecoveryRetryUntilOperationReleased(operationInFlight = true))
        assertFalse(shouldDeferRecoveryRetryUntilOperationReleased(operationInFlight = false))
    }

    @Test
    fun `foreground resume retries retained recovery immediately after failed attempt`() {
        assertTrue(shouldRetryRecoveryAfterForegroundResume(recoveryFailed = true, hasActiveHost = true, lifecycleCanRun = true))
        assertFalse(shouldRetryRecoveryAfterForegroundResume(recoveryFailed = false, hasActiveHost = true, lifecycleCanRun = true))
        assertFalse(shouldRetryRecoveryAfterForegroundResume(recoveryFailed = true, hasActiveHost = false, lifecycleCanRun = true))
        assertFalse(shouldRetryRecoveryAfterForegroundResume(recoveryFailed = true, hasActiveHost = true, lifecycleCanRun = false))
        assertFalse(shouldRetryRecoveryAfterForegroundResume(
            recoveryFailed = true, hasActiveHost = true, lifecycleCanRun = true, phase = ConnectionPhase.CONNECTED,
        ))
        assertTrue(shouldRetryRecoveryAfterForegroundResume(
            recoveryFailed = true, hasActiveHost = true, lifecycleCanRun = true, phase = ConnectionPhase.RECONNECTING,
        ))
    }

    @Test
    fun `pending handover alone preserves foreground retry across background stop`() {
        assertTrue(shouldPreserveForegroundRecoveryRetry(retryPending = false, networkHandoverPending = true, hasConnected = true))
        assertTrue(shouldPreserveForegroundRecoveryRetry(retryPending = true, networkHandoverPending = false, hasConnected = true))
        assertFalse(shouldPreserveForegroundRecoveryRetry(retryPending = false, networkHandoverPending = true, hasConnected = false))
    }

    @Test
    fun `successful foreground carrier renewal carries an unclaimed network handover`() {
        assertTrue(shouldCarryNetworkHandoverAfterCarrierRecovery(
            reconnect = true,
            hasClaimedHandover = false,
            networkRecoveryPending = true,
            transportSucceeded = true,
        ))
        assertFalse(shouldCarryNetworkHandoverAfterCarrierRecovery(
            reconnect = true,
            hasClaimedHandover = true,
            networkRecoveryPending = true,
            transportSucceeded = true,
        ))
        assertFalse(shouldCarryNetworkHandoverAfterCarrierRecovery(
            reconnect = true,
            hasClaimedHandover = false,
            networkRecoveryPending = true,
            transportSucceeded = false,
        ))
    }

    @Test
    fun `foreground recovery carries pending network handover into transport renewal`() {
        assertTrue(shouldUsePendingNetworkRecoveryOnRetry(networkRecoveryPending = true))
        assertFalse(shouldUsePendingNetworkRecoveryOnRetry(networkRecoveryPending = false))
    }

    @Test
    fun `foreground resume rearms stranded reconnect after background cancelled retry`() {
        assertTrue(shouldStartForegroundRecovery(ForegroundRecoveryAction.RECOVER, false))
        assertFalse(shouldStartForegroundRecovery(ForegroundRecoveryAction.RECOVER, true))
        assertFalse(shouldStartForegroundRecovery(ForegroundRecoveryAction.VERIFY, false))
    }

    @Test
    fun `no active host does no recovery work`() {
        assertEquals(ForegroundRecoveryAction.NONE, foregroundRecoveryAction(ForegroundRecoveryFacts(ConnectionPhase.DISCONNECTED, false, false, 5_000, true)))
    }

    @Test
    fun `stale foreground presentation does not block recovery without in-flight work`() {
        assertFalse(effectiveForegroundCheckPending(presentationPending = true, recoveryInFlight = false))
        assertTrue(effectiveForegroundCheckPending(presentationPending = true, recoveryInFlight = true))
        assertFalse(effectiveForegroundCheckPending(presentationPending = false, recoveryInFlight = true))
    }

    @Test
    fun `forced interactive resume can rearm connected generation`() {
        assertTrue(shouldRearmPublishedGenerationAfterBackground(true, true))
    }

    @Test
    fun `new generation is not probed solely by recovery presentation`() {
        assertFalse(shouldProbePublishedGeneration(true, true, false))
        assertTrue(shouldProbePublishedGeneration(true, false, true))
    }

    @Test
    fun `retained connected carrier is probed after every background hop`() {
        assertTrue(shouldRearmPublishedGenerationAfterBackground(true, true))
        assertFalse(shouldRearmPublishedGenerationAfterBackground(true, false))
        assertFalse(shouldRearmPublishedGenerationAfterBackground(false, true))
    }

    @Test
    fun `retained reconnect keeps recovery presentation across a background hop`() {
        assertTrue(shouldPreserveRecoveryPresentationOnBackground(true, ConnectionPhase.RECONNECTING, true, false))
        assertTrue(shouldPreserveRecoveryPresentationOnBackground(true, ConnectionPhase.CONNECTING, true, false))
        assertTrue(shouldPreserveRecoveryPresentationOnBackground(true, ConnectionPhase.RECONNECTING, false, true))
        assertFalse(shouldPreserveRecoveryPresentationOnBackground(true, ConnectionPhase.CONNECTED, true, false))
        assertFalse(shouldPreserveRecoveryPresentationOnBackground(false, ConnectionPhase.RECONNECTING, true, false))
    }

    @Test
    fun `replacement loop opening does not trigger another carrier recovery`() {
        assertTrue(shouldIgnoreReplacementLoopReconnect(ConnectionPhase.RECONNECTING, true))
        assertFalse(shouldIgnoreReplacementLoopReconnect(ConnectionPhase.RECONNECTING, false))
        assertFalse(shouldIgnoreReplacementLoopReconnect(ConnectionPhase.CONNECTED, true))
    }

    @Test
    fun `foreground restart preserves reconnect only after an established generation`() {
        assertEquals(ConnectionPhase.RECONNECTING, foregroundRestartPhase(true))
        assertEquals(ConnectionPhase.CONNECTING, foregroundRestartPhase(false))
    }

    @Test
    fun `probe failure during an active operation is deferred to the operation boundary`() {
        assertTrue(shouldArmRecoveryAfterProbeFailure(appInForeground = true, operationInFlight = true))
        assertFalse(shouldArmRecoveryAfterProbeFailure(appInForeground = false, operationInFlight = true))
        assertFalse(shouldArmRecoveryAfterProbeFailure(appInForeground = true, operationInFlight = false))
    }

    @Test
    fun `pending foreground network gate gets its own Doze recheck`() {
        assertTrue(shouldScheduleForegroundNetworkRecheck(appInForeground = true, networkRecoveryPending = true))
        assertFalse(shouldScheduleForegroundNetworkRecheck(appInForeground = false, networkRecoveryPending = true))
        assertFalse(shouldScheduleForegroundNetworkRecheck(appInForeground = true, networkRecoveryPending = false))
    }

    @Test
    fun `retained background rechecks network and responds to restoration`() {
        // onLost may be the only callback delivered before the replacement network becomes ready.
        assertTrue(shouldScheduleForegroundNetworkRecheck(true, true))
        assertTrue(shouldScheduleForegroundNetworkRecheck(false, true, retainInBackground = true))
        assertTrue(shouldRecoverOnNetworkEvent(false, true, hasActiveHost = true))
        assertFalse(shouldRecoverOnNetworkEvent(false, false, hasActiveHost = true))
        assertFalse(shouldRecoverOnNetworkEvent(true, true, hasActiveHost = false))
        assertTrue(shouldUsePendingNetworkRecoveryOnRetry(true))
        assertFalse(shouldUsePendingNetworkRecoveryOnRetry(false))
    }


    @Test
    fun `network fallback rechecks faster in foreground than retained background`() {
        assertEquals(500L, networkRecoveryRecheckDelayMs(appInForeground = true))
        assertEquals(1_000L, networkRecoveryRecheckDelayMs(appInForeground = false))
    }

    @Test
    fun `replacement network rearms only when no operation is already targeting it`() {
        assertTrue(shouldReArmOnReplacementNetwork(false, true, true))
        assertFalse(shouldReArmOnReplacementNetwork(true, true, true))
        assertFalse(shouldReArmOnReplacementNetwork(false, false, true))
        assertFalse(shouldReArmOnReplacementNetwork(false, true, false))
        assertFalse(shouldReArmOnReplacementNetwork(
            false, true, true, operationInFlight = true, operationTargetsReplacementNetwork = true,
        ))
        assertTrue(shouldReArmOnReplacementNetwork(
            false, true, true, operationInFlight = true, operationTargetsReplacementNetwork = false,
        ))
    }

    @Test
    fun `generation failure renews retained carrier in foreground or service background`() {
        assertTrue(shouldRenewCarrierAfterGenerationFailure(true, true, false, false))
        assertTrue(shouldRenewCarrierAfterGenerationFailure(true, false, true, false))
        assertFalse(shouldRenewCarrierAfterGenerationFailure(true, false, false, false))
        assertFalse(shouldRenewCarrierAfterGenerationFailure(true, true, true, true))
    }

    @Test
    fun `SSH terminal event renews retained background carrier`() {
        assertTrue(shouldRecoverTerminatedSshRelay(true, false))
        assertTrue(shouldRecoverTerminatedSshRelay(false, true))
        assertFalse(shouldRecoverTerminatedSshRelay(false, false))
    }

    @Test
    fun `duplicate lifecycle callbacks are ignored`() {
        assertTrue(shouldHandleLifecycleTransition(false, true))
        assertTrue(shouldHandleLifecycleTransition(true, false))
        assertFalse(shouldHandleLifecycleTransition(true, true))
        assertFalse(shouldHandleLifecycleTransition(false, false))
    }

    @Test
    fun `first foreground transition of a process has no background stay`() {
        // The base is unset until the process is actually stopped; reading it as a timestamp made a
        // launch transition look like a multi-hour background hop and re-verified a fresh carrier.
        val now = 1_795_410_755_266L
        assertEquals(0L, backgroundDurationMs(backgroundedAtMs = 0L, nowMs = now))
        assertEquals(12_500L, backgroundDurationMs(backgroundedAtMs = now - 12_500L, nowMs = now))
        assertEquals("a clock that moved backwards is a zero stay", 0L, backgroundDurationMs(now + 1_000L, now))
    }

    private fun action(phase: ConnectionPhase, backgroundMs: Long, networkChanged: Boolean = false, inFlight: Boolean = false) =
        foregroundRecoveryAction(ForegroundRecoveryFacts(phase, true, inFlight, backgroundMs, networkChanged))
}
