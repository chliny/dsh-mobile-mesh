package dev.dsh.mobile.mesh.ui.screens.settings

import dev.dsh.mobile.mesh.core.wire.dto.DeviceInfo
import dev.dsh.mobile.mesh.core.wire.dto.DeviceLogoutResult
import dev.dsh.mobile.mesh.core.wire.dto.DevicePresenceState
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** State of the Remote connection settings panel invitation. */
internal enum class RemoteConnectionPhase {
    Loading,
    Ready,
    Creating,
    Pending,
    Cancelling,
    Used,
    Expired,
    Cancelled,
    Replaced,
    Error,
}

/** Failure owned by the Remote connection panel. */
internal enum class RemoteConnectionError {
    LoadFailed,
    CreateFailed,
    CancelFailed,
    StatusFailed,
}

/** Presence projection for one device directory row. */
internal enum class RemoteDevicePresence { Live, Pairing, WaitingForConnection, Disconnected, Unknown }

/** Decision/outcome of one pairing request. */
internal enum class RemotePairingNotice { Approved, Denied, Unavailable, Failed }

/** Completed outcome for one device sign-out request. */
internal enum class RemoteLogoutOutcome {
    Completed,
    Partial,
    Failed,
    Unknown,
    NotFound,
    InProgress,
    NoKnownIssuer,
    Unsupported,
    CurrentDevice,
    DeviceRequired,
}

internal fun remotePollDelay(delayMs: Long, fallbackMs: Long = 1_000L): Long =
    delayMs.takeIf { it >= 100L } ?: fallbackMs

/** Status read with no retained invitation always leaves the panel ready. */
internal fun remoteConnectionPhaseAfterStatus(requestedTicket: Boolean, ticketState: String): RemoteConnectionPhase {
    if (!requestedTicket) return RemoteConnectionPhase.Ready
    return when (ticketState) {
        "pending" -> RemoteConnectionPhase.Pending
        "used" -> RemoteConnectionPhase.Used
        "expired" -> RemoteConnectionPhase.Expired
        "cancelled" -> RemoteConnectionPhase.Cancelled
        // `none` means no invitation is outstanding, and an unknown state cannot be shown as
        // pending; both settle the retained credential as replaced.
        else -> RemoteConnectionPhase.Replaced
    }
}

internal fun remoteConnectionPhaseAfterCancel(state: String): RemoteConnectionPhase = when (state) {
    "pending" -> RemoteConnectionPhase.Pending
    "used" -> RemoteConnectionPhase.Used
    "expired" -> RemoteConnectionPhase.Expired
    "cancelled" -> RemoteConnectionPhase.Cancelled
    else -> RemoteConnectionPhase.Replaced
}

internal fun remoteDevicePresence(states: List<DevicePresenceState>): RemoteDevicePresence {
    val first = states.firstOrNull()
    if (states.size == 1 && first?.source == "dsh/admission") {
        return when (first.status) {
            "pending" -> RemoteDevicePresence.Pairing
            "preparing" -> RemoteDevicePresence.WaitingForConnection
            else -> RemoteDevicePresence.Unknown
        }
    }
    if (states.any { it.source == "dsh/gateway" && it.status == "live" }) {
        return RemoteDevicePresence.Live
    }
    if (states.isNotEmpty() && states.all { it.source == "dsh/gateway" && it.status == "disconnected" }) {
        return RemoteDevicePresence.Disconnected
    }
    return RemoteDevicePresence.Unknown
}

/** Known current device first, then by most recent sign-in; rows without a login time go last. */
internal fun sortedRemoteDevices(devices: List<DeviceInfo>, currentDeviceId: String?): List<DeviceInfo> =
    devices.sortedWith(
        compareByDescending<DeviceInfo> { it.id == currentDeviceId }
            .thenByDescending { it.lastLoginAt ?: Long.MIN_VALUE },
    )

internal fun remotePairingNoticeForDecision(result: String): RemotePairingNotice = when (result) {
    "approved" -> RemotePairingNotice.Approved
    "denied" -> RemotePairingNotice.Denied
    "unavailable" -> RemotePairingNotice.Unavailable
    else -> RemotePairingNotice.Failed
}

internal fun remoteLogoutOutcome(result: DeviceLogoutResult): RemoteLogoutOutcome = when (result.status) {
    "completed" -> RemoteLogoutOutcome.Completed
    "rejected" -> when (result.reason) {
        "not-found" -> RemoteLogoutOutcome.NotFound
        "in-progress" -> RemoteLogoutOutcome.InProgress
        "no-known-issuer" -> RemoteLogoutOutcome.NoKnownIssuer
        "unsupported" -> RemoteLogoutOutcome.Unsupported
        else -> RemoteLogoutOutcome.Unknown
    }
    "failed" -> if (result.issuers.any { it.state == "partial" || it.state == "revoked" }) {
        RemoteLogoutOutcome.Partial
    } else {
        RemoteLogoutOutcome.Failed
    }
    else -> RemoteLogoutOutcome.Unknown
}

internal fun remoteLogoutOutcomeForError(code: String): RemoteLogoutOutcome = when (code) {
    "device-hub/current-device" -> RemoteLogoutOutcome.CurrentDevice
    "device-hub/device-required" -> RemoteLogoutOutcome.DeviceRequired
    else -> RemoteLogoutOutcome.Unknown
}

/** Retry timing for the device directory while the Host replaces Device Hub. */
internal fun deviceHubRetryDelay(code: String, details: JsonElement?, lastIntervalMs: Long): Long? = when (code) {
    "device-hub/disposed" -> {
        val retryAfter = ((details as? JsonObject)?.get("retryAfterMs") as? JsonPrimitive)?.longOrNull
        retryAfter?.takeIf { it in 100L..Int.MAX_VALUE.toLong() } ?: 2_000L
    }
    "gateway/definition-unavailable",
    "gateway/invocation-unavailable",
    "gateway/service-unavailable",
    -> lastIntervalMs
    else -> null
}
