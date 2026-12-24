package dev.dsh.mobile.mesh.core.wire.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Workspace DTOs retain legacy Host payload defaults and support the `workspace/follow` complete
 * replacement snapshot introduced by DeepSeek Harness commit 86a402200d. The frame discriminant
 * is decoded by [WorkspaceFollowFrameSerializer] in SessionHistoryDtos.kt.
 *
 * Harness 0.4.0-alpha.1 adds [EnvironmentView] beside each Workspace and `workspace/updateEnvironment`
 * plus `workspace/checkResources`; the new fields are optional here so older Hosts still decode.
 */

/** One workspace row: the record projection every workspace.* value carries. */
@Serializable
data class WorkspaceView(
    @SerialName("workspaceId") val workspaceId: String,
    /**
     * The saved environment this Workspace owns (harness 0.4.0-alpha.1); empty when an older Host
     * sent only its single `path` directory.
     */
    @SerialName("defaultEnvironmentId") val defaultEnvironmentId: String = "",
    /**
     * Main directory of the Workspace's default environment (host-side realpath canon). Several
     * Workspaces may now share one directory, so `workspaceId` identifies a Workspace.
     */
    @SerialName("path") val path: String,
    /** Display title (defaults to the path basename at create). */
    @SerialName("title") val title: String,
    /** Sessions accounted under this workspace, in manually owned order. */
    @SerialName("sessionIds") val sessionIds: List<String> = emptyList(),
    /** ISO-8601 creation instant. */
    @SerialName("createdAt") val createdAt: String,
    /** ISO-8601 last-mutation instant. */
    @SerialName("updatedAt") val updatedAt: String,
)

/** One directory resource of a saved environment (harness 0.4.0-alpha.1). `dir` is the only kind. */
@Serializable
data class EnvironmentResource(
    @SerialName("kind") val kind: String = "dir",
    @SerialName("path") val path: String,
)

/** One saved environment: the ordered resources of a Workspace, the main directory first. */
@Serializable
data class EnvironmentView(
    @SerialName("environmentId") val environmentId: String,
    @SerialName("resources") val resources: List<EnvironmentResource> = emptyList(),
    @SerialName("createdAt") val createdAt: String = "",
    @SerialName("updatedAt") val updatedAt: String = "",
)

// ---- workspace.* request payloads ----

/** Request payload of `workspace.create`: the existing directory to adopt. */
@Serializable
data class WorkspaceCreateRequest(
    @SerialName("path") val path: String,
)

/** Request payload of `workspace.rename`. */
@Serializable
data class WorkspaceRenameRequest(
    @SerialName("workspaceId") val workspaceId: String,
    @SerialName("title") val title: String,
)

/** Request payload of `workspace.delete`. */
@Serializable
data class WorkspaceDeleteRequest(
    @SerialName("workspaceId") val workspaceId: String,
)

/** Request payload of `workspace.insertBefore` (anchor omitted = append to end). */
@Serializable
data class WorkspaceInsertBeforeRequest(
    @SerialName("workspaceId") val workspaceId: String,
    @SerialName("beforeWorkspaceId") val beforeWorkspaceId: String? = null,
)

/** Request payload of `workspace.insertSessionBefore` (anchor omitted = append to end). */
@Serializable
data class WorkspaceInsertSessionBeforeRequest(
    @SerialName("workspaceId") val workspaceId: String,
    @SerialName("sessionId") val sessionId: String,
    @SerialName("beforeSessionId") val beforeSessionId: String? = null,
)

/** Request payload of `workspace.archiveSession`. */
@Serializable
data class WorkspaceArchiveSessionRequest(
    @SerialName("sessionId") val sessionId: String,
)

/** Request payload of idempotent `workspace.unarchiveSession`. */
@Serializable
data class WorkspaceUnarchiveSessionRequest(
    @SerialName("sessionId") val sessionId: String,
)

/**
 * Request payload of `workspace/archiveAllSessions` (harness 0.2.3).
 *
 * Older Hosts do not register the route at all, so a caller treats a 404 as "this generation has
 * no such verb" rather than as a failure.
 */
@Serializable
data class WorkspaceArchiveAllSessionsRequest(
    @SerialName("workspaceId") val workspaceId: String,
)

/** Request payloads of optional `workspace/pinSession` and `workspace/unpinSession`. */
@Serializable
data class WorkspacePinSessionRequest(@SerialName("sessionId") val sessionId: String)

@Serializable
data class WorkspaceUnpinSessionRequest(@SerialName("sessionId") val sessionId: String)

/** Server-owned pin order, most recently pinned first. */
@Serializable
data class WorkspacePinValue(@SerialName("pinnedSessionIds") val pinnedSessionIds: List<String>)

