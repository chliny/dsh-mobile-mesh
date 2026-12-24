package dev.dsh.mobile.mesh.core.wire

import dev.dsh.mobile.mesh.core.wire.dto.AgentPresetDocument
import dev.dsh.mobile.mesh.core.wire.dto.AgentPresetLabel
import dev.dsh.mobile.mesh.core.wire.dto.AgentPresetListValue
import dev.dsh.mobile.mesh.core.wire.dto.CommandDescriptor
import dev.dsh.mobile.mesh.core.wire.dto.CommandSubmitAttachment
import dev.dsh.mobile.mesh.core.wire.dto.EncodedImageAttachment
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionListing
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionSelection
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionState
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionWorkspace
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportPick
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportResult
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportSource
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsServerDraft
import dev.dsh.mobile.mesh.core.wire.dto.McpProbeResult
import dev.dsh.mobile.mesh.core.wire.dto.CredentialInfo
import dev.dsh.mobile.mesh.core.wire.dto.DirectoryListing
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResourcesCheckRequest
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResourcesCheckValue
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentUpdateRequest
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentValue
import dev.dsh.mobile.mesh.core.wire.dto.EncodedFileUploadRequest
import dev.dsh.mobile.mesh.core.wire.dto.FileUploadValue
import dev.dsh.mobile.mesh.core.forge.forgeReviewersJson
import dev.dsh.mobile.mesh.core.wire.dto.ForgeBaseBranches
import dev.dsh.mobile.mesh.core.wire.dto.ForgeBranches
import dev.dsh.mobile.mesh.core.wire.dto.ForgeChangeRequestDiff
import dev.dsh.mobile.mesh.core.wire.dto.ForgeChangeRequestSnapshot
import dev.dsh.mobile.mesh.core.wire.dto.ForgeCommitList
import dev.dsh.mobile.mesh.core.wire.dto.ForgeCommitRange
import dev.dsh.mobile.mesh.core.wire.dto.ForgeLocalCommits
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewData
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewResult
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewWriteResult
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewerCandidate
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewerRef
import dev.dsh.mobile.mesh.core.wire.dto.ForgeViewedFiles
import dev.dsh.mobile.mesh.core.wire.dto.ForgeLocalDiff
import dev.dsh.mobile.mesh.core.wire.dto.ForgeLocalScope
import dev.dsh.mobile.mesh.core.wire.dto.GoalRef
import dev.dsh.mobile.mesh.core.wire.dto.GoalView
import dev.dsh.mobile.mesh.core.wire.dto.HostCreateDirectoryValue
import dev.dsh.mobile.mesh.core.wire.dto.HostOpenPathValue
import dev.dsh.mobile.mesh.core.wire.dto.HostPickDirectoryValue
import dev.dsh.mobile.mesh.core.wire.dto.LlmConfigurableProvider
import dev.dsh.mobile.mesh.core.wire.dto.LlmDiscoveredModel
import dev.dsh.mobile.mesh.core.wire.dto.LlmModelDiscoveryRequest
import dev.dsh.mobile.mesh.core.wire.dto.LlmProviderInfo
import dev.dsh.mobile.mesh.core.wire.dto.ModelCatalog
import dev.dsh.mobile.mesh.core.wire.dto.ModsBandSnapshot
import dev.dsh.mobile.mesh.core.wire.dto.PluginInventoryEntry
import dev.dsh.mobile.mesh.core.wire.dto.PluginInventorySnapshot
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerBundleInfo
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerPluginInfo
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerChangeResult
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerInstallOptions
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerInstallCancellation
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerRegistries
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerSpecInspection
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerVersionList
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerUpdateResult
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerVersionExemptions
import dev.dsh.mobile.mesh.core.wire.dto.REMOTE_EVENT_RESULT_ENDPOINT
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventOutcome
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventResult
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleActionResult
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleCreateRequest
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleDeleteInactiveResult
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleDeliveryLimits
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleIdRequest
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleCatalogEntry
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleDeleteRequest
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleEditRequest
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleEditResult
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleDeleteResult
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleHistoryRequest
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleHistoryResult
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleUpdateRequest
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleUpdateResult
import dev.dsh.mobile.mesh.core.wire.dto.SessionAttachmentRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionAttachmentValue
import dev.dsh.mobile.mesh.core.wire.dto.JobKillRequest
import dev.dsh.mobile.mesh.core.wire.dto.JobKillValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionCancelRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionCancelValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionCreateRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionCreateValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionFollowRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionForkRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionForkValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionListRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionListValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionOpenWorkspacePathRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionPage
import dev.dsh.mobile.mesh.core.wire.dto.SessionPageRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionPromptRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionPromptValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionRenameRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionRenameValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionSearchRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionSearchValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionReferenceCandidate
import dev.dsh.mobile.mesh.core.wire.dto.SessionSelectModelRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionSelectModelValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionResumeQueueRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionResumeQueueValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionUpdateQueueRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionUpdateQueueValue
import dev.dsh.mobile.mesh.core.wire.dto.SettingsDescribeValue
import dev.dsh.mobile.mesh.core.wire.dto.CotTranslationSnapshot
import dev.dsh.mobile.mesh.core.wire.dto.WebProviderList
import dev.dsh.mobile.mesh.core.wire.dto.SettingsNamespaceView
import dev.dsh.mobile.mesh.core.wire.dto.SettingsPathOpView
import dev.dsh.mobile.mesh.core.wire.dto.SkillListRequest
import dev.dsh.mobile.mesh.core.wire.dto.SkillListValue
import dev.dsh.mobile.mesh.core.wire.dto.SubagentCatalog
import dev.dsh.mobile.mesh.core.wire.dto.SubagentInterruptValue
import dev.dsh.mobile.mesh.core.wire.dto.SubagentPromptRequest
import dev.dsh.mobile.mesh.core.wire.dto.SubagentSelectModelReceipt
import dev.dsh.mobile.mesh.core.wire.dto.SubagentSelectModelRequest
import dev.dsh.mobile.mesh.core.wire.dto.SubagentPromptValue
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionAnswer
import dev.dsh.mobile.mesh.core.wire.dto.TerminalCreateRequest
import dev.dsh.mobile.mesh.core.wire.dto.TerminalEnvironment
import dev.dsh.mobile.mesh.core.wire.dto.WebTerminalInfo
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceArchiveAllSessionsRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceArchiveAllSessionsValue
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceArchiveSessionRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceArchiveValue
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceUnarchiveSessionRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceDirectoryListing
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFileBytes
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFileText
import dev.dsh.mobile.mesh.core.wire.dto.ChangesSummary
import dev.dsh.mobile.mesh.core.wire.dto.ChangesDiffResponse
import dev.dsh.mobile.mesh.core.wire.dto.ChangesDiff
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceCreateRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceCreateValue
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceDeleteRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceDeleteValue
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceInsertBeforeRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceInsertSessionBeforeRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceOrderValue
import dev.dsh.mobile.mesh.core.wire.dto.WorkspacePinSessionRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceUnpinSessionRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspacePinValue
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceRenameRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceValue
import dev.dsh.mobile.mesh.core.wire.dto.WorktreeBases
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.serializer

/** Percent-encode one query-string value (session ids are opaque host-minted strings). */
private fun encodeQueryComponent(value: String): String =
    URLEncoder.encode(value, "UTF-8").replace("+", "%20")

/** The streaming file-upload route (`packages/client/file-upload/src/protocol.ts`). */
const val FILE_UPLOAD_PATH: String = "/api/session/uploadFileBinary"

/**
 * Typed client for the harness unary wire protocol (tested against DeepSeek Harness dsh-v0.1.6-alpha.2).
 *
 * Every call is one `POST /api/<namespace>/<method>` carrying the unchanged RPC envelope with a
 * `{"args": {…}}` payload, and returns [RpcResult]: business failures arrive as HTTP 200 +
 * `ok: false` and come back as [RpcResult.Err]; carrier failures (non-2xx, transport, or decode)
 * are folded into `RpcResult.Err` with code `internal`.
 *
 * The envelope is the only thing 0.1.2 kept. Harness 0.1.2 deleted the API Proxy and moved every
 * operation onto the business service that owns it, so the flat `domain.method` vocabulary this
 * client used through 0.1.1 is gone; each method below names its owning Remote namespace.
 *
 * Two consequences are worth stating because they are not renames:
 *
 * - `args` keys are the host method's *parameter* names, and the gateway matches them exactly —
 *   it refuses a missing key as readily as an unexpected one. A parameter whose type is a lookup
 *   (an `Agent`) is named `<key>Id` on the wire. So several calls that took a request object
 *   through 0.1.1 now take flat named arguments, and the shapes below follow the host signatures
 *   rather than any convention of this client's.
 * - Streams are not here. `session/follow`, `session/control` and `workspace/follow` are stream
 *   Remotes and exist only on the mux — see [RemoteStreamMux]. This class covers the unary half.
 */
