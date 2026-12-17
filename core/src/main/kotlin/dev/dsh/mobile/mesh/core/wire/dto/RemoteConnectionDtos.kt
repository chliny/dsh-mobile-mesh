package dev.dsh.mobile.mesh.core.wire.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * Remote-connection and device-directory wire types, ported from
 * `packages/client/remote-connection/src/types.ts` and `packages/host/device-hub/src/types.ts`.
 *
 * Both surfaces are optional Host plugins. An uncomposed route answers HTTP 404, which the client
 * reports as `capability-unavailable`; callers must treat that as "this Host has no such feature"
 * rather than a connection failure.
 */

/** Deployment prerequisites and invitation state returned by `remoteConnection/status`. */
@Serializable
data class RemoteConnectionStatus(
    /** Clean advertised application URL, never a credential link. */
    val url: String = "",
    /** `available`, `unreachable-host`, or `untrusted-host`. */
    val availability: String = "",
    /** Whether the owner may read a token-bearing login link for this address. */
    @SerialName("loginUrlAllowed") val loginUrlAllowed: Boolean = false,
    /** `none`, `pending`, `used`, `expired`, `cancelled`, or `replaced`. */
    val ticket: String = "none",
    val pollIntervalMs: Long = 1_000,
)

/** One short-lived one-use browser login invitation; carries the credential in its URL fragment. */
@Serializable
data class RemoteLoginTicket(
    /** Opaque identifier for status reads and cancellation; not itself a credential. */
    val id: String,
    /** Login page URL with the one-use credential in its fragment. Never persist or log. */
    val url: String,
    val lifetimeMs: Long,
)

/** Owner-visible pending pairing request; the code is displayed for human comparison. */
@Serializable
data class PendingPairingRequest(
    val id: String,
    val code: String = "",
    val authority: String = "",
    val sourceIp: String? = null,
    val expiresInMs: Long = 0,
)

/** Result of `remoteConnection/pairingRequests`. */
@Serializable
data class PairingRequestsValue(
    val requests: List<PendingPairingRequest> = emptyList(),
    val pollIntervalMs: Long = 2_000,
)

/** Browser name/version reported for a device directory row. */
@Serializable
data class DeviceBrowserInfo(
    val name: String = "",
    val version: String? = null,
)

/** Display fields a native or browser client reports for its own active login. */
@Serializable
data class DeviceBrowserDetailsReport(
    val platform: String? = null,
    val platformVersion: String? = null,
    val model: String? = null,
    val browser: DeviceBrowserInfo? = null,
    /** Only valid together with an iOS platform; the app never sends it. */
    @SerialName("desktopModeIPad") val desktopModeIPad: Boolean? = null,
)

/** One provider observation on a device row; sources and statuses are open strings. */
@Serializable
data class DevicePresenceState(
    val source: String = "",
    val status: String = "",
    val streamId: String? = null,
)

/** One row of the Host device directory. Unknown optional fields are ignored. */
@Serializable
data class DeviceInfo(
    val id: String,
    val kind: String = "unknown",
    val model: String? = null,
    val platform: String? = null,
    val platformVersion: String? = null,
    val browser: DeviceBrowserInfo? = null,
    val secure: Boolean = false,
    val lastLoginAt: Long? = null,
    val states: List<DevicePresenceState> = emptyList(),
    val attributes: JsonElement? = null,
)

/** Result of `deviceHub/list`; the caller must preserve the Host ordering when rendering. */
@Serializable
data class DeviceList(
    val hostId: String = "",
    val currentDeviceId: String? = null,
    val devices: List<DeviceInfo> = emptyList(),
    val pollIntervalMs: Long = 2_000,
)

/** One credential issuer's contribution to a device logout. */
@Serializable
data class DeviceLogoutIssuer(
    val issuer: String = "",
    /** `revoked`, `partial`, `failed`, or `unsupported`. */
    val state: String = "",
    val details: JsonElement? = null,
)

/**
 * Result of `deviceHub/requestLogout`.
 *
 * Either a processed status with per-issuer outcomes or a rejected request with a fixed reason.
 * The union is kept as strings so a newer Host reason still decodes.
 */
@Serializable
data class DeviceLogoutResult(
    val status: String,
    val deviceId: String? = null,
    val issuers: List<DeviceLogoutIssuer> = emptyList(),
    /** `not-found`, `in-progress`, `no-known-issuer`, or `unsupported` when rejected. */
    val reason: String? = null,
)
