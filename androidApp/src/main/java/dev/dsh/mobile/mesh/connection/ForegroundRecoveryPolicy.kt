package dev.dsh.mobile.mesh.connection

import dev.dsh.mobile.mesh.core.wire.ConnectionState
import dev.dsh.mobile.mesh.core.wire.TransportFailure
import dev.dsh.mobile.mesh.core.wire.TransportFailures

/** Immutable foreground-resume facts used to choose the cheapest safe recovery action. */
internal data class ForegroundRecoveryFacts(
    val phase: ConnectionPhase,
    val hasActiveHost: Boolean,
    val recoveryInFlight: Boolean,
    val backgroundDurationMs: Long,
    val networkChanged: Boolean,
    val foregroundCheckPending: Boolean = false,
)

internal enum class ForegroundRecoveryAction {
    NONE,
    VERIFY,
    RECOVER,
}

internal fun shouldHandleLifecycleTransition(isForeground: Boolean, targetForeground: Boolean): Boolean =
    isForeground != targetForeground

internal fun shouldRecoverTerminatedSshRelay(
    appInForeground: Boolean,
    retainInBackground: Boolean,
): Boolean = appInForeground || retainInBackground

internal fun shouldRenewCarrierAfterGenerationFailure(
    hasActiveHost: Boolean,
    appInForeground: Boolean,
    retainInBackground: Boolean,
    recoveryInFlight: Boolean,
): Boolean = hasActiveHost && (appInForeground || retainInBackground) && !recoveryInFlight

internal fun foregroundRecoveryAction(facts: ForegroundRecoveryFacts): ForegroundRecoveryAction = when {
    !facts.hasActiveHost || facts.recoveryInFlight || facts.foregroundCheckPending -> ForegroundRecoveryAction.NONE
    facts.networkChanged -> ForegroundRecoveryAction.RECOVER
    facts.phase != ConnectionPhase.CONNECTED -> ForegroundRecoveryAction.RECOVER
    facts.backgroundDurationMs < FOREGROUND_VERIFY_AFTER_MS -> ForegroundRecoveryAction.NONE
    else -> ForegroundRecoveryAction.VERIFY
}

internal fun shouldClearConnectedRecoveryPresentation(
    phase: ConnectionPhase,
    recoveryInFlight: Boolean,
    networkChanged: Boolean,
): Boolean = phase == ConnectionPhase.CONNECTED && !recoveryInFlight && !networkChanged

internal fun shouldVerifyRearmedGeneration(
    needsProbe: Boolean,
    appInForeground: Boolean,
    recoveryInFlight: Boolean,
): Boolean = needsProbe && appInForeground && !recoveryInFlight

/** Loop readiness cannot overrule a still-pending end-to-end foreground verification. */
internal fun publishedLoopPhase(
    state: ConnectionState,
    hasConnected: Boolean,
    probePending: Boolean,
): ConnectionPhase = when {
    state == ConnectionState.CONNECTED && probePending -> ConnectionPhase.RECONNECTING
    state == ConnectionState.CONNECTED -> ConnectionPhase.CONNECTED
    hasConnected -> ConnectionPhase.RECONNECTING
    else -> ConnectionPhase.CONNECTING
}

internal fun shouldProbePublishedGeneration(
    hasConnected: Boolean,
    recoveryOverlayVisible: Boolean,
    generationAlreadyNeedsProbe: Boolean,
): Boolean {
    // A newly opened generation has already passed the mux/$events readiness handshake. Do not
    // immediately probe it again merely because the previous generation was reconnecting: on a
    // mobile ZeroTier path that second request can race relay publication and create a false carrier
    // failure loop. Only a generation explicitly re-armed across a background/resume boundary needs
    // the extra liveness probe.
    return hasConnected && generationAlreadyNeedsProbe
}

internal fun shouldPublishConnectedGeneration(
    generationReady: Boolean,
    lifecycleCurrent: Boolean,
): Boolean = generationReady && lifecycleCurrent

/** Verify a connected carrier before renewal regardless of background duration; network changes still recover immediately. */
internal const val FOREGROUND_VERIFY_AFTER_MS = 5_000L

/**
 * Time spent stopped since the last background hop.
 *
 * The base stays 0 until this process actually receives a background stop. Treating that unset
 * value as a timestamp turns the first foreground transition after launch into an epoch-sized
 * "resume", which makes the stale-operation and long-background policies act on a stay that never
 * happened.
 */
internal fun backgroundDurationMs(backgroundedAtMs: Long, nowMs: Long): Long =
    if (backgroundedAtMs == 0L) 0L else (nowMs - backgroundedAtMs).coerceAtLeast(0L)