class DshApiClient(
    private val transport: RpcTransport,
) {

    // ------------------------------------------------------------------ unary machinery

    /** POST one unary call with a raw [JsonElement] payload and decode the typed value. */
    private suspend fun <T> unary(endpoint: String, payload: JsonElement, value: KSerializer<T>): RpcResult<T> {
        val request = ClientRequest(rpcId = newRpcId(), method = endpoint, payload = payload)
        return try {
            val response = transport.post("/api/$endpoint", encodeEnvelope(request))
            val envelope = decodeServerResponse(restoreMultipartValue(response))
            when (val result = envelope.result) {
                is RpcResult.Ok -> try {
                    RpcResult.Ok(decodeFromJsonElement(value, result.value))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Deliberately broad. A value of the wrong shape is not guaranteed to fail as
                    // a SerializationException — decoding an object where a primitive is declared
                    // can surface as an IndexOutOfBoundsException from inside the decoder — and
                    // this method's whole contract is that a caller gets an RpcResult rather than
                    // an exception. Letting one escape from here turns "that is not a harness"
                    // into a crash on the connect screen.
                    RpcResult.Err(notAHarness("response value decode failed: ${e.message}"))
                }
                is RpcResult.Err -> result
            }
        } catch (e: RpcTransportException) {
            RpcResult.Err(transportError(e))
        } catch (e: SerializationException) {
            RpcResult.Err(notAHarness("response envelope decode failed: ${e.message}"))
        } catch (e: IllegalArgumentException) {
            RpcResult.Err(notAHarness(e.message ?: "invalid response"))
        }
    }

    /**
     * Rebuild a JSON envelope from a multipart Remote answer.
     *
     * Harness 0.2.0 sends results containing native bytes as `multipart/form-data`: the `metadata`
     * part is the ordinary server-response envelope with each byte field replaced by `null`, and one
     * attachment per byte field says where it belongs. Injecting those bytes back into the envelope
     * before decoding keeps every DTO a plain JSON shape (a byte container declares how it accepts
     * a string, e.g. base64) and keeps this client independent of which Remote results carry bytes.
     *
     * @param response the carrier answer, whose [RpcHttpResponse.parts] are non-empty only for a
     *   multipart answer
     * @returns the envelope JSON string unchanged for ordinary answers
     */
    private fun restoreMultipartValue(response: RpcHttpResponse): String {
        if (response.parts.isEmpty()) return response.body
        return runCatching {
            val root = WireJson.parseToJsonElement(response.body).jsonObject
            val result = root["result"] as? JsonObject ?: return response.body
            val attachments = root["attachments"] as? JsonArray ?: return response.body
            var value: JsonElement = result["value"] ?: return response.body
            for (element in attachments) {
                val attachment = element as? JsonObject ?: continue
                val part = (attachment["part"] as? JsonPrimitive)?.contentOrNull ?: continue
                val bytes = response.parts[part] ?: continue
                val path = (attachment["path"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .orEmpty()
                value = replaceAtPath(value, path, JsonPrimitive(Base64.getEncoder().encodeToString(bytes)))
            }
            JsonObject(root + ("result" to JsonObject(result + ("value" to value)))).toString()
        }.getOrDefault(response.body)
    }

    /** Replace the placeholder a multipart attachment points at, walking object keys and array indexes. */
    private fun replaceAtPath(value: JsonElement, path: List<String>, replacement: JsonElement): JsonElement {
        if (path.isEmpty()) return replacement
        val segment = path.first()
        val rest = path.drop(1)
        val index = segment.toIntOrNull()
        return when (value) {
            is JsonObject -> if (index != null) value else JsonObject(
                value + (segment to replaceAtPath(value[segment] ?: return value, rest, replacement)),
            )
            is JsonArray -> if (index == null || index !in value.indices) value else JsonArray(
                value.mapIndexed { position, item ->
                    if (position == index) replaceAtPath(item, rest, replacement) else item
                },
            )
            else -> value
        }
    }

    /**
     * Invoke one Remote endpoint with an explicit named-argument object.
     *
     * [args] keys must match the host method's parameter names exactly; see the class comment.
     */
    suspend fun <T> call(endpoint: String, args: JsonObject, value: KSerializer<T>): RpcResult<T> =
        unary(endpoint, buildJsonObject { put("args", args) }, value)

    /** Read the Host's complete cross-session task catalog (also a safe old-Host capability probe). */
    suspend fun scheduleCatalog(): RpcResult<List<ScheduleCatalogEntry>> = callEmpty("schedule/catalog")

    suspend fun scheduleCreate(request: ScheduleCreateRequest): RpcResult<ScheduleCatalogEntry> =
        callRequest("schedule/create", request)

    suspend fun scheduleRun(id: String): RpcResult<ScheduleActionResult> =
        callRequest("schedule/run", ScheduleIdRequest(id))

    suspend fun scheduleDeleteInactive(): RpcResult<ScheduleDeleteInactiveResult> =
        callEmpty("schedule/deleteInactive")

    suspend fun scheduleDeliveryLimits(): RpcResult<ScheduleDeliveryLimits> =
        callEmpty("schedule/deliveryLimits")

    /** Read saved deliveries using the original Session binding; never activate the Session. */
    suspend fun scheduleHistory(request: ScheduleHistoryRequest): RpcResult<ScheduleHistoryResult> =
        callRequest("schedule/history", request)

    /**
     * Mutate one task through the 0.2.2 `schedule/edit` operation.
     *
     * The Host answers a conflict or a lookup miss as a result value rather than an error; the
     * caller must not retry with a stale draft.
     */
    suspend fun scheduleEdit(request: ScheduleEditRequest): RpcResult<ScheduleEditResult> =
        call("schedule/edit", buildJsonObject {
            val encoded = encodeToJsonElement(ScheduleEditRequest.serializer(), request) as JsonObject
            put("request", JsonObject(encoded + ("expectedUpdatedAt" to (request.expectedUpdatedAt?.let(::JsonPrimitive) ?: JsonNull))))
        })

    /** Legacy compare-and-update route (hosts before 0.2.2); never retry a conflict with a stale draft. */
    suspend fun scheduleUpdate(request: ScheduleUpdateRequest): RpcResult<ScheduleUpdateResult> =
        callRequest("schedule/update", request)

    /** Legacy delete route (hosts before 0.2.2). */
    suspend fun scheduleDelete(request: ScheduleDeleteRequest): RpcResult<ScheduleDeleteResult> =
        callRequest("schedule/delete", request)

    /** Invoke one Remote endpoint and decode its value by inferred type. */
    private suspend inline fun <reified T> call(endpoint: String, args: JsonObject): RpcResult<T> =
        call(endpoint, args, serializer<T>())

    /** Invoke one Remote endpoint that takes no arguments. */
    private suspend inline fun <reified T> callEmpty(endpoint: String): RpcResult<T> =
        call(endpoint, JsonObject(emptyMap()), serializer<T>())

    /** Invoke one Remote endpoint whose sole parameter is named `request`. */
    private suspend inline fun <reified R, reified T> callRequest(endpoint: String, request: R): RpcResult<T> =
        call(
            endpoint,
            buildJsonObject { put("request", encodeToJsonElement(serializer<R>(), request)) },
            serializer<T>(),
        )

    /** Build a named-argument object. */
    private inline fun args(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject =
        buildJsonObject(build)

    /**
     * A 2xx answer this client could not read as the harness protocol.
     *
     * Anything else listening on the port — a dev server, a router admin page — lands here rather
     * than in [transportError], so the marker has to be set here too or a probe against the wrong
     * port reports a generic failure instead of "that is not a harness".
     */
    private fun notAHarness(message: String): RpcError = RpcError(
        code = "internal",
        message = message,
        details = TransportFailures.details(TransportFailure.NOT_A_HARNESS),
    )

    /**
     * Classify a carrier failure so callers can tell "this harness does not have that capability"
     * apart from "the connection is broken". A 404 means no route claimed the path — an optional
     * service is simply not composed — and 401/403 are the two authentication refusals. None is a
     * connection fault, and reporting one as such would put a failure banner on a healthy session.
     *
     * 403 is the Host/Origin fence; 401 means the harness has no browser session for this client.
     * Through 0.1.1 a 403 also covered the loopback-only method tier, which 0.1.2 deleted: there
     * is now one uniform authenticated surface, so a refusal here is about the caller rather than
     * about which method was called.
     */
    private fun transportError(e: RpcTransportException): RpcError = RpcError(
        code = when (e.status) {
            404 -> "capability-unavailable"
            401 -> "unauthenticated"
            403 -> "forbidden"
            else -> "internal"
        },
        message = e.message ?: "transport error",
        details = TransportFailures.details(TransportFailures.classify(e), e.status),
    )

    /** Decode a bare (non-object) remote value, e.g. a `string | null` or a `boolean`. */
    private fun scalarString(value: JsonElement): String? =
        if (value is JsonNull) null else value.jsonPrimitive.contentOrNull

    /**
     * A side-effect-free authenticated round trip used when Android resumes a previously green
     * carrier. It deliberately uses a normal unary request, so success proves the local relay,
     * SSH/mesh path, HTTP session and DSH endpoint can all exchange bytes — unlike checking that a
     * locally cached WebSocket has not yet reported close.
     */
    suspend fun connectionProbe(): RpcResult<JsonElement> = callEmpty("settings/describe")

    // ------------------------------------------------------------------ host / directory picker

    /**
     * `directoryPicker/pick` — open the OS directory chooser.
     *
     * Answers a bare `string | null` rather than an object; null is the operator cancelling.
     */
    suspend fun hostPickDirectory(): RpcResult<HostPickDirectoryValue> =
        when (val result = callEmpty<JsonElement>("directoryPicker/pick")) {
            is RpcResult.Ok -> RpcResult.Ok(HostPickDirectoryValue(scalarString(result.value)))
            is RpcResult.Err -> result
        }

    /** `directoryPicker/list` — list one directory level; an absent path lists the home directory. */
    suspend fun hostListDirectory(path: String? = null): RpcResult<DirectoryListing> =
        call("directoryPicker/list", args { if (path != null) put("path", JsonPrimitive(path)) })

    /** `directoryPicker/createDirectory` — create one child directory; answers the created path. */
    suspend fun hostCreateDirectory(path: String, name: String): RpcResult<HostCreateDirectoryValue> =
        when (
            val result = call<JsonElement>(
                "directoryPicker/createDirectory",
                args {
                    put("path", JsonPrimitive(path))
                    put("name", JsonPrimitive(name))
                },
            )
        ) {
            is RpcResult.Ok -> RpcResult.Ok(HostCreateDirectoryValue(scalarString(result.value).orEmpty()))
            is RpcResult.Err -> result
        }

    /**
     * `desktopFiles/open` — native open/reveal after Host filesystem verification, falling back to
     * the legacy `session/openWorkspacePath`.
     *
     * Harness 0.2.3 moved the native-opener routes from the `session` namespace to
     * `desktopFiles`; the request and value shapes are identical, so only the route is probed.
     * A 404 is the Host saying the route is absent, and nothing else is — a timeout or a refusal
     * would otherwise send an old-Host-capable call down a route that does exist.
     */
    suspend fun openHostPath(
        path: String,
        action: String? = null,
        application: String? = null,
    ): RpcResult<HostOpenPathValue> {
        val request = SessionOpenWorkspacePathRequest(path, action, application)
        val modern: RpcResult<HostOpenPathValue> = callRequest("desktopFiles/open", request)
        return when (modern) {
            is RpcResult.Ok -> modern
            is RpcResult.Err ->
                if (capabilityRouteMissing(modern.error)) {
                    callRequest("session/openWorkspacePath", request)
                } else {
                    modern
                }
        }
    }

    /** `desktopFiles/canOpen` — whether this deployment can reach a native desktop (harness 0.2.3). */
    suspend fun desktopFilesCanOpen(): RpcResult<Boolean> =
        call("desktopFiles/canOpen", JsonObject(emptyMap()), Boolean.serializer())

    /** `session/canOpenWorkspacePath` — the pre-0.2.3 spelling of [desktopFilesCanOpen]. */
    suspend fun sessionCanOpenWorkspacePath(): RpcResult<Boolean> =
        call("session/canOpenWorkspacePath", JsonObject(emptyMap()), Boolean.serializer())

    /**
     * Whether this deployment can hand a path to its native desktop, across both generations.
     *
     * Used as a reachability proof, so it must never conclude "absent" from anything but a 404:
     * harness 0.2.3 removed `session/canOpenWorkspacePath`, and a probe that treated that 404 as
     * "not a harness" reported every current Host as the wrong server.
     */
    suspend fun canOpenHostDesktop(): RpcResult<Boolean> =
        when (val modern = desktopFilesCanOpen()) {
            is RpcResult.Ok -> modern
            is RpcResult.Err ->
                if (capabilityRouteMissing(modern.error)) sessionCanOpenWorkspacePath() else modern
        }

    /**
     * A 404 is the only proof that a route is absent. The gateway answers an unknown
     * `namespace/method` that way before dispatch, so no handler, argument check, or timeout can
     * masquerade as a missing capability.
     */
    private fun capabilityRouteMissing(error: RpcError): Boolean =
        error.code == "capability-unavailable" &&
            (TransportFailures.of(error) == TransportFailure.NOT_FOUND || TransportFailures.statusOf(error) == 404)

    // ------------------------------------------------------------------ workspace files

    /** List direct children of a session workspace directory. Paths are workspace-relative. */
    suspend fun workspaceFilesList(sessionId: String, path: String = "."): RpcResult<WorkspaceDirectoryListing> =
        call(
            "workspaceFiles/list",
            args {
                put("workspaceFileScopeId", JsonPrimitive(sessionId))
                put("path", JsonPrimitive(path.ifEmpty { "." }))
            },
        )

    /** Read one bounded UTF-8 text page. Offset is 1-based, matching the Web Remote contract. */
    suspend fun workspaceFilesRead(
        sessionId: String,
        path: String,
        offset: Int = 1,
        limit: Int? = 400,
    ): RpcResult<WorkspaceFileText> = call(
        "workspaceFiles/read",
        args {
            put("workspaceFileScopeId", JsonPrimitive(sessionId))
            put("path", JsonPrimitive(path))
            put("range", buildJsonObject {
                put("offset", JsonPrimitive(offset))
                if (limit != null) put("limit", JsonPrimitive(limit))
            })
        },
    )

    /**
     * Read the complete file, falling back to the pre-snapshot `readAll` route.
     *
     * The Host's session API generation is not a reliable proxy for its workspace-file routes:
     * a recent Host can still answer the legacy session list, and an older one has no
     * `readBytes` at all. Probe by shape instead — a 404 is the Host saying the route is absent.
     */
    suspend fun workspaceFilesReadAll(sessionId: String, path: String): RpcResult<WorkspaceFileBytes> {
        val modern: RpcResult<WorkspaceFileBytes> = call("workspaceFiles/readBytes", args {
            put("workspaceFileScopeId", JsonPrimitive(sessionId))
            put("path", JsonPrimitive(path))
            put("options", JsonObject(emptyMap()))
        })
        return when (modern) {
            is RpcResult.Ok -> modern
            is RpcResult.Err ->
                if (workspaceByteRequestUnsupported(modern.error)) call("workspaceFiles/readAll", args {
                    put("workspaceFileScopeId", JsonPrimitive(sessionId))
                    put("path", JsonPrimitive(path))
                }) else modern
        }
    }

    /**
     * A missing unary byte route is a 404 before dispatch; an older `readBytes` descriptor
     * rejects the current `options` argument with a bad-request before it reads anything.
     */
    private fun workspaceByteRequestUnsupported(error: RpcError): Boolean =
        (error.code == "capability-unavailable" &&
            (TransportFailures.of(error) == TransportFailure.NOT_FOUND || TransportFailures.statusOf(error) == 404)) ||
            (error.code == "bad-request" && error.message.contains("options", ignoreCase = true))

    /** Read a bounded byte window for binary/document fallback renderers. */
    suspend fun workspaceFilesReadBytes(
        sessionId: String,
        path: String,
        offset: Int = 0,
        length: Int? = null,
        legacyRange: Boolean = false,
    ): RpcResult<WorkspaceFileBytes> = call(
        "workspaceFiles/readBytes",
        args {
            put("workspaceFileScopeId", JsonPrimitive(sessionId))
            put("path", JsonPrimitive(path))
            put(if (legacyRange) "range" else "options", buildJsonObject {
                if (legacyRange) {
                    put("offset", JsonPrimitive(offset))
                    if (length != null) put("length", JsonPrimitive(length))
                } else {
                    put("range", buildJsonObject {
                        put("offset", JsonPrimitive(offset))
                        if (length != null) put("length", JsonPrimitive(length))
                    })
                }
            })
        },
    )

    // ------------------------------------------------------------------ forge panel

    /**
     * One `forgePanel` call.
     *
     * The plugin is optional: a Host without it answers `gateway/invocation-unavailable`, which
     * callers treat as "entry hidden" rather than a transport fault. All nullable arguments are
     * written explicitly as JSON null because the gateway rejects a missing declared key while
     * [WireJson] suppresses Kotlin nulls by default.
     */
    private suspend fun <T> forgeCall(
        method: String,
        args: JsonObject,
        value: KSerializer<T>,
    ): RpcResult<T> = call("forgePanel/$method", args, value)

    private fun ForgeCommitRange.toWireJson(): JsonObject = buildJsonObject {
        put("from", JsonPrimitive(from))
        put("to", JsonPrimitive(to))
    }

    private fun ForgeLocalScope.toWireJson(): JsonObject = buildJsonObject {
        put("kind", JsonPrimitive(kind))
        if (kind == ForgeLocalScope.BRANCH) {
            put("base", base?.let(::JsonPrimitive) ?: JsonNull)
            put("commits", commits?.toWireJson() ?: JsonNull)
        }
    }

    /** Inspect the Session's checkout and its worktree/change-request state again. */
    suspend fun forgePanelRefresh(sessionId: String): RpcResult<JsonElement> =
        forgeCall("refresh", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    /** List local branches that can base a new worktree. */
    suspend fun forgePanelBranches(sessionId: String): RpcResult<ForgeBranches> =
        forgeCall("branches", args { put("sessionId", JsonPrimitive(sessionId)) }, ForgeBranches.serializer())

    /** List branches the `branch` scope can compare with, filtered by [query] on the Host. */
    suspend fun forgePanelDiffBases(sessionId: String, query: String = ""): RpcResult<ForgeBaseBranches> =
        forgeCall(
            "diffBases",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("query", JsonPrimitive(query))
            },
            ForgeBaseBranches.serializer(),
        )

    /** Read the changed files of one local scope. */
    suspend fun forgePanelLocalDiff(sessionId: String, scope: ForgeLocalScope): RpcResult<ForgeLocalDiff> =
        forgeCall(
            "localDiff",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("scope", scope.toWireJson())
            },
            ForgeLocalDiff.serializer(),
        )

    /** List commits of the local `branch` scope; `base` null selects the automatic fork point. */
    suspend fun forgePanelLocalCommits(sessionId: String, base: String?): RpcResult<ForgeLocalCommits> =
        forgeCall(
            "localCommits",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("base", base?.let(::JsonPrimitive) ?: JsonNull)
            },
            ForgeLocalCommits.serializer(),
        )

    /** Read the diff of one bound change request, optionally narrowed to consecutive commits. */
    suspend fun forgePanelChangeRequestDiff(
        sessionId: String,
        url: String,
        commits: ForgeCommitRange?,
    ): RpcResult<ForgeChangeRequestDiff> = forgeCall(
        "changeRequestDiff",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("commits", commits?.toWireJson() ?: JsonNull)
        },
        ForgeChangeRequestDiff.serializer(),
    )

    /** List the commits of one bound change request, or null when its provider does not list them. */
    suspend fun forgePanelChangeRequestCommits(sessionId: String, url: String): RpcResult<ForgeCommitList?> =
        forgeCall(
            "changeRequestCommits",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("url", JsonPrimitive(url))
            },
            ForgeCommitList.serializer().nullable,
        )

    /** Request a worktree for a Session that has not started its first turn. */
    suspend fun forgePanelRequestWorktree(sessionId: String, from: String?): RpcResult<JsonElement> =
        forgeCall(
            "requestWorktree",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("from", from?.let(::JsonPrimitive) ?: JsonNull)
            },
            JsonElement.serializer(),
        )

    /** Withdraw an open worktree request. */
    suspend fun forgePanelCancelWorktree(sessionId: String): RpcResult<JsonElement> =
        forgeCall("cancelWorktree", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    /** Retry a failed worktree creation whose message still waits. */
    suspend fun forgePanelRetryWorktree(sessionId: String): RpcResult<JsonElement> =
        forgeCall("retryWorktree", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    /** Stop one running worktree creation that holds a waiting message. */
    suspend fun forgePanelStopCreation(sessionId: String): RpcResult<JsonElement> =
        forgeCall("stopCreation", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    /** Re-checkout the removed worktree of a Session. */
    suspend fun forgePanelRestoreWorktree(sessionId: String): RpcResult<JsonElement> =
        forgeCall("restoreWorktree", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    /** Move a Session whose worktree is gone back to the project directory. */
    suspend fun forgePanelContinueInProject(sessionId: String): RpcResult<JsonElement> =
        forgeCall("continueInProject", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    // ------------------------------------------------------------------ worktree UI (harness 0.4.0-alpha.1)

    /**
     * Read or await one archive cleanup attempt of a Session's checkout.
     *
     * With `revision == null` this is a read-only membership check, not a mutation. It can be used
     * to probe the newer `worktreeUi` namespace; only a structured missing-route refusal proves
     * this Host predates it.
     */
    suspend fun worktreeUiCleanup(sessionId: String, revision: Int? = null): RpcResult<JsonElement> =
        worktreeUiCall(
            "worktreeCleanup",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("revision", revision?.let(::JsonPrimitive) ?: JsonNull)
            },
            JsonElement.serializer(),
        )

    /** List branches that can start a worktree for a Session's current checkout. */
    suspend fun worktreeUiBases(sessionId: String, query: String = ""): RpcResult<WorktreeBases> =
        worktreeUiCall(
            "worktreeBases",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("query", JsonPrimitive(query))
            },
            WorktreeBases.serializer(),
        )

    /** Request a worktree for a Session that has not started its first turn. */
    suspend fun worktreeUiRequestWorktree(
        sessionId: String,
        from: String?,
        name: String? = null,
    ): RpcResult<JsonElement> = worktreeUiCall(
        "requestWorktree",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("from", from?.let(::JsonPrimitive) ?: JsonNull)
            put("name", name?.let(::JsonPrimitive) ?: JsonNull)
        },
        JsonElement.serializer(),
    )

    /** Withdraw an open worktree request. */
    suspend fun worktreeUiCancelWorktree(sessionId: String): RpcResult<JsonElement> =
        worktreeUiCall("cancelWorktree", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    /** Stop one running worktree creation that holds a waiting message. */
    suspend fun worktreeUiStopCreation(sessionId: String): RpcResult<JsonElement> =
        worktreeUiCall("stopCreation", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    /** Retry a failed or stopped worktree creation; `fetch` controls re-fetching a remote base. */
    suspend fun worktreeUiRetryWorktree(sessionId: String, fetch: Boolean = true): RpcResult<JsonElement> =
        worktreeUiCall(
            "retryWorktree",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("fetch", JsonPrimitive(fetch))
            },
            JsonElement.serializer(),
        )

    /** Check out a removed worktree again at its recorded directory. */
    suspend fun worktreeUiRestoreWorktree(sessionId: String): RpcResult<JsonElement> =
        worktreeUiCall("restoreWorktree", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    /** Move a Session from its created worktree back to the source checkout. */
    suspend fun worktreeUiContinueInProject(sessionId: String): RpcResult<JsonElement> =
        worktreeUiCall("continueInProject", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer())

    /** Ask the Host to inspect a followed Session's checkout again. */
    suspend fun worktreeUiRevisit(sessionId: String): RpcResult<JsonElement?> =
        worktreeUiCall("revisit", args { put("sessionId", JsonPrimitive(sessionId)) }, JsonElement.serializer().nullable)

    private suspend fun <T> worktreeUiCall(
        method: String,
        args: JsonObject,
        value: KSerializer<T>,
    ): RpcResult<T> = call("worktreeUi/$method", args, value)

    /** Remove one change request binding from this Session (the code host is unchanged). */
    suspend fun forgePanelDismiss(sessionId: String, url: String): RpcResult<JsonElement> =
        forgeCall(
            "dismiss",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("url", JsonPrimitive(url))
            },
            JsonElement.serializer(),
        )

    /** Load the complete checks of one change request at the head the reader saw. */
    suspend fun forgePanelChangeRequestChecks(
        sessionId: String,
        url: String,
        headSha: String,
    ): RpcResult<ForgeChangeRequestSnapshot> = forgeCall(
        "changeRequestChecks",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("headSha", JsonPrimitive(headSha))
        },
        ForgeChangeRequestSnapshot.serializer(),
    )

    /** Rerun the failed checks of the head the reader saw. */
    suspend fun forgePanelRerunChecks(sessionId: String, url: String, headSha: String): RpcResult<JsonElement> =
        forgeCall(
            "rerunChecks",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("url", JsonPrimitive(url))
                put("request", buildJsonObject { put("headSha", JsonPrimitive(headSha)) })
            },
            JsonElement.serializer(),
        )

    /** Read the signed-in user's viewed marks at one head, or null when the provider keeps none. */
    suspend fun forgePanelChangeRequestViewed(
        sessionId: String,
        url: String,
        headSha: String,
    ): RpcResult<ForgeViewedFiles?> = forgeCall(
        "changeRequestViewed",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("headSha", JsonPrimitive(headSha))
        },
        ForgeViewedFiles.serializer().nullable,
    )

    /** Set or clear one file's viewed mark at the head the reader saw. */
    suspend fun forgePanelSetFileViewed(
        sessionId: String,
        url: String,
        path: String,
        viewed: Boolean,
        headSha: String,
    ): RpcResult<JsonElement> = forgeCall(
        "setFileViewed",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put(
                "request",
                buildJsonObject {
                    put("path", JsonPrimitive(path))
                    put("viewed", JsonPrimitive(viewed))
                    put("headSha", JsonPrimitive(headSha))
                },
            )
        },
        JsonElement.serializer(),
    )

    /** Read the review threads at the head the reader saw. */
    suspend fun forgePanelChangeRequestReview(
        sessionId: String,
        url: String,
        headSha: String,
        fresh: Boolean,
    ): RpcResult<ForgeReviewData> = forgeCall(
        "changeRequestReview",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("headSha", JsonPrimitive(headSha))
            put("fresh", JsonPrimitive(fresh))
        },
        ForgeReviewData.serializer(),
    )

    /** One write to review threads or the pending review; the result says whether the host took it. */
    suspend fun forgePanelChangeRequestReviewWrite(
        sessionId: String,
        url: String,
        write: JsonObject,
    ): RpcResult<ForgeReviewWriteResult> = forgeCall(
        "changeRequestReviewWrite",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("write", write)
        },
        ForgeReviewWriteResult.serializer(),
    )

    /** Publish one review comment or a completed review. */
    suspend fun forgePanelSubmitReview(
        sessionId: String,
        url: String,
        request: JsonObject,
    ): RpcResult<ForgeReviewResult> = forgeCall(
        "submitReview",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("request", request)
        },
        ForgeReviewResult.serializer(),
    )

    /** Mark a draft change request ready for review. */
    suspend fun forgePanelMarkReady(sessionId: String, url: String): RpcResult<JsonElement> =
        forgeCall(
            "markReady",
            args {
                put("sessionId", JsonPrimitive(sessionId))
                put("url", JsonPrimitive(url))
            },
            JsonElement.serializer(),
        )

    /** Merge a change request at the head the reader confirmed. */
    suspend fun forgePanelMerge(
        sessionId: String,
        url: String,
        method: String,
        headSha: String,
    ): RpcResult<JsonElement> = forgeCall(
        "merge",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("method", JsonPrimitive(method))
            put("headSha", JsonPrimitive(headSha))
        },
        JsonElement.serializer(),
    )

    /** Bring the base branch into the head branch at the head the reader confirmed. */
    suspend fun forgePanelUpdateBranch(
        sessionId: String,
        url: String,
        method: String,
        headSha: String,
    ): RpcResult<JsonElement> = forgeCall(
        "updateBranch",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("method", JsonPrimitive(method))
            put("headSha", JsonPrimitive(headSha))
        },
        JsonElement.serializer(),
    )

    /** Ask for reviews from one or more named accounts. */
    suspend fun forgePanelRequestReviews(
        sessionId: String,
        url: String,
        reviewers: List<ForgeReviewerRef>,
    ): RpcResult<JsonElement> = forgeCall(
        "requestReviews",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("reviewers", forgeReviewersJson(reviewers))
        },
        JsonElement.serializer(),
    )

    /** List accounts a review can be requested from. */
    suspend fun forgePanelReviewerCandidates(
        sessionId: String,
        url: String,
        query: String,
    ): RpcResult<List<ForgeReviewerCandidate>> = forgeCall(
        "reviewerCandidates",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("query", JsonPrimitive(query))
        },
        ListSerializer(ForgeReviewerCandidate.serializer()),
    )

    /** Read the new version of one file in a local scope, used to expand unchanged lines. */
    suspend fun forgePanelLocalText(
        sessionId: String,
        scope: ForgeLocalScope,
        path: String,
    ): RpcResult<String> = forgeCall(
        "localText",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("scope", scope.toWireJson())
            put("path", JsonPrimitive(path))
        },
        String.serializer(),
    )

    /** Read one changed file's new version at a commit, used to expand unchanged lines. */
    suspend fun forgePanelChangeRequestText(
        sessionId: String,
        url: String,
        commit: String,
        path: String,
    ): RpcResult<String> = forgeCall(
        "changeRequestText",
        args {
            put("sessionId", JsonPrimitive(sessionId))
            put("url", JsonPrimitive(url))
            put("commit", JsonPrimitive(commit))
            put("path", JsonPrimitive(path))
        },
        String.serializer(),
    )

    // ------------------------------------------------------------------ sessions

    /**
     * `session/list` — lists persisted sessions.
     *
     * The argument really is named `_request`: the host method ignores it, and the wire name is
     * the parameter identifier verbatim. It is sent anyway because the gateway refuses a missing
     * declared key as readily as an unexpected one.
     */
    suspend fun sessionList(cursor: String? = null): RpcResult<SessionListValue> =
        call(
            "session/list",
            args { put("_request", encodeToJsonElement(SessionListRequest.serializer(), SessionListRequest(cursor))) },
        )

    /** Inspect a read-only list response before decoding optional fields away during protocol detection. */
    suspend fun sessionListProbe(): RpcResult<JsonElement> =
        call(
            "session/list",
            args { put("_request", encodeToJsonElement(SessionListRequest.serializer(), SessionListRequest())) },
        )

    /** `session/search` — searches the user/assistant/steering surface across visible sessions. */
    suspend fun sessionSearch(query: String): RpcResult<SessionSearchValue> =
        callRequest("session/search", SessionSearchRequest(query))

    /** `session/create` — creates a real session and its idle agent. */
    suspend fun sessionCreate(request: SessionCreateRequest): RpcResult<SessionCreateValue> =
        callRequest("session/create", request)

    /** `session/events` — a passive history page, or the current tail when throughSeq is omitted. */
    suspend fun sessionEvents(request: SessionPageRequest): RpcResult<SessionPage> =
        callRequest("session/events", request)

    /**
     * `session/page` — one message-aligned backwards page of history.
     *
     * [SessionPageRequest.throughSeq] is mandatory and must come from the matching
     * `session/follow` generation's opening cursor: it pins the read to the same log cut, which
     * is what makes a page and the live tail joinable. There is no way to page without following
     * first, which is the substantive change from `session.history`.
     *
     * Legacy from `dsh-v0.3.0-rc.4`, which removed the alias: [sessionEvents] is the only
     * history read there. Callers keep this only as the fallback for a Host whose
     * `session/events` route is reported missing.
     */
    suspend fun sessionPage(request: SessionPageRequest): RpcResult<SessionPage> =
        callRequest("session/page", request)

    /** `session/projections` — reads all registered projections without activating a Session Agent. */
    suspend fun sessionProjections(request: SessionProjectionsRequest): RpcResult<SessionProjectionsValue?> =
        callRequest("session/projections", request)

    /**
     * `models/catalog` — every currently routable model, grouped by provider.
     *
     * Falls back to the legacy `session/modelCatalog`: harness 0.2.3 moved the catalog into the
     * `models` namespace (beside `initializeDefaultModel`, which it moved out of `session` too)
     * without changing the value shape.
     */
    suspend fun modelCatalog(): RpcResult<ModelCatalog> {
        val modern: RpcResult<ModelCatalog> = callEmpty("models/catalog")
        return when (modern) {
            is RpcResult.Ok -> modern
            is RpcResult.Err ->
                if (capabilityRouteMissing(modern.error)) callEmpty("session/modelCatalog") else modern
        }
    }

    /** `session/selectModel` — selects the complete model selection for this session. */
    suspend fun sessionSelectModel(request: SessionSelectModelRequest): RpcResult<SessionSelectModelValue> =
        callRequest("session/selectModel", request)

    /** `session/rename` — renames a session (pins the title against automatic regeneration). */
    suspend fun sessionRename(request: SessionRenameRequest): RpcResult<SessionRenameValue> =
        callRequest("session/rename", request)

    /** `session/fork` — forks a new session from a completed-turn prefix of the source. */
    suspend fun sessionFork(request: SessionForkRequest): RpcResult<SessionForkValue> =
        callRequest("session/fork", request)

    /**
     * `session/prompt` — sends text, temporary image bytes and staged file receipts to an
     * ordinary session agent.
     */
    suspend fun sessionPrompt(request: SessionPromptRequest): RpcResult<SessionPromptValue> =
        callRequest("session/prompt", request)

    /** `session/attachment` — reads one durable image after session-log reference proof. */
    suspend fun sessionAttachment(request: SessionAttachmentRequest): RpcResult<SessionAttachmentValue> =
        callRequest("session/attachment", request)

    /** `session/updateQueue` — edits, removes, or strictly steers one pending queued occurrence. */
    suspend fun sessionUpdateQueue(request: SessionUpdateQueueRequest): RpcResult<SessionUpdateQueueValue> =
        callRequest("session/updateQueue", request)

    /** `session/resumeQueue` — wakes an idle Agent to consume pending queued messages in order. */
    suspend fun sessionResumeQueue(request: SessionResumeQueueRequest): RpcResult<SessionResumeQueueValue> =
        callRequest("session/resumeQueue", request)

    /** `session/cancel` — stops an ordinary session's active turn, preserving pending inbox work. */
    suspend fun sessionCancel(request: SessionCancelRequest): RpcResult<SessionCancelValue> =
        callRequest("session/cancel", request)

    /** `job/kill` — request human cancellation of a job visible to this session. */
    suspend fun jobKill(request: JobKillRequest): RpcResult<JobKillValue> =
        callRequest("job/kill", request)

    // ------------------------------------------------------------------ user questions

    /**
     * `userQuestions/holdTimeout` — permanently disable a blocking question's deadline while
     * keeping it answerable (harness 0.3.0-rc.2). Answers whether the deadline belonged to this
     * agent and the question was still open; older Hosts answer 404.
     */
    suspend fun userQuestionsHoldTimeout(agentId: String, id: String): RpcResult<Boolean> =
        call("userQuestions/holdTimeout", args {
            put("agentId", JsonPrimitive(agentId))
            put("id", JsonPrimitive(id))
        }, Boolean.serializer())

    /** Answer a continued timed call on its exact live root agent; false if it is no longer continued. */
    suspend fun userQuestionsAnswer(agentId: String, callId: String, answer: AskUserQuestionAnswer): RpcResult<Boolean> =
        call("userQuestions/answer", args {
            put("agentId", JsonPrimitive(agentId))
            put("callId", JsonPrimitive(callId))
            put("answer", encodeToJsonElement(AskUserQuestionAnswer.serializer(), answer))
        })

    // ------------------------------------------------------------------ optional session surfaces

    /** Press an action from an observed optional Claude Code mods band generation. */
    suspend fun modsPressBand(sessionId: String, generation: Long, actionId: String): RpcResult<ModsBandSnapshot> =
        call("claudeCodeMods/pressBand", args {
            put("agentId", JsonPrimitive(sessionId))
            put("generation", JsonPrimitive(generation))
            put("actionId", JsonPrimitive(actionId))
        })

    // ------------------------------------------------------------------ execution hosts

    /**
     * `execHostOption/state` — the execution hosts a Session's tool calls can run on and its
     * committed selection (harness 0.3.0, opt-in `client-ui-exec-host` bundle).
     *
     * The option is only offered when this reads back a host or a selection to return from; a
     * Host that leaves the bundle off answers the route with a structured 404.
     *
     * Legacy from `dsh-v0.3.0-rc.4`: the method is gone there, and the Host describes execution
     * hosts through the `watchHosts` stream instead. Keep calling it first so an older Host keeps
     * its Session-scoped picker.
     */
    suspend fun execHostOptionState(sessionId: String): RpcResult<ExecHostOptionState> =
        call("execHostOption/state", args { put("sessionId", JsonPrimitive(sessionId)) })

    /**
     * `execHostOption/listDirectories` — one directory on an execution host; an omitted path
     * lists the host's home. The listing carries its own ancestry, so the client joins no paths.
     */
    suspend fun execHostOptionListDirectories(
        handle: String,
        path: String? = null,
    ): RpcResult<ExecHostOptionListing> = call("execHostOption/listDirectories", args {
        put("handle", JsonPrimitive(handle))
        if (path != null) put("path", JsonPrimitive(path))
    })

    /**
     * `execHostOption/setSelection` — record the execution host and directory a Session's following
     * tool calls run on. The Host validates the host and checks the directory; the Session's local
     * working directory is unchanged.
     *
     * Legacy from `dsh-v0.3.0-rc.4`, which no longer lets a Session change its host: add a remote
     * workspace with [execHostOptionCreateWorkspace] and start the Session in it instead.
     */
    suspend fun execHostOptionSetSelection(
        sessionId: String,
        handle: String,
        cwd: String,
    ): RpcResult<ExecHostOptionSelection> = call("execHostOption/setSelection", args {
        put("sessionId", JsonPrimitive(sessionId))
        put("handle", JsonPrimitive(handle))
        put("cwd", JsonPrimitive(cwd))
    })

    /**
     * `execHostOption/clearSelection` — record the local machine for the Session again.
     *
     * Legacy from `dsh-v0.3.0-rc.4`, like [execHostOptionSetSelection].
     */
    suspend fun execHostOptionClearSelection(sessionId: String): RpcResult<JsonElement> =
        call("execHostOption/clearSelection", args { put("sessionId", JsonPrimitive(sessionId)) })

    /**
     * `execHostOption/createWorkspace` — create (or find) the local placeholder workspace of one
     * directory on an execution host (`dsh-v0.3.0-rc.4`).
     *
     * The returned path is a workspace like any folder: register it with `workspace/create` and
     * start Sessions in it. The Host then records the host and directory on the Session, so the
     * client never selects a host for an existing Session.
     */
    suspend fun execHostOptionCreateWorkspace(
        handle: String,
        cwd: String,
    ): RpcResult<ExecHostOptionWorkspace> = call("execHostOption/createWorkspace", args {
        put("handle", JsonPrimitive(handle))
        put("cwd", JsonPrimitive(cwd))
    })

    // ------------------------------------------------------------------ session terminals

    /** List host-retained terminals without activating a session Agent. */
    suspend fun terminalList(sessionId: String): RpcResult<List<WebTerminalInfo>> =
        call("terminal/list", args { put("sessionId", JsonPrimitive(sessionId)) })

    /** Read the execution environment for a session Agent. */
    suspend fun terminalEnvironment(agentId: String): RpcResult<TerminalEnvironment> =
        call("terminal/environment", args { put("agentId", JsonPrimitive(agentId)) })

    /** Create or retrieve one terminal by its caller-minted identity. */
    suspend fun terminalCreate(agentId: String, request: TerminalCreateRequest): RpcResult<WebTerminalInfo> =
        call("terminal/create", args {
            put("agentId", JsonPrimitive(agentId))
            put("request", encodeToJsonElement(TerminalCreateRequest.serializer(), request))
        })

    /** Send UTF-8 input through the current writable attachment. */
    suspend fun terminalWrite(agentId: String, id: String, attachmentId: String, data: String): RpcResult<JsonElement> =
        call("terminal/write", args {
            put("agentId", JsonPrimitive(agentId))
            put("id", JsonPrimitive(id))
            put("attachmentId", JsonPrimitive(attachmentId))
            put("data", JsonPrimitive(data))
        })

    /** Resize a PTY through its current writable attachment. */
    suspend fun terminalResize(agentId: String, id: String, attachmentId: String, cols: Int, rows: Int): RpcResult<JsonElement> =
        call("terminal/resize", args {
            put("agentId", JsonPrimitive(agentId))
            put("id", JsonPrimitive(id))
            put("attachmentId", JsonPrimitive(attachmentId))
            put("cols", JsonPrimitive(cols))
            put("rows", JsonPrimitive(rows))
        })

    /**
     * `terminal/handBack` — returns input control of an Agent terminal to its Agent (harness 0.3.0).
     *
     * Answers `returned`, `needs-confirmation` when the shell does not own the foreground and a
     * program other than the shell may receive the Agent's input, or `unavailable` for a terminal
     * the person opened, one its Agent released, or one that is not running. Older Hosts do not
     * register the route and answer 404.
     */
    suspend fun terminalHandBack(agentId: String, id: String, confirmed: Boolean): RpcResult<String> =
        call(
            "terminal/handBack",
            args {
                put("agentId", JsonPrimitive(agentId))
                put("id", JsonPrimitive(id))
                put("confirmed", JsonPrimitive(confirmed))
            },
            String.serializer(),
        )

    /** Close a terminal identity; the host makes repeated closes succeed. */
    suspend fun terminalClose(agentId: String, id: String): RpcResult<JsonElement> =
        call("terminal/close", args {
            put("agentId", JsonPrimitive(agentId))
            put("id", JsonPrimitive(id))
        })

    // ------------------------------------------------------------------ subagents

    /**
     * `subagents/list` — lists direct session-backed children without loading either side.
     *
     * Takes the parent id as a bare argument rather than a request object.
     */
    suspend fun subagentList(parentSessionId: String): RpcResult<SubagentCatalog> =
        call("subagents/list", args { put("parentSessionId", JsonPrimitive(parentSessionId)) })

    /** `subagents/prompt` — delivers human content to a continuable child's inbox. */
    suspend fun subagentPrompt(request: SubagentPromptRequest): RpcResult<SubagentPromptValue> =
        callRequest("subagents/prompt", request)

    /**
     * `subagents/selectModelByUser` — a child's model choice under its target Session's permission.
     *
     * The child's model belongs to the child, not to the deployment default, so this never stands
     * in for `session/selectModel`: a subagent's own address may not be activated as an ordinary
     * Session. Harness 0.2.3 registered the route; older Hosts answer 404.
     */
    suspend fun subagentSelectModelByUser(
        request: SubagentSelectModelRequest,
    ): RpcResult<SubagentSelectModelReceipt> =
        callRequest("subagents/selectModelByUser", request)

    /**
     * `subagents/interruptByUser` — interrupts a live continuable child's current turn as its
     * user (unreleased `master` rename of `interruptByParent`).
     *
     * The Gateway derives the owning parent from the child identity, so the call carries only
     * the child id; a Host without this route answers with a structured missing-route error.
     */
    suspend fun subagentInterruptByUser(childSessionId: String): RpcResult<SubagentInterruptValue> =
        call("subagents/interruptByUser", args { put("childSessionId", JsonPrimitive(childSessionId)) })

    /**
     * `subagents/interruptByParent` — interrupts a live continuable child's current turn.
     *
     * The parent id is the authority being claimed, not a routing hint: the host refuses the call
     * when the address does not own the live target.
     */
    suspend fun subagentInterrupt(
        childSessionId: String,
        parentSessionId: String,
    ): RpcResult<SubagentInterruptValue> =
        call(
            "subagents/interruptByParent",
            args {
                put("childSessionId", JsonPrimitive(childSessionId))
                put("parentSessionId", JsonPrimitive(parentSessionId))
                // The host declares this discriminator required and accepts only this value.
                put("mode", JsonPrimitive("continuable"))
            },
        )

    // ------------------------------------------------------------------ workspaces

    /** `workspace/create` — creates (or idempotently resolves) a workspace over a directory. */
    suspend fun workspaceCreate(request: WorkspaceCreateRequest): RpcResult<WorkspaceCreateValue> =
        callRequest("workspace/create", request)

    /** `workspace/rename` — renames a workspace. */
    suspend fun workspaceRename(request: WorkspaceRenameRequest): RpcResult<WorkspaceValue> =
        callRequest("workspace/rename", request)

    /** `workspace/updateEnvironment` — replaces one saved environment's complete folder list. */
    suspend fun workspaceUpdateEnvironment(request: EnvironmentUpdateRequest): RpcResult<EnvironmentValue> =
        callRequest("workspace/updateEnvironment", request)

    /** `workspace/checkResources` — reports which supplied folders are unavailable on this Host now. */
    suspend fun workspaceCheckResources(
        request: EnvironmentResourcesCheckRequest,
    ): RpcResult<EnvironmentResourcesCheckValue> = callRequest("workspace/checkResources", request)

    /** `workspace/delete` — removes one registration (never touches directory or logs). */
    suspend fun workspaceDelete(request: WorkspaceDeleteRequest): RpcResult<WorkspaceDeleteValue> =
        callRequest("workspace/delete", request)

    /** `workspace/insertBefore` — moves one workspace within the registry display order. */
    suspend fun workspaceInsertBefore(request: WorkspaceInsertBeforeRequest): RpcResult<WorkspaceOrderValue> =
        callRequest("workspace/insertBefore", request)

    /** `workspace/insertSessionBefore` — moves an accounted session within its workspace's order. */
    suspend fun workspaceInsertSessionBefore(
        request: WorkspaceInsertSessionBeforeRequest,
    ): RpcResult<WorkspaceValue> = callRequest("workspace/insertSessionBefore", request)

    /** `workspace/archiveSession` — adds one session to the registry-global archive set. */
    suspend fun workspaceArchiveSession(
        request: WorkspaceArchiveSessionRequest,
    ): RpcResult<WorkspaceArchiveValue> = callRequest("workspace/archiveSession", request)

    /**
     * `workspace/archiveAllSessions` — archives every unarchived Session of one Workspace.
     *
     * Refused as `workspace/sessions-active` without a write while any of them still runs. Harness
     * 0.2.3 registered the route; older Hosts answer 404, which surfaces as `capability-unavailable`
     * for the caller to read as "no such verb" rather than as a failed archive.
     */
    suspend fun workspaceArchiveAllSessions(
        workspaceId: String,
    ): RpcResult<WorkspaceArchiveAllSessionsValue> =
        callRequest("workspace/archiveAllSessions", WorkspaceArchiveAllSessionsRequest(workspaceId))

    /** Pin one known session; the response is the authoritative ordered pin set. */
    suspend fun workspacePinSession(sessionId: String): RpcResult<WorkspacePinValue> =
        callRequest("workspace/pinSession", WorkspacePinSessionRequest(sessionId))

    /** Remove a session pin; the response is the authoritative ordered pin set. */
    suspend fun workspaceUnpinSession(sessionId: String): RpcResult<WorkspacePinValue> =
        callRequest("workspace/unpinSession", WorkspaceUnpinSessionRequest(sessionId))

    /**
     * Probe a read-only GET route without a resource ID. A registered parameterized route rejects
     * missing coordinates with 400; an unregistered route returns 404. Unlike probing a fabricated
     * session/seq, this cannot mistake an expired resource for an absent API. Other failures are
     * inconclusive and must not be interpreted as missing capability.
     */