/** Request payload of `workspace/updateEnvironment` (harness 0.4.0-alpha.1). */
@Serializable
data class EnvironmentUpdateRequest(
    @SerialName("environmentId") val environmentId: String,
    /** Complete replacement list, at least one, with the main directory first. */
    @SerialName("resources") val resources: List<EnvironmentResource> = emptyList(),
)

/** Value of `workspace/updateEnvironment`. */
@Serializable
data class EnvironmentValue(
    @SerialName("environment") val environment: EnvironmentView,
)

/** Request payload of `workspace/checkResources` (harness 0.4.0-alpha.1). */
@Serializable
data class EnvironmentResourcesCheckRequest(
    @SerialName("resources") val resources: List<EnvironmentResource> = emptyList(),
)

/** Value of `workspace/checkResources`: resources unavailable on this Host, in request order. */
@Serializable
data class EnvironmentResourcesCheckValue(
    @SerialName("unavailable") val unavailable: List<EnvironmentResource> = emptyList(),
)

// ---- workspace.* response values ----

/** Complete reconnect baseline carried by `workspace/follow`. */
@Serializable
data class WorkspaceBaseline(
    @SerialName("items") val items: List<WorkspaceView> = emptyList(),
    /** Default environment of each Workspace in [items], in the same order (0.4.0-alpha.1). */
    @SerialName("environments") val environments: List<EnvironmentView> = emptyList(),
    @SerialName("archivedSessionIds") val archivedSessionIds: List<String> = emptyList(),
    /** Absent on older Hosts that have no pin methods. */
    @SerialName("pinnedSessionIds") val pinnedSessionIds: List<String> = emptyList(),
)

/** Value of `workspace.list`. */
@Serializable
data class WorkspaceListValue(
    @SerialName("items") val items: List<WorkspaceView> = emptyList(),
    @SerialName("archivedSessionIds") val archivedSessionIds: List<String> = emptyList(),
)

/** Value of `workspace.create`. */
@Serializable
data class WorkspaceCreateValue(
    @SerialName("workspace") val workspace: WorkspaceView,
    @SerialName("created") val created: Boolean,
)

/** Value of `workspace.rename`. */
@Serializable
data class WorkspaceRenameValue(
    @SerialName("workspace") val workspace: WorkspaceView,
)

/** Value of `workspace.delete`. */
@Serializable
data class WorkspaceDeleteValue(
    @SerialName("deleted") val deleted: Boolean = true,
)

/** Value of `workspace.insertBefore`: the complete durable display order. */
@Serializable
data class WorkspaceInsertBeforeValue(
    @SerialName("workspaceIds") val workspaceIds: List<String> = emptyList(),
)

/** Value of `workspace.insertSessionBefore`. */
@Serializable
data class WorkspaceInsertSessionBeforeValue(
    @SerialName("workspace") val workspace: WorkspaceView,
)

/** Value of `workspace.archiveSession`: the full updated archive set. */
@Serializable
data class WorkspaceArchiveSessionValue(
    @SerialName("archivedSessionIds") val archivedSessionIds: List<String> = emptyList(),
)

// ============================================================================================
// harness 0.1.2 values
// ============================================================================================

/** Value of `workspace/rename` and `workspace/insertSessionBefore`. */
@Serializable
data class WorkspaceValue(
    @SerialName("workspace") val workspace: WorkspaceView,
)

/**
 * Value of `workspace/insertBefore`: the complete registry order after the mutation.
 *
 * Complete rather than a delta, and authoritative: the client replaces its order with this
 * rather than inferring one from the sequence of upserts it happened to observe.
 */
@Serializable
data class WorkspaceOrderValue(
    @SerialName("workspaceIds") val workspaceIds: List<String> = emptyList(),
)

/** Value of `workspace/archiveSession`: the complete registry-global archived set. */
@Serializable
data class WorkspaceArchiveValue(
    @SerialName("archivedSessionIds") val archivedSessionIds: List<String> = emptyList(),
)

/**
 * Value of `workspace/archiveAllSessions`: the complete resulting archive set, plus the Sessions
 * this call archived in Workspace order (empty when every member was already archived).
 *
 * The Host drops those Sessions' pins in the same durable write, so the archive set alone does not
 * describe the new state — a caller mirroring pins must also clear the newly archived ones.
 */
@Serializable
data class WorkspaceArchiveAllSessionsValue(
    @SerialName("archivedSessionIds") val archivedSessionIds: List<String> = emptyList(),
    @SerialName("newlyArchivedSessionIds") val newlyArchivedSessionIds: List<String> = emptyList(),
)