/**
 * Replace a possibly Doze-stalled connection operation on a long (>=5s) background resume.
 *
 * Risk/diagnostics: replacement cancels the old job and relies on [ConnectionManager.replaceOperation]
 * to join its teardown before the successor dials. Duplicate onStart/onResume recovery requests can
 * still cause a second serialized replacement; if cancellation or native transport teardown stalls,
 * recovery can remain delayed. Watch ConnectionManager's foreground-resume and operation logs.
 *
 * Validation (2026-10-08): policy unit test and release build passed; on test device, a ~8s background
 * hop reconnected in <1s with no crash observed. This was one manual run, not a stress/network-loss test.
 */
internal fun shouldRestartStaleForegroundOperation(
    backgroundDurationMs: Long,
    operationInFlight: Boolean,
    operationAgeMs: Long,
): Boolean = operationInFlight &&
    backgroundDurationMs >= FOREGROUND_VERIFY_AFTER_MS &&
    operationAgeMs >= FOREGROUND_VERIFY_AFTER_MS
internal const val FOREGROUND_RECOVERY_RETRY_DELAY_MS = 500L
/** Backoff caps: the foreground user is watching a blocking overlay, so retries stay tighter. */
internal const val FOREGROUND_RECOVERY_MAX_RETRY_DELAY_MS = 15_000L
internal const val FOREGROUND_RECOVERY_FOREGROUND_MAX_RETRY_DELAY_MS = 8_000L
internal const val FOREGROUND_NETWORK_RECHECK_INTERVAL_MS = 500L
internal const val BACKGROUND_NETWORK_RECHECK_INTERVAL_MS = 1_000L

internal fun networkRecoveryRecheckDelayMs(appInForeground: Boolean): Long =
    if (appInForeground) FOREGROUND_NETWORK_RECHECK_INTERVAL_MS else BACKGROUND_NETWORK_RECHECK_INTERVAL_MS

internal fun shouldReArmOnReplacementNetwork(
    connected: Boolean,
    networkChanged: Boolean,
    hasDesiredHost: Boolean,
    operationInFlight: Boolean = false,
    operationTargetsReplacementNetwork: Boolean = false,
): Boolean = !connected && networkChanged && hasDesiredHost &&
    !(operationInFlight && operationTargetsReplacementNetwork)

/**
 * Consecutive recovery failures back off progressively: 0.5s, 1s, 2s, 4s, 8s, then a cap.
 *
 * A long outage (unreachable mesh target, host offline) must not be hammered every 500ms, but it
 * also must not stall a single attempt for a long timeout: each attempt stays short and the gap
 * between attempts grows, so a healed path is picked up within one backoff step.
 *
 * The cap is lower while the app is foreground: the user is watching a blocking recovery overlay,
 * so spending ten extra seconds between attempts is worse than a few more short attempts. In the
 * background the wider 15s cap saves radio/wakeup churn without any visible latency.
 */
internal fun recoveryRetryDelayMs(attempt: Int, appInForeground: Boolean): Long {
    if (attempt <= 0) return FOREGROUND_RECOVERY_RETRY_DELAY_MS
    val doublings = attempt.coerceAtMost(5)
    val cap = if (appInForeground) {
        FOREGROUND_RECOVERY_FOREGROUND_MAX_RETRY_DELAY_MS
    } else {
        FOREGROUND_RECOVERY_MAX_RETRY_DELAY_MS
    }
    return (FOREGROUND_RECOVERY_RETRY_DELAY_MS shl doublings).coerceAtMost(cap)
}

internal fun shouldStartForegroundRecovery(
    action: ForegroundRecoveryAction,
    recoveryInFlight: Boolean,
): Boolean = action == ForegroundRecoveryAction.RECOVER && !recoveryInFlight

/** Doze can coalesce the callback that made a foreground network gate pending. */
internal fun shouldScheduleForegroundNetworkRecheck(
    appInForeground: Boolean,
    networkRecoveryPending: Boolean,
    retainInBackground: Boolean = false,
): Boolean = (appInForeground || retainInBackground) && networkRecoveryPending

/** Retained connections must react to restored networking even when the Activity stays stopped. */
internal fun shouldRecoverOnNetworkEvent(
    appInForeground: Boolean,
    retainInBackground: Boolean,
    hasActiveHost: Boolean,
): Boolean = hasActiveHost && (appInForeground || retainInBackground)

/** A scheduled retry must claim the pending handover gate, not leave it for a second renewal. */
internal fun shouldUsePendingNetworkRecoveryOnRetry(networkRecoveryPending: Boolean): Boolean = networkRecoveryPending

/** Retain the foreground retry intent if either the retry or handover survived background entry. */
internal fun shouldPreserveForegroundRecoveryRetry(
    retryPending: Boolean,
    networkHandoverPending: Boolean,
    hasConnected: Boolean,
): Boolean = hasConnected && (retryPending || networkHandoverPending)

