package dev.dsh.mobile.mesh.ui.screens.settings

import dev.dsh.mobile.mesh.core.wire.dto.DeviceInfo
import dev.dsh.mobile.mesh.core.wire.dto.DeviceLogoutIssuer
import dev.dsh.mobile.mesh.core.wire.dto.DeviceLogoutResult
import dev.dsh.mobile.mesh.core.wire.dto.DevicePresenceState
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteConnectionPolicyTest {
    @Test
    fun `status settles the invitation phase from the host state`() {
        assertEquals(RemoteConnectionPhase.Ready, remoteConnectionPhaseAfterStatus(false, "pending"))
        assertEquals(RemoteConnectionPhase.Pending, remoteConnectionPhaseAfterStatus(true, "pending"))
        assertEquals(RemoteConnectionPhase.Used, remoteConnectionPhaseAfterStatus(true, "used"))
        assertEquals(RemoteConnectionPhase.Expired, remoteConnectionPhaseAfterStatus(true, "expired"))
        assertEquals(RemoteConnectionPhase.Cancelled, remoteConnectionPhaseAfterStatus(true, "cancelled"))
        assertEquals(RemoteConnectionPhase.Replaced, remoteConnectionPhaseAfterStatus(true, "none"))
        assertEquals(RemoteConnectionPhase.Replaced, remoteConnectionPhaseAfterStatus(true, "future-state"))
    }

    @Test
    fun `device presence follows admission and gateway observations`() {
        assertEquals(
            RemoteDevicePresence.Pairing,
            remoteDevicePresence(listOf(DevicePresenceState("dsh/admission", "pending"))),
        )
        assertEquals(
            RemoteDevicePresence.WaitingForConnection,
            remoteDevicePresence(listOf(DevicePresenceState("dsh/admission", "preparing"))),
        )
        assertEquals(
            RemoteDevicePresence.Live,
            remoteDevicePresence(listOf(
                DevicePresenceState("dsh/admission", "pending"),
                DevicePresenceState("dsh/gateway", "live"),
            )),
        )
        assertEquals(
            RemoteDevicePresence.Disconnected,
            remoteDevicePresence(listOf(DevicePresenceState("dsh/gateway", "disconnected"))),
        )
        assertEquals(RemoteDevicePresence.Unknown, remoteDevicePresence(emptyList()))
        assertEquals(
            RemoteDevicePresence.Unknown,
            remoteDevicePresence(listOf(DevicePresenceState("plugin/custom", "live"))),
        )
    }

    @Test
    fun `device list keeps the current device first then most recent sign-in`() {
        val devices = listOf(
            DeviceInfo(id = "old", lastLoginAt = 10L),
            DeviceInfo(id = "none"),
            DeviceInfo(id = "current"),
            DeviceInfo(id = "recent", lastLoginAt = 30L),
        )
        assertEquals(
            listOf("current", "recent", "old", "none"),
            sortedRemoteDevices(devices, "current").map { it.id },
        )
    }

    @Test
    fun `logout result maps rejected reasons and partial issuer outcomes`() {
        assertEquals(
            RemoteLogoutOutcome.NotFound,
            remoteLogoutOutcome(DeviceLogoutResult(status = "rejected", reason = "not-found")),
        )
        assertEquals(
            RemoteLogoutOutcome.Completed,
            remoteLogoutOutcome(DeviceLogoutResult(status = "completed")),
        )
        assertEquals(
            RemoteLogoutOutcome.Partial,
            remoteLogoutOutcome(DeviceLogoutResult(
                status = "failed",
                issuers = listOf(DeviceLogoutIssuer(issuer = "token", state = "revoked")),
            )),
        )
        assertEquals(
            RemoteLogoutOutcome.Failed,
            remoteLogoutOutcome(DeviceLogoutResult(
                status = "failed",
                issuers = listOf(DeviceLogoutIssuer(issuer = "token", state = "failed")),
            )),
        )
        assertEquals(RemoteLogoutOutcome.CurrentDevice, remoteLogoutOutcomeForError("device-hub/current-device"))
        assertEquals(RemoteLogoutOutcome.DeviceRequired, remoteLogoutOutcomeForError("device-hub/device-required"))
        assertEquals(RemoteLogoutOutcome.Unknown, remoteLogoutOutcomeForError("gateway/internal"))
    }

    @Test
    fun `device hub retry delay honors a bounded host interval`() {
        val details = buildJsonObject { put("retryAfterMs", JsonPrimitive(3_500)) }
        assertEquals(3_500L, deviceHubRetryDelay("device-hub/disposed", details, 2_000L))
        assertEquals(2_000L, deviceHubRetryDelay("device-hub/disposed", null, 2_000L))
        assertEquals(
            5_000L,
            deviceHubRetryDelay("gateway/service-unavailable", null, 5_000L),
        )
        assertNull(deviceHubRetryDelay("gateway/internal", null, 5_000L))
    }

    @Test
    fun `poll delay ignores an invalid host interval`() {
        assertEquals(1_000L, remotePollDelay(0, 1_000L))
        assertEquals(1_000L, remotePollDelay(99, 1_000L))
        assertEquals(2_500L, remotePollDelay(2_500L, 1_000L))
    }
}