/** Compiled once: the probe route is validated on every call. */
private val ROUTE_SEGMENT = Regex("[A-Za-z][A-Za-z0-9._/-]*")

    suspend fun probeGetRoute(route: String): RpcResult<Boolean> {
        require(ROUTE_SEGMENT.matches(route) && !route.contains(".."))
        return try {
            transport.download("/api/$route") { _, _, _ -> Unit }
            RpcResult.Ok(true)
        } catch (e: RpcTransportException) {
            when (e.status) {
                400 -> RpcResult.Ok(true)
                404 -> RpcResult.Ok(false)
                else -> RpcResult.Err(transportError(e))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RpcResult.Err(notAHarness("route probe failed: ${e.message}"))
        }
    }

    /** Fetch one changed-files summary from the authenticated deliverables route. */
    suspend fun changesSummary(sessionId: String, seq: Long): RpcResult<ChangesSummary> =
        nonEnvelopeGet("/api/changes.summary?sessionId=${encodeQueryComponent(sessionId)}&seq=$seq", ChangesSummary.serializer())

    /** Fetch one changed file's host-computed diff. */
    suspend fun changesDiff(sessionId: String, seq: Long, index: Int): RpcResult<ChangesDiff> =
        when (val result = nonEnvelopeGet("/api/changes.diff?sessionId=${encodeQueryComponent(sessionId)}&seq=$seq&index=$index", ChangesDiffResponse.serializer())) {
            is RpcResult.Err -> result
            is RpcResult.Ok -> RpcResult.Ok(result.value.toChangesDiff())
        }

    private fun ChangesDiffResponse.toChangesDiff(): ChangesDiff = when (kind) {
        "text" -> ChangesDiff.Text(path, display, before == true, after == true, coarse == true, hunks)
        else -> ChangesDiff.Unavailable(kind, path, display)
    }

    private suspend fun <T> nonEnvelopeGet(path: String, serializer: KSerializer<T>): RpcResult<T> = try {
        val body = transport.download(path) { _, _, input -> input.bufferedReader().use { it.readText() } }
        RpcResult.Ok(decodeFromJsonElement(serializer, WireJson.parseToJsonElement(body)))
    } catch (e: RpcTransportException) {
        RpcResult.Err(transportError(e))
    } catch (e: Exception) {
        RpcResult.Err(notAHarness("route response decode failed: ${e.message}"))
    }

    /** `workspace/unarchiveSession` — idempotently removes one session from the archive set. */
    suspend fun workspaceUnarchiveSession(
        request: WorkspaceUnarchiveSessionRequest,
    ): RpcResult<WorkspaceArchiveValue> = callRequest("workspace/unarchiveSession", request)

    // ------------------------------------------------------------------ skills

    /** `skills/list` — lists the user-invocable skill catalog for the session's project. */
    suspend fun skillList(request: SkillListRequest): RpcResult<SkillListValue> =
        callRequest("skills/list", request)

    // ------------------------------------------------------------------ agent presets

    /** `agentPresets/list` — lists the agent-preset roster. */
    suspend fun agentPresetList(): RpcResult<AgentPresetListValue> = callEmpty("agentPresets/list")

    /** `agentPresets/select` — selects the agent preset for a session (blank sessions only). */
    suspend fun agentPresetSelect(sessionId: String, agentPreset: String): RpcResult<String> =
        call(
            "agentPresets/select",
            args {
                put("agentId", JsonPrimitive(sessionId))
                put("agentPreset", JsonPrimitive(agentPreset))
            },
            String.serializer(),
        )

    /** `agentPresets/label` — display metadata for the preset a Session records. */
    suspend fun agentPresetLabel(sessionId: String): RpcResult<AgentPresetLabel?> =
        call(
            "agentPresets/label",
            args { put("agentId", JsonPrimitive(sessionId)) },
            AgentPresetLabel.serializer().nullable,
        )

    /** `agentPresets/read` — reads one preset's source document. */
    suspend fun agentPresetRead(agentPreset: String): RpcResult<AgentPresetDocument> =
        call("agentPresets/read", args { put("agentPreset", JsonPrimitive(agentPreset)) })

    /** `agentPresets/copy` — copies one preset into a new user preset. */
    suspend fun agentPresetCopy(from: String, id: String, name: String? = null): RpcResult<JsonElement> =
        call(
            "agentPresets/copy",
            args {
                put("from", JsonPrimitive(from))
                put("id", JsonPrimitive(id))
                if (name != null) put("name", JsonPrimitive(name))
            },
        )

    /** `agentPresets/deletePreset` — removes a user preset. */
    suspend fun agentPresetRemove(id: String): RpcResult<JsonElement> =
        call("agentPresets/deletePreset", args { put("id", JsonPrimitive(id)) })

    /**
     * `settings/openAgentPresetDirectory` — opens a user preset's directory on the host desktop.
     *
     * Owned by the settings controller rather than the preset service, because selecting an
     * authorized filesystem target is a settings concern; the browser never names the path.
     */
    suspend fun agentPresetOpenDirectory(agentPreset: String): RpcResult<JsonElement> =
        call("settings/openAgentPresetDirectory", args { put("agentPreset", JsonPrimitive(agentPreset)) })

    /** `settings/canOpenAgentPresetDirectory` — whether native opening is available. */
    suspend fun settingsCanOpenAgentPresetDirectory(): RpcResult<Boolean> =
        call("settings/canOpenAgentPresetDirectory", JsonObject(emptyMap()), Boolean.serializer())

    // ------------------------------------------------------------------ agent teams

    /**
     * `agentTeams/setEnabled` — save a root Session's Team selection.
     *
     * The service answers void, so the caller reads the resulting value back from the Session's
     * `agentTeam` projection instead of this reply.
     */
    suspend fun agentTeamSetEnabled(sessionId: String, enabled: Boolean): RpcResult<JsonElement> =
        call(
            "agentTeams/setEnabled",
            args {
                put("agentId", JsonPrimitive(sessionId))
                put("enabled", JsonPrimitive(enabled))
            },
            JsonElement.serializer(),
        )

    // ------------------------------------------------------------------ goals

    /** `goals/create` — create and arm a goal. */
    suspend fun goalCreate(sessionId: String, request: JsonElement): RpcResult<JsonElement> =
        call(
            "goals/create",
            args {
                put("agentId", JsonPrimitive(sessionId))
                put("request", request)
            },
        )

    /** `goals/edit` — edit objective and/or round cap without changing phase. */
    suspend fun goalEdit(sessionId: String, ref: GoalRef, request: JsonElement): RpcResult<GoalView> =
        call(
            "goals/edit",
            args {
                put("agentId", JsonPrimitive(sessionId))
                put("ref", encodeToJsonElement(GoalRef.serializer(), ref))
                put("request", request)
            },
        )

    /** `goals/pause` — pause an active goal and disarm automatic continuation. */
    suspend fun goalPause(sessionId: String, ref: GoalRef): RpcResult<GoalView> =
        goalControl("goals/pause", sessionId, ref)

    /** `goals/resume` — resume and arm a stopped goal. */
    suspend fun goalResume(sessionId: String, ref: GoalRef): RpcResult<GoalView> =
        goalControl("goals/resume", sessionId, ref)

    /** `goals/complete` — mark a current non-complete goal complete and disarm it. */
    suspend fun goalComplete(sessionId: String, ref: GoalRef): RpcResult<GoalView> =
        goalControl("goals/complete", sessionId, ref)

    /** `goals/clear` — clear the current goal, retaining a durable tombstone and history. */
    suspend fun goalClear(sessionId: String, ref: GoalRef): RpcResult<GoalRef> =
        call(
            "goals/clear",
            args {
                put("agentId", JsonPrimitive(sessionId))
                put("ref", encodeToJsonElement(GoalRef.serializer(), ref))
            },
        )

    /** The three goal verbs that take exactly an agent and a ref and answer the updated view. */
    private suspend fun goalControl(endpoint: String, sessionId: String, ref: GoalRef): RpcResult<GoalView> =
        call(
            endpoint,
            args {
                put("agentId", JsonPrimitive(sessionId))
                put("ref", encodeToJsonElement(GoalRef.serializer(), ref))
            },
        )

    // ------------------------------------------------------------------ web search providers

    /** `web/listProviders` — registered search and fetch providers for the Web search settings page. */
    suspend fun webListProviders(): RpcResult<WebProviderList> = callEmpty("web/listProviders")

    // ------------------------------------------------------------------ plugin settings APIs

    /** `speech/configure` — persist the recognition provider and language preferences. */
    suspend fun speechConfigure(providerId: String? = null, language: String? = null): RpcResult<JsonElement> =
        call("speech/configure", buildJsonObject {
            put("patch", buildJsonObject {
                if (providerId != null) put("providerId", JsonPrimitive(providerId))
                if (language != null) put("language", JsonPrimitive(language))
            })
        })

    /** `speech/prepare` — start or join the Host-owned model preparation task. */
    suspend fun speechPrepare(providerId: String): RpcResult<JsonElement> =
        call("speech/prepare", buildJsonObject { put("providerId", JsonPrimitive(providerId)) })

    /** `speech/cancelPreparation` — cancel a provider's preparation task. */
    suspend fun speechCancelPreparation(providerId: String): RpcResult<JsonElement> =
        call("speech/cancelPreparation", buildJsonObject { put("providerId", JsonPrimitive(providerId)) })

    /** `readAloud/configure` — save the voice later readings use. */
    suspend fun readAloudConfigure(voice: String): RpcResult<JsonElement> =
        call("readAloud/configure", buildJsonObject {
            put("selection", buildJsonObject { put("voice", JsonPrimitive(voice)) })
        })

    /** `cotTranslation/limits` — eligible translation providers and accepted preferences. */
    suspend fun cotTranslationLimits(): RpcResult<CotTranslationSnapshot> =
        callEmpty("cotTranslation/limits")

    // ------------------------------------------------------------------ settings

    /** `settings/describe` — describes the configuration-plane namespaces. */
    suspend fun settingsDescribe(): RpcResult<SettingsDescribeValue> = callEmpty("settings/describe")

    /** `settings/openSettingsDocument` — opens the settings document on the host desktop. */
    suspend fun settingsOpenDocument(): RpcResult<JsonElement> = callEmpty("settings/openSettingsDocument")

    /**
     * `settings/update` — patches one namespace's effective value (CAS on `expectedRevision`).
     *
     * Flat arguments now: 0.1.1 wrapped these three in a request object.
     */
    suspend fun settingsUpdate(
        ns: String,
        patch: JsonObject,
        expectedRevision: Int? = null,
    ): RpcResult<SettingsNamespaceView> =
        call(
            "settings/update",
            args {
                put("ns", JsonPrimitive(ns))
                put("patch", patch)
                if (expectedRevision != null) put("expectedRevision", JsonPrimitive(expectedRevision))
            },
        )

    /** `settings/replace` — replaces one namespace's section wholesale (CAS on `expectedRevision`). */
    suspend fun settingsReplace(
        ns: String,
        section: JsonObject,
        expectedRevision: Int? = null,
    ): RpcResult<SettingsNamespaceView> =
        call(
            "settings/replace",
            args {
                put("ns", JsonPrimitive(ns))
                put("section", section)
                if (expectedRevision != null) put("expectedRevision", JsonPrimitive(expectedRevision))
            },
        )

    /** `settings/mutate` — applies path-addressed ops to one namespace (CAS on `expectedRevision`). */
    suspend fun settingsMutate(
        ns: String,
        ops: List<SettingsPathOpView>,
        expectedRevision: Long? = null,
    ): RpcResult<SettingsNamespaceView> =
        call(
            "settings/mutate",
            args {
                put("ns", JsonPrimitive(ns))
                put("ops", encodeToJsonElement(ListSerializer(SettingsPathOpView.serializer()), ops))
                if (expectedRevision != null) put("expectedRevision", JsonPrimitive(expectedRevision))
            },
        )

    // ------------------------------------------------------------------ credentials

    /**
     * `credentials/describe` — describes credential slots by reference name.
     *
     * Takes a bare `refs` array and answers a map keyed by reference, where 0.1.1 exchanged
     * request and value objects.
     */
    suspend fun credentialsDescribe(refs: List<String>): RpcResult<Map<String, CredentialInfo>> =
        call(
            "credentials/describe",
            args { put("refs", encodeToJsonElement(ListSerializer(String.serializer()), refs)) },
        )

    /** `credentials/set` — writes one credential value (the one direction a value crosses this wire). */
    suspend fun credentialsSet(ref: String, value: String): RpcResult<JsonElement> =
        call(
            "credentials/set",
            args {
                put("ref", JsonPrimitive(ref))
                put("value", JsonPrimitive(value))
            },
        )

    /** `credentials/unset` — clears one credential slot. */
    suspend fun credentialsUnset(ref: String): RpcResult<JsonElement> =
        call("credentials/unset", args { put("ref", JsonPrimitive(ref)) })

    // ------------------------------------------------------------------ llm

    /**
     * `llm/listProviders` — the live provider routes.
     *
     * 0.1.1's `llm.providers` answered live and configurable rows together; they are two calls
     * now, and the client joins them.
     */
    suspend fun llmListProviders(): RpcResult<List<LlmProviderInfo>> =
        call("llm/listProviders", JsonObject(emptyMap()), ListSerializer(LlmProviderInfo.serializer()))

    /** `llm/listConfigurableProviders` — the routes an operator may configure. */
    suspend fun llmListConfigurableProviders(): RpcResult<List<LlmConfigurableProvider>> =
        call(
            "llm/listConfigurableProviders",
            JsonObject(emptyMap()),
            ListSerializer(LlmConfigurableProvider.serializer()),
        )

    /** `llm/discoverModels` — interrogates a draft provider endpoint for its model listing. */
    suspend fun llmDiscoverModels(
        settingsNs: String,
        request: LlmModelDiscoveryRequest,
    ): RpcResult<List<LlmDiscoveredModel>> =
        call(
            "llm/discoverModels",
            args {
                put("settingsNs", JsonPrimitive(settingsNs))
                put("request", encodeToJsonElement(LlmModelDiscoveryRequest.serializer(), request))
            },
            ListSerializer(LlmDiscoveredModel.serializer()),
        )

    // ------------------------------------------------------------------ commands / inventory

    /**
     * `commands/list` — the session's slash-command catalog.
     * An invalid successful response is a protocol failure, not an empty catalog.
     * A harness without a command registry answers 404, which surfaces as `capability-unavailable`.
     */
    suspend fun commandsList(sessionId: String): RpcResult<List<CommandDescriptor>> {
        return when (val result = call<JsonElement>("commands/list", args { put("agentId", JsonPrimitive(sessionId)) })) {
            is RpcResult.Ok -> {
                val rows = result.value as? JsonArray
                    ?: return RpcResult.Err(notAHarness("commands/list response must be an array"))
                val commands = ArrayList<CommandDescriptor>(rows.size)
                for ((index, row) in rows.withIndex()) {
                    val command = try {
                        decodeFromJsonElement(CommandDescriptor.serializer(), row)
                    } catch (e: Exception) {
                        return RpcResult.Err(notAHarness("commands/list row $index is invalid: ${e.message}"))
                    }
                    commands.add(command)
                }
                RpcResult.Ok(commands)
            }
            is RpcResult.Err -> result
        }
    }

    /**
     * `commands/execute` — runs one complete slash-command line against the session's agent.
     *
     * [sessionPrompt] does not execute a leading-slash line — it hands it to the model as text —
     * so this is the only command write path; the composer adjudicates first.
     *
     * The third argument is named after the host method's own parameter, `submittedAttachments`,
     * because the gateway matches args by parameter name. Through 0.1.2 it was `images` and took
     * bare image objects; 0.1.3 renamed it when files joined, and every member now carries a
     * `type`. It is sent unconditionally, empty or not, because the gateway refuses a missing key
     * as readily as an unexpected one.
     */
    suspend fun commandsExecute(
        sessionId: String,
        line: String,
        attachments: List<CommandSubmitAttachment> = emptyList(),
        /** Compatibility with harnesses whose descriptor still calls this field `images`. */
        legacyImagesField: Boolean = false,
    ): RpcResult<JsonElement> {
        val result = commandsExecuteWithField(sessionId, line, attachments, legacyImagesField)
        if (!legacyImagesField && result is RpcResult.Err &&
            // Gateway releases differ in whether quoted field names remain JSON-escaped in the
            // decoded diagnostic. The field names, unlike punctuation, are stable compatibility
            // evidence for retrying the legacy shape.
            result.error.message.contains("images") &&
            result.error.message.contains("submittedAttachments")) {
            return commandsExecuteWithField(sessionId, line, attachments, legacyImagesField = true)
        }
        return result
    }

    private suspend fun commandsExecuteWithField(
        sessionId: String,
        line: String,
        attachments: List<CommandSubmitAttachment>,
        legacyImagesField: Boolean,
    ): RpcResult<JsonElement> = call(
        "commands/execute",
        args {
            put("agentId", JsonPrimitive(sessionId))
            put("line", JsonPrimitive(line))
            if (legacyImagesField) {
                put(
                    "images",
                    encodeToJsonElement(
                        ListSerializer(EncodedImageAttachment.serializer()),
                        attachments.mapNotNull { it as? CommandSubmitAttachment.Image }
                            .map { EncodedImageAttachment(it.mediaType, it.data, it.name) },
                    ),
                )
            } else {
                put(
                    "submittedAttachments",
                    encodeToJsonElement(ListSerializer(CommandSubmitAttachment.serializer()), attachments),
                )
            }
        },
    )

    // ------------------------------------------------------------------ file uploads

    /**
     * `fileUploads/upload` — stage one file for a session from canonical base64 bytes.
     *
     * The Remote form of the upload, which the web client uses only as a fallback for exact
     * bytes; the streaming route ([uploadFileBinary]) is the ordinary path. It exists here for
     * the same reason: a deployment or relay that does not forward the raw-byte route still has
     * an envelope path to the same receipt. Bounded by the RPC body cap (300 MiB after base64),
     * and by what a phone will hold in memory, so callers keep it to small files.
     */
    suspend fun fileUploadEncoded(
        sessionId: String,
        request: EncodedFileUploadRequest,
    ): RpcResult<FileUploadValue> = call(
        "fileUploads/upload",
        args {
            put("agentId", JsonPrimitive(sessionId))
            put("request", encodeToJsonElement(EncodedFileUploadRequest.serializer(), request))
        },
    )

    /**
     * `POST /api/session/uploadFileBinary` — stage one file for a session by streaming its bytes.
     *
     * Harness 0.1.3's one non-envelope write route: an `application/octet-stream` body with the
     * session id and optional display name in the query, answered with HTTP 200 and a bare
     * `{ok, value|error}` result rather than a response envelope. The host writes the bytes
     * verbatim and answers with a receipt that a later `session/prompt` or `commands/execute`
     * cites by [FileUploadValue.receiptId]; the bytes themselves never ride a prompt.
     *
     * A carrier 404 means no route claimed the path — a deployment that composes no file-upload
     * service, or a relay that does not proxy it — and surfaces as `capability-unavailable` so a
     * caller can fall back to [fileUploadEncoded].
     */
    suspend fun uploadFileBinary(
        sessionId: String,
        name: String?,
        contentLength: Long,
        body: InputStream,
        onProgress: ((sent: Long) -> Unit)? = null,
    ): RpcResult<FileUploadValue> {
        val query = "sessionId=${encodeQueryComponent(sessionId)}" +
            if (name != null) "&name=${encodeQueryComponent(name)}" else ""
        return try {
            val response = transport.upload(
                "$FILE_UPLOAD_PATH?$query",
                "application/octet-stream",
                contentLength,
                body,
                onProgress,
            )
            when (val result = decodeFromJsonElement(RpcResultJsonSerializer, WireJson.parseToJsonElement(response.body))) {
                is RpcResult.Ok -> try {
                    RpcResult.Ok(decodeFromJsonElement(FileUploadValue.serializer(), result.value))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    RpcResult.Err(notAHarness("upload value decode failed: ${e.message}"))
                }
                is RpcResult.Err -> result
            }
        } catch (e: RpcTransportException) {
            RpcResult.Err(transportError(e))
        } catch (e: SerializationException) {
            RpcResult.Err(notAHarness("upload result decode failed: ${e.message}"))
        } catch (e: IllegalArgumentException) {
            RpcResult.Err(notAHarness(e.message ?: "invalid upload result"))
        }
    }

    /**
     * `pluginInventory/list` — the host's composed-plugin inventory (read-only).
     *
     * Rows are decoded individually, as in [commandsList]: a future `fiberPhase` this build has
     * never heard of should cost that one row, not the whole list. A deployment that does not
     * compose the inventory plugin answers 404, which surfaces as `capability-unavailable` and is
     * the caller's cue to hide the section rather than report a failure.
     */
    suspend fun pluginInventoryList(): RpcResult<PluginInventorySnapshot> =
        when (val result = callEmpty<JsonElement>("pluginInventory/list")) {
            is RpcResult.Ok -> {
                val entries = (result.value as? JsonObject)?.get("entries") as? JsonArray
                RpcResult.Ok(
                    PluginInventorySnapshot(
                        entries = entries.orEmpty().mapNotNull { row ->
                            runCatching {
                                decodeFromJsonElement(PluginInventoryEntry.serializer(), row)
                            }.getOrNull()
                        },
                        managementAvailable = ((result.value as? JsonObject)?.get("managementAvailable")
                            as? JsonPrimitive)?.booleanOrNull == true,
                    ),
                )
            }
            is RpcResult.Err -> result
        }

    /** Host-authoritative managed profile; the same RPCs serve every connection transport. */
    suspend fun listPluginManagerBundles(): RpcResult<List<PluginManagerBundleInfo>> =
        callEmpty("pluginManager/listBundles")

    suspend fun listPluginManagerPlugins(): RpcResult<List<PluginManagerPluginInfo>> =
        callEmpty("pluginManager/listPlugins")

    suspend fun setPluginManagerBundleEnabled(name: String, enabled: Boolean): RpcResult<PluginManagerChangeResult> =
        call("pluginManager/setBundleEnabled", args {
            put("name", JsonPrimitive(name))
            put("enabled", JsonPrimitive(enabled))
        })

    /** id is the entryId from listPlugins, not its patchId. */
    suspend fun setPluginManagerPluginEnabled(entryId: String, enabled: Boolean): RpcResult<PluginManagerChangeResult> =
        call("pluginManager/setPluginEnabled", args {
            put("id", JsonPrimitive(entryId))
            put("enabled", JsonPrimitive(enabled))
        })

    /** Read the Host's configured/fallback registries and pnpm's resolved registry without guessing locally. */
    suspend fun pluginManagerRegistries(): RpcResult<PluginManagerRegistries> =
        callEmpty("pluginManager/registries")

    /** Registry is absent by default; usePnpmRegistry sends explicit JSON null instead. */
    private fun pluginManagerRegistryOptions(registry: String?, usePnpmRegistry: Boolean): JsonObject =
        buildJsonObject {
            if (usePnpmRegistry) put("registry", JsonNull)
            else if (registry != null) put("registry", JsonPrimitive(registry))
        }

    /** Inspect a spec through the Host before requesting installation; inspection is not approval. */
    suspend fun inspectPluginManagerBundle(
        spec: String,
        registry: String? = null,
        usePnpmRegistry: Boolean = false,
    ): RpcResult<PluginManagerSpecInspection> = call("pluginManager/inspect", args {
        put("spec", JsonPrimitive(spec))
        val options = pluginManagerRegistryOptions(registry, usePnpmRegistry)
        if (options.isNotEmpty()) put("options", options)
    })

    /**
     * Host-authoritative installation; the call returns its final ChangeResult, not a pending id.
     * A caller-provided requestId allows concurrent cancellation and lost-reply recovery. The
     * caller must never populate approvedBuilds without explicit approval of Host pendingBuilds.
     */
    suspend fun installPluginManagerBundle(
        spec: String,
        options: PluginManagerInstallOptions = PluginManagerInstallOptions(),
    ): RpcResult<PluginManagerChangeResult> = call("pluginManager/installBundle", args {
        put("spec", JsonPrimitive(spec))
        val wireOptions = buildJsonObject {
            if (options.enabled != null) put("enabled", JsonPrimitive(options.enabled))
            if (options.saveExact != null) put("saveExact", JsonPrimitive(options.saveExact))
            if (options.requestId != null) put("requestId", JsonPrimitive(options.requestId))
            if (options.approvedBuilds != null) put(
                "approvedBuilds",
                encodeToJsonElement(ListSerializer(String.serializer()), options.approvedBuilds),
            )
            if (options.usePnpmRegistry) put("registry", JsonNull)
            else if (options.registry != null) put("registry", JsonPrimitive(options.registry))
        }
        if (wireOptions.isNotEmpty()) put("options", wireOptions)
    })

    /** Recover a settled installation after a lost reply; null means the Host knows no result for this id. */
    suspend fun waitForPluginManagerInstall(requestId: String): RpcResult<PluginManagerChangeResult?> =
        call("pluginManager/waitForInstall", args { put("requestId", JsonPrimitive(requestId)) })

    /** Cancellation is final only if the Host answers status=cancelled after restoring files. */
    suspend fun cancelPluginManagerInstall(requestId: String): RpcResult<PluginManagerInstallCancellation> =
        call("pluginManager/cancelInstall", args { put("requestId", JsonPrimitive(requestId)) })

    suspend fun removePluginManagerBundle(name: String): RpcResult<PluginManagerChangeResult> =
        call("pluginManager/removeBundle", args { put("name", JsonPrimitive(name)) })

    suspend fun listPluginManagerVersions(
        name: String,
        registry: String? = null,
        usePnpmRegistry: Boolean = false,
    ): RpcResult<PluginManagerVersionList> = call("pluginManager/listVersions", args {
        put("name", JsonPrimitive(name))
        val options = pluginManagerRegistryOptions(registry, usePnpmRegistry)
        if (options.isNotEmpty()) put("options", options)
    })

    /** Version and eligibility come from listVersions, but the Host remains final authority. */
    suspend fun updatePluginManagerBundle(
        name: String,
        version: String,
        registry: String? = null,
        requestId: String? = null,
        usePnpmRegistry: Boolean = false,
    ): RpcResult<PluginManagerUpdateResult> = call("pluginManager/updateBundle", args {
        put("name", JsonPrimitive(name))
        put("version", JsonPrimitive(version))
        val options = buildJsonObject {
            if (usePnpmRegistry) put("registry", JsonNull)
            else if (registry != null) put("registry", JsonPrimitive(registry))
            if (requestId != null) put("requestId", JsonPrimitive(requestId))
        }
        if (options.isNotEmpty()) put("options", options)
    })

    suspend fun listPluginManagerVersionExemptions(): RpcResult<PluginManagerVersionExemptions> =
        callEmpty("pluginManager/listVersionExemptions")

    /** Only explicit per-version risk consent may set acceptRisk=true for enabling an exemption. */
    suspend fun setPluginManagerVersionExemption(
        packageVersion: String,
        runtimeVersion: String,
        enabled: Boolean,
        acceptRisk: Boolean = false,
    ): RpcResult<PluginManagerChangeResult> = call("pluginManager/setVersionExemption", args {
        put("packageVersion", JsonPrimitive(packageVersion))
        put("runtimeVersion", JsonPrimitive(runtimeVersion))
        put("enabled", JsonPrimitive(enabled))
        if (acceptRisk) put("acceptRisk", JsonPrimitive(true))
    })

    // ------------------------------------------------------------------ connectors / MCP servers

    /**
     * `connectors/saveServer` — save one custom MCP server row from the form.
     *
     * The service belongs to the experimental `client-ui-connectors` bundle: a Host that leaves it
     * off answers the stream `connectors/watchServers` with `gateway/invocation-unavailable`. The
     * request names the list revision it was made on; a stale one is refused as
     * `connectors/conflict` and a refused write as `connectors/refused`.
     */
    suspend fun connectorsSaveServer(
        draft: ConnectorsServerDraft,
        revision: String,
        id: String? = null,
    ): RpcResult<JsonElement> = call("connectors/saveServer", args {
        put("draft", encodeToJsonElement(ConnectorsServerDraft.serializer(), draft))
        put("revision", JsonPrimitive(revision))
        if (id != null) put("id", JsonPrimitive(id))
    })

    /** `connectors/removeServer` — remove one profile-patch row, its grant, and unused secrets. */
    suspend fun connectorsRemoveServer(id: String, revision: String): RpcResult<JsonElement> =
        call("connectors/removeServer", args {
            put("id", JsonPrimitive(id))
            put("revision", JsonPrimitive(revision))
        })

    /** `connectors/setServerEnabled` — switch one custom server row on or off through the plugin manager. */
    suspend fun connectorsSetServerEnabled(id: String, enabled: Boolean, revision: String): RpcResult<JsonElement> =
        call("connectors/setServerEnabled", args {
            put("id", JsonPrimitive(id))
            put("enabled", JsonPrimitive(enabled))
            put("revision", JsonPrimitive(revision))
        })

    /** `connectors/scanImports` — preview MCP servers held by other coding tools' user-level files. */
    suspend fun connectorsScanImports(): RpcResult<List<ConnectorsImportSource>> =
        callEmpty("connectors/scanImports")

    /** `connectors/importServers` — import previewed servers by id and digest. */
    suspend fun connectorsImportServers(picks: List<ConnectorsImportPick>): RpcResult<List<ConnectorsImportResult>> =
        call(
            "connectors/importServers",
            args { put("picks", encodeToJsonElement(ListSerializer(ConnectorsImportPick.serializer()), picks)) },
            ListSerializer(ConnectorsImportResult.serializer()),
        )

    /** `mcpManager/probe` — test one configured MCP server by its server name. */
    suspend fun mcpManagerProbe(name: String): RpcResult<McpProbeResult> =
        call("mcpManager/probe", args { put("name", JsonPrimitive(name)) })

    // ------------------------------------------------------------------ connector accounts

    /**
     * `connectorAccounts/start` — start one page action the Host's account registered.
     *
     * Returns the Host-issued operation id, which the watch stream follows; only the client that
     * started it opens the operation's authorization page.
     */
    suspend fun connectorAccountsStart(key: String, operation: String): RpcResult<String> =
        call("connectorAccounts/start", args {
            put("key", JsonPrimitive(key))
            put("operation", JsonPrimitive(operation))
        }, String.serializer())

    /** `connectorAccounts/cancel` — cancel one in-progress account operation by its Host id. */
    suspend fun connectorAccountsCancel(key: String, id: String): RpcResult<JsonElement> =
        call("connectorAccounts/cancel", args {
            put("key", JsonPrimitive(key))
            put("id", JsonPrimitive(id))
        })

    /** Permission preset catalog, introduced after the legacy projection bundled its options. */
    suspend fun permissionPresetsCatalog(): RpcResult<JsonElement> = callEmpty("permissionPresets/catalog")

    /** `fileReferences/list` — file-reference completion candidates for a composer mention. */
    suspend fun fileReferencesList(sessionId: String, query: String): RpcResult<JsonElement> =
        call(
            "fileReferences/list",
            args {
                put("agentId", JsonPrimitive(sessionId))
                put("query", JsonPrimitive(query))
            },
        )

    /** Server-ranked session-reference candidates, each carrying its exact prompt mention. */
    suspend fun sessionReferenceCandidates(sessionId: String, query: String): RpcResult<List<SessionReferenceCandidate>> =
        call(
            "sessionReferenceResolver/candidates",
            args { put("agentId", JsonPrimitive(sessionId)); put("query", JsonPrimitive(query)) },
            ListSerializer(SessionReferenceCandidate.serializer()),
        )

    // ------------------------------------------------------------------ remote events

    /**
     * Answer one pending Remote Event waterfall.
     *
     * This is what replaced `POST /api/respond`. The reply is bound to a generation by
     * [clientId] — from the current `$events` ready frame — and to one pending request by
     * [eventId]; the host refuses a reply carrying a retired generation, so an answer typed
     * before a reconnect cannot resolve a request the host has since replayed.
     *
     * A failure here is deliberately not retried: upstream fails the whole connection generation
     * on it and replays the pending event on the next one, so a client-side retry queue would
     * answer the same request twice.
     */
    suspend fun answerEvent(
        clientId: String,
        eventId: String,
        outcome: RemoteEventOutcome,
    ): RpcResult<JsonElement> = call(
        REMOTE_EVENT_RESULT_ENDPOINT,
        buildJsonObject {
            put("clientId", JsonPrimitive(clientId))
            put("eventId", JsonPrimitive(eventId))
            put("outcome", encodeToJsonElement(RemoteEventOutcome.serializer(), outcome))
        },
        JsonElement.serializer(),
    )

    // ------------------------------------------------------------------ downloads

    /**
     * `session.export` — streams the session-log ZIP.
     *
     * The harness's one non-envelope read channel, and the one route that kept its 0.1.1 shape:
     * a plain `GET` answered with an attachment, registered as an exact fetch route rather than
     * as a Remote, because a browser download manager consumes a streamed response rather than a
     * JSON result. [consume] receives the live stream and must not retain it.
     */
    suspend fun <T> sessionExport(
        sessionId: String,
        includeDescendants: Boolean = false,
        consume: (contentType: String?, contentDisposition: String?, body: InputStream) -> T,
    ): RpcResult<T> = try {
        val query = "sessionId=${encodeQueryComponent(sessionId)}" +
            if (includeDescendants) "&includeDescendants=true" else ""
        RpcResult.Ok(transport.download("/api/session.export?$query", consume))
    } catch (e: RpcTransportException) {
        RpcResult.Err(transportError(e))
    } catch (e: IOException) {
        RpcResult.Err(RpcError("internal", e.message ?: "download failed", JsonObject(emptyMap())))
    }
}
