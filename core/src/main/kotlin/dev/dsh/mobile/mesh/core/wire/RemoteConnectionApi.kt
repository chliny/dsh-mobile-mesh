package dev.dsh.mobile.mesh.core.wire

import dev.dsh.mobile.mesh.core.wire.dto.DeviceList
import dev.dsh.mobile.mesh.core.wire.dto.DeviceLogoutResult
import dev.dsh.mobile.mesh.core.wire.dto.DeviceBrowserDetailsReport
import dev.dsh.mobile.mesh.core.wire.dto.PairingRequestsValue
import dev.dsh.mobile.mesh.core.wire.dto.RemoteConnectionStatus
import dev.dsh.mobile.mesh.core.wire.dto.RemoteLoginTicket
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Owner-authenticated Remote connection and device directory calls.
 *
 * These methods exist only when the Host composes the corresponding plugin. A missing route is an
 * HTTP 404 surfaced as `capability-unavailable`; callers hide the feature instead of treating it
 * as an authentication or connection failure.
 */

/** Read deployment prerequisites and, when [id] is non-null, the state of one invitation. */
suspend fun DshApiClient.remoteConnectionStatus(id: String?): RpcResult<RemoteConnectionStatus> =
    call(
        "remoteConnection/status",
        buildJsonObject { put("id", id?.let(::JsonPrimitive) ?: JsonNull) },
        RemoteConnectionStatus.serializer(),
    )

/** Read the advertised access address carrying the process launch token. Never persist or log it. */
suspend fun DshApiClient.remoteConnectionLoginUrl(): RpcResult<String> =
    call("remoteConnection/loginUrl", JsonObject(emptyMap()), String.serializer())

/** Create or replace the one outstanding one-use browser login invitation. */
suspend fun DshApiClient.remoteConnectionCreate(): RpcResult<RemoteLoginTicket> =
    call("remoteConnection/create", JsonObject(emptyMap()), RemoteLoginTicket.serializer())

/** Cancel an unused invitation by its non-secret identifier. */
suspend fun DshApiClient.remoteConnectionCancel(id: String): RpcResult<String> =
    call(
        "remoteConnection/cancel",
        buildJsonObject { put("id", JsonPrimitive(id)) },
        String.serializer(),
    )

/** Read pending pairing requests with their display codes and source addresses. */
suspend fun DshApiClient.remoteConnectionPairingRequests(): RpcResult<PairingRequestsValue> =
    call("remoteConnection/pairingRequests", JsonObject(emptyMap()), PairingRequestsValue.serializer())

/** Approve or deny one pending pairing request; the Host retains the first decision. */
suspend fun DshApiClient.remoteConnectionDecidePairing(id: String, decision: String): RpcResult<String> =
    call(
        "remoteConnection/decidePairing",
        buildJsonObject {
            put("id", JsonPrimitive(id))
            put("decision", JsonPrimitive(decision))
        },
        String.serializer(),
    )

/** Read the Host device directory. */
suspend fun DshApiClient.deviceHubList(): RpcResult<DeviceList> =
    call("deviceHub/list", JsonObject(emptyMap()), DeviceList.serializer())

/** Ask participating credential issuers to revoke another device's credentials. */
suspend fun DshApiClient.deviceHubRequestLogout(deviceId: String): RpcResult<DeviceLogoutResult> =
    call(
        "deviceHub/requestLogout",
        buildJsonObject { put("deviceId", JsonPrimitive(deviceId)) },
        DeviceLogoutResult.serializer(),
    )

/** Add native-client display fields to the active login while its presence stream is open. */
suspend fun DshApiClient.deviceHubReportBrowserDetails(
    details: DeviceBrowserDetailsReport,
): RpcResult<JsonElement> =
    call(
        "deviceHub/reportBrowserDetails",
        buildJsonObject { put("details", encodeToJsonElement(DeviceBrowserDetailsReport.serializer(), details)) },
        JsonElement.serializer(),
    )