/** A successful carrier renewal must not erase a separately pending network handover. */
internal fun shouldCarryNetworkHandoverAfterCarrierRecovery(
    reconnect: Boolean,
    hasClaimedHandover: Boolean,
    networkRecoveryPending: Boolean,
    transportSucceeded: Boolean,
): Boolean = reconnect && !hasClaimedHandover && networkRecoveryPending && transportSucceeded

/** Keep a failed recovery's retry armed until a replacement operation actually claims the slot. */
internal fun shouldDeferRecoveryRetryUntilOperationReleased(operationInFlight: Boolean): Boolean = operationInFlight

/** A cancelled predecessor must not acknowledge its successor's handover or retry flags. */
internal fun mayCompleteRecoveryOperation(completedJob: Any, currentJob: Any?): Boolean = completedJob === currentJob

/** Do not spend the bounded HTTP probe timeout on a known network handover or missing route. */
internal fun shouldRecoverBeforeForegroundProbe(
    handoverPending: Boolean,
    activeNetworkInternetCapable: Boolean,
    recoveryInFlight: Boolean,
): Boolean = !recoveryInFlight && (handoverPending || !activeNetworkInternetCapable)

/** Carrier failures that heal on their own; never a reason to keep a first connection down. */
private val TRANSIENT_CONNECTION_FAILURES = setOf(
    TransportFailure.TIMEOUT,
    TransportFailure.DNS,
    TransportFailure.UNREACHABLE,
    TransportFailure.PEER_CLOSED,
)

/** True when [failure] is a transient carrier problem rather than a terminal configuration error. */
internal fun isTransientConnectionFailure(failure: Throwable): Boolean =
    failure !is ConnectionSignInAbortedException && (
        failure is MeshNotReady ||
            failure is ConnectionOperationTimeoutException ||
            TransportFailures.classify(failure) in TRANSIENT_CONNECTION_FAILURES
        )

/**
 * Retry a failed operation. Transient carrier failures are retried even before the first successful
 * connection: a cold ZeroTier node, a network handover or a connect deadline is not a terminal
 * manual-connect error, and dropping the first attempt left the user with nothing until they
 * tapped Connect again.
 */
internal fun shouldRetryConnectionOperation(
    reconnect: Boolean,
    hasConnected: Boolean,
    lifecycleMayRun: Boolean,
    failure: Throwable,
): Boolean = lifecycleMayRun && failure !is ConnectionSignInAbortedException &&
    (reconnect || hasConnected || isTransientConnectionFailure(failure))

internal fun shouldRetryRecoveryAfterForegroundResume(
    recoveryFailed: Boolean,
    hasActiveHost: Boolean,
    lifecycleCanRun: Boolean,
    phase: ConnectionPhase? = null,
): Boolean = recoveryFailed && hasActiveHost && lifecycleCanRun && phase != ConnectionPhase.CONNECTED

internal fun shouldDeferCarrierRecovery(
    operationInFlight: Boolean,
    recoveryInFlight: Boolean,
): Boolean = operationInFlight || recoveryInFlight

/** Presentation state must not block a new recovery unless a probe/operation is actually running. */
internal fun effectiveForegroundCheckPending(
    presentationPending: Boolean,
    recoveryInFlight: Boolean,
): Boolean = presentationPending && recoveryInFlight

/** Keep the recovery fence visible when backgrounding during a retained reconnect. */
internal fun shouldPreserveRecoveryPresentationOnBackground(
    keepConnectedInBackground: Boolean,
    phase: ConnectionPhase,
    operationInFlight: Boolean,
    retryScheduled: Boolean,
): Boolean = keepConnectedInBackground &&
    phase != ConnectionPhase.CONNECTED &&
    (operationInFlight || retryScheduled)

/** Retained connected carriers must be probed once after every background hop. */
internal fun shouldRearmPublishedGenerationAfterBackground(
    keepConnectedInBackground: Boolean,
    hasConnected: Boolean,
): Boolean = keepConnectedInBackground && hasConnected

/** A replacement loop's initial reconnect event is not another carrier failure. */
internal fun shouldIgnoreReplacementLoopReconnect(
    phase: ConnectionPhase,
    transportRecoveryInFlight: Boolean,
): Boolean = phase == ConnectionPhase.RECONNECTING && transportRecoveryInFlight

/** A never-connected startup must not masquerade as a retained reconnect on foreground. */
internal fun foregroundRestartPhase(hasConnected: Boolean): ConnectionPhase =
    if (hasConnected) ConnectionPhase.RECONNECTING else ConnectionPhase.CONNECTING

/** A failed probe during a rebuild must leave a retry request for the operation boundary. */
internal fun shouldArmRecoveryAfterProbeFailure(
    appInForeground: Boolean,
    operationInFlight: Boolean,
): Boolean = appInForeground && operationInFlight
