package dev.dsh.mobile.mesh.data

import android.util.Base64
import android.util.Log
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.connection.missingUnaryRemoteEndpoint
import dev.dsh.mobile.mesh.core.schedule.enabledTaskCountsByDeliverySession
import dev.dsh.mobile.mesh.core.session.AssistantLiveState
import dev.dsh.mobile.mesh.core.session.ChatBlock
import dev.dsh.mobile.mesh.core.session.ConversationSnapshot
import dev.dsh.mobile.mesh.core.session.UserMessageNode
import dev.dsh.mobile.mesh.core.session.EventFold
import dev.dsh.mobile.mesh.core.session.JobOutputBuffer
import dev.dsh.mobile.mesh.core.session.JobOutputSnapshot
import dev.dsh.mobile.mesh.core.session.QueueItem
import dev.dsh.mobile.mesh.core.session.SessionEventEnvelope
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.RemoteStreamException
import dev.dsh.mobile.mesh.core.wire.decodeFromJsonElement
import dev.dsh.mobile.mesh.core.wire.dto.APPROVAL_REQUEST_EVENT
import dev.dsh.mobile.mesh.core.wire.dto.AgentPresetListValue
import dev.dsh.mobile.mesh.core.wire.dto.AgentPresetLabel
import dev.dsh.mobile.mesh.core.wire.dto.ApprovalOutcome
import dev.dsh.mobile.mesh.core.wire.dto.ApprovalRequestEvent
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionAnswer
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionIntent
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionItem
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionRequestEvent
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionWait
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionConnectProgress
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionHost
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionListing
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionSelection
import dev.dsh.mobile.mesh.core.wire.dto.UserQuestionTimeoutEvent
import dev.dsh.mobile.mesh.core.wire.dto.UserQuestionsProjectionView
import dev.dsh.mobile.mesh.core.wire.dto.CUSTOM_PRESET
import dev.dsh.mobile.mesh.core.wire.dto.CommandDescriptor
import dev.dsh.mobile.mesh.core.wire.dto.CommandSubmitAttachment
import dev.dsh.mobile.mesh.core.wire.dto.ContentBlock
import dev.dsh.mobile.mesh.core.wire.dto.ContextBreakdownView
import dev.dsh.mobile.mesh.core.wire.dto.ChangesDiff
import dev.dsh.mobile.mesh.core.wire.dto.ChangesSummary
import dev.dsh.mobile.mesh.core.wire.dto.ContextPressureView
import dev.dsh.mobile.mesh.core.wire.dto.EncodedFileUploadRequest
import dev.dsh.mobile.mesh.core.wire.dto.EncodedImageAttachment
import dev.dsh.mobile.mesh.core.wire.dto.FileUploadValue
import dev.dsh.mobile.mesh.core.wire.dto.GoalRef
import dev.dsh.mobile.mesh.core.wire.dto.GoalSnapshot
import dev.dsh.mobile.mesh.core.wire.dto.DirectoryListing
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResource
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResourcesCheckRequest
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentUpdateRequest
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentView
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dev.dsh.mobile.mesh.core.wire.dto.ImageLimitsView
import dev.dsh.mobile.mesh.core.wire.dto.ImageAttachmentRef
import dev.dsh.mobile.mesh.core.wire.dto.ImageRejection
import dev.dsh.mobile.mesh.core.wire.dto.JobView
import dev.dsh.mobile.mesh.core.wire.dto.JobListRequest
import dev.dsh.mobile.mesh.core.wire.dto.JobListFrameSerializer
import dev.dsh.mobile.mesh.core.wire.dto.JobFollowFrame
import dev.dsh.mobile.mesh.core.wire.dto.JobFollowFrameSerializer
import dev.dsh.mobile.mesh.core.wire.dto.JobFollowRequest
import dev.dsh.mobile.mesh.core.wire.dto.JobKillRequest
import dev.dsh.mobile.mesh.core.wire.dto.PermissionSelect
import dev.dsh.mobile.mesh.core.wire.dto.PresetOption
import dev.dsh.mobile.mesh.core.wire.dto.PlanStateView
import dev.dsh.mobile.mesh.core.wire.dto.ForgeSessionWorktree
import dev.dsh.mobile.mesh.core.wire.dto.PluginInventorySnapshot
import dev.dsh.mobile.mesh.core.wire.dto.PromptContentPart
import dev.dsh.mobile.mesh.core.wire.dto.QUESTION_CANCELLED
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleCatalogEntry
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleDeleteRequest
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleEditPatch
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleEditRequest
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleUpdateRequest
import dev.dsh.mobile.mesh.core.wire.dto.QueueAction
import dev.dsh.mobile.mesh.core.wire.dto.ModelSelectionProjection
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import dev.dsh.mobile.mesh.core.wire.dto.ModelCatalog
import dev.dsh.mobile.mesh.core.wire.dto.InboxView
import dev.dsh.mobile.mesh.core.wire.dto.QueuedInboxItem
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrame
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventOutcome
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventRejection
import dev.dsh.mobile.mesh.core.wire.dto.SessionAddress
import dev.dsh.mobile.mesh.core.wire.dto.SessionAttachmentRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionCancelRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionControlFrame
import dev.dsh.mobile.mesh.core.wire.dto.SessionControlFrameSerializer
import dev.dsh.mobile.mesh.core.wire.dto.SessionCreateRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionEvent
import dev.dsh.mobile.mesh.core.wire.dto.SessionFollowFrame
import dev.dsh.mobile.mesh.core.wire.dto.SessionFollowFrameSerializer
import dev.dsh.mobile.mesh.core.wire.dto.SessionFollowRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionForkRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionHistoryRecord
import dev.dsh.mobile.mesh.core.wire.dto.SessionModelsValue
import dev.dsh.mobile.mesh.core.wire.dto.SessionPage
import dev.dsh.mobile.mesh.core.wire.dto.SessionPageRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsBlock
import dev.dsh.mobile.mesh.core.wire.dto.SessionPromptRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionRenameRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionResumeQueueRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionSelectModelRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionStatsView
import dev.dsh.mobile.mesh.core.wire.dto.SessionSummary
import dev.dsh.mobile.mesh.core.wire.dto.SessionUpdateQueueRequest
import dev.dsh.mobile.mesh.core.wire.dto.decodeHeader
import dev.dsh.mobile.mesh.core.wire.dto.SkillEntry
import dev.dsh.mobile.mesh.core.wire.dto.SkillListRequest
import dev.dsh.mobile.mesh.core.wire.dto.SubagentCatalogProjectionEntry
import dev.dsh.mobile.mesh.core.wire.dto.SubagentInterruptValue
import dev.dsh.mobile.mesh.core.wire.dto.SubagentListEntry
import dev.dsh.mobile.mesh.core.wire.dto.SubagentTimingProjection
import dev.dsh.mobile.mesh.core.wire.dto.TokenUsageView
import dev.dsh.mobile.mesh.core.wire.dto.USER_QUESTIONS_REQUEST_EVENT
import dev.dsh.mobile.mesh.core.wire.dto.UnknownSubagentListEntry
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceArchiveSessionRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceUnarchiveSessionRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceDirectoryEntry
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceDirectoryListing
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFileBytes
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFileText
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceCreateRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceDeleteRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFollowFrame
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFollowFrameSerializer
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceInsertBeforeRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceRenameRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceValue
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceView
import dev.dsh.mobile.mesh.core.wire.dto.imageRejectionOf
import dev.dsh.mobile.mesh.core.wire.RpcError
import dev.dsh.mobile.mesh.core.wire.encodeToJsonElement
import dev.dsh.mobile.mesh.core.wire.newPromptRequestId
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
/** One renderable session list row (manual order, live). */
data class SessionRow(
    val sessionId: String,
    val title: String?,
    val running: Boolean,
    val blank: Boolean,
    val parentSessionId: String?,
    val origin: String?,
    val cwd: String?,
    val agentPreset: String?,
    val agentAvailable: Boolean = false,
    val updatedAt: Long,
    val pendingInteraction: String?, // "approval" | "plan-review" | "question" | null
    val queuedCount: Int = 0,
    /** Host-folded active-turn duration baseline for subagent catalog rows. */
    val subagentTiming: SubagentTimingProjection? = null,
    /** Forge bindings recorded in the Session projections, dismissed ones excluded. */
    val boundChangeRequestUrls: List<String> = emptyList(),
    /** Branch of the worktree the forge panel created for this Session, or null. */
    val worktreeBranch: String? = null,
)

/** Session-list facts the optional forge plugin publishes in its projections. */
private data class SessionForgeFacts(
    val changeRequestUrls: List<String>,
    val worktreeBranch: String?,
)

/**
 * The Host workspace a brand-new (blank) session was created for.
 *
 * New-session composer drafts are scoped by this, never by the session id: the Host is free to
 * answer `session/create` with a different reusable blank session, and a draft typed in one
 * workspace must never appear in another.
 */
data class NewSessionDraftScope(
    val hostId: String,
    val workspaceId: String?,
)

/** One renderable workspace row. */
data class WorkspaceRow(
    val workspaceId: String,
    val path: String,
    val title: String,
    val sessionIds: List<String>,
    /**
     * `WorkspaceView.updatedAt` as epoch millis (0 when unparseable). This stamps the *registration
     * record* — a rename or a session being added — not conversation activity, so it is only a
     * tiebreak for recency ranking, never the primary key.
     */
    val updatedAtEpoch: Long = 0L,
    /** Saved environment this Workspace owns; empty on Hosts before 0.4.0-alpha.1. */
    val defaultEnvironmentId: String = "",
)

/** What a slash command did, so the caller can report it without re-reading the wire. */
sealed interface CommandOutcome {
    /** The host executed the line; [text] is its settlement message, when it produced one. */
    data class Ok(val text: String?) : CommandOutcome

    /** The line named no registered command. */
    data class Unknown(val line: String) : CommandOutcome

    /** The command ran and reported a usage or state failure. */
    data class Failed(val message: String) : CommandOutcome
}

/** What the harness did with a prompt. */
sealed interface PromptOutcome {
    /** Accepted; the turn is the transcript's business now. */
    data object Ok : PromptOutcome

    /**
     * The host refused the images. Carried as its own case because it is a composer problem, not
     * a connection problem: raising the persistent connection banner for an image that is 200px
     * too wide tells the user their harness is broken when only their picture is.
     */
    data class Rejected(val rejection: ImageRejection, val reason: String?) : PromptOutcome

    /** Anything else; the connection banner already carries [message]. */
    data class Failed(val message: String) : PromptOutcome
}

/** What the harness did with an answer to a question request, or with a dismissal of one. */
sealed interface QuestionOutcome {
    /** The host accepted the answer and the pending panel has been retired. */
    data object Accepted : QuestionOutcome

    /**
     * Refused. `bad-response` means the payload did not match the request it answered;
     * `not-pending` means the wait had already settled.
     */
    data class Refused(val reason: String) : QuestionOutcome

    /** The response failed; the reason preserves the Gateway code and message. */
    data class Unsent(val reason: String) : QuestionOutcome
}

/**
 * What happened to "archive every session of this workspace".
 *
 * The three refusals are carried apart because each needs different words: a Host that never
 * registered the verb is not the same problem as a workspace whose sessions are still running, and
 * neither is a carrier failure.
 */
sealed interface ArchiveAllSessionsOutcome {
    /** Archived; the archive set now carries the sessions and their pins are gone. */
    data object Archived : ArchiveAllSessionsOutcome

    /**
     * Refused without a write because at least one member still has running work. [count] is how
     * many the Host named, so the caller can say how much has to stop first.
     */
    data class SessionsActive(val count: Int) : ArchiveAllSessionsOutcome

    /** This Host generation has no `workspace/archiveAllSessions` (harness before 0.2.3). */
    data object Unsupported : ArchiveAllSessionsOutcome

    /** Anything else; the Host's own text. */
    data class Failed(val message: String) : ArchiveAllSessionsOutcome
}

/** Wire workspace -> renderable row, parsing the ISO-8601 stamp once at the boundary. */
private fun WorkspaceView.toRow(): WorkspaceRow = WorkspaceRow(
    workspaceId = workspaceId,
    path = path,
    title = title,
    sessionIds = sessionIds,
    updatedAtEpoch = runCatching { Instant.parse(updatedAt).toEpochMilli() }.getOrDefault(0L),
    defaultEnvironmentId = defaultEnvironmentId,
)

/** A pending sandbox/permission approval the user can answer (allow-once / reject). */
data class PendingApproval(
    val sessionId: String,
    val approvalId: String,
    val rpcId: String,
    val toolName: String,
    val reason: String?,
)

/** A pending ask_user_question batch (a plan review rides the same channel via its intent). */
/** Which execution-host option the connected Host serves. */
enum class ExecHostApiMode {
    /** Neither generation answered: the opt-in bundle is off, or the Host has no such route. */
    UNSUPPORTED,
    /** Through `dsh-v0.3.0-rc.3`: one Session's hosts and its committed selection. */
    SESSION_SELECTION,
    /**
     * From `dsh-v0.3.0-rc.4`: a host-scoped list and remote workspace creation.
     *
     * A Session's host is fixed when it starts in a workspace, so there is nothing here to
     * select for an existing Session; [ExecHostOptionView.selection] stays null.
     */
    REMOTE_WORKSPACE,
}

/** The open Session's execution hosts and committed selection, as the Host last described them. */
data class ExecHostOptionView(
    val sessionId: String,
    val hosts: List<ExecHostOptionHost>,
    val selection: ExecHostOptionSelection?,
    val apiMode: ExecHostApiMode = ExecHostApiMode.SESSION_SELECTION,
)

/**
 * One connection attempt to an execution host. [active] is false once the stream ended; a
 * failure stays readable (with the log collected so far) until the dialog is dismissed.
 */
data class ExecHostConnectionProgress(
    val sessionId: String,
    val handle: String,
    val displayName: String,
    val stage: String? = null,
    val lines: List<String> = emptyList(),
    val failure: ExecHostFailure? = null,
    val active: Boolean = true,
)

/** Outcome of one directory read on an execution host, for the browser dialog. */
sealed interface ExecHostListingResult {
    data class Loaded(val listing: ExecHostOptionListing) : ExecHostListingResult
    data class Failed(val failure: ExecHostFailure) : ExecHostListingResult
}

data class PendingQuestions(
    val sessionId: String,
    val rpcId: String,
    val items: List<AskUserQuestionItem>,
    val callId: String? = null,
    val foreground: Boolean = false,
    val remainingMs: Long? = null,
    /** Host handle of a blocking question deadline (harness 0.3.0-rc.2); null on older Hosts and timed asks. */
    val timeoutId: String? = null,
    /** True once the Host confirmed expiry disabled, so no countdown or hold action remains. */
    val deadlineHeld: Boolean = false,
)

/**
 * Outcome of one Host automation-task mutation: whether the catalog should reload and what to
 * show the user. A non-mutating miss (`schedule_conflict`, `schedule_not_found`) carries a
 * message and still reloads, because the row the editor read is stale.
 */
data class ScheduleMutationOutcome(val reload: Boolean, val message: String?)

/**
 * Whether more history remains after folding a backwards page.
 *
 * The load-bearing clause is [freshCount]: history paging is driven by scroll position, so a page
 * that added nothing new has to end the paging regardless of what the host claims. Believing a
 * `hasMore` that a `beforeSeq` query can no longer advance past leaves the scroll trigger firing
 * against the same page forever.
 *
 * File-level so it is testable without standing up the whole store.
 */
internal fun nextHasMore(freshCount: Int, hostHasMore: Boolean, overDelivered: Boolean): Boolean =
    freshCount > 0 && (hostHasMore || overDelivered)

/** Host-projected effective absolute workspace directory, or null when not recorded. */
internal const val WORKING_DIRECTORY_PROJECTION = "workingDirectory"

internal fun requiresApiPublication(phase: ConnectionPhase, apiPresent: Boolean): Boolean =
    phase == ConnectionPhase.CONNECTED && !apiPresent

/** Non-mutating legacy Schedule edit outcomes: the draft is stale and the catalog should reload. */
private val LEGACY_SCHEDULE_MISS_CODES = setOf("schedule_conflict", "schedule_not_found", "schedule_ended")

/** Only render a cached snapshot whose embedded identity is the selected session. */
internal fun conversationForSelectedSession(
    selectedSessionId: String?,
    cached: ConversationSnapshot?,
): ConversationSnapshot? = cached?.takeIf { selectedSessionId != null && it.sessionId == selectedSessionId }

internal fun shouldOpenControlBaseline(phase: ConnectionPhase): Boolean =
    phase == ConnectionPhase.CONNECTED

/** Ignore a second baseline request for the same published generation. */
internal fun shouldQueueBaselineForGeneration(
    generationClientId: String?,
    lastQueuedClientId: String?,
): Boolean = generationClientId == null || generationClientId != lastQueuedClientId

internal fun shouldQueueBaselineForRequest(
    generationClientId: String?,
    lastQueuedClientId: String?,
    force: Boolean,
): Boolean = force || shouldQueueBaselineForGeneration(generationClientId, lastQueuedClientId)

/** Fixed, privacy-safe source labels for authoritative session baseline scheduling. */
private enum class BaselineTriggerSource(val label: String) {
    STORE_INITIALIZED("store-initialized"),
    CONNECTED_GENERATION("connected-generation"),
    CONNECTION_STATE_FALLBACK("connection-state-fallback"),
    SESSION_ADDED_NOTIFICATION("session-added-notification"),
    SESSION_CREATED("session-created"),
}

internal fun shouldResetSessionBaselineForGeneration(
    publishedClientId: String,
    currentClientId: String?,
): Boolean = publishedClientId != currentClientId

/** Old-generation RPCs must not occupy either worker when the replacement carrier is ready. */
internal fun shouldCancelStaleSessionWork(publishedClientId: String, currentClientId: String?): Boolean =
    shouldResetSessionBaselineForGeneration(publishedClientId, currentClientId)

/** Metadata is advisory; a blocked catalog RPC must never hold the session switch mutex. */
internal fun launchSessionMetadataRefresh(scope: CoroutineScope, refresh: suspend () -> Unit): Job =
    scope.launch { refresh() }

internal fun shouldReopenSessionForGeneration(
    selectedSessionId: String?,
    generationClientId: String,
    lastOpened: Pair<String, String>?,
): Boolean = selectedSessionId != null && lastOpened != (generationClientId to selectedSessionId)

/** Prefer the active host identity; a changing mux clientId is never a durable host key. */
internal fun sessionBaselineHostId(activeHostId: String?, fallbackHostId: String?): String? =
    activeHostId ?: fallbackHostId

internal fun shouldRefreshSessionsForNotification(event: String): Boolean =
    event == "api-session/added"

internal fun correlateCancelledSession(eventId: String, visibleEventId: String?, visibleSessionId: String?): String? =
    visibleSessionId?.takeIf { visibleEventId == eventId }

/** A remote client may answer a prompt without delivering a cancel frame to this client. */
internal fun shouldClearPendingInteractionFromSessionState(running: Boolean): Boolean = !running

/**
 * Single source of truth for the connected harness's live state. All public surface is
 * [StateFlow]; every RPC error becomes [connectionError] and never throws. The store survives
 * reconnects by re-baselining on the connection state transition and on `session/subscribed`.
 */
internal fun <T> historyTailWindow(
    entries: List<T>,
    maxMessages: Int,
    maxEvents: Int,
    isMessage: (T) -> Boolean,
): List<T> {
    require(maxMessages > 0 && maxEvents > 0)
    val earliestIndex = (entries.size - maxEvents).coerceAtLeast(0)
    var messages = 0
    var index = entries.lastIndex
    while (index >= earliestIndex) {
        if (isMessage(entries[index]) && ++messages >= maxMessages) {
            return entries.subList(index, entries.size)
        }
        index--
    }
    return entries.subList(earliestIndex, entries.size)
}

private data class PageRequestContext(
    val fence: HistoryPageFence,
    val address: SessionAddress,
    val oldestSeq: Long?,
    val cursor: Int,
)

@Singleton
class SessionStore @Inject constructor(
    private val connectionManager: ConnectionManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private val baselineMutex = Mutex()
    private val baselineStateLock = Any()
    private var baselineRunning = false
    private var baselineDirty = false
    private var baselineQueuedClientId: String? = null
    private var baselineWorkerSerial = 0L
    private var baselineActiveWorkerId: Long? = null
    private var baselineWorkerClientId: String? = null
    private var baselineWorkerJob: Job? = null
    private var selectedSessionReopened: Pair<String, String>? = null
    /** Latest request owns both address resolution and the serialized session switch. */
    private val sessionSwitchStateLock = Any()
    private var sessionSwitchJob: Job? = null
    /** The carrier already captured by this request; its delayed ready event must not cancel it. */
    private var sessionSwitchGeneration: dev.dsh.mobile.mesh.core.wire.HostGeneration? = null
    /** Latest session the user asked to open; a reconnect must finish it instead of an older one. */
    private var requestedSessionId: String? = null
    private var currentAddress: SessionAddress? = null

    private val _currentSessionAddress = MutableStateFlow<SessionAddress?>(null)
    val currentSessionAddress: StateFlow<SessionAddress?> = _currentSessionAddress.asStateFlow()

    /** Coalesces transcript rebuilds during a stream; see [observeRebuildTicks]. */
    private val rebuildTicks = Channel<Unit>(Channel.CONFLATED)

    /** Installed older pages whose folded snapshot the rebuild worker has not published yet. */
    private var pendingPagePublications = 0

    /** Bumped every time a snapshot containing an installed older page reaches the transcript. */
    private val historyPagePublication = MutableStateFlow(0L)

    // A notification is only an invalidation hint; the screen always rereads the Host catalog.
    val scheduleRevision = MutableStateFlow(0L)

    /** Coalesces Host catalog reads for the session-list clock marks; see [observeScheduledTaskMarks]. */
    private val scheduleMarksTicks = Channel<Unit>(Channel.CONFLATED)

    // ------------------------------------------------------------------ public StateFlows
    private val _sessions = MutableStateFlow<List<SessionRow>>(emptyList())
    val sessions: StateFlow<List<SessionRow>> = _sessions.asStateFlow()
    private val _sessionsBaselineLoaded = MutableStateFlow(false)
    val sessionsBaselineLoaded: StateFlow<Boolean> = _sessionsBaselineLoaded.asStateFlow()
    private val _sessionsBaselineFailed = MutableStateFlow(false)
    val sessionsBaselineFailed: StateFlow<Boolean> = _sessionsBaselineFailed.asStateFlow()
    private val _sessionsBaselineGenerationId = MutableStateFlow<String?>(null)
    val sessionsBaselineGenerationId: StateFlow<String?> = _sessionsBaselineGenerationId.asStateFlow()
    private val _sessionsCurrentGenerationId = MutableStateFlow<String?>(null)
    val sessionsCurrentGenerationId: StateFlow<String?> = _sessionsCurrentGenerationId.asStateFlow()

    private val _workspaces = MutableStateFlow<List<WorkspaceRow>>(emptyList())
    val workspaces: StateFlow<List<WorkspaceRow>> = _workspaces.asStateFlow()

    /** True after the current connection's workspace registry delivered its baseline. */
    private val _workspacesLoaded = MutableStateFlow(false)
    val workspacesLoaded: StateFlow<Boolean> = _workspacesLoaded.asStateFlow()

    private val _archivedSessionIds = MutableStateFlow<Set<String>>(emptySet())
    val archivedSessionIds: StateFlow<Set<String>> = _archivedSessionIds.asStateFlow()
    private val _pinnedSessionIds = MutableStateFlow<List<String>>(emptyList())
    val pinnedSessionIds: StateFlow<List<String>> = _pinnedSessionIds.asStateFlow()
    private val _pinAvailable = MutableStateFlow(false)
    val pinAvailable: StateFlow<Boolean> = _pinAvailable.asStateFlow()

    /** Saved environments delivered by `workspace/follow` (harness 0.4.0-alpha.1), keyed by id. */
    private val environmentById = LinkedHashMap<String, EnvironmentView>()
    private val _workspaceEnvironments = MutableStateFlow<Map<String, EnvironmentView>>(emptyMap())
    val workspaceEnvironments: StateFlow<Map<String, EnvironmentView>> = _workspaceEnvironments.asStateFlow()

    /** Paths of folders the latest `workspace/checkResources` answers found unavailable. */
    private val unavailableDirectorySet = HashSet<String>()
    private val workspaceDirectoryCheckSeq = HashMap<String, Long>()
    private var workspaceDirectoryCheckSerial = 0L
    private val _unavailableWorkspaceDirectories = MutableStateFlow<Set<String>>(emptySet())
    val unavailableWorkspaceDirectories: StateFlow<Set<String>> =
        _unavailableWorkspaceDirectories.asStateFlow()

    /**
     * Enabled automation tasks per Session they deliver into, keyed by Session id.
     *
     * One Host catalog read answers every row, so this is the only per-Session fact the clock mark
     * needs. A Session absent from the map has no live task; the marks stay as last read while a
     * refresh fails or the connection is re-established.
     */
    private val _scheduledTaskCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val scheduledTaskCounts: StateFlow<Map<String, Int>> = _scheduledTaskCounts.asStateFlow()

    private val _currentSessionId = MutableStateFlow<String?>(null)
    val currentSessionId: StateFlow<String?> = _currentSessionId.asStateFlow()

    /**
     * Blank sessions created through this process and the workspace each belongs to.
     *
     * A draft is only restored into a session while its entry is still here; the entry is dropped
     * as soon as the session starts a turn, because from then on it is an ordinary session and its
     * per-session composer draft owns the text.
     */
    private val _newSessionDraftScopes = MutableStateFlow<Map<String, NewSessionDraftScope>>(emptyMap())
    val newSessionDraftScopes: StateFlow<Map<String, NewSessionDraftScope>> = _newSessionDraftScopes.asStateFlow()

    private val _searchResults = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val searchResults: StateFlow<List<Pair<String, String>>> = _searchResults.asStateFlow()

    /** Whether the Host's last content-search page reported more hits beyond [searchResults]. */
    private val _searchHasMore = MutableStateFlow(false)
    val searchHasMore: StateFlow<Boolean> = _searchHasMore.asStateFlow()

    private val _contentSearchAvailable = MutableStateFlow(true)

    /**
     * Whether this harness will answer `session.search`.
     *
     * Assumed true and latched false by the first refusal — see [search]. Reset on connect, because
     * it is a fact about the harness on the other end, not about the app.
     */
    val contentSearchAvailable: StateFlow<Boolean> = _contentSearchAvailable.asStateFlow()

    private val _currentConversation = MutableStateFlow<ConversationSnapshot?>(null)
    /** Identity-fenced view prevents stale content from a previous session flashing during a switch. */
    val currentConversation: StateFlow<ConversationSnapshot?> = combine(
        _currentSessionId,
        _currentConversation,
    ) { selectedId, conversation -> conversationForSelectedSession(selectedId, conversation) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * Load a changed-files summary associated with one durable workspace/changes event.
     *
     * The event is addressed by its own seq, so the answer is a fact about it rather than live
     * state. It is kept per session: the transcript is rebuilt from scratch every time the reader
     * leaves it, and a row that had to ask again showed its loading line over content it already
     * had. [changesSummaryNow] is the synchronous read that lets a returning row render it at once.
     */
    suspend fun loadChangesSummary(sessionId: String, seq: Long): RpcResult<ChangesSummary> {
        val client = apiOrNull()
        val result = client?.changesSummary(sessionId, seq)
            ?: RpcResult.Err(dev.dsh.mobile.mesh.core.wire.RpcError("not-connected", "Not connected"))
        if (result is RpcResult.Ok) changesPayloads.recordSummary(sessionId, seq, result.value)
        if (result is RpcResult.Err) {
            logChangesRequestFailure("changes.summary", seq, null, result.error)
            return RpcResult.Err(diagnoseChangesError(client, "changes.summary", result.error))
        }
        return result
    }

    /** Load one host-computed changed-file diff; kept under the same reasoning as [loadChangesSummary]. */
    suspend fun loadChangesDiff(sessionId: String, seq: Long, index: Int): RpcResult<ChangesDiff> {
        val client = apiOrNull()
        val result = client?.changesDiff(sessionId, seq, index)
            ?: RpcResult.Err(dev.dsh.mobile.mesh.core.wire.RpcError("not-connected", "Not connected"))
        if (result is RpcResult.Ok) changesPayloads.recordDiff(sessionId, seq, index, result.value)
        if (result is RpcResult.Err) {
            logChangesRequestFailure("changes.diff", seq, index, result.error)
            return RpcResult.Err(diagnoseChangesError(client, "changes.diff", result.error))
        }
        return result
    }

    private suspend fun diagnoseChangesError(
        client: DshApiClient?, route: String, error: dev.dsh.mobile.mesh.core.wire.RpcError,
    ): dev.dsh.mobile.mesh.core.wire.RpcError {
        if (client == null || dev.dsh.mobile.mesh.core.wire.TransportFailures.statusOf(error) != 404) return error
        val probe = kotlinx.coroutines.withTimeoutOrNull(2_000L) { client.probeGetRoute(route) }
        Log.i("ChangesRequest", "GET /api/$route probe=" + when (probe) {
            is RpcResult.Ok -> if (probe.value) "present" else "absent"
            is RpcResult.Err -> "inconclusive"
            null -> "timeout"
        })
        return classifyChangesNotFound(error, probe)
    }

    /** The summary already in hand for this event, or null if it still has to be asked for. */
    fun changesSummaryNow(sessionId: String, seq: Long): ChangesSummary? = changesPayloads.summary(sessionId, seq)

    /** The diff already in hand for this file of this event, or null if it still has to be asked for. */
    fun changesDiffNow(sessionId: String, seq: Long, index: Int): ChangesDiff? = changesPayloads.diff(sessionId, seq, index)

    private val _jobs = MutableStateFlow<List<JobView>>(emptyList())
    val jobs: StateFlow<List<JobView>> = _jobs.asStateFlow()
    private val _jobOutputById = MutableStateFlow<Map<String, JobOutputSnapshot>>(emptyMap())
    val jobOutputById: StateFlow<Map<String, JobOutputSnapshot>> = _jobOutputById.asStateFlow()

    private val _skills = MutableStateFlow<List<SkillEntry>>(emptyList())
    val skills: StateFlow<List<SkillEntry>> = _skills.asStateFlow()

    private val transcriptPresentationReadFence = TranscriptPresentationReadFence()
    private val _transcriptPresentation = MutableStateFlow(TranscriptPresentation())
    val transcriptPresentation: StateFlow<TranscriptPresentation> = _transcriptPresentation.asStateFlow()

    private val _timelineDisplaySettings = MutableStateFlow(TimelineDisplaySettings())
    val timelineDisplaySettings: StateFlow<TimelineDisplaySettings> = _timelineDisplaySettings.asStateFlow()

    private val _models = MutableStateFlow<ModelCatalog?>(null)

    /** The host generation's routable model catalog, before the session's own selection is joined in. */
    val modelCatalog: StateFlow<ModelCatalog?> = _models.asStateFlow()

    private val _hostInfo = MutableStateFlow<HostDescription?>(null)
    val hostInfo: StateFlow<HostDescription?> = _hostInfo.asStateFlow()

    /**
     * Identity of the connected Host, for keys scoped to one deployment such as the new-session
     * draft scope. Null while no generation has reported one.
     */
    val connectedHostId: String?
        get() = connectionManager.state.value.host?.id ?: connectionHostId

    private val _connectionError = MutableStateFlow<String?>(null)
    val connectionError: StateFlow<String?> = _connectionError.asStateFlow()


    /** A backwards page is in flight; the transcript shows a spinner and suppresses re-entry. */
    private val _loadingOlder = MutableStateFlow(false)
    val loadingOlder: StateFlow<Boolean> = _loadingOlder.asStateFlow()

    /**
     * The last backwards page failed.
     *
     * Paging is driven by scroll position, and `snapshotFlow` only emits distinct values — with the
     * index unchanged after a failure nothing re-fires until the reader scrolls again. So the retry
     * has to be an affordance rather than an automatic repeat.
     */
    private val _loadOlderFailed = MutableStateFlow(false)
    val loadOlderFailed: StateFlow<Boolean> = _loadOlderFailed.asStateFlow()

    private val _execHostOption = MutableStateFlow<ExecHostOptionView?>(null)

    /**
     * The open Session's execution hosts and selection. Null while the Host cannot describe them
     * — including a Host that leaves the opt-in `client-ui-exec-host` bundle off — which hides
     * the option and its panel row instead of offering a control that cannot work.
     */
    val execHostOption: StateFlow<ExecHostOptionView?> = _execHostOption.asStateFlow()

    private val _execHostConnection = MutableStateFlow<ExecHostConnectionProgress?>(null)
    val execHostConnection: StateFlow<ExecHostConnectionProgress?> = _execHostConnection.asStateFlow()

    private val _subagents = MutableStateFlow<List<SubagentListEntry>>(emptyList())
    val subagents: StateFlow<List<SubagentListEntry>> = _subagents.asStateFlow()

    private val _subagentConversation = MutableStateFlow<ConversationSnapshot?>(null)
    val subagentConversation: StateFlow<ConversationSnapshot?> = _subagentConversation.asStateFlow()

    private val _subagentMode = MutableStateFlow<String?>(null)
    val subagentMode: StateFlow<String?> = _subagentMode.asStateFlow()

    private val _pendingApproval = MutableStateFlow<PendingApproval?>(null)
    val pendingApproval: StateFlow<PendingApproval?> = _pendingApproval.asStateFlow()

    // Waterfalls are host-wide: another session's prompt must not replace the selected session's claim.
    private val pendingQuestionsBySession = MutableStateFlow<Map<String, PendingQuestions>>(emptyMap())
    val userQuestions: StateFlow<UserQuestionsProjectionView?> =
        projectionOf(UserQuestionsProjectionView.serializer(), "userQuestions")
    val visibleQuestions: StateFlow<PendingQuestions?> = combine(pendingQuestionsBySession, userQuestions, currentSessionId) {
        pending, projection, sessionId -> visibleQuestion(pending, projection, sessionId)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private fun putQuestion(question: PendingQuestions) {
        pendingQuestionsBySession.update { it + (question.sessionId to question) }
    }

    private fun removeQuestion(sessionId: String, eventId: String) {
        pendingQuestionsBySession.update { existing ->
            if (existing[sessionId]?.rpcId == eventId) existing - sessionId else existing
        }
    }

    private val _commands = MutableStateFlow<List<CommandDescriptor>>(emptyList())
    val commands: StateFlow<List<CommandDescriptor>> = _commands.asStateFlow()

    /** False once the harness has told us it has no command registry; the menu degrades, not errors. */
    private val _commandsAvailable = MutableStateFlow(true)
    val commandsAvailable: StateFlow<Boolean> = _commandsAvailable.asStateFlow()

    private val _agentPresets = MutableStateFlow<AgentPresetListValue?>(null)
    val agentPresets: StateFlow<AgentPresetListValue?> = _agentPresets.asStateFlow()

    /** Per-preset display metadata from `agentPresets/label`, keyed by preset id. */
    private val _remoteAgentPresetLabels = MutableStateFlow<Map<String, AgentPresetLabel>>(emptyMap())
    val remoteAgentPresetLabels: StateFlow<Map<String, AgentPresetLabel>> =
        _remoteAgentPresetLabels.asStateFlow()

    private val _plugins = MutableStateFlow<PluginInventorySnapshot?>(null)

    /** The host's plugin inventory, or null when this deployment does not expose one. */
    val plugins: StateFlow<PluginInventorySnapshot?> = _plugins.asStateFlow()

    /** The preset a switch is in flight for, cleared when the projection reports it as effective. */
    private val _pendingPermission = MutableStateFlow<String?>(null)
    val pendingPermission: StateFlow<String?> = _pendingPermission.asStateFlow()
    private val modelPermissionCommandResults = MutableSharedFlow<ModelPermissionCommandResult>(extraBufferCapacity = 8)

    // ------------------------------------------------------------------ projection views
    // These are folds of `currentConversation.projections`, not separate fetches: the harness
    // already pushes every one of them on `session/projection` frames and in the history tail, so
    // deriving keeps them in lockstep with the transcript and adds no round trips. A null value
    // means the key is absent — the harness composes no such service — and callers hide the UI.

    /**
     * Legacy hosts include `options` in the session projection. New hosts publish only currentValue
     * and expose their live process catalog via permissionPresets/catalog; do not fabricate choices
     * when that catalog is unavailable.
     */
    private val permissionOptions = MutableStateFlow<List<PresetOption>?>(null)
    val permissions: StateFlow<PermissionSelect?> = combine(
        currentConversation,
        permissionOptions,
    ) { conversation, catalog ->
        val element = conversation?.projections?.get("permissions") ?: return@combine null
        val select = runCatching { decodeFromJsonElement(PermissionSelect.serializer(), element) }.getOrNull()
            ?: return@combine null
        if (connectionManager.supportsPermissionPresetsCatalog && catalog != null) select.withOptions(catalog) else select
    }.stateIn(scope, SharingStarted.Eagerly, null)
    val sessionStats: StateFlow<SessionStatsView?> = projectionOf(SessionStatsView.serializer(), "sessionStats")
    val tokenUsage: StateFlow<TokenUsageView?> = projectionOf(TokenUsageView.serializer(), "tokenUsage")
    val contextPressure: StateFlow<ContextPressureView?> =
        projectionOf(ContextPressureView.serializer(), "contextPressure")
    val contextBreakdown: StateFlow<ContextBreakdownView?> =
        projectionOf(ContextBreakdownView.serializer(), "contextBreakdown")
    val imageLimits: StateFlow<ImageLimitsView?> = projectionOf(ImageLimitsView.serializer(), "imageLimits")
    val planState: StateFlow<PlanStateView?> = projectionOf(PlanStateView.serializer(), "plan")

    /** This session's durable model choice; the catalog alone no longer carries one. */
    val modelSelection: StateFlow<ModelSelectionProjection?> =
        projectionOf(ModelSelectionProjection.serializer(), "modelSelection")

    /**
     * The model surface every screen renders: the session's effective selection over the host's
     * catalog.
     *
     * A join rather than a wire value, because 0.1.2 answers the two halves separately — the
     * catalog belongs to the host generation and the selection to the session. `next` wins over
     * `lastUsed` (it is the choice that has not been spent yet), and the deployment default
     * stands in before a session has either.
     */
    val models: StateFlow<SessionModelsValue?> =
        combine(_models, modelSelection) { catalog, selection ->
            val current = selection?.next ?: selection?.lastUsed
            if (catalog == null) {
                // A selection without its host catalog cannot populate the picker. Keep this as a
                // loading state rather than publishing an empty SessionModelsValue whose sheet looks
                // like the host has no models. The catalog is loaded during connection baseline.
                return@combine null
            }
            SessionModelsValue(
                current = current ?: catalog.default,
                // `routableProviders` lists what can serve a request at all; whether *this*
                // session can start a turn is whether its own provider is in that list.
                routable = (current ?: catalog.default).provider in catalog.routableProviders,
                groups = catalog.groups,
                failures = catalog.failures,
            )
        }.stateIn(scope, SharingStarted.Eagerly, null)

    /** One projection key, decoded leniently: unknown or malformed payloads read as absent. */
    private fun <T> projectionOf(serializer: KSerializer<T>, key: String): StateFlow<T?> =
        currentConversation
            .map { conversation ->
                conversation?.projections?.get(key)?.let { element ->
                    runCatching { decodeFromJsonElement(serializer, element) }.getOrNull()
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, null)

    // ------------------------------------------------------------------ internal state (guarded by `lock`)
    private val sessionRows = LinkedHashMap<String, SessionRow>()
    /** Sessions proven non-blank by a live running turn; an older list snapshot must not hide them. */
    private val nonBlankSessions = HashSet<String>()
    private val runningBySession = HashMap<String, Boolean>()
    /** Status events received while session/list is in flight must outrank its older response. */
    private val statusRevisionBySession = HashMap<String, Long>()
    private var statusRevision = 0L
    private var sessionListRequestSerial = 0L
    private var sessionListAppliedSerial = 0L
    private val turnStartedAtBySession = HashMap<String, Long>()
    private val titleBySession = HashMap<String, String>()
    private val titleRevisionBySession = HashMap<String, Long>()
    private var titleRevision = 0L
    /** Membership events received after a list request began must outrank that older snapshot. */
    private val sessionAddedRevisionBySession = HashMap<String, Long>()
    private val sessionRemovedRevisionBySession = HashMap<String, Long>()
    private var sessionMembershipRevision = 0L
    private val workspaceRows = LinkedHashMap<String, WorkspaceRow>()
    private val workspaceOrder = ArrayList<String>()
    private var archived = emptySet<String>()
    private val pendingKinds = HashMap<String, MutableSet<String>>()

    // Pending Remote Event waterfalls this store can answer. Keyed by the frame's `eventId`,
    // which is both what an answer names and what a `cancel` frame withdraws — 0.1.2 mints no
    // separate approval id.
    private val approvalRequests = HashMap<String, ApprovalRequest>() // eventId -> request
    private val questionEventBySession = HashMap<String, String>() // sessionId -> eventId
    private val questionClientBySession = HashMap<String, String>() // sessionId -> generation clientId
    private val questionWaitJobs = HashMap<String, Job>() // eventId -> attached foreground wait
    private val questionDeadlineJobs = HashMap<String, Job>() // eventId -> blocking deadline observer
    private var execHostConnectJob: Job? = null
    private var execHostOptionSerial = 0L
    private var execHostUnsupportedGeneration: String? = null
    /** Which generation of the option the connected Host answers, once a probe has told. */
    private var execHostApiMode = ExecHostApiMode.UNSUPPORTED
    /** Last host list the rc.4 `watchHosts` stream sent; empty in the legacy mode. */
    private var execHostHosts: List<ExecHostOptionHost> = emptyList()
    private var execHostHostsJob: Job? = null

    // Open-session fold state.
    private var currentId: String? = null
    private val currentEvents = ArrayList<SessionEventEnvelope>()
    private var currentHasMore = false
    private var currentBlank = true
    private val currentProjections = HashMap<String, ProjectionValue>()
    private var currentQueue = emptyList<QueueItem>()
    private val queueBySession = mutableMapOf<String, List<QueueItem>>()
    private val inboxProjectionWatermarks = InboxProjectionWatermarks()

    /**
     * Recently rendered conversations, kept by session id so a slow follow snapshot never blanks the
     * screen when the user switches back to a session. The live stream remains authoritative and
     * replaces the cached value as soon as its snapshot arrives.
     */
    private var connectionHostId: String? = null
    private var sessionListBaselineHostId: String? = null
    private var sessionListBaselineGenerationId: String? = null
    private var sessionListBaselineCount: Int? = null
    private var sessionListBaselineState: String = "never"
    private val conversationCache = object : LinkedHashMap<String, ConversationSnapshot>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ConversationSnapshot>?): Boolean = size > 8
    }

    /**
     * Changed-files summaries and diffs the harness has already answered for, per session.
     *
     * Kept beside [conversationCache] for the same reason and cleared with it: both are render caches
     * for content the server owns, and both belong to a host rather than to the process.
     */
    private val changesPayloads = ChangesPayloadCache()

    /**
     * The open session's follow cursor: the log cut its current stream generation opened at.
     *
     * A history page is pinned to it (the legacy `session/page` requires it outright). Paging is
     * pinned to the same cut the live tail started from, which is what lets an older page and the
     * streaming tail be joined without a gap — so a page requested before the snapshot arrives has
     * nothing to send and is skipped.
     */
    private var followCursor: Int? = null
    /** Increments whenever a new follow opening supersedes in-flight history-page requests. */
    private var historyPageGeneration = 0L
    /** Generation that owns the visible older-page loading flag, guarded by [lock]. */
    private var loadingOlderGeneration: Long? = null

    /**
     * The reply being written in the open session, as the follow stream's assistant frames show
     * it. Harness 0.1.3 logs no deltas, so this is the only source of a streaming preview; it is
     * folded after the durable window and retired by the settlement. Guarded by [lock].
     */
    private val liveAssistant = AssistantLiveState()

    /** Session-scoped metadata caches keep sheets usable while a weak network refresh is pending. */
    private val skillsCache = LinkedHashMap<String, List<SkillEntry>>()
    private var modelCatalogCache: ModelCatalog? = null
    /** Avoid duplicate permission catalog calls when generation publication and session open race. */
    private var permissionCatalogRequestedGeneration: String? = null

    /**
     * Which interrupt route one connection generation's Host answered. `null` means unobserved;
     * the route name changed on unreleased `master`, so it is negotiated on first use and kept
     * for that generation only.
     */
    private var subagentInterruptRoute: Pair<String?, Boolean>? = null

    /** Whether one connection generation's Host accepted the modern `schedule/edit` route. */
    private var scheduleEditRoute: Pair<String?, Boolean>? = null

    /** Missing session/events is cached only for the carrier that reported it. */
    private var eventsUnavailableGeneration: String? = null

    /** User prompts rendered immediately while the follow stream catches up. */
    private val optimisticPromptBySession = mutableMapOf<String, MutableList<OptimisticPrompt>>()
    private val promptQueueReconciliation = PromptQueueReconciliation()
    /** Accepted prompt awaiting the first authoritative turn event. */
    private val pendingPromptBySession = mutableSetOf<String>()
    /** Queue-mode submission awaiting the next authoritative session/control snapshot. */
    private val pendingQueueSubmissionBySession = mutableSetOf<String>()
    private data class OptimisticPrompt(val requestId: String, val text: String)
    private var agentPresetsCache: AgentPresetListValue? = null
    private val agentPresetLabelRequested = HashSet<String>()
    private var agentPresetLabelUnsupportedGeneration: String? = null
    private var commandsCache: List<CommandDescriptor>? = null

    /** The open session's live journal. Cancelled and replaced whenever the open session changes. */
    private var followJob: Job? = null

    private val _modsBand = MutableStateFlow<dev.dsh.mobile.mesh.core.wire.dto.ModsBandSnapshot?>(null)
    val modsBand: StateFlow<dev.dsh.mobile.mesh.core.wire.dto.ModsBandSnapshot?> = _modsBand.asStateFlow()
    private var modsBandJob: Job? = null

    /** Host-wide live control stream (queues and projections), one per generation. */
    private var controlJob: Job? = null

    /** Visible job roster stream for the selected session. */
    private var jobListJob: Job? = null
    private val jobFollowJobs = mutableMapOf<String, Job>()
    private val jobOutputBuffers = mutableMapOf<String, JobOutputBuffer>()
    private val followedJobIds = linkedSetOf<String>()
    private var jobFollowSessionId: String? = null
    /** Generation whose unsupported job/list error permits legacy control-frame fallback. */
    private var jobListUnsupportedGeneration: String? = null
    private var jobListSupportedGeneration: String? = null
    private var legacyJobRosters = emptyMap<String, List<JobView>>()

    /** Workspace registry stream. One per connection generation. */
    private var workspaceJob: Job? = null

    private data class ModelPermissionCommandResult(val sessionId: String, val value: String)

    private data class ApprovalRequest(
        val sessionId: String,
        val eventId: String,
        val toolName: String,
        val reason: String?,
    )
    private data class ProjectionValue(val seq: Int, val value: JsonElement)

    init {
        observeConnection()
        observeEvents()
        observePermissionSettlement()
        observeRebuildTicks()
        observeScheduledTaskMarks()
        // SessionStore can be created after the Activity has already connected. In that case the
        // StateFlow collector sees no transition and the control baseline would never be opened,
        // leaving queues created by another client invisible until a reconnect.
        if (shouldOpenControlBaseline(connectionManager.state.value.phase)) {
            triggerBaseline(connectionManager.generation?.clientId, source = BaselineTriggerSource.STORE_INITIALIZED)
        }
    }

    /**
     * Clear the optimistic permission value once the harness's own projection agrees with it. The
     * chip shows the target immediately and stops pretending as soon as the truth arrives.
     */
    private fun observePermissionSettlement() {
        scope.launch {
            permissions.collect { select ->
                val pending = _pendingPermission.value ?: return@collect
                if (select?.currentValue == pending) _pendingPermission.value = null
            }
        }
        scope.launch {
            modelPermissionCommandResults.collect { result ->
                if (shouldClearPendingPermission(
                        currentSessionId = currentSessionId.value,
                        resultSessionId = result.sessionId,
                        pendingValue = _pendingPermission.value,
                        resultValue = result.value,
                    )) {
                    _pendingPermission.value = null
                }
            }
        }
    }

    /**
     * Drives [rebuildCurrentLocked] for the live event stream, at most once per
     * [REBUILD_INTERVAL_MS].
     *
     * A rebuild re-folds the whole transcript, so its cost is proportional to the length of the
     * session. Running one per event made streaming quadratic: a turn arrives as a long run of
     * `assistant/chunk` deltas, and each delta was re-folding every event before it and publishing
     * a fresh snapshot for the transcript to recompose against. On a session of any size that
     * allocated hundreds of megabytes a second and eventually exhausted the heap.
     *
     * The channel is conflated because a rebuild is idempotent and reads whatever state exists when
     * it runs: a burst of deltas collapses into one rebuild, and no delta can be lost by it — the
     * event is already in `currentEvents` before the tick is sent. The interval is a display frame
     * rather than a debounce, so the tail of a stream still lands promptly.
     */
    private fun observeRebuildTicks() {
        scope.launch {
            for (tick in rebuildTicks) {
                synchronized(lock) { rebuildCurrentLocked() }
                delay(REBUILD_INTERVAL_MS)
            }
        }
    }

    /**
     * Keeps [scheduledTaskCounts] in step with the Host's task catalog.
     *
     * A catalog read is one Host-wide request, so the tick channel is conflated: a burst of
     * `schedule/changed` notifications costs one read, and the read that lands last is the one
     * published because this worker is the only caller. A read that crosses a generation boundary
     * is dropped instead of publishing another Host's tasks.
     */
    private fun observeScheduledTaskMarks() {
        scope.launch {
            for (tick in scheduleMarksTicks) refreshScheduledTaskMarks()
        }
    }

    /** Ask the mark worker for a fresh catalog read; coalesced with any other pending request. */
    private fun requestScheduledTaskMarks() {
        scheduleMarksTicks.trySend(Unit)
    }

    /**
     * Re-read the Host task catalog behind the session-list clock marks.
     *
     * A Host without the schedule Remote answers `capability-unavailable`, which means there is
     * nothing to mark rather than that the connection failed. Any other refusal keeps the last
     * successful read, so a transient failure does not make the marks blink.
     */
    private suspend fun refreshScheduledTaskMarks() {
        val generation = connectionManager.generation ?: return
        val api = connectionManager.connectedApi ?: return
        val result = try {
            api.scheduleCatalog()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            log("schedule catalog read failed", failure)
            return
        }
        if (connectionManager.generation !== generation) return
        when (result) {
            is RpcResult.Ok -> _scheduledTaskCounts.value = result.value.enabledTaskCountsByDeliverySession()
            is RpcResult.Err -> if (result.error.code == "capability-unavailable") {
                _scheduledTaskCounts.value = emptyMap()
            }
        }
    }

    // ------------------------------------------------------------------ connection lifecycle
    /** Clear the visible session mirror before a user-selected host starts connecting. */
    fun prepareForConnection(hostId: String) = synchronized(sessionSwitchStateLock) {
        sessionSwitchJob?.cancel()
        sessionSwitchJob = null
        sessionSwitchGeneration = null
        requestedSessionId = null
        followJob?.cancel()
        modsBandJob?.cancel()
        _modsBand.value = null
        clearGenerationPendingInteractions()
        controlJob?.cancel()
        jobListJob?.cancel()
        jobFollowJobs.values.forEach(Job::cancel)
        jobFollowJobs.clear()
        followedJobIds.clear()
        jobFollowSessionId = null
        jobOutputBuffers.clear()
        _jobOutputById.value = emptyMap()
        _newSessionDraftScopes.value = emptyMap()
        jobListUnsupportedGeneration = null
        jobListSupportedGeneration = null
        legacyJobRosters = emptyMap()
        workspaceJob?.cancel()
        synchronized(lock) {
            connectionHostId = hostId
            sessionRows.clear()
            nonBlankSessions.clear()
            runningBySession.clear()
            statusRevisionBySession.clear()
            statusRevision = 0L
            sessionListRequestSerial = 0L
            sessionListAppliedSerial = 0L
            turnStartedAtBySession.clear()
            titleBySession.clear()
            titleRevisionBySession.clear()
            titleRevision = 0L
            sessionAddedRevisionBySession.clear()
            sessionRemovedRevisionBySession.clear()
            sessionMembershipRevision = 0L
            workspaceRows.clear()
            workspaceOrder.clear()
            environmentById.clear()
            _workspaceEnvironments.value = emptyMap()
            unavailableDirectorySet.clear()
            workspaceDirectoryCheckSeq.clear()
            workspaceDirectoryCheckSerial = 0L
            _unavailableWorkspaceDirectories.value = emptySet()
            agentPresetLabelRequested.clear()
            agentPresetLabelUnsupportedGeneration = null
            _remoteAgentPresetLabels.value = emptyMap()
            conversationCache.clear()
            changesPayloads.clear()
            currentId = null
            currentAddress = null
            _currentSessionAddress.value = null
            historyPageGeneration++
            loadingOlderGeneration = null
            _loadingOlder.value = false
            releasePendingPagePublicationsLocked()
            currentEvents.clear()
            currentHasMore = false
            currentBlank = true
            currentProjections.clear()
            currentQueue = emptyList()
            queueBySession.clear()
            inboxProjectionWatermarks.reset()
            pendingQueueSubmissionBySession.clear()
            followCursor = null
            _sessions.value = emptyList()
            _sessionsBaselineLoaded.value = false
            _sessionsBaselineFailed.value = false
            sessionListBaselineHostId = null
            sessionListBaselineGenerationId = null
            _sessionsBaselineGenerationId.value = null
            _sessionsCurrentGenerationId.value = null
            sessionListBaselineCount = null
            sessionListBaselineState = "loading"
            _workspaces.value = emptyList()
            _workspacesLoaded.value = false
            _pinnedSessionIds.value = emptyList()
            _pinAvailable.value = false
            _scheduledTaskCounts.value = emptyMap()
            _currentSessionId.value = null
            _jobs.value = emptyList()
            _currentConversation.value = null
            _hostInfo.value = null
        }
    }

    private fun observeConnection() {
        scope.launch {
            connectionManager.harnessProtocolChanges.collect { protocol ->
                if (protocol == null || protocol == dev.dsh.mobile.mesh.connection.HarnessProtocol.UNDETERMINED) return@collect
                // Modern catalog state comes directly from the selected session's projection
                // streams. Only legacy hosts need a separate catalog read after identification.
                if (_connectionError.value == "Subagent API cannot be identified until the host has a session") {
                    clearConnectionError()
                }
                if (connectionManager.connectedApi != null) {
                    if (protocol == dev.dsh.mobile.mesh.connection.HarnessProtocol.LEGACY_SUBAGENTS && currentSessionId.value != null) {
                        scope.launch { refreshSubagents() }
                    }
                    if (protocol == dev.dsh.mobile.mesh.connection.HarnessProtocol.PARENT_CATALOG) {
                        scope.launch { refreshPermissionOptions() }
                    }
                }
            }
        }
        scope.launch {
            connectionManager.connectedGenerations.collect { generation ->
                // The connected generation is authoritative for the active host. clientId changes
                // across mux retries and is not a host ID; deriving baseline ownership from it
                // could leave the session drawer empty forever after a reconnect.
                val hostId = sessionBaselineHostId(connectionManager.state.value.host?.id, connectionHostId)
                if (hostId != null && sessionListBaselineHostId != hostId) connectionHostId = hostId
                if (shouldCancelStaleSessionWork(generation.clientId, _sessionsCurrentGenerationId.value)) {
                    // A replacement generation can describe a restored journal with lower seqs.
                    // Its authoritative inbox baseline must not inherit the old carrier's watermark.
                    synchronized(lock) {
                        inboxProjectionWatermarks.reset()
                        // Projection watermarks belong to a server generation. In particular, a
                        // restored Host may restart at a lower sequence than the retired carrier.
                        currentProjections.remove("subagentCatalog")
                        _subagents.value = emptyList()
                    }
                    // The previous carrier may leave a unary request suspended indefinitely. Do not
                    // let that worker own the next generation's baseline or session-switch queue.
                    synchronized(baselineStateLock) {
                        // A fallback may already have started this generation before its ready event.
                        if (baselineRunning && baselineWorkerClientId != generation.clientId) {
                            baselineWorkerJob?.cancel()
                            baselineWorkerJob = null
                            baselineRunning = false
                            baselineDirty = false
                            baselineQueuedClientId = null
                            baselineActiveWorkerId = null
                            baselineWorkerClientId = null
                        }
                    }
                    synchronized(sessionSwitchStateLock) {
                        // A user can tap the new generation before this SharedFlow item is
                        // consumed. That request already belongs to this carrier, not the retired
                        // one; keep it instead of reopening the previously selected session.
                        val pendingForGeneration = sessionSwitchJob?.isActive == true &&
                            sessionSwitchGeneration === generation
                        if (!pendingForGeneration) {
                            sessionSwitchJob?.cancel()
                            sessionSwitchJob = null
                            sessionSwitchGeneration = null
                        }
                    }
                    synchronized(lock) {
                        _sessionsCurrentGenerationId.value = generation.clientId
                        // A state fallback can finish before this ready event is observed.
                        if (_sessionsBaselineGenerationId.value != generation.clientId) {
                            _sessionsBaselineLoaded.value = false
                            _sessionsBaselineFailed.value = false
                        }
                    }
                }
                _transcriptPresentation.value = TranscriptPresentation()
                _timelineDisplaySettings.value = TimelineDisplaySettings()
                scope.launch { refreshTranscriptPresentation(generation.clientId) }
                triggerBaseline(generation.clientId, source = BaselineTriggerSource.CONNECTED_GENERATION)
                recoverConnectedSession(
                    scope = scope,
                    reopen = {
                        synchronized(sessionSwitchStateLock) {
                            // The ready event may be consumed after a user already selected B on
                            // this generation. Never cancel B or re-open the old selection A.
                            val pendingForGeneration = sessionSwitchJob?.isActive == true &&
                                sessionSwitchGeneration === generation
                            if (!pendingForGeneration && connectionManager.generation === generation) {
                                val selectedSessionId = requestedSessionId ?: currentSessionId.value
                                if (shouldReopenSessionForGeneration(
                                        selectedSessionId,
                                        generation.clientId,
                                        selectedSessionReopened,
                                    )) {
                                    val target = selectedSessionId!!
                                    selectedSessionReopened = generation.clientId to target
                                    if (target != currentSessionId.value) {
                                        // A selection made before this generation published never
                                        // installed; finish it instead of reopening the old session.
                                        requestSessionOpen(target) { resolveSessionAddress(target) }
                                    } else {
                                        reopenSelectedSessionAfterReconnect()
                                    }
                                }
                            }
                        }
                    },
                    refreshCatalog = {
                        if (connectionManager.generation === generation && connectionManager.supportsPermissionPresetsCatalog) {
                            refreshPermissionOptions()
                        }
                    },
                )
            }
        }
        scope.launch {
            var prev = connectionManager.state.value
            connectionManager.state.collect { state ->
                val initialConnect = !prev.hasConnected && state.hasConnected
                val reconnect = prev.hasConnected &&
                    prev.phase == ConnectionPhase.RECONNECTING &&
                    state.phase == ConnectionPhase.CONNECTED
                prev = state
                if (initialConnect || reconnect) {
                    state.host?.id?.let { connectionHostId = it }
                    val generation = connectionManager.generation
                    if (generation == null) {
                        triggerBaseline(source = BaselineTriggerSource.CONNECTION_STATE_FALLBACK)
                    } else {
                        triggerBaseline(generation.clientId, source = BaselineTriggerSource.CONNECTION_STATE_FALLBACK)
                    }
                    // connectedGenerations owns session reopening for a published generation.
                    // This state collector remains a fallback for initial state transitions where
                    // no generation event was observed yet.
                }
                if (state.phase == ConnectionPhase.RECONNECTING || state.phase == ConnectionPhase.DISCONNECTED) {
                    _workspacesLoaded.value = false
                    _pinAvailable.value = false
                    // Cancel generation-bound stream collectors immediately. A dead mux may not
                    // deliver another frame until OkHttp's carrier timeout, leaving stale collectors
                    // and loading state looking like a frozen page.
                    synchronized(sessionSwitchStateLock) {
                        sessionSwitchJob?.cancel()
                        sessionSwitchJob = null
                    }
                    followJob?.cancel()
                    modsBandJob?.cancel()
                    _modsBand.value = null
                    clearGenerationPendingInteractions()
                    controlJob?.cancel()
                    jobListJob?.cancel()
                    jobFollowJobs.values.forEach(Job::cancel)
                    jobFollowJobs.clear()
                    workspaceJob?.cancel()
                    // Keep followed ids/cursors so the replacement generation can resume them,
                    // but fence page RPCs and loading indicators to the dead carrier generation.
                    synchronized(lock) {
                        historyPageGeneration++
                        loadingOlderGeneration = null
                        _loadingOlder.value = false
                        releasePendingPagePublicationsLocked()
                    }
                    _loadOlderFailed.value = true
                }
                if (state.phase == ConnectionPhase.CONNECTED) clearConnectionError()
            }
        }
    }

    private fun reopenSelectedSessionAfterReconnect() {
        val sessionId = currentSessionId.value ?: return
        val address = synchronized(lock) {
            currentAddress ?: sessionAddressFor(sessionId, sessionRows[sessionId]?.origin)
        } ?: SessionAddress.Session(sessionId = sessionId)
        log("reopening selected session after connected generation: $sessionId")
        openSessionAtAddress(sessionId, address)
    }

    private suspend fun refreshTranscriptPresentation(clientId: String) {
        val ticket = transcriptPresentationReadFence.begin()
        val result = apiOrNull()?.settingsDescribe() ?: return
        if (result is RpcResult.Ok && transcriptPresentationReadFence.isCurrent(ticket) &&
            connectionManager.generation?.clientId == clientId) {
            _transcriptPresentation.value = transcriptPresentationOf(result.value)
            _timelineDisplaySettings.value = timelineDisplaySettingsOf(result.value)
        }
    }

    private fun observeEvents() {
        scope.launch {
            connectionManager.eventFrames.collect { handleEventFrame(it) }
        }
    }

    /**
     * Open the host-wide session-control and workspace streams for this generation.
     *
     * Each opens with a complete baseline, so reconnect replaces its mirror wholesale rather
     * than leaving values from an older generation. Both are cancelled and reopened with
     * the generation, because a stream's items are only meaningful within the socket that carries
     * them.
     */
    private fun startHostStreams(generation: dev.dsh.mobile.mesh.core.wire.HostGeneration) {
        val mux = generation.mux
        controlJob?.cancel()
        controlJob = scope.launch {
            followAuthoritativeStream(
                current = { connectionManager.generation?.mux === mux },
                open = { mux.openStream("session/control") },
                onItem = { item -> decodeOrNull(SessionControlFrameSerializer, item)?.let { handleControlFrame(it) } },
                onFailure = { log("session/control ended", it) },
            )
        }
        workspaceJob?.cancel()
        workspaceJob = scope.launch {
            followAuthoritativeStream(
                current = { connectionManager.generation?.mux === mux },
                open = { mux.openStream("workspace/follow") },
                onItem = { item ->
                    val frame = decodeOrNull(WorkspaceFollowFrameSerializer, item)
                    if (frame is WorkspaceFollowFrame.Baseline || frame is WorkspaceFollowFrame.Replace) {
                        _pinAvailable.value = ((item as? JsonObject)?.get("value") as? JsonObject)
                            ?.containsKey("pinnedSessionIds") == true
                    }
                    if (frame is WorkspaceFollowFrame.Pinned) _pinAvailable.value = true
                    frame?.let { handleWorkspaceFrame(it) }
                },
                onFailure = { log("workspace/follow ended", it) },
            )
        }
    }

    /** Decode one stream item, or null when it does not match the expected frame union. */
    private fun <T> decodeOrNull(serializer: kotlinx.serialization.KSerializer<T>, item: JsonElement): T? =
        runCatching { decodeFromJsonElement(serializer, item) }.getOrNull()

    private fun triggerBaseline(
        generationClientId: String? = null,
        force: Boolean = false,
        source: BaselineTriggerSource = BaselineTriggerSource.CONNECTED_GENERATION,
    ) {
        val job = synchronized(baselineStateLock) {
            // A queued generation is not necessarily the owner of the in-flight request.
            // Replace the old worker immediately, even if the ready event has not arrived yet.
            if (baselineRunning && generationClientId != null && baselineWorkerClientId != generationClientId) {
                baselineWorkerJob?.cancel()
                baselineWorkerJob = null
                baselineRunning = false
                baselineDirty = false
                baselineQueuedClientId = null
                baselineActiveWorkerId = null
                baselineWorkerClientId = null
            }
            if (!shouldQueueBaselineForRequest(
                    generationClientId = generationClientId,
                    lastQueuedClientId = baselineQueuedClientId,
                    force = force,
                )) {
                Log.d(TAG, "baseline request coalesced source=${source.label} generationKnown=${generationClientId != null}")
                return
            }
            baselineQueuedClientId = generationClientId
            baselineDirty = true
            if (baselineRunning) {
                Log.d(TAG, "baseline request queued source=${source.label} force=$force workerRunning=true generationKnown=${generationClientId != null}")
                return
            }
            baselineRunning = true
            val workerId = ++baselineWorkerSerial
            baselineActiveWorkerId = workerId
            baselineWorkerClientId = generationClientId
            Log.d(TAG, "baseline worker started worker=$workerId source=${source.label} force=$force generationKnown=${generationClientId != null}")
            // Publish the job and its ownership atomically before it can execute or be cancelled.
            scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    while (true) {
                        synchronized(baselineStateLock) {
                            if (baselineActiveWorkerId != workerId || !baselineDirty) {
                                if (baselineActiveWorkerId == workerId) baselineRunning = false
                                return@launch
                            }
                            baselineDirty = false
                        }
                        Log.d(TAG, "baseline run begin worker=$workerId")
                        baselineMutex.withLock {
                            try {
                                baseline()
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                log("baseline failed", e)
                            }
                        }
                    }
                } finally {
                    synchronized(baselineStateLock) {
                        if (baselineActiveWorkerId == workerId) {
                            baselineRunning = false
                            baselineActiveWorkerId = null
                            baselineWorkerClientId = null
                            baselineWorkerJob = null
                        }
                    }
                    Log.d(TAG, "baseline worker finished worker=$workerId")
                }
            }.also { baselineWorkerJob = it }
        }
        job.start()
    }

    private suspend fun baseline() {
        val baselineGeneration = connectionManager.generation ?: run {
            Log.w(TAG, "baseline skipped reason=no-generation")
            return
        }
        val baselineHostId = sessionBaselineHostId(connectionManager.state.value.host?.id, connectionHostId)
        if (baselineHostId != connectionManager.state.value.host?.id) {
            Log.w(TAG, "baseline skipped reason=host-mismatch expectedSet=${baselineHostId != null}")
            return
        }
        // Whether content search works is a fact about the harness we just reached, so a fresh
        // connection re-earns the answer rather than inheriting the previous host's.
        _contentSearchAvailable.value = true
        // Before the list read: the workspace and control streams each open with their own
        // complete baseline, and the list is what their increments are applied on top of.
        startHostStreams(baselineGeneration)
        _hostInfo.value = baselineGeneration.description
        refreshSessions(baselineGeneration, baselineHostId)
        // The list rows mark Sessions the Host delivers automation tasks into. Its catalog is
        // Host-wide, so one read after the baseline populates every row; the worker also refreshes
        // it on each `schedule/changed`.
        requestScheduledTaskMarks()
        // Model choices belong to the connected host, not to the first session opened. Load the
        // catalog during cold-start baseline so opening the model sheet immediately cannot show an
        // empty list before openSession has had a chance to run its session-scoped refresh.
        refreshModelCatalog()
        // Host-scoped and needed before anything is tapped: the chat bar names the session's preset
        // as soon as it renders, and without the roster it could only show the raw wire id.
        refreshAgentPresets()
    }

    // ------------------------------------------------------------------ host event frames
    /**
     * One frame of the host's `$events` stream.
     *
     * This is the whole of what arrives unbidden in 0.1.2. Session events are not here — they
     * belong to a per-session `session/follow` stream — and neither is queue, job or projection
     * state, which belongs to `session/control`. What is left is notifications and the two
     * agent-scoped waterfalls.
     */
    private fun handleEventFrame(frame: RemoteEventFrame) {
        when (frame) {
            is RemoteEventFrame.Emit -> handleNotification(frame.event, frame.args)
            is RemoteEventFrame.Waterfall -> handleWaterfall(frame)
            is RemoteEventFrame.Cancel -> handleWaterfallCancelled(frame.eventId)
            // Consumed by the connection loop's handshake; it never forwards one.
            is RemoteEventFrame.Ready -> Unit
            is RemoteEventFrame.Unknown -> log("unknown host event frame ${frame.type}")
        }
    }

    /**
     * One ordinary host notification.
     *
     * Arguments are positional — the host forwards the Cordis listener's own argument list — so
     * these read by index rather than by key. None of them is replayed after a reconnect, which
     * is why every one of them is either repairable from the session list baseline or purely
     * advisory.
     */
    private fun handleNotification(event: String, args: List<JsonElement>) {
        fun str(i: Int) = args.getOrNull(i)?.jsonPrimitive?.contentOrNull
        when (event) {
            "api-session/added" -> {
                args.firstOrNull()?.let { onSessionAdded(it) }
                scope.launch {
                    val generation = connectionManager.generation
                    if (generation != null) triggerBaseline(
                        generation.clientId,
                        force = true,
                        source = BaselineTriggerSource.SESSION_ADDED_NOTIFICATION,
                    ) else refreshSessions()
                }
            }
            "api-session/removed" -> str(0)?.let { onSessionRemoved(it) }
            "api-session/status" -> {
                val sid = str(0) ?: return
                val running = args.getOrNull(1)?.jsonPrimitive?.booleanOrNull ?: false
                setRunning(sid, running)
            }
            "api-session/activity" -> {
                // Only reorders the list; the durable value is the session's own projection, so a
                // missed one is corrected by the next list read rather than lost.
                val sid = str(0) ?: return
                val updatedAt = args.getOrNull(1)?.jsonPrimitive?.longOrNull ?: return
                setUpdatedAt(sid, updatedAt)
            }
            "api-session/error" -> setConnectionError(str(1))
            "schedule/changed" -> {
                scheduleRevision.value += 1
                requestScheduledTaskMarks()
            }
            "settings/document-updated" -> {
                val namespace = str(0)
                if (namespace == "ui-chat" || namespace == "ui-settings" ||
                    namespace == TimelineDisplaySettings.NAMESPACE) {
                    val clientId = connectionManager.generation?.clientId
                    if (clientId != null) scope.launch { refreshTranscriptPresentation(clientId) }
                }
            }
            "commands/change" -> scope.launch { refreshCommands() }
            "auxiliary-model/changed" -> scope.launch { refreshModelCatalog() }
            "agent-preset/selected" -> scope.launch {
                refreshAgentPresets()
                refreshCommands()
            }
            else -> Unit
        }
    }

    /** One pending agent-scoped request awaiting this client's answer. */
    private fun handleWaterfall(frame: RemoteEventFrame.Waterfall) {
        when (frame.event) {
            APPROVAL_REQUEST_EVENT -> {
                val request = runCatching {
                    decodeFromJsonElement(ApprovalRequestEvent.serializer(), frame.request)
                }.getOrNull() ?: return
                handleApprovalRequested(frame.eventId, frame.agentId, request)
            }
            USER_QUESTIONS_REQUEST_EVENT -> {
                val request = runCatching {
                    decodeFromJsonElement(AskUserQuestionRequestEvent.serializer(), frame.request)
                }.getOrNull() ?: return
                handleQuestionRequested(frame.eventId, frame.agentId, request.questions, frame.clientId, request.wait, request.timeout?.id)
            }
            else -> log("unhandled waterfall ${frame.event}")
        }
    }

    /**
     * A pending request was withdrawn: another client answered it, or the host's caller cancelled.
     *
     * Replaces the `approval/resolved` and `question/resolved` frames, and covers both — an
     * `eventId` identifies the request without saying which kind it was, so both registries are
     * checked.
     */
    private fun handleWaterfallCancelled(eventId: String) {
        questionWaitJobs.remove(eventId)?.cancel()
        questionDeadlineJobs.remove(eventId)?.cancel()
        // A Web client can answer before Android has finished publishing its local registry. Use the
        // visible state as a second correlation source so a remote answer cannot leave a stale panel.
        val visibleApproval = _pendingApproval.value
        val approval = synchronized(lock) { approvalRequests.remove(eventId) }
        val approvalSessionId = approval?.sessionId
            ?: visibleApproval?.takeIf { it.approvalId == eventId }?.sessionId
        if (approvalSessionId != null) {
            synchronized(lock) {
                removePendingLocked(approvalSessionId, "approval")
                emitSessionsLocked()
            }
            if (_pendingApproval.value?.approvalId == eventId) _pendingApproval.value = null
            return
        }
        val sessionId = synchronized(lock) {
            questionEventBySession.entries.firstOrNull { it.value == eventId }?.key
        } ?: pendingQuestionsBySession.value.values.firstOrNull { it.rpcId == eventId }?.sessionId
        if (sessionId == null) return
        synchronized(lock) {
            if (questionEventBySession[sessionId] == eventId) {
                questionEventBySession.remove(sessionId)
                questionClientBySession.remove(sessionId)
                removePendingLocked(sessionId, "question")
                removePendingLocked(sessionId, "plan-review")
                emitSessionsLocked()
            }
        }
        removeQuestion(sessionId, eventId)
    }

    // ------------------------------------------------------------------ control stream
    /**
     * One frame of the host-wide live-control stream.
     *
     * Pending input arrives through the authoritative `inbox` projection, whose value replaces
     * the queue derived by this client. Jobs use the separate `job/list` Remote stream.
     */
    private fun handleControlFrame(frame: SessionControlFrame) {
        when (frame) {
            is SessionControlFrame.Baseline -> {
                // The baseline contains projections for every session, including cold sessions.
                // Preserve their inbox-derived queues so switching later cannot show a stale empty queue.
                val inboxSessionIds = frame.value.projections.filterValues { block ->
                    (block["values"] as? JsonObject)?.containsKey("inbox") == true
                }.keys
                frame.value.projections.forEach { (sid, block) -> applyProjectionBaseline(sid, block) }
                legacyJobRosters = frame.value.jobs
                val selected = synchronized(lock) { currentId }
                if (selected != null && jobListSupportedGeneration != connectionManager.generation?.clientId) {
                    frame.value.jobs[selected]?.let { applyJobs(selected, it) }
                }
                // Compatibility: older hosts have no `inbox` projection and publish queues here.
                frame.value.queues
                    .filterKeys { it !in inboxSessionIds }
                    .forEach { (sid, items) -> applyLegacyQueue(sid, items) }
            }
            // Compatibility with pre-inbox-projection hosts.
            is SessionControlFrame.Queue -> applyLegacyQueue(frame.sessionId, frame.items)
            is SessionControlFrame.Jobs -> {
                legacyJobRosters = legacyJobRosters + (frame.sessionId to frame.jobs)
                if (jobListUnsupportedGeneration == connectionManager.generation?.clientId ||
                    jobListSupportedGeneration != connectionManager.generation?.clientId
                ) {
                    applyJobs(frame.sessionId, frame.jobs)
                }
            }
            is SessionControlFrame.Projection -> {
                frame.changes.forEach { change ->
                    if (change.key == "inbox") applyInboxProjection(frame.sessionId, change.value, frame.seq)
                }
                synchronized(lock) {
                    if (frame.sessionId == currentId) {
                        frame.changes.forEach { change ->
                            mergeProjectionLocked(change.key, frame.seq, change.value)
                        }
                        publishControlProjectionsLocked(frame.sessionId)
                    } else {
                        frame.changes.forEach { change ->
                            if (change.key == "title") {
                                (change.value as? JsonPrimitive)?.contentOrNull?.let { title ->
                                    setTitle(frame.sessionId, title)
                                }
                            }
                        }
                    }
                }
            }
            is SessionControlFrame.Unknown -> log("unknown control frame ${frame.type}")
        }
    }

    /** Replace one session's pending queue from a pre-inbox-projection host control snapshot. */
    private fun applyLegacyQueue(sessionId: String, items: List<QueuedInboxItem>) {
        setQueue(sessionId, items.map(::queuedInboxItemToQueueItem))
    }

    /** Replace one session's pending queue from the authoritative durable `inbox` projection. */
    private fun applyInboxProjection(sessionId: String, value: JsonElement, seq: Int? = null) {
        val inbox = runCatching { decodeFromJsonElement(InboxView.serializer(), value) }.getOrNull()
            ?: return
        val nextQueue = inbox.nextTurn.map { inboxMessageToQueueItem(it, "queued") } +
            inbox.nextStep.map { message ->
                inboxMessageToQueueItem(
                    message,
                    if (message.source?.kind == "user") "steering" else "context",
                )
            }
        synchronized(lock) {
            if (!inboxProjectionWatermarks.accept(sessionId, seq)) return
            queueBySession[sessionId] = nextQueue
            reconcileQueuedPromptsLocked(sessionId, nextQueue)
            pendingQueueSubmissionBySession.remove(sessionId)
            if (sessionId == currentId) {
                currentQueue = nextQueue
                rebuildCurrentLocked()
            }
        }
    }

    /** Server queue ownership overrides any locally guessed transcript placement. */
    private fun reconcileQueuedPromptsLocked(sessionId: String, queue: List<QueueItem>) {
        val queuedRequestIds = promptQueueReconciliation.observe(queue)
        val removedIds = optimisticPromptBySession[sessionId].orEmpty()
            .mapNotNullTo(mutableSetOf()) { it.requestId.takeIf(queuedRequestIds::contains) }
        optimisticPromptBySession[sessionId]?.removeAll { it.requestId in removedIds }
        if (optimisticPromptBySession[sessionId].isNullOrEmpty()) optimisticPromptBySession.remove(sessionId)
        if (removedIds.isNotEmpty() && sessionId == currentId && followCursor == null) {
            _currentConversation.value?.takeIf { it.sessionId == sessionId }?.let { current ->
                // Optimistic rows use Long.MAX_VALUE - list size + index, unlike durable event seqs.
                val nodes = current.nodes.filterNot { node ->
                    node is UserMessageNode && node.messageId in removedIds &&
                        node.seq >= Long.MAX_VALUE - Int.MAX_VALUE.toLong()
                }
                if (nodes.size != current.nodes.size) {
                    val updated = current.copy(nodes = nodes)
                    _currentConversation.value = updated
                    conversationCache[sessionId] = updated
                }
            }
        }
    }

    /** Install an authoritative complete queue from either current or legacy host protocol. */
    private fun setQueue(sessionId: String, nextQueue: List<QueueItem>) {
        synchronized(lock) {
            queueBySession[sessionId] = nextQueue
            reconcileQueuedPromptsLocked(sessionId, nextQueue)
            pendingQueueSubmissionBySession.remove(sessionId)
            if (sessionId == currentId) {
                currentQueue = nextQueue
                // Keep the displayed cached transcript while the follow stream is recovering.
                publishControlProjectionsLocked(sessionId)
            }
        }
    }

    private fun applyJobs(sessionId: String, jobs: List<JobView>) {
        synchronized(lock) {
            if (sessionId == currentId) _jobs.value = jobs
        }
    }

    private fun startJobList(sessionId: String) {
        if (jobFollowSessionId != sessionId) {
            jobFollowJobs.values.forEach(Job::cancel)
            jobFollowJobs.clear()
            followedJobIds.clear()
            jobOutputBuffers.clear()
            _jobOutputById.value = emptyMap()
            jobFollowSessionId = sessionId
        }
        jobFollowJobs.values.forEach(Job::cancel)
        jobFollowJobs.clear()
        jobListJob?.cancel()
        val generation = connectionManager.generation
        if (generation == null) {
            _jobs.value = emptyList()
            return
        }
        val args = buildJsonObject {
            put("request", encodeToJsonElement(JobListRequest.serializer(), JobListRequest(sessionId)))
        }
        _jobs.value = emptyList()
        jobListUnsupportedGeneration = null
        jobListJob = scope.launch {
            try {
                generation.mux.openStream("job/list", args).collect { item ->
                    decodeOrNull(JobListFrameSerializer, item)?.let { frame ->
                        jobListSupportedGeneration = generation.clientId
                        jobListUnsupportedGeneration = null
                        legacyJobRosters = legacyJobRosters - sessionId
                        applyJobs(sessionId, frame.jobs)
                        followedJobIds.toList().forEach { jobId -> setJobOutputFollowed(jobId, true) }
                    }
                }
            } catch (failure: kotlinx.coroutines.CancellationException) {
                throw failure
            } catch (failure: dev.dsh.mobile.mesh.core.wire.RemoteStreamException) {
                log("job/list ended for $sessionId", failure)
                if (isUnsupportedJobListFailure(failure.error, carrierFailure = failure.carrier)) {
                    jobListUnsupportedGeneration = generation.clientId
                    legacyJobRosters[sessionId]?.let { applyJobs(sessionId, it) }
                }
            } catch (failure: Throwable) {
                log("job/list ended for $sessionId", failure)
            }
        }
    }

    /** Follow or pause one selected-session job; reopening resumes from its last accepted byte cursor. */
    fun setJobOutputFollowed(jobId: String, followed: Boolean) {
        if (!followed) {
            followedJobIds.remove(jobId)
            jobFollowJobs.remove(jobId)?.cancel()
            return
        }
        followedJobIds.add(jobId)
        if (jobFollowJobs[jobId]?.isActive == true) return
        val sessionId = currentSessionId.value ?: return
        val generation = connectionManager.generation ?: return
        val buffer = jobOutputBuffers.getOrPut(jobId) { JobOutputBuffer() }
        val request = JobFollowRequest(sessionId = sessionId, jobId = jobId, from = buffer.snapshot.cursor)
        val args = buildJsonObject {
            put("request", encodeToJsonElement(JobFollowRequest.serializer(), request))
        }
        val activeSessionId = sessionId
        jobFollowJobs[jobId] = scope.launch {
            try {
                generation.mux.openStream("job/follow", args).collect { item ->
                    val frame = decodeOrNull(JobFollowFrameSerializer, item) ?: return@collect
                    if (currentSessionId.value != activeSessionId || connectionManager.generation?.clientId != generation.clientId) return@collect
                    buffer.apply(frame)
                    when (frame) {
                        is JobFollowFrame.Opened -> updateJobRow(frame.job)
                        is JobFollowFrame.Status -> {
                            updateJobRow(frame.job)
                            followedJobIds.remove(jobId)
                        }
                        is JobFollowFrame.Output, is JobFollowFrame.Unknown -> Unit
                    }
                    _jobOutputById.value = _jobOutputById.value + (jobId to buffer.snapshot)
                }
            } catch (failure: kotlinx.coroutines.CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                if (currentSessionId.value == activeSessionId && connectionManager.generation?.clientId == generation.clientId) {
                    buffer.fail(failure.message ?: "Job output stream ended")
                    _jobOutputById.value = _jobOutputById.value + (jobId to buffer.snapshot)
                }
                log("job/follow ended for $jobId", failure)
            } finally {
                if (jobFollowJobs[jobId] === currentCoroutineContext()[Job]) jobFollowJobs.remove(jobId)
            }
        }
    }

    private fun updateJobRow(job: JobView) {
        _jobs.value = _jobs.value.map { if (it.id == job.id) job else it }
    }

    /** Request the registry to stop a job currently visible to the selected session. */
    suspend fun killJob(jobId: String): Boolean {
        val sessionId = currentSessionId.value ?: return false
        val api = apiOrNull() ?: return false
        return when (val result = api.jobKill(JobKillRequest(sessionId, jobId))) {
            is RpcResult.Ok -> true
            is RpcResult.Err -> {
                log("job/kill failed for $jobId: ${result.error.code}")
                false
            }
        }
    }

    /**
     * Merge a projection baseline for one session.
     *
     * The tail page's baseline and the control stream's are produced independently, so neither is
     * authoritative on its own; [mergeProjectionLocked] keeps whichever carries the higher
     * watermark.
     */
    private fun applyProjectionBaseline(sessionId: String, block: JsonObject) {
        val asOf = block["asOfSeq"]?.jsonPrimitive?.intOrNull ?: 0
        val values = block["values"] as? JsonObject ?: JsonObject(emptyMap())
        values["inbox"]?.let { applyInboxProjection(sessionId, it, asOf) }
        synchronized(lock) {
            if (sessionId != currentId) return@synchronized
            values.forEach { (key, value) -> mergeProjectionLocked(key, asOf, value) }
            publishControlProjectionsLocked(sessionId)
        }
    }

    /** Publish authoritative control state without replacing a cached transcript during follow recovery. */
    private fun publishControlProjectionsLocked(sessionId: String) {
        if (followCursor != null) {
            rebuildCurrentLocked()
            return
        }
        _currentConversation.value?.takeIf { it.sessionId == sessionId }?.let { current ->
            val updated = current.copy(
                projections = currentProjections.mapValues { it.value.value },
                queue = currentQueue,
                queueSubmissionPending = pendingQueueSubmissionBySession.contains(sessionId),
            )
            _currentConversation.value = updated
            conversationCache[sessionId] = updated
        }
    }

    // ------------------------------------------------------------------ workspace stream
    /**
     * One frame of the workspace registry stream.
     *
     * The `order` frame is complete and authoritative; display order is never inferred from the
     * arrival order of upserts, which is what makes the list converge after a reconnect baseline.
     */
    private fun handleWorkspaceFrame(frame: WorkspaceFollowFrame) {
        when (frame) {
            is WorkspaceFollowFrame.Baseline, is WorkspaceFollowFrame.Replace -> synchronized(lock) {
                val snapshot = when (frame) {
                    is WorkspaceFollowFrame.Baseline -> frame.value
                    is WorkspaceFollowFrame.Replace -> frame.value
                    else -> error("unreachable workspace snapshot")
                }
                workspaceRows.clear()
                workspaceOrder.clear()
                for (w in snapshot.items) workspaceRows[w.workspaceId] = w.toRow()
                workspaceOrder.addAll(snapshot.items.map { it.workspaceId })
                environmentById.clear()
                for (environment in snapshot.environments) {
                    environmentById[environment.environmentId] = environment
                }
                _workspaceEnvironments.value = environmentById.toMap()
                _workspacesLoaded.value = true
                archived = snapshot.archivedSessionIds.toSet()
                _archivedSessionIds.value = archived
                _pinnedSessionIds.value = snapshot.pinnedSessionIds
                emitWorkspacesLocked()
                logSessionListPresentationSnapshotLocked("workspace-baseline")
            }
            is WorkspaceFollowFrame.Upsert -> upsertWorkspace(frame.workspace)
            is WorkspaceFollowFrame.Remove -> removeWorkspace(frame.workspaceId)
            is WorkspaceFollowFrame.Order -> setWorkspaceOrder(frame.workspaceIds)
            is WorkspaceFollowFrame.Archived -> setArchived(frame.archivedSessionIds)
            is WorkspaceFollowFrame.Pinned -> _pinnedSessionIds.value = frame.pinnedSessionIds
            is WorkspaceFollowFrame.Environment -> upsertEnvironment(frame.environment)
            is WorkspaceFollowFrame.EnvironmentRemoved -> removeEnvironment(frame.environmentId)
            is WorkspaceFollowFrame.Unknown -> log("unknown workspace frame ${frame.type}")
        }
    }

    /**
     * One event from the open session's follow stream.
     *
     * Through 0.1.1 this arrived for every session at once on the mux, which is how the store
     * kept list state for sessions nobody had opened. 0.1.2 has no such stream: an event is only
     * seen for the session actually being followed, and everything else about the list comes from
     * a notification or a list read.
     */
    private fun handleSessionEvent(sessionId: String, envelope: SessionEventEnvelope) {
        when (envelope.type) {
            "turn/start" -> {
                synchronized(lock) {
                    pendingPromptBySession.remove(sessionId)
                    turnStartedAtBySession[sessionId] = envelope.time
                }
                setRunning(sessionId, true)
                setBlank(sessionId, false)
            }
            "turn/end" -> {
                synchronized(lock) {
                    pendingPromptBySession.remove(sessionId)
                    turnStartedAtBySession.remove(sessionId)
                }
                setRunning(sessionId, false)
                synchronized(lock) {
                    if (currentId == sessionId) rebuildCurrentLocked()
                }
                clearPendingInteraction(sessionId)
            }
            "user/message" -> {
                setBlank(sessionId, false)
                synchronized(lock) {
                    val text = envelope.data.jsonObject["content"]?.jsonArray
                        ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                        ?.joinToString("\n")
                        .orEmpty()
                    if (text.isNotBlank()) {
                        optimisticPromptBySession[sessionId]?.removeAll { it.text == text }
                        if (optimisticPromptBySession[sessionId].isNullOrEmpty()) {
                            optimisticPromptBySession.remove(sessionId)
                        }
                    }
                }
            }
            "session/title" -> {
                val title = envelope.data.jsonObject["title"]?.jsonPrimitive?.contentOrNull
                if (title != null) setTitle(sessionId, title)
            }
        }
        // Completion notifications used to be classified from the all-session mux. That stream is
        // gone, so the session that owns the event forwards it to whoever is watching for one.
        notificationSink?.invoke(sessionId, envelope)
        synchronized(lock) {
            if (sessionId == currentId) {
                // The durable settlement and the transient rows say the same thing; the moment
                // the settlement lands the preview is redundant, and a fold that saw both would
                // show the reply twice.
                val data = envelope.data as? JsonObject
                liveAssistant.acceptDurable(
                    type = envelope.type,
                    turn = data?.get("turn")?.jsonPrimitive?.intOrNull,
                    step = data?.get("step")?.jsonPrimitive?.intOrNull,
                    seq = envelope.seq,
                    surfaceOp = envelope.surfaceOp,
                )
                appendCurrentEventLocked(envelope)
            }
        }
    }

    /**
     * Where session events go for completion notifications.
     *
     * A hook rather than a direct dependency: the notification observer already depends on this
     * store, and 0.1.2 leaves no all-session stream for it to read instead.
     */
    @Volatile
    var notificationSink: ((String, SessionEventEnvelope) -> Unit)? = null

    private fun handleApprovalRequested(eventId: String, sessionId: String, request: ApprovalRequestEvent) {
        synchronized(lock) {
            approvalRequests[eventId] =
                ApprovalRequest(sessionId, eventId, request.toolName, request.reason)
            addPendingLocked(sessionId, "approval")
            emitSessionsLocked()
        }
        _pendingApproval.value = PendingApproval(
            sessionId = sessionId,
            // The event id is the approval id now: 0.1.2 correlates a pending request by the
            // frame's own `eventId` and mints nothing separate.
            approvalId = eventId,
            rpcId = eventId,
            toolName = request.toolName,
            reason = request.reason,
        )
    }

    private fun handleQuestionRequested(
        eventId: String,
        sessionId: String,
        questions: List<AskUserQuestionItem>,
        clientId: String?,
        wait: AskUserQuestionWait?,
        timeoutId: String? = null,
    ) {
        if (shouldAttachQuestionWait(wait?.timed, wait?.callId)) {
            attachQuestionWait(eventId, sessionId, wait!!.callId, questions, clientId)
            return
        }
        synchronized(lock) {
            questionEventBySession[sessionId] = eventId
            if (clientId != null) questionClientBySession[sessionId] = clientId
            val kind = if (questions.any { it.intent is AskUserQuestionIntent.PlanReview }) {
                "plan-review"
            } else {
                "question"
            }
            addPendingLocked(sessionId, kind)
            emitSessionsLocked()
        }
        putQuestion(PendingQuestions(sessionId, eventId, questions, timeoutId = timeoutId))
        // A blocking question settles at expiry on the Host; the client only renders the deadline
        // and may disable it, so nothing here claims or rejects the request.
        if (timeoutId != null) observeQuestionDeadline(eventId, sessionId, timeoutId, clientId)
    }

    /**
     * Observe a blocking question's Host-owned deadline through `userQuestions/watchTimeout`.
     *
     * The stream yields the remaining time once, then a hold confirmation or nothing when the
     * request settles. Expiry is the Host's to enforce, so the countdown stops at zero and the
     * question leaves through the usual waterfall cancellation.
     */
    private fun observeQuestionDeadline(eventId: String, sessionId: String, timeoutId: String, clientId: String?) {
        questionDeadlineJobs.remove(eventId)?.cancel()
        val generation = connectionManager.generation?.takeIf { it.clientId == clientId } ?: return
        questionDeadlineJobs[eventId] = scope.launch {
            var countdown: Job? = null
            try {
                generation.mux.userQuestionsWatchTimeout(sessionId, timeoutId).collect { event ->
                    when (event) {
                        is UserQuestionTimeoutEvent.Remaining -> {
                            countdown?.cancel()
                            countdown = launch { countdownQuestionDeadline(sessionId, eventId, event.remainingMs) }
                        }
                        is UserQuestionTimeoutEvent.Held -> {
                            countdown?.cancel()
                            updatePendingQuestion(sessionId, eventId) {
                                it.copy(remainingMs = null, deadlineHeld = true)
                            }
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                log("question deadline observation failed for $timeoutId", failure)
            } finally {
                countdown?.cancel()
                questionDeadlineJobs.remove(eventId)
            }
        }
    }

    /** Tick a blocking question's displayed remaining time until zero, a hold, or the card leaving. */
    private suspend fun countdownQuestionDeadline(sessionId: String, eventId: String, remainingMs: Long) {
        val deadline = android.os.SystemClock.elapsedRealtime() + remainingMs.coerceAtLeast(0L)
        while (true) {
            val left = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            var live = false
            pendingQuestionsBySession.update { existing ->
                val question = existing[sessionId]?.takeIf { it.rpcId == eventId }
                if (question == null || question.deadlineHeld) {
                    existing
                } else {
                    live = true
                    existing + (sessionId to question.copy(remainingMs = left))
                }
            }
            if (!live || left == 0L) return
            delay(minOf(500L, left))
        }
    }

    /** Apply [transform] to the pending question of one session only while it is still that request. */
    private fun updatePendingQuestion(
        sessionId: String,
        eventId: String,
        transform: (PendingQuestions) -> PendingQuestions,
    ) {
        pendingQuestionsBySession.update { existing ->
            val question = existing[sessionId]?.takeIf { it.rpcId == eventId } ?: return@update existing
            existing + (sessionId to transform(question))
        }
    }

    /** Claim before showing a timed prompt; a failed claim must never offer an unanswerable card. */
    private fun attachQuestionWait(
        eventId: String,
        sessionId: String,
        callId: String,
        questions: List<AskUserQuestionItem>,
        clientId: String?,
    ) {
        questionWaitJobs.remove(eventId)?.cancel()
        val generation = connectionManager.generation?.takeIf { it.clientId == clientId } ?: return
        questionWaitJobs[eventId] = scope.launch {
            try {
                coroutineScope {
                    val opening = Channel<Long>(1)
                    val stream = launch {
                        try {
                            generation.mux.userQuestionsAttachWait(sessionId, callId).collect { remaining ->
                                opening.trySend(remaining.remainingMs.coerceAtLeast(0L))
                            }
                        } finally {
                            opening.close()
                        }
                    }
                    try {
                        val duration = opening.receiveCatching().getOrNull() ?: return@coroutineScope
                        synchronized(lock) {
                            questionEventBySession[sessionId] = eventId
                            questionClientBySession[sessionId] = generation.clientId
                            addPendingLocked(sessionId, "question")
                            emitSessionsLocked()
                        }
                        putQuestion(PendingQuestions(sessionId, eventId, questions, callId, true, duration))
                        val deadline = android.os.SystemClock.elapsedRealtime() + duration
                        while (stream.isActive && pendingQuestionsBySession.value[sessionId]?.rpcId == eventId) {
                            val left = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                            if (left == 0L) {
                                // The Host pauses its timer while this Client holds the claim.
                                connectionManager.apiForEvent(generation.clientId)?.answerEvent(
                                    generation.clientId, eventId, RemoteEventOutcome.Rejected(
                                        error = RemoteEventRejection("UserQuestionError", "question wait timed out", "ASK_TIMED_OUT"),
                                    ),
                                )
                                break
                            }
                            delay(minOf(200L, left))
                            pendingQuestionsBySession.update { existing ->
                                val question = existing[sessionId]?.takeIf { it.rpcId == eventId }
                                    ?: return@update existing
                                existing + (sessionId to question.copy(
                                    remainingMs = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L),
                                ))
                            }
                        }
                        // An accepted reply must retain the claim until the Host settles the wait.
                        if (stream.isActive && connectionManager.generation?.clientId == generation.clientId) stream.join()
                    } finally {
                        stream.cancel()
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                log("question wait claim failed for $callId", failure)
            } finally {
                questionWaitJobs.remove(eventId)
                clearQuestions(sessionId, eventId)
                if (connectionManager.generation?.clientId == generation.clientId) refreshProjections(sessionId)
            }
        }
    }

    // ------------------------------------------------------------------ session list state updates
    /**
     * One session became visible to list consumers.
     *
     * The notification carries the whole list row rather than the loose fields the old
     * `host/session-added` frame did, so this decodes a summary and folds it in.
     */
    private fun onSessionAdded(summary: JsonElement) {
        val item = runCatching {
            decodeFromJsonElement(SessionSummary.serializer(), summary)
        }.getOrNull() ?: return
        onSessionAdded(item)
    }

    private fun decodeSubagentTiming(item: SessionSummary): SubagentTimingProjection? =
        item.projections?.values?.get("subagentTiming")?.let {
            decodeOrNull(SubagentTimingProjection.serializer(), it)
        }

    /** Read the session-list facts the optional forge plugin publishes, without failing the row. */
    private fun sessionForgeFacts(item: SessionSummary): SessionForgeFacts {
        val values = item.projections?.values
        val urls = (values?.get("forgeChangeRequests") as? JsonArray).orEmpty().mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            if (row["dismissed"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
            row["url"]?.jsonPrimitive?.contentOrNull
        }
        val worktree = values?.get("forgeWorktree")?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.let {
            decodeOrNull(ForgeSessionWorktree.serializer(), it)
        }
        return SessionForgeFacts(urls, worktree?.branch)
    }

    /** Current Hosts publish the selected preset in the list projection; older ones use the row field. */
    private fun sessionAgentPreset(item: SessionSummary): String? =
        (item.projections?.values?.get("agentPreset") as? JsonPrimitive)?.contentOrNull ?: item.agentPreset

    private fun onSessionAdded(item: SessionSummary) {
        val blank = synchronized(lock) {
            val existing = sessionRows[item.sessionId]
            sessionRemovedRevisionBySession.remove(item.sessionId)
            sessionAddedRevisionBySession[item.sessionId] = ++sessionMembershipRevision
            val rowBlank = item.sessionId !in nonBlankSessions && (existing?.blank ?: true) && item.blank
            if (!rowBlank) nonBlankSessions.add(item.sessionId)
            val title = titleBySession[item.sessionId] ?: extractTitle(item.projections)?.also {
                titleBySession[item.sessionId] = it
                titleRevisionBySession[item.sessionId] = ++titleRevision
            }
            val row = existing?.copy(
                title = title ?: existing.title,
                blank = rowBlank,
                parentSessionId = item.parentSessionId,
                origin = item.origin,
                cwd = item.cwd,
                agentPreset = sessionAgentPreset(item),
                agentAvailable = item.agentAvailable,
                subagentTiming = decodeSubagentTiming(item) ?: existing?.subagentTiming,
                boundChangeRequestUrls = sessionForgeFacts(item).changeRequestUrls,
                worktreeBranch = sessionForgeFacts(item).worktreeBranch,
            ) ?: SessionRow(
                sessionId = item.sessionId,
                title = title,
                running = runningBySession[item.sessionId] ?: item.running,
                blank = rowBlank,
                parentSessionId = item.parentSessionId,
                origin = item.origin,
                cwd = item.cwd,
                agentPreset = sessionAgentPreset(item),
                agentAvailable = item.agentAvailable,
                updatedAt = item.updatedAt,
                pendingInteraction = null,
                subagentTiming = decodeSubagentTiming(item),
                boundChangeRequestUrls = sessionForgeFacts(item).changeRequestUrls,
                worktreeBranch = sessionForgeFacts(item).worktreeBranch,
            )
            if (existing == null) {
                // New sessions appear at the front (most recent first).
                val copy = LinkedHashMap<String, SessionRow>(sessionRows.size + 1)
                copy[item.sessionId] = row
                copy.putAll(sessionRows)
                sessionRows.clear()
                sessionRows.putAll(copy)
            } else {
                sessionRows[item.sessionId] = row
            }
            emitSessionsLocked()
            rowBlank
        }
        if (!blank && _newSessionDraftScopes.value.containsKey(item.sessionId)) {
            _newSessionDraftScopes.update { it - item.sessionId }
        }
    }

    private fun onSessionRemoved(sessionId: String) {
        synchronized(lock) {
            pendingPromptBySession.remove(sessionId)
            pendingQueueSubmissionBySession.remove(sessionId)
            sessionRows.remove(sessionId)
            nonBlankSessions.remove(sessionId)
            sessionAddedRevisionBySession.remove(sessionId)
            sessionRemovedRevisionBySession[sessionId] = ++sessionMembershipRevision
            titleBySession.remove(sessionId)
            titleRevisionBySession.remove(sessionId)
            pendingKinds.remove(sessionId)
            runningBySession.remove(sessionId)
            statusRevisionBySession.remove(sessionId)
            turnStartedAtBySession.remove(sessionId)
            questionEventBySession.remove(sessionId)
            questionClientBySession.remove(sessionId)
            pendingQuestionsBySession.update { it - sessionId }
            emitSessionsLocked()
        }
        _newSessionDraftScopes.update { it - sessionId }
    }

    private fun setRunning(sessionId: String, running: Boolean) {
        synchronized(lock) {
            runningBySession[sessionId] = running
            statusRevisionBySession[sessionId] = ++statusRevision
            if (!running) turnStartedAtBySession.remove(sessionId)
            if (running) nonBlankSessions.add(sessionId)
            sessionRows[sessionId]?.let { row ->
                val next = row.copy(running = running, blank = row.blank && !running)
                if (next != row) sessionRows[sessionId] = next
            }
            if (running && sessionId == currentId) currentBlank = false
            if (sessionId == currentId) rebuildCurrentLocked()
            emitSessionsLocked()
        }
        if (running && _newSessionDraftScopes.value.containsKey(sessionId)) {
            _newSessionDraftScopes.update { it - sessionId }
        }
        if (shouldClearPendingInteractionFromSessionState(running)) {
            clearPendingInteraction(sessionId)
        }
    }

    /** Remove interaction markers once a turn has durably settled. */
    private fun clearPendingInteraction(sessionId: String) {
        synchronized(lock) {
            pendingKinds.remove(sessionId)
            questionEventBySession.remove(sessionId)
            questionClientBySession.remove(sessionId)
            approvalRequests.entries.removeIf { it.value.sessionId == sessionId }
            if (sessionId == currentId) _pendingApproval.value = null
            pendingQuestionsBySession.update { it - sessionId }
            emitSessionsLocked()
        }
    }

    /**
     * Forget every pending request that belongs to the live generation.
     *
     * An answer rides that generation's own `$events` client id, so once the carrier is gone the
     * request can no longer be answered and its badge must not outlive the panel. That is how a
     * question answered from another client while the phone was away left the list's pending badge
     * up with nothing open in the chat page: the panel was dropped with the carrier, the marker was
     * not. Whatever is genuinely still pending is re-delivered by the Host when the replacement
     * generation's `$events` stream attaches, so it comes back on its own.
     */
    private fun clearGenerationPendingInteractions() {
        questionWaitJobs.values.forEach(Job::cancel)
        questionWaitJobs.clear()
        questionDeadlineJobs.values.forEach(Job::cancel)
        questionDeadlineJobs.clear()
        execHostConnectJob?.cancel()
        execHostConnectJob = null
        execHostOptionSerial++
        execHostUnsupportedGeneration = null
        execHostHostsJob?.cancel()
        execHostHostsJob = null
        execHostApiMode = ExecHostApiMode.UNSUPPORTED
        execHostHosts = emptyList()
        _execHostOption.value = null
        _execHostConnection.value = null
        synchronized(lock) {
            pendingKinds.clear()
            approvalRequests.clear()
            questionEventBySession.clear()
            questionClientBySession.clear()
            pendingQuestionsBySession.value = emptyMap()
            _pendingApproval.value = null
            emitSessionsLocked()
        }
    }

    /** Reorder one session on a durable user message, without touching anything else about it. */
    private fun setUpdatedAt(sessionId: String, updatedAt: Long) {
        synchronized(lock) {
            val row = sessionRows[sessionId] ?: return@synchronized
            sessionRows[sessionId] = row.copy(updatedAt = updatedAt)
            emitSessionsLocked()
        }
    }

    private fun setBlank(sessionId: String, blank: Boolean) {
        synchronized(lock) {
            if (!blank) nonBlankSessions.add(sessionId)
            sessionRows[sessionId]?.let { if (it.blank != blank) sessionRows[sessionId] = it.copy(blank = blank) }
            if (sessionId == currentId) currentBlank = blank
            emitSessionsLocked()
        }
        // Once the first turn starts the session is no longer a new-session draft target: drop the
        // scope so a later draft cannot be attached to it, and so the composer can clear the
        // workspace draft as soon as it observes the scope disappear.
        if (!blank && _newSessionDraftScopes.value.containsKey(sessionId)) {
            _newSessionDraftScopes.update { it - sessionId }
        }
    }

    private fun setTitle(sessionId: String, title: String) {
        synchronized(lock) {
            titleBySession[sessionId] = title
            titleRevisionBySession[sessionId] = ++titleRevision
            sessionRows[sessionId]?.let { if (it.title != title) sessionRows[sessionId] = it.copy(title = title) }
            emitSessionsLocked()
        }
    }

    private fun upsertWorkspace(workspace: WorkspaceView) {
        synchronized(lock) {
            val row = workspace.toRow()
            if (!workspaceRows.containsKey(workspace.workspaceId)) workspaceOrder.add(workspace.workspaceId)
            workspaceRows[workspace.workspaceId] = row
            emitWorkspacesLocked()
        }
    }

    private fun isoEpochMillis(value: String): Long =
        runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)

    /** Merge one saved environment; an older unary echo cannot overwrite a newer follow frame. */
    private fun upsertEnvironment(environment: EnvironmentView) {
        synchronized(lock) {
            val current = environmentById[environment.environmentId]
            if (current != null && current.updatedAt.isNotEmpty() && environment.updatedAt.isNotEmpty() &&
                isoEpochMillis(current.updatedAt) > isoEpochMillis(environment.updatedAt)
            ) return
            environmentById[environment.environmentId] = environment
            _workspaceEnvironments.value = environmentById.toMap()
            val environmentUpdated = isoEpochMillis(environment.updatedAt)
            val mainDirectory = environment.resources.firstOrNull { it.kind == "dir" }?.path
            var changed = false
            for ((id, row) in workspaceRows) {
                if (row.defaultEnvironmentId != environment.environmentId) continue
                val nextPath = mainDirectory ?: row.path
                val nextUpdated = maxOf(row.updatedAtEpoch, environmentUpdated)
                if (nextPath != row.path || nextUpdated != row.updatedAtEpoch) {
                    workspaceRows[id] = row.copy(path = nextPath, updatedAtEpoch = nextUpdated)
                    changed = true
                }
            }
            if (changed) emitWorkspacesLocked()
        }
    }

    private fun removeEnvironment(environmentId: String) {
        synchronized(lock) {
            if (environmentById.remove(environmentId) != null) {
                _workspaceEnvironments.value = environmentById.toMap()
            }
        }
    }

    private fun removeWorkspace(workspaceId: String) {
        synchronized(lock) {
            workspaceRows.remove(workspaceId)
            workspaceOrder.remove(workspaceId)
            emitWorkspacesLocked()
        }
    }

    private fun setWorkspaceOrder(ids: List<String>) {
        synchronized(lock) {
            workspaceOrder.clear()
            workspaceOrder.addAll(ids)
            emitWorkspacesLocked()
        }
    }

    private fun setArchived(ids: List<String>) {
        synchronized(lock) {
            archived = ids.toSet()
            _archivedSessionIds.value = archived
        }
    }

    /**
     * How many Sessions the Host's `workspace/sessions-active` refusal named.
     *
     * Read off `details.sessions` rather than off the message, which is Host-authored prose. An
     * unreadable payload counts as one so the caller still says "a session is still running"
     * instead of claiming the workspace was empty.
     */
    private fun activeSessionCount(details: JsonElement): Int {
        val sessions = (details as? JsonObject)?.get("sessions") as? JsonArray ?: return 1
        return sessions.size.coerceAtLeast(1)
    }

    private fun setConnectionError(message: String?) {
        _connectionError.value = message
    }

    /**
     * Drop a stale failure banner once something works again.
     *
     * Errors used to be set and never cleared, so one transient failure — a session that was still
     * cold when the app opened it, say — left a red banner across the whole session for the rest of
     * the run, long after the thing it described had resolved.
     */
    private fun clearConnectionError() {
        if (_connectionError.value != null) _connectionError.value = null
    }

    // ------------------------------------------------------------------ open-session fold
    /**
     * Fold one freshly-streamed event into the open session.
     *
     * The common case by far is a strictly-increasing append, which is why it is checked first:
     * the scan-and-sort below is O(n log n) and used to run for every delta of every turn. Out of
     * order or repeated sequence numbers still take the slow path, which is what makes a
     * re-delivery after a reconnect land in the right place.
     *
     * The rebuild is requested rather than performed — see [observeRebuildTicks].
     */
    private fun appendCurrentEventLocked(envelope: SessionEventEnvelope) {
        if (envelope.type == "user/message") {
            val text = envelope.data.jsonObject["content"]?.jsonArray
                ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                ?.joinToString("\n")
                .orEmpty()
            if (text.isNotBlank()) {
                optimisticPromptBySession[currentId]?.removeAll { it.text == text }
                if (optimisticPromptBySession[currentId].isNullOrEmpty()) {
                    currentId?.let { optimisticPromptBySession.remove(it) }
                }
            }
        }
        val lastSeq = currentEvents.lastOrNull()?.seq
        if (lastSeq == null || envelope.seq > lastSeq) {
            currentEvents.add(envelope)
        } else {
            val idx = currentEvents.indexOfFirst { it.seq == envelope.seq }
            if (idx >= 0) {
                currentEvents[idx] = envelope
            } else {
                currentEvents.add(envelope)
                currentEvents.sortBy { it.seq }
            }
        }
        rebuildTicks.trySend(Unit)
    }

    private fun mergeProjectionLocked(key: String, seq: Int, value: JsonElement) {
        val existing = currentProjections[key]
        if (existing == null || seq >= existing.seq) {
            currentProjections[key] = ProjectionValue(seq, value)
            // The presence of the server's catalog projection is itself authoritative, even if
            // protocol discovery is still pending or a remembered legacy version is being rechecked.
            if (key == "subagentCatalog") {
                decodeSubagentCatalogProjection(value)?.let { entries ->
                    _subagents.value = entries.map { SubagentListEntry.Projected(it) }
                }
            }
            if (key == "subagentTiming") {
                val timing = decodeOrNull(SubagentTimingProjection.serializer(), value)
                currentId?.let { sessionId ->
                    sessionRows[sessionId]?.let { row ->
                        sessionRows[sessionId] = row.copy(subagentTiming = timing)
                        emitSessionsLocked()
                    }
                }
            }
        }
    }

    private fun rebuildCurrentLocked() {
        val sid = currentId ?: return
        // Switching publishes this session's cached transcript before follow has installed its
        // journal. A queued tick or control projection must not fold that still-empty journal and
        // replace the cached content with an empty conversation in the meantime.
        if (!canRebuildFromFollow(followCursor)) {
            // A page installed just before the follow carrier dropped can never be folded into this
            // transcript. Release its waiters instead of leaving them on the publication timeout.
            releasePendingPagePublicationsLocked()
            return
        }
        val events = currentEvents.toList()
        val snapshot = EventFold(sid).fold(events, liveAssistant.transientEnvelopes())
        val optimistic = optimisticPromptBySession[sid].orEmpty()
        val optimisticNodes = optimistic.mapIndexed { index, prompt ->
            UserMessageNode(
                seq = Long.MAX_VALUE - optimistic.size + index,
                messageId = prompt.requestId,
                blocks = listOf(ChatBlock(kind = "text", text = prompt.text)),
                sourceKind = "user",
            )
        }
        val blank = if (events.isEmpty() && optimistic.isEmpty()) currentBlank else false
        val running = runningBySession[sid] ?: snapshot.running
        val pending = pendingPromptBySession.contains(sid)
        val queueSubmissionPending = pendingQueueSubmissionBySession.contains(sid)
        val turnStartedAt = resolvedTurnStartMillis(
            running = running,
            eventStartMillis = runningTurnStartMillis(events),
            rememberedStartMillis = turnStartedAtBySession[sid],
            nowMillis = System.currentTimeMillis(),
        )?.also { turnStartedAtBySession[sid] = it }
            ?: run { turnStartedAtBySession.remove(sid); null }
        val merged = snapshot.copy(
            nodes = snapshot.nodes + optimisticNodes,
            blank = blank,
            running = running || pending,
            queueSubmissionPending = queueSubmissionPending,
            turnStartedAtMillis = turnStartedAt,
            hasMore = currentHasMore,
            oldestEventSeq = events.firstOrNull()?.seq,
            queue = currentQueue,
            projections = currentProjections.mapValues { it.value.value },
        )
        _currentConversation.value = merged
        conversationCache[sid] = merged
        if (pendingPagePublications > 0) {
            // The install is now visible to the reader; page callers may release their gating.
            pendingPagePublications--
            historyPagePublication.value += 1
        }
    }

    private fun emitSessionsLocked() {
        val rows = sessionRows.values.map { row ->
            row.copy(pendingInteraction = pendingInteractionOf(pendingKinds[row.sessionId]))
        }
        _sessions.value = rows
    }

    private fun logSessionListPresentationSnapshot(source: String) = synchronized(lock) {
        logSessionListPresentationSnapshotLocked(source)
    }

    /** Counts only, so we can separate an empty server list from locally filtered presentation. */
    private fun logSessionListPresentationSnapshotLocked(source: String) {
        val archivedCount = sessionRows.keys.count { it in archived }
        val blankCount = sessionRows.values.count { it.blank }
        val completedChildCount = sessionRows.values.count { it.origin == "subagent" && !it.running }
        val workspaceLinkedIds = workspaceRows.values.flatMapTo(HashSet()) { it.sessionIds }
        val workspaceLinkedCount = workspaceLinkedIds.count { it in sessionRows }
        val unarchivedCount = sessionRows.keys.count { it !in archived }
        val unlinkedUnarchivedCount = sessionRows.keys.count { it !in archived && it !in workspaceLinkedIds }
        val listableCount = sessionRows.values.count { row ->
            row.sessionId !in archived && !row.blank && (row.origin != "subagent" || row.running)
        }
        Log.d(
            TAG,
            "session-list snapshot source=$source serverRows=${sessionRows.size} workspaces=${workspaceRows.size} " +
                "baseline=${sessionListBaselineState}:${sessionListBaselineCount ?: -1} generationKnown=${sessionListBaselineGenerationId != null} " +
                "workspaceLinks=$workspaceLinkedCount unarchived=$unarchivedCount unlinked=$unlinkedUnarchivedCount " +
                "archived=$archivedCount blank=$blankCount completedSubagents=$completedChildCount listable=$listableCount",
        )
    }

    private fun emitWorkspacesLocked() {
        val ordered = workspaceOrder.mapNotNull { workspaceRows[it] } +
            workspaceRows.values.filter { it.workspaceId !in workspaceOrder }
        _workspaces.value = ordered
    }

    private fun pendingInteractionOf(kinds: Set<String>?): String? {
        if (kinds.isNullOrEmpty()) return null
        return when {
            "question" in kinds -> "question"
            "plan-review" in kinds -> "plan-review"
            "approval" in kinds -> "approval"
            else -> null
        }
    }

    private fun addPendingLocked(sessionId: String, kind: String) {
        pendingKinds.getOrPut(sessionId) { LinkedHashSet() }.add(kind)
    }

    private fun removePendingLocked(sessionId: String, kind: String) {
        pendingKinds[sessionId]?.remove(kind)
        if (pendingKinds[sessionId].isNullOrEmpty()) pendingKinds.remove(sessionId)
    }

    private fun extractTitle(block: SessionProjectionsBlock?): String? {
        val value = block?.values?.get("title") ?: return null
        return when (value) {
            is JsonPrimitive -> value.contentOrNull
            is JsonObject -> value["title"]?.jsonPrimitive?.contentOrNull
            else -> null
        }
    }

    // ------------------------------------------------------------------ public RPC surface
    suspend fun refreshSessions() {
        val generation = connectionManager.generation ?: return
        val hostId = sessionBaselineHostId(connectionManager.state.value.host?.id, connectionHostId)
        refreshSessions(generation, hostId)
    }

    private suspend fun refreshSessions(
        expectedGeneration: dev.dsh.mobile.mesh.core.wire.HostGeneration,
        expectedHostId: String?,
    ) {
        val api = apiOrNull() ?: return
        val expectedGenerationId = expectedGeneration.clientId
        val generationIsCurrent = {
            val currentGenerationId = connectionManager.generation?.clientId
            val currentHostId = connectionManager.state.value.host?.id
            isCurrentHostResult(expectedGenerationId, currentGenerationId, expectedHostId, currentHostId)
        }
        if (!generationIsCurrent()) {
            Log.w(TAG, "session/list skipped reason=stale-generation generationCurrent=false")
            return
        }
        val requestStart = synchronized(lock) {
            Triple(statusRevision, titleRevision, sessionMembershipRevision) to ++sessionListRequestSerial
        }
        val requestStartRevision = requestStart.first.first
        val requestStartTitleRevision = requestStart.first.second
        val requestStartMembershipRevision = requestStart.first.third
        val requestSerial = requestStart.second
        Log.d(TAG, "session/list request begin generationCurrent=${generationIsCurrent()}")
        when (val r = api.sessionList(null)) {
            is RpcResult.Ok -> {
                if (!generationIsCurrent()) {
                    Log.w(TAG, "session/list result ignored reason=stale-generation generationCurrent=false")
                    return
                }
                if (r.value.items.isEmpty()) {
                    Log.w(TAG, "session/list empty response generationCurrent=true")
                } else {
                    Log.i(TAG, "session/list baseline returned count=${r.value.items.size} generationCurrent=true")
                }
                synchronized(lock) {
                    if (!generationIsCurrent() || requestSerial <= sessionListAppliedSerial) return@synchronized
                    sessionListAppliedSerial = requestSerial
                    clearConnectionError()
                    sessionListBaselineCount = r.value.items.size
                    sessionListBaselineState = "ok"
                    val listedSessionIds = r.value.items.mapTo(HashSet()) { it.sessionId }
                    val addedAfterRequest = sessionRows.values.filter { row ->
                        row.sessionId !in listedSessionIds &&
                            (sessionAddedRevisionBySession[row.sessionId] ?: 0L) > requestStartMembershipRevision
                    }
                    sessionRows.clear()
                    for (item in r.value.items) {
                        if ((sessionRemovedRevisionBySession[item.sessionId] ?: 0L) > requestStartMembershipRevision) continue
                        val title = if ((titleRevisionBySession[item.sessionId] ?: 0L) > requestStartTitleRevision || item.projections == null) {
                            titleBySession[item.sessionId]
                        } else {
                            extractTitle(item.projections).also { listed ->
                                if (listed == null) titleBySession.remove(item.sessionId)
                                else titleBySession[item.sessionId] = listed
                            }
                        }
                        // session/list is the authoritative recovery snapshot. Replacing rather than
                        // putIfAbsent repairs a stale true left behind when the previous generation
                        // missed the session's final turn/end event.
                        val running = runningStateFromList(
                            listed = item.running,
                            live = runningBySession[item.sessionId],
                            statusRevision = statusRevisionBySession[item.sessionId],
                            requestStartRevision = requestStartRevision,
                        )
                        runningBySession[item.sessionId] = running
                        if (!running) turnStartedAtBySession.remove(item.sessionId)
                        sessionRows[item.sessionId] = SessionRow(
                            sessionId = item.sessionId,
                            title = title,
                            running = running,
                            blank = item.blank && item.sessionId !in nonBlankSessions,
                            parentSessionId = item.parentSessionId,
                            origin = item.origin,
                            cwd = item.cwd,
                            agentPreset = sessionAgentPreset(item),
                            updatedAt = item.updatedAt,
                            pendingInteraction = null,
                            subagentTiming = decodeSubagentTiming(item),
                            boundChangeRequestUrls = sessionForgeFacts(item).changeRequestUrls,
                            worktreeBranch = sessionForgeFacts(item).worktreeBranch,
                        )
                    }
                    if (addedAfterRequest.isNotEmpty()) {
                        val mergedRows = LinkedHashMap<String, SessionRow>(sessionRows.size + addedAfterRequest.size)
                        addedAfterRequest.forEach { row -> mergedRows[row.sessionId] = row }
                        mergedRows.putAll(sessionRows)
                        sessionRows.clear()
                        sessionRows.putAll(mergedRows)
                    }
                    if (requestSerial == sessionListRequestSerial) {
                        sessionAddedRevisionBySession.entries.removeIf { (sessionId, revision) ->
                            revision <= requestStartMembershipRevision || sessionId in listedSessionIds
                        }
                        sessionRemovedRevisionBySession.entries.removeIf { (sessionId, revision) ->
                            revision <= requestStartMembershipRevision || sessionId !in listedSessionIds
                        }
                    }
                    if (currentId != null) rebuildCurrentLocked()
                    sessionListBaselineHostId = expectedHostId
                    sessionListBaselineGenerationId = expectedGenerationId
                    _sessionsBaselineGenerationId.value = expectedGenerationId
                    _sessionsBaselineLoaded.value = true
                    _sessionsBaselineFailed.value = false
                    emitSessionsLocked()
                    logSessionListPresentationSnapshotLocked("session-list")
                }
            }
            is RpcResult.Err -> {
                if (!generationIsCurrent()) {
                    Log.w(TAG, "session/list error ignored reason=stale-generation generationCurrent=false")
                    return
                }
                val applied = synchronized(lock) {
                    if (!generationIsCurrent() || requestSerial <= sessionListAppliedSerial) false else {
                        sessionListAppliedSerial = requestSerial
                        sessionListBaselineState = "error"
                        _sessionsBaselineGenerationId.value = expectedGenerationId
                        _sessionsBaselineLoaded.value = true
                        _sessionsBaselineFailed.value = true
                        setConnectionError(r.error.message)
                        true
                    }
                }
                if (!applied) return
                logSessionListPresentationSnapshot("session-list-error")
                Log.w(
                    TAG,
                    "session/list baseline failed transport=${dev.dsh.mobile.mesh.core.wire.TransportFailures.of(r.error)} " +
                        "httpStatus=${dev.dsh.mobile.mesh.core.wire.TransportFailures.statusOf(r.error)} generationCurrent=true",
                )
            }
        }
    }

    /**
     * Apply one workspace mutation's own answer immediately.
     *
     * `workspace.list` no longer exists; the registry is a stream, and a mutation answers with the
     * value it produced. Applying it here keeps the UI responsive without waiting for the stream
     * to commit, and the stream's next frame — which is authoritative — corrects anything this
     * guessed. Deleting is the one case that must not be optimistic in reverse: a delayed upsert
     * could otherwise resurrect a row, which is why removal goes through the same path as the
     * stream's own.
     */
    private fun applyWorkspaceValue(value: WorkspaceValue) = upsertWorkspace(value.workspace)

    private suspend fun resolveSessionAddress(sessionId: String): SessionAddress? {
        val request = currentCoroutineContext()
        val generation = connectionManager.generation
        val row = synchronized(lock) { sessionRows[sessionId] }
        if (row?.origin != "subagent") return sessionAddressFor(sessionId, row?.origin)
        val parentId = row.parentSessionId ?: run {
            synchronized(sessionSwitchStateLock) {
                request.ensureActive()
                if (sessionSwitchJob === request[Job] && connectionManager.generation === generation) {
                    setConnectionError("Subagent parent session is unavailable")
                }
            }
            return null
        }
        val api = apiOrNull() ?: return null
        val mode = subagentModeFromParent(api, parentId, sessionId) ?: run {
            synchronized(sessionSwitchStateLock) {
                request.ensureActive()
                if (sessionSwitchJob === request[Job] && connectionManager.generation === generation && apiOrNull() === api) {
                    setConnectionError("Subagent mode is unavailable")
                }
            }
            return null
        }
        return sessionAddressFor(sessionId, row.origin, parentId, mode)
    }

    suspend fun openSession(sessionId: String) {
        requestSessionOpen(sessionId) { resolveSessionAddress(sessionId) }
    }

    /** Open a child through its direct parent, matching the Web session-controller API. */
    suspend fun openSubagentSession(parentSessionId: String, childSessionId: String) {
        requestSessionOpen(childSessionId) {
            val api = apiOrNull() ?: return@requestSessionOpen null
            val mode = subagentModeFromParent(api, parentSessionId, childSessionId)
                ?: return@requestSessionOpen null
            SessionAddress.Subagent(
                parentSessionId = parentSessionId,
                childSessionId = childSessionId,
                mode = mode,
            )
        }
    }

    private fun openSessionAtAddress(sessionId: String, address: SessionAddress) {
        requestSessionOpen(sessionId) { address }
    }

    private fun requestSessionOpen(sessionId: String, resolve: suspend () -> SessionAddress?) {
        synchronized(sessionSwitchStateLock) {
            // Ownership starts at the click, not when an asynchronous address lookup finishes.
            // Cancellation also covers the protocol wait and any parent-catalog RPC.
            sessionSwitchJob?.cancel()
            val generation = connectionManager.generation
            val api = apiOrNull()
            sessionSwitchGeneration = generation
            requestedSessionId = sessionId
            sessionSwitchJob = scope.launch {
                val address = resolve() ?: return@launch
                currentCoroutineContext().ensureActive()
                openSessionOnce(sessionId, address, currentCoroutineContext()[Job]!!, generation, api)
            }
        }
    }

    private suspend fun openSessionOnce(
        sessionId: String,
        address: SessionAddress,
        request: Job,
        generation: dev.dsh.mobile.mesh.core.wire.HostGeneration?,
        expectedApi: DshApiClient?,
    ) = withContext(Dispatchers.Default) {
        // Validate and install the selection/follow under the same lock used to replace requests.
        // A newer click cannot slip between a stale request's final check and its UI publication.
        synchronized(sessionSwitchStateLock) {
            if (sessionSwitchJob !== request || !request.isActive ||
                connectionManager.generation !== generation || apiOrNull() !== expectedApi
            ) return@withContext
            val cached = synchronized(lock) { conversationCache[sessionId] }
            val api = expectedApi
            if (api == null) {
                synchronized(lock) {
                    historyPageGeneration++
                    loadingOlderGeneration = null
                    _loadingOlder.value = false
                    _loadOlderFailed.value = false
                    followCursor = null
                    releasePendingPagePublicationsLocked()
                    currentId = sessionId
                    currentAddress = address
                    _currentSessionAddress.value = address
                    currentQueue = queueBySession[sessionId] ?: cached?.queue ?: emptyList()
                    publishSelectedConversation(
                        _currentSessionId, _currentConversation, sessionId,
                        cached?.copy(queue = currentQueue),
                    )
                }
                return@withContext
            }
            _loadOlderFailed.value = false
            synchronized(lock) {
                val same = currentId == sessionId
                // Fence history pages from the previous selection/follow opening as well as queued folds.
                historyPageGeneration++
                loadingOlderGeneration = null
                _loadingOlder.value = false
                followCursor = null
                releasePendingPagePublicationsLocked()
                currentId = sessionId
                currentAddress = address
                _currentSessionAddress.value = address
                if (!same) {
                    // Keep the old fold only until the replacement snapshot is available. Most importantly,
                    // publish the per-session cache before clearing live state: a slow follow open must not
                    // turn a previously rendered conversation into the blank initial hero.
                    val cachedSnapshot = conversationCache[sessionId]
                    currentEvents.clear()
                    currentHasMore = cachedSnapshot?.hasMore ?: false
                    currentBlank = cachedSnapshot?.blank ?: (sessionRows[sessionId]?.blank ?: true)
                    currentProjections.clear()
                    // The transcript cache does not carry projection watermarks. Do not restore
                    // the catalog or use its cached working directory to authorize/route new reads.
                    cachedSnapshot?.let { snapshot ->
                        (snapshot.projections - "subagentCatalog" - WORKING_DIRECTORY_PROJECTION).forEach { (key, value) ->
                            currentProjections[key] = ProjectionValue(snapshot.lastSeq.toInt(), value)
                        }
                    }
                    currentQueue = queueBySession[sessionId] ?: cachedSnapshot?.queue ?: emptyList()
                    liveAssistant.clear()
                    _jobs.value = emptyList()
                    _skills.value = emptyList()
                    // Keep the host-scoped model catalog while switching sessions. Clearing it makes the
                    // composer show an endless loading state until a second catalog RPC completes.
                    if (modelCatalogCache == null) _models.value = null
                    _subagents.value = emptyList()
                    _subagentConversation.value = null
                    _subagentMode.value = null
                    _commands.value = emptyList()
                    _pendingPermission.value = null
                    execHostConnectJob?.cancel()
                    execHostConnectJob = null
                    _execHostConnection.value = null
                    _execHostOption.value = null
                    // The drawer closes on selection. Publish this session's cache first, never the
                    // previous session's fold or a transient null while the follow stream opens.
                    publishSelectedConversation(
                        _currentSessionId, _currentConversation, sessionId,
                        cachedSnapshot?.copy(
                            queue = currentQueue,
                            projections = cachedSnapshot.projections - WORKING_DIRECTORY_PROJECTION,
                        ),
                    )
                } else {
                    _currentSessionId.value = sessionId
                }
            }
            startFollow(sessionId, address)
            startJobList(sessionId)
            scope.launch { refreshProjections(sessionId) }
            // Keep initial/late-created stores covered; generation and open paths coalesce this request.
            if (connectionManager.supportsPermissionPresetsCatalog) scope.launch { refreshPermissionOptions() }
            // A red/orange carrier has no usable API generation. Preserve the user's chosen session
            // locally and let the connection baseline reopen it once green, rather than launching
            // several unary RPCs to the relay that recovery is actively closing.
            if (apiOrNull() != null) launchSessionMetadataRefresh(scope) {
                loadSkills(sessionId)
                loadModels(sessionId)
                refreshSubagents()
                refreshCommands()
                refreshExecHostOption(sessionId)
            }
        }
    }

    /**
     * Open the live journal for one session, replacing whatever was open.
     *
     * There is no separate history read any more. `session/follow` opens with a complete snapshot
     * carrying the first page, its projections, and the log cut the generation opened at; every
     * later item is one live event. A reconnect re-opens the stream and sends another complete
     * snapshot, so the window is replaced wholesale rather than patched — which is why the
     * snapshot handler clears the buffer instead of merging into it.
     *
     * The stream is opened with `assistantStream`, because since harness 0.1.3 that is the only
     * way to see a reply while it is written: the durable log holds one settlement per model
     * attempt and no deltas. The frames it adds are process-local presentation — never replayed,
     * never paged — and are folded after the durable window as a provisional message.
     *
     * Following does not resume a stopped agent: the host publishes a cold session's prepared
     * snapshot immediately and, when asked, promotes it in the background, so opening a
     * transcript is an observation rather than an execution. Harness 0.2.2 made that promotion
     * opt-in through `activate`; this app has always relied on the background promotion that
     * older hosts performed unconditionally, so it asks for it explicitly and lets older hosts
     * discard the undeclared member. Subagent transcripts are never activated.
     */
    private fun startFollow(sessionId: String, address: SessionAddress) {
        log("opening session/follow for $sessionId")
        followJob?.cancel()
        modsBandJob?.cancel()
        _modsBand.value = null
        synchronized(lock) {
            followCursor = null
            releasePendingPagePublicationsLocked()
        }
        val mux = connectionManager.generation?.mux
        if (mux == null) {
            log("cannot follow $sessionId: no connection generation")
            return
        }
        modsBandJob = scope.launch {
            val bandArgs = buildJsonObject { put("agentId", JsonPrimitive(sessionId)) }
            try {
                mux.openStream("claudeCodeMods/watchBand", bandArgs).collect { item ->
                    val snapshot = decodeOrNull(dev.dsh.mobile.mesh.core.wire.dto.ModsBandSnapshot.serializer(), item)
                    if (snapshot != null && currentSessionId.value == sessionId && connectionManager.generation?.mux === mux) {
                        _modsBand.value = snapshot
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: dev.dsh.mobile.mesh.core.wire.RemoteStreamException) {
                if (!isUnsupportedModsBandFailure(failure.error, failure.carrier)) {
                    log("claudeCodeMods/watchBand ended for $sessionId", failure)
                }
            } catch (failure: Throwable) {
                log("claudeCodeMods/watchBand ended for $sessionId", failure)
            }
        }
        val args = buildJsonObject {
            put(
                "request",
                encodeToJsonElement(
                    SessionFollowRequest.serializer(),
                    SessionFollowRequest(
                        address = address,
                        maxMessages = INITIAL_TRANSCRIPT_MESSAGE_COUNT,
                        assistantStream = true,
                        activate = if (address is SessionAddress.Session) true else null,
                    ),
                ),
            )
        }
        followJob = scope.launch {
            var retryMs = 1_000L
            while (connectionManager.generation?.mux === mux && currentSessionId.value == sessionId) {
                var receivedSnapshot = false
                val followStartedAt = System.nanoTime()
                try {
                    mux.openStream("session/follow", args).collect { item ->
                        currentCoroutineContext().ensureActive()
                        if (connectionManager.generation?.mux !== mux || currentSessionId.value != sessionId) return@collect
                        when (val frame = decodeOrNull(SessionFollowFrameSerializer, item)) {
                            is SessionFollowFrame.Snapshot -> {
                                receivedSnapshot = true
                                val receivedMs = (System.nanoTime() - followStartedAt) / 1_000_000
                                applyFollowSnapshot(sessionId, frame)
                                log("session/follow snapshot session=$sessionId receivedMs=$receivedMs appliedMs=${(System.nanoTime() - followStartedAt) / 1_000_000} generationCurrent=${connectionManager.generation?.mux === mux}")
                            }
                            is SessionFollowFrame.Entry -> applyFollowEntry(sessionId, frame.record)
                            is SessionFollowFrame.AssistantStream -> applyAssistantFrame(sessionId, frame)
                            null -> log("undecodable session/follow frame")
                        }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    if (connectionManager.generation?.mux !== mux || currentSessionId.value != sessionId) break
                    log("session/follow ended for $sessionId", failure)
                    if (failure is dev.dsh.mobile.mesh.core.wire.RemoteStreamException && !failure.carrier &&
                        failure.error.code != "consumer_fell_behind"
                    ) {
                        setConnectionError(failure.message)
                        break
                    }
                }
                if (connectionManager.generation?.mux !== mux || currentSessionId.value != sessionId) break
                synchronized(lock) {
                    followCursor = null
                    historyPageGeneration++
                    loadingOlderGeneration = null
                    _loadingOlder.value = false
                    releasePendingPagePublicationsLocked()
                }
                delay(retryMs)
                retryMs = if (receivedSnapshot) 1_000L else (retryMs * 2).coerceAtMost(8_000L)
            }
        }
    }

    /** Act only on the selected session's current server drawing, never a stale button. */
    suspend fun pressModsBand(generation: Long, actionId: String): String? {
        val sessionId = currentSessionId.value ?: return "no session selected"
        if (modsBand.value?.generation != generation) return "drawing changed"
        val api = apiOrNull() ?: return "not connected"
        return when (val result = api.modsPressBand(sessionId, generation, actionId)) {
            is RpcResult.Ok -> {
                if (currentSessionId.value == sessionId && modsBand.value?.generation == generation) {
                    _modsBand.value = result.value
                }
                null
            }
            is RpcResult.Err -> result.error.message
        }
    }

    /** Install one complete opening window, replacing any previous one for this session. */
    private fun applyFollowSnapshot(sessionId: String, frame: SessionFollowFrame.Snapshot) {
        val envelopes = expandRecords(frame.records)
        val page = historyTail(envelopes, INITIAL_TRANSCRIPT_MESSAGE_COUNT)
        val overDelivered = envelopes.size > page.size
        val header = frame.decodeHeader()
        synchronized(lock) {
            if (currentId != sessionId) return@synchronized
            followCursor = frame.cursor
            // Keep the currently rendered conversation while replacing the journal. Rebuilding only
            // after the complete snapshot prevents a reconnect from flashing an empty transcript.
            currentEvents.clear()
            currentEvents.addAll(page)
            currentEvents.sortBy { it.seq }
            // The follow snapshot contains durable history, not the live execution bit. Preserve
            // the status-stream value when one is already known; otherwise use the folded history
            // only as the initial fallback. Replacing a live true with a history snapshot's false
            // briefly hides the "DeepSeek is thinking" row during reconnect/open races.
            val foldedRunning = EventFold(sessionId).fold(currentEvents).running
            runningBySession[sessionId] = runningStateFromSnapshot(runningBySession[sessionId], foldedRunning)
            val headerCwd = header?.cwd?.takeIf { it.isNotBlank() }
            sessionRows[sessionId]?.let { row ->
                var next = row
                if (next.running != runningBySession[sessionId]) {
                    next = next.copy(running = runningBySession[sessionId] == true)
                }
                // The opening header is the authoritative original project directory; a Host
                // that omits it leaves the list row's directory untouched.
                if (headerCwd != null && next.cwd != headerCwd) {
                    next = next.copy(cwd = headerCwd)
                }
                if (next != row) {
                    sessionRows[sessionId] = next
                    emitSessionsLocked()
                }
            }
            currentHasMore = frame.hasMore || overDelivered
            val asOf = frame.projections["asOfSeq"]?.jsonPrimitive?.intOrNull ?: frame.cursor
            (frame.projections["values"] as? JsonObject)?.forEach { (key, value) ->
                mergeProjectionLocked(key, asOf, value)
            }
            // A reconnect mid-answer: the baseline carries the compact prefix this generation
            // missed, so the partial reply is on screen before the next live chunk arrives. A
            // host that predates the feature sends no baseline, and the preview simply waits for
            // the settlement.
            liveAssistant.seed(frame.assistantStream)
            rebuildCurrentLocked()
        }
        requestAgentPresetLabel(sessionId, header?.agentPreset)
        if (currentSessionId.value == sessionId) clearConnectionError()
    }

    /**
     * Read the display label for the preset the Session records (harness 0.4.0-alpha.1).
     *
     * The route is read-only and optional; a structured missing route disables it for the
     * current generation so older Hosts see at most one refusal. The roster remains the primary
     * source, and the label only fills a name the roster could not provide.
     */
    private fun requestAgentPresetLabel(sessionId: String, agentPreset: String?) {
        val generation = connectionManager.generation ?: return
        val key = sessionId + "\u0000" + agentPreset.orEmpty()
        synchronized(lock) {
            if (agentPresetLabelUnsupportedGeneration == generation.clientId) return
            if (!agentPresetLabelRequested.add(key)) return
        }
        scope.launch {
            val api = apiOrNull() ?: return@launch
            when (val result = api.agentPresetLabel(sessionId)) {
                is RpcResult.Ok -> result.value?.let { label ->
                    synchronized(lock) {
                        if (connectionManager.generation?.clientId == generation.clientId) {
                            _remoteAgentPresetLabels.value = _remoteAgentPresetLabels.value + (label.id to label)
                        }
                    }
                }
                is RpcResult.Err -> if (missingUnaryRemoteEndpoint(result.error, "agentPresets/label")) {
                    synchronized(lock) {
                        if (connectionManager.generation?.clientId == generation.clientId) {
                            agentPresetLabelUnsupportedGeneration = generation.clientId
                        }
                    }
                }
            }
        }
    }

    /** One live event. */
    private fun applyFollowEntry(sessionId: String, record: SessionHistoryRecord) {
        for (envelope in expandRecords(listOf(record))) {
            handleSessionEvent(sessionId, envelope)
        }
    }

    /** One process-local assistant frame: the reply being written, a chunk at a time. */
    private fun applyAssistantFrame(sessionId: String, frame: SessionFollowFrame.AssistantStream) {
        val changed = synchronized(lock) {
            if (currentId != sessionId) return
            liveAssistant.accept(frame.frame) != AssistantLiveState.Change.NONE
        }
        if (changed) rebuildTicks.trySend(Unit)
    }

    /** History records are plain events since harness 0.1.3; nothing is packed any more. */
    private fun expandRecords(records: List<SessionHistoryRecord>): List<SessionEventEnvelope> =
        records.map { wireEventToEnvelope(it.event) }

    private fun isCurrentHistoryPageLocked(fence: HistoryPageFence): Boolean =
        shouldApplyHistoryPage(
            request = fence,
            currentSessionId = currentId,
            currentGeneration = historyPageGeneration,
            currentCursor = followCursor,
            currentOldestSeq = currentEvents.firstOrNull()?.seq,
        )

    /** Fetch a missing reading anchor from the authoritative history page after follow opens. */
    suspend fun loadOlderForReadingPosition(sessionId: String) {
        if (awaitFollowCursor(sessionId, 10_000L) == null) return
        if (currentSessionId.value == sessionId && synchronized(lock) { currentHasMore }) loadOlder(sessionId)
    }

    /**
     * Wait for the follow opening that pins a backward page.
     *
     * Returns null when the selected session changed or the opening did not publish a cursor in
     * time. A page can be pinned to exactly one opening, so there is nothing useful to send before
     * this lands.
     */
    private suspend fun awaitFollowCursor(sessionId: String, timeoutMs: Long): Int? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val (selected, cursor) = synchronized(lock) { currentId to followCursor }
            if (selected != sessionId) return null
            if (cursor != null) return cursor
            if (System.currentTimeMillis() >= deadline) return null
            delay(50)
        }
    }

    /**
     * Claim the current opening for one backward page.
     *
     * Returns null when there is nothing to pin a page to (no session, address, or opening cursor)
     * or when another page already owns the loading slot. Sets the loading flag on success so the
     * caller only has to release it.
     */
    private fun beginOlderPageLocked(): PageRequestContext? {
        val sid = currentId ?: return null
        val address = currentAddress ?: return null
        val cursor = followCursor ?: return null
        if (loadingOlderGeneration == historyPageGeneration) return null
        val oldestSeq = currentEvents.firstOrNull()?.seq
        val pageContext = PageRequestContext(
            fence = HistoryPageFence(sid, historyPageGeneration, cursor, oldestSeq),
            address = address,
            oldestSeq = oldestSeq,
            cursor = cursor,
        )
        loadingOlderGeneration = historyPageGeneration
        _loadOlderFailed.value = false
        _loadingOlder.value = true
        return pageContext
    }

    /** Prefer passive events reads; only a named missing route permits the legacy read. */
    private suspend fun readSessionEvents(
        api: DshApiClient,
        request: SessionPageRequest,
        generationId: String?,
        legacy: suspend () -> RpcResult<SessionPage>,
    ): RpcResult<SessionPage> {
        if (generationId != null && synchronized(lock) { eventsUnavailableGeneration == generationId }) {
            return legacy()
        }
        val result = api.sessionEvents(request)
        if (result !is RpcResult.Err ||
            !missingUnaryRemoteEndpoint(result.error.code, result.error.details, "session/events")
        ) return result
        // A response from a retired carrier must not select or call routes on its successor.
        if (connectionManager.generation?.clientId != generationId) return result
        if (generationId != null) synchronized(lock) { eventsUnavailableGeneration = generationId }
        return legacy()
    }

    /**
     * Page one screen further back. The in-flight flag collapses duplicate requests, and a page
     * with no new records ends paging instead of walking the whole history automatically.
     * Returns whether this request installed a page; the folded snapshot may be published later.
     */
    suspend fun loadOlder(requestedSession: String): Boolean = withContext(Dispatchers.Default) {
        val api = apiOrNull() ?: return@withContext false
        // The opening wait below can outlive this carrier. A response fetched over the replaced
        // carrier must never be installed under the replacement generation's fence: the session id
        // stays the same across a reconnect, so only the carrier identity distinguishes them.
        val requestClientId = connectionManager.generation?.clientId
        fun carrierIsCurrent() = connectionManager.generation?.clientId == requestClientId
        var context = synchronized(lock) {
            if (currentId != requestedSession) return@withContext false
            beginOlderPageLocked()
        }
        if (context == null) {
            // Right after a switch the opening snapshot can still be in flight, so a deliberate
            // pull would otherwise be dropped without any spinner or failure. Wait for the
            // opening, then pin the page to it.
            val waitForOpening = synchronized(lock) {
                currentId == requestedSession && shouldWaitForFollowOpening(
                    hasMore = currentHasMore,
                    hasSession = currentId != null,
                    hasAddress = currentAddress != null,
                    hasCursor = followCursor != null,
                    pageRequestInFlight = loadingOlderGeneration == historyPageGeneration,
                )
            }
            if (!waitForOpening) return@withContext false
            log("session/page waiting ${FOLLOW_OPENING_WAIT_MS}ms for follow opening of $requestedSession")
            awaitFollowCursor(requestedSession, FOLLOW_OPENING_WAIT_MS) ?: return@withContext false
            // The reader may have switched sessions while the opening was in flight; the pull
            // belonged to the transcript it was made in.
            context = synchronized(lock) {
                if (currentId == requestedSession) beginOlderPageLocked() else null
            }
        }
        context ?: return@withContext false
        if (!carrierIsCurrent()) {
            // The wait crossed a reconnect; the claim belongs to a dead carrier.
            releaseOlderPageLoading(context.fence.generation)
            return@withContext false
        }
        val publicationBefore = historyPagePublication.value
        var pageInstalled = false
        try {
            val request = SessionPageRequest(
                address = context.address,
                throughSeq = context.cursor,
                beforeSeq = context.oldestSeq?.toInt(),
                maxMessages = HISTORY_PAGE_SIZE,
            )
            when (val r = withTimeoutOrNull(pageTimeoutForTransport(SESSION_PAGE_TIMEOUT_MS)) {
                readSessionEvents(api, request, requestClientId) { api.sessionPage(request) }
            }) {
                is RpcResult.Ok -> {
                    // Same guard as the opening window, so paging backwards stays bounded instead
                    // of pulling the whole log at once.
                    val envelopes = expandRecords(r.value.records)
                    val page = historyTail(envelopes, HISTORY_PAGE_SIZE)
                    val overDelivered = envelopes.size > page.size
                    val installed = synchronized(lock) {
                        if (!carrierIsCurrent()) return@synchronized false
                        if (!shouldApplyHistoryPage(
                                request = context.fence,
                                currentSessionId = currentId,
                                currentGeneration = historyPageGeneration,
                                currentCursor = followCursor,
                                currentOldestSeq = currentEvents.firstOrNull()?.seq,
                            )) return@synchronized false
                        val existingSeqs = currentEvents.mapTo(HashSet()) { it.seq }
                        val fresh = page.filter { it.seq !in existingSeqs }
                        if (fresh.isNotEmpty()) {
                            currentEvents.addAll(fresh)
                            currentEvents.sortBy { it.seq }
                        }
                        currentHasMore = nextHasMore(fresh.size, r.value.hasMore, overDelivered)
                        // Older-page folding can involve thousands of history records. Keep that
                        // work off the receiver's monitor so live follow consumers can continue
                        // draining their bounded mux queues while the page is installed.
                        pendingPagePublications++
                        rebuildTicks.trySend(Unit)
                        clearConnectionError()
                        _loadOlderFailed.value = false
                        true
                    }
                    if (installed) pageInstalled = true
                }
                // Not a connection fault: the session is healthy and the tail still streams, so this
                // offers a retry in the transcript rather than raising a connection banner over it.
                is RpcResult.Err -> {
                    synchronized(lock) {
                        if (isCurrentHistoryPageLocked(context.fence)) {
                            log("session/page failed for ${context.fence.sessionId}: ${r.error.code}: ${r.error.message}")
                            _loadOlderFailed.value = true
                        }
                    }
                }
                null -> {
                    synchronized(lock) {
                        if (isCurrentHistoryPageLocked(context.fence)) {
                            log("session/page timed out after ${SESSION_PAGE_TIMEOUT_MS}ms for ${context.fence.sessionId}")
                            _loadOlderFailed.value = true
                        }
                    }
                    // A history page timeout is specific to this read; it does not imply that the
                    // independent live session/follow carrier disconnected.
                }
            }
        } finally {
            releaseOlderPageLoading(context.fence.generation)
        }
        if (pageInstalled) {
            // Report completion only once the page is actually in the transcript snapshot. Callers
            // gate further paging on this result, and the reader must not see a second page requested
            // against a window that still lacks the first one.
            withTimeoutOrNull(SESSION_PAGE_PUBLICATION_TIMEOUT_MS) {
                historyPagePublication.first { it > publicationBefore }
            }
        }
        pageInstalled
    }

    /** Release the paging spinner only when the claim still belongs to this page generation. */
    private fun releaseOlderPageLoading(pageGeneration: Long) {
        synchronized(lock) {
            if (shouldReleaseHistoryPageLoading(pageGeneration, loadingOlderGeneration)) {
                loadingOlderGeneration = null
                _loadingOlder.value = false
            }
        }
    }

    /**
     * Wake callers waiting for a page snapshot when the transcript is torn down first.
     *
     * A page installed just before a switch or carrier loss may never be folded; without this the
     * caller would sit on the publication timeout even though its transcript no longer exists.
     */
    private fun releasePendingPagePublicationsLocked() {
        if (pendingPagePublications == 0) return
        pendingPagePublications = 0
        historyPagePublication.value += 1
    }

    suspend fun createSession(
        cwd: String? = null,
        workspaceId: String? = null,
        /**
         * Whether this blank session owns a workspace new-session draft. Auxiliary entry points
         * (scheduling a task) create a blank session too, but must not surface a draft the user
         * typed while starting a conversation from the session list.
         */
        ownsNewSessionDraft: Boolean = true,
    ) {
        // The Host decides whether a named blank session can be reused; never select one from
        // possibly stale workspace and session projections on this client.
        val api = apiOrNull() ?: return
        when (val r = api.sessionCreate(SessionCreateRequest(workspaceId = workspaceId, cwd = cwd))) {
            is RpcResult.Ok -> {
                // Record what the session was created for before opening it: the first composition
                // of the chat screen uses this to pick the workspace draft, even before the
                // workspace projection has caught up with the new session id. Without a Host
                // identity there is no safe scope, so the draft stays per-session (fail closed).
                val hostId = connectionManager.state.value.host?.id ?: connectionHostId
                val generation = connectionManager.generation
                if (ownsNewSessionDraft && hostId != null) {
                    val scope = NewSessionDraftScope(hostId = hostId, workspaceId = workspaceId)
                    _newSessionDraftScopes.update { current ->
                        // A newer blank session for the same workspace supersedes any older
                        // mapping; the draft itself stays in the UI store, keyed by scope.
                        current.filterValues { it != scope } + (r.value.sessionId to scope)
                    }
                }
                if (generation != null) triggerBaseline(
                    generation.clientId,
                    force = true,
                    source = BaselineTriggerSource.SESSION_CREATED,
                ) else refreshSessions()
                openSession(r.value.sessionId)
            }
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }

    suspend fun renameSession(sessionId: String, title: String) {
        val api = apiOrNull() ?: return
        when (val r = api.sessionRename(SessionRenameRequest(sessionId, title))) {
            is RpcResult.Ok -> setTitle(sessionId, r.value.title)
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }

    suspend fun forkSession(sessionId: String, atSeq: Long? = null) {
        val api = apiOrNull() ?: return
        when (val r = api.sessionFork(SessionForkRequest(sessionId, atSeq?.toInt()))) {
            is RpcResult.Ok -> refreshSessions()
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }

    suspend fun archiveSession(sessionId: String) {
        val api = apiOrNull() ?: return
        when (val r = api.workspaceArchiveSession(WorkspaceArchiveSessionRequest(sessionId))) {
            is RpcResult.Ok -> {
                setArchived(r.value.archivedSessionIds)
                refreshSessions()
            }
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }

    /**
     * Archive every unarchived Session of one Workspace, keeping the Workspace itself.
     *
     * Returns null when no harness is connected: the workspace verbs are silent no-ops in that
     * state, and the drawer also has nothing to report. The two refusals worth words are carried
     * apart from a carrier failure, which keeps the persistent connection banner for itself.
     */
    suspend fun archiveAllWorkspaceSessions(workspaceId: String): ArchiveAllSessionsOutcome? {
        val api = apiOrNull() ?: return null
        return when (val r = api.workspaceArchiveAllSessions(workspaceId)) {
            is RpcResult.Ok -> {
                val archived = r.value.newlyArchivedSessionIds.toSet()
                setArchived(r.value.archivedSessionIds)
                // The Host drops those pins in the same durable write, so mirroring the archive set
                // alone would leave a pin pointing at a row that is no longer on the grouped list.
                if (archived.isNotEmpty()) {
                    _pinnedSessionIds.value = _pinnedSessionIds.value.filterNot { it in archived }
                }
                refreshSessions()
                ArchiveAllSessionsOutcome.Archived
            }
            is RpcResult.Err -> when {
                r.error.code == "capability-unavailable" -> ArchiveAllSessionsOutcome.Unsupported
                r.error.code == "workspace/sessions-active" -> ArchiveAllSessionsOutcome.SessionsActive(
                    activeSessionCount(r.error.details),
                )
                else -> {
                    setConnectionError(r.error.message)
                    ArchiveAllSessionsOutcome.Failed(r.error.message)
                }
            }
        }
    }

    /** Restore an archived session; the server returns the full authoritative archive set. */
    suspend fun unarchiveSession(sessionId: String) {
        val api = apiOrNull() ?: return
        when (val r = api.workspaceUnarchiveSession(WorkspaceUnarchiveSessionRequest(sessionId))) {
            is RpcResult.Ok -> {
                setArchived(r.value.archivedSessionIds)
                refreshSessions()
            }
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }

    /** Pin mutations replace the complete ordered server set; older Hosts never expose the action. */
    suspend fun setSessionPinned(sessionId: String, pinned: Boolean) {
        if (!pinAvailable.value) return
        val api = apiOrNull() ?: return
        val result = if (pinned) api.workspacePinSession(sessionId) else api.workspaceUnpinSession(sessionId)
        when (result) {
            is RpcResult.Ok -> _pinnedSessionIds.value = result.value.pinnedSessionIds
            is RpcResult.Err -> setConnectionError(result.error.message)
        }
    }

    suspend fun prompt(text: String, mode: String): PromptOutcome {
        val address = currentSessionAddress.value
        return if (address is SessionAddress.Subagent) {
            if (address.mode != "continuable") {
                PromptOutcome.Failed("one-shot subagents do not accept continuation")
            } else {
                promptSubagent(address, text, if (mode == "steer") "steer" else "queue")
            }
        } else {
            promptContent(mode, listOf(PromptContentPart.Text(text)))
        }
    }

    private suspend fun promptSubagent(
        address: SessionAddress.Subagent,
        text: String,
        delivery: String,
    ): PromptOutcome {
        val api = awaitConnectedApi() ?: return PromptOutcome.Failed("not connected")
        val request = subagentPromptRequest(
            address = address,
            requestId = newPromptRequestId(),
            text = text,
            delivery = delivery,
            clientTimeZone = TimeZone.getDefault().id,
        )
        return when (val result = api.subagentPrompt(request)) {
            is RpcResult.Ok -> PromptOutcome.Ok
            is RpcResult.Err -> {
                setConnectionError(result.error.message)
                PromptOutcome.Failed(result.error.message)
            }
        }
    }

    /**
     * Prompt with attachments: raster images (bytes submitted base64, as the browser wire does)
     * and files already staged through [uploadFile], cited by receipt.
     *
     * All of them ride *one* call. `session/prompt` takes a list of content parts and the host
     * admits that list as a single batch, which is where its per-message image count and
     * aggregate-size limits live — sending one image per call, as this client used to, split one
     * message into several and meant those two limits could never fire at all. A file's bytes
     * never ride the prompt: the receipt names an upload the host already holds, and the host
     * refuses one it did not mint for this session.
     */
    suspend fun promptWithAttachments(
        text: String,
        mode: String,
        images: List<EncodedImageAttachment>,
        fileReceipts: List<String> = emptyList(),
    ): PromptOutcome {
        if (currentSessionAddress.value is SessionAddress.Subagent) {
            return PromptOutcome.Failed("subagent continuation does not accept attachments")
        }
        val parts = mutableListOf<PromptContentPart>()
        if (text.isNotBlank()) parts.add(PromptContentPart.Text(text))
        images.mapTo(parts) { PromptContentPart.Image(it.mediaType, it.data, it.name) }
        fileReceipts.mapTo(parts) { PromptContentPart.File(it) }
        return promptContent(mode, parts)
    }

    /**
     * Stage one file for the open session and answer with its receipt.
     *
     * The bytes are streamed to the raw-byte route the way the web client does it, so a large
     * file never sits in memory as base64. A deployment or relay that does not serve that route
     * answers 404, which is a missing capability rather than a broken link; a file that fits
     * comfortably in an RPC body is then retried through the `fileUploads/upload` Remote, which
     * every 0.1.3 host composes beside the route. [open] is called once per attempt and must
     * answer a fresh stream positioned at the first byte.
     *
     * A refusal is the composer's problem, not the connection's, so nothing here raises the
     * connection banner: the chip that owns the file shows the failure and offers a retry.
     */
    fun acquireFileTransferLease(): AutoCloseable = connectionManager.acquireFileTransferLease()

    suspend fun uploadFile(
        name: String,
        size: Long,
        open: () -> InputStream?,
        onProgress: (sent: Long) -> Unit = {},
        fileTransferLease: AutoCloseable? = null,
    ): RpcResult<FileUploadValue> = withContext(Dispatchers.IO) {
        val transferLease = fileTransferLease ?: connectionManager.acquireFileTransferLease()
        try {
        val sid = currentSessionId.value
            ?: return@withContext RpcResult.Err(RpcError("internal", "no open session"))
        val api = awaitConnectedApi(timeoutMs = FILE_UPLOAD_API_WAIT_MS)
            ?: return@withContext RpcResult.Err(RpcError("internal", "not connected"))
        val stream = open()
            ?: return@withContext RpcResult.Err(RpcError("internal", "could not read the file"))
        val uploadStartedAt = System.nanoTime()
        var sentBytes = 0L
        val progress: (Long) -> Unit = { sent ->
            sentBytes = sent
            onProgress(sent)
        }
        log("file upload attempt=1 started bytes=$size")
        val streamed = stream.use { api.uploadFileBinary(sid, name, size, it, progress) }
        logFileUploadResult(attempt = "1", startedAtNanos = uploadStartedAt, sentBytes = sentBytes, result = streamed)
        // The mesh/SSH relay can be renewed while a file picker or transient carrier interruption
        // is in progress. A one-shot body cannot be replayed by OkHttp, so retry once here with a
        // newly opened stream. Only retry transport/internal failures; host refusals are final.
        val delivered = if (streamed is RpcResult.Err && streamed.error.code == "internal") {
            log("file upload retry scheduled bytes=$size afterMs=$FILE_UPLOAD_RETRY_DELAY_MS")
            delay(FILE_UPLOAD_RETRY_DELAY_MS)
            open()?.use { retryStream ->
                sentBytes = 0L
                onProgress(0)
                val retryStartedAt = System.nanoTime()
                log("file upload attempt=2 started bytes=$size")
                api.uploadFileBinary(sid, name, size, retryStream, progress).also { retryResult ->
                    logFileUploadResult(attempt = "2", startedAtNanos = retryStartedAt, sentBytes = sentBytes, result = retryResult)
                }
            } ?: streamed.also {
                log("file upload retry skipped: source could not be reopened")
            }
        } else streamed
        if (delivered !is RpcResult.Err || delivered.error.code != "capability-unavailable") return@withContext delivered
        val unavailable = delivered
        if (size !in 0..MAX_ENCODED_UPLOAD_BYTES) return@withContext unavailable
        log("upload route unavailable; falling back to fileUploads/upload for ${size}B")
        val bytes = open()?.use { it.readBytes() }
            ?: return@withContext RpcResult.Err(RpcError("internal", "could not read the file"))
        val fallbackStartedAt = System.nanoTime()
        log("file upload fallback started bytes=${bytes.size}")
        api.fileUploadEncoded(
            sid,
            EncodedFileUploadRequest(data = Base64.encodeToString(bytes, Base64.NO_WRAP), name = name),
        ).also { result ->
            onProgress(bytes.size.toLong())
            logFileUploadResult(attempt = "fallback", startedAtNanos = fallbackStartedAt, sentBytes = bytes.size.toLong(), result = result)
        }
        } finally {
            transferLease.close()
        }
    }

    private suspend fun promptContent(mode: String, content: List<PromptContentPart>): PromptOutcome {
        val sid = currentSessionId.value ?: return PromptOutcome.Failed("no open session")
        // The UI can observe CONNECTED one frame before the newly published API is visible after
        // a carrier recovery. Wait for the same generation instead of turning that publication race
        // into a misleading "not connected" error.
        val api = awaitConnectedApi() ?: return PromptOutcome.Failed("not connected")
        val safeMode = if (mode == "steer") "steer" else "queue"
        // Match Web's beginSubmission timing: classify the optimistic row from the running state
        // when the user submitted, not from the state after the RPC returns. An idle submission can
        // start its turn while the RPC is in flight; it must remain a transcript row, not become a
        // queued-turn count for the turn that is already executing.
        val runningAtSubmission = synchronized(lock) {
            // The control stream and the session list can publish the running bit a few frames
            // before the follow fold updates runningBySession. Prefer either authoritative mirror so
            // a queue submission is not misclassified as a transcript message during that window.
            runningAtSubmission(
                runningBySession = runningBySession[sid] == true,
                sessionRowRunning = sessionRows[sid]?.running == true,
            )
        }
        val zone = TimeZone.getDefault().id
        val request = SessionPromptRequest(
            requestId = newPromptRequestId(),
            sessionId = sid,
            mode = safeMode,
            content = content,
            clientTimeZone = zone,
        )
        synchronized(lock) { promptQueueReconciliation.begin(request.requestId) }
        val result = try {
            api.sessionPrompt(request)
        } catch (failure: Throwable) {
            synchronized(lock) { promptQueueReconciliation.discard(request.requestId) }
            throw failure
        }
        return when (val r = result) {
            is RpcResult.Ok -> {
                // The server queue can arrive before this RPC returns. Its request id, not a
                // possibly stale running bit after reconnect, decides whether this is pending.
                synchronized(lock) {
                    val renderTranscript = promptQueueReconciliation.shouldRenderTranscript(
                        request.requestId, safeMode, runningAtSubmission, queueBySession[sid].orEmpty(),
                    )
                    if (!renderTranscript) {
                        // Pending input belongs solely to the server inbox. Never paint a transcript
                        // row when the authoritative queue confirms this request, even if the local
                        // running bit was stale during a weak-network recovery.
                    } else {
                        pendingPromptBySession += sid
                        addOptimisticPrompt(sid, request.requestId, content)
                    }
                    if (currentId == sid) rebuildCurrentLocked()
                }
                // The control stream alone supplies queue rows; it may arrive before or after
                // this response without causing a duplicate local transcript message.
                PromptOutcome.Ok
            }
            is RpcResult.Err -> if (r.error.code == ATTACHMENT_INVALID) {
                synchronized(lock) { promptQueueReconciliation.discard(request.requestId) }
                // The host declined the attachments, not the connection. Report it where they are
                // so the composer can keep them and say which bound they crossed.
                val reason = (r.error.details as? JsonObject)
                    ?.get("reason")?.jsonPrimitive?.contentOrNull
                PromptOutcome.Rejected(imageRejectionOf(reason.orEmpty()), reason)
            } else {
                synchronized(lock) { promptQueueReconciliation.discard(request.requestId) }
                setConnectionError(r.error.message)
                PromptOutcome.Failed(r.error.message)
            }
        }
    }

    private fun addOptimisticPrompt(sessionId: String, requestId: String, content: List<PromptContentPart>) {
        val text = content.filterIsInstance<PromptContentPart.Text>().joinToString("\n") { it.text }
        if (text.isBlank()) return
        synchronized(lock) {
            val prompts = optimisticPromptBySession.getOrPut(sessionId) { mutableListOf() }
            if (prompts.none { it.requestId == requestId }) {
                prompts += OptimisticPrompt(requestId, text)
                if (currentId == sessionId) rebuildCurrentLocked()
            }
        }
    }

    private fun removeOptimisticPrompt(sessionId: String, requestId: String) {
        synchronized(lock) {
            optimisticPromptBySession[sessionId]?.removeAll { it.requestId == requestId }
            if (optimisticPromptBySession[sessionId].isNullOrEmpty()) optimisticPromptBySession.remove(sessionId)
            if (currentId == sessionId) rebuildCurrentLocked()
        }
    }


    suspend fun cancelTurn() {
        val address = currentSessionAddress.value
        val api = apiOrNull() ?: return
        if (address is SessionAddress.Subagent) {
            if (address.mode == "continuable") {
                when (val r = interruptLiveSubagent(api, address.childSessionId, address.parentSessionId)) {
                    is RpcResult.Ok -> Unit
                    is RpcResult.Err -> setConnectionError(r.error.message)
                }
            }
            return
        }
        val sid = currentSessionId.value ?: return
        when (val r = api.sessionCancel(SessionCancelRequest(sid))) {
            is RpcResult.Ok -> Unit
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }

    /**
     * Interrupt one continuable child through whichever route this connection's Host answers.
     *
     * Unreleased upstream `master` renamed `subagents/interruptByParent` to
     * `subagents/interruptByUser` and reduced the call to the child identity alone; released
     * hosts still serve the parent form. The first answer is remembered for this connection
     * generation, and the fallback is taken only on structured missing-route evidence.
     */
    private suspend fun interruptLiveSubagent(
        api: DshApiClient,
        childSessionId: String,
        parentSessionId: String,
    ): RpcResult<SubagentInterruptValue> {
        val generationId = connectionManager.generation?.clientId
        val known = synchronized(lock) { subagentInterruptRoute?.takeIf { it.first == generationId }?.second }
        if (known == true) return api.subagentInterruptByUser(childSessionId)
        if (known == false) return api.subagentInterrupt(childSessionId, parentSessionId)
        val modern = api.subagentInterruptByUser(childSessionId)
        if (modern is RpcResult.Ok) {
            synchronized(lock) { subagentInterruptRoute = generationId to true }
            return modern
        }
        val failure = (modern as RpcResult.Err).error
        if (!missingUnaryRemoteEndpoint(failure.code, failure.details, "subagents/interruptByUser")) return modern
        val legacy = api.subagentInterrupt(childSessionId, parentSessionId)
        if (legacy is RpcResult.Ok) synchronized(lock) { subagentInterruptRoute = generationId to false }
        return legacy
    }

    /**
     * Update one Host automation task, preferring the 0.2.2 `schedule/edit` operation.
     *
     * 0.2.2 replaced `schedule/update` with one closed edit operation and moved conflict detection
     * onto the row's `updatedAt` revision. Both payloads are built here; the route is negotiated
     * once per connection generation, and only a structured missing-route answer switches to the
     * legacy form.
     */
    suspend fun updateScheduleTask(
        task: ScheduleCatalogEntry,
        title: String,
        prompt: String,
        timingChange: JsonObject?,
        legacyExpected: JsonObject,
        expectedGenerationId: String? = null,
    ): ScheduleMutationOutcome {
        val generation = connectionManager.generation ?: return ScheduleMutationOutcome(reload = false, message = null)
        if (expectedGenerationId != null && generation.clientId != expectedGenerationId) return ScheduleMutationOutcome(reload = false, message = null)
        val api = connectionManager.connectedApi ?: return ScheduleMutationOutcome(reload = false, message = null)
        if (connectionManager.generation !== generation) return ScheduleMutationOutcome(reload = false, message = null)
        if (scheduleEditRoute() != false) {
            val request = ScheduleEditRequest(
                id = task.id,
                action = "update",
                patch = ScheduleEditPatch(title = title, prompt = prompt, timing = timingChange),
                expectedUpdatedAt = task.updatedAt,
            )
            val result = api.scheduleEdit(request)
            if (connectionManager.generation !== generation) return ScheduleMutationOutcome(reload = false, message = null)
            when (result) {
                is RpcResult.Ok -> {
                    rememberScheduleEditRoute(modern = true, generationId = generation.clientId)
                    val value = result.value
                    return ScheduleMutationOutcome(
                        reload = value.accepted || value.missCode != null,
                        message = value.missCode ?: value.message,
                    )
                }
                is RpcResult.Err -> {
                    if (!missingScheduleEdit(result.error)) {
                        setConnectionError(result.error.message)
                        return ScheduleMutationOutcome(reload = false, message = result.error.message)
                    }
                    rememberScheduleEditRoute(modern = false, generationId = generation.clientId)
                }
            }
        }
        if (connectionManager.generation !== generation) return ScheduleMutationOutcome(reload = false, message = null)
        val legacy = api.scheduleUpdate(
            ScheduleUpdateRequest(
                sessionId = task.deliverySessionId.orEmpty(),
                id = task.id,
                expected = legacyExpected,
                title = title,
                prompt = prompt,
                change = timingChange,
            ),
        )
        if (connectionManager.generation !== generation) return ScheduleMutationOutcome(reload = false, message = null)
        return when (legacy) {
            is RpcResult.Ok -> {
                val value = legacy.value
                val saved = value.record != null
                ScheduleMutationOutcome(
                    reload = saved || value.code in LEGACY_SCHEDULE_MISS_CODES,
                    message = if (saved) null else value.message ?: value.code,
                )
            }
            is RpcResult.Err -> {
                setConnectionError(legacy.error.message)
                ScheduleMutationOutcome(reload = false, message = legacy.error.message)
            }
        }
    }

    /**
     * Delete one Host automation task, preferring the 0.2.2 `schedule/edit` delete action.
     *
     * The legacy route is used only when the Host answered the modern one as missing.
     */
    suspend fun deleteScheduleTask(task: ScheduleCatalogEntry, expectedGenerationId: String? = null): ScheduleMutationOutcome {
        val generation = connectionManager.generation ?: return ScheduleMutationOutcome(reload = false, message = null)
        if (expectedGenerationId != null && generation.clientId != expectedGenerationId) return ScheduleMutationOutcome(reload = false, message = null)
        val api = connectionManager.connectedApi ?: return ScheduleMutationOutcome(reload = false, message = null)
        if (connectionManager.generation !== generation) return ScheduleMutationOutcome(reload = false, message = null)
        if (scheduleEditRoute() != false) {
            val request = ScheduleEditRequest(
                id = task.id,
                action = "delete",
                expectedUpdatedAt = task.updatedAt,
            )
            val result = api.scheduleEdit(request)
            if (connectionManager.generation !== generation) return ScheduleMutationOutcome(reload = false, message = null)
            when (result) {
                is RpcResult.Ok -> {
                    rememberScheduleEditRoute(modern = true, generationId = generation.clientId)
                    val value = result.value
                    return ScheduleMutationOutcome(
                        reload = value.accepted || value.missCode != null,
                        message = value.missCode ?: value.message,
                    )
                }
                is RpcResult.Err -> {
                    if (!missingScheduleEdit(result.error)) {
                        setConnectionError(result.error.message)
                        return ScheduleMutationOutcome(reload = false, message = result.error.message)
                    }
                    rememberScheduleEditRoute(modern = false, generationId = generation.clientId)
                }
            }
        }
        if (connectionManager.generation !== generation) return ScheduleMutationOutcome(reload = false, message = null)
        val legacy = api.scheduleDelete(ScheduleDeleteRequest(task.deliverySessionId.orEmpty(), task.id))
        if (connectionManager.generation !== generation) return ScheduleMutationOutcome(reload = false, message = null)
        return when (legacy) {
            is RpcResult.Ok -> {
                val value = legacy.value
                ScheduleMutationOutcome(
                    reload = value.deleted || value.code == "schedule_not_found",
                    message = value.code,
                )
            }
            is RpcResult.Err -> {
                setConnectionError(legacy.error.message)
                ScheduleMutationOutcome(reload = false, message = legacy.error.message)
            }
        }
    }

    /** The modern edit route this connection generation answered, or null while unobserved. */
    private fun scheduleEditRoute(): Boolean? = synchronized(lock) {
        scheduleEditRoute?.takeIf { it.first == connectionManager.generation?.clientId }?.second
    }

    private fun rememberScheduleEditRoute(modern: Boolean, generationId: String) = synchronized(lock) {
        if (connectionManager.generation?.clientId == generationId) scheduleEditRoute = generationId to modern
    }

    private fun missingScheduleEdit(error: RpcError): Boolean =
        missingUnaryRemoteEndpoint(error.code, error.details, "schedule/edit")

    suspend fun updateQueue(itemId: String, action: String, contentText: String? = null): String? {
        val sid = currentSessionId.value ?: return "no open session"
        val api = apiOrNull() ?: return "not connected"
        val queueAction: QueueAction = when (action) {
            "remove" -> QueueAction.Remove()
            "steer" -> QueueAction.Steer()
            // Edit is a whole-content replacement, not an in-place text-only patch. Images and
            // files are durable structured blocks; converting the queue item to messageText here
            // turns them into literal placeholders and drops the references. QueueDock therefore
            // warns before opening its text-only editor when any non-text block is present.
            else -> QueueAction.Edit(listOf(ContentBlock.Text(contentText.orEmpty())))
        }
        return when (val r = api.sessionUpdateQueue(SessionUpdateQueueRequest(sid, itemId, queueAction))) {
            is RpcResult.Ok -> {
                if (action == "steer") {
                    val item = currentQueue.firstOrNull { it.id == itemId }
                    if (item != null) {
                        val optimisticId = "queue:$itemId"
                        addOptimisticPrompt(sid, optimisticId, listOf(PromptContentPart.Text(item.messageText)))
                        scope.launch {
                            delay(OPTIMISTIC_QUEUE_PROMPT_TIMEOUT_MS)
                            removeOptimisticPrompt(sid, optimisticId)
                        }
                    }
                }
                null
            }
            is RpcResult.Err -> {
                setConnectionError(r.error.message)
                r.error.message
            }
        }
    }

    /**
     * Wake an idle Agent to consume the pending queue in original order (harness 0.4.0-alpha.1).
     *
     * The route is user-triggered, never probed automatically: a Host that does not have it
     * answers a structured missing route and nothing is mutated. The caller reports that refusal.
     */
    suspend fun resumeQueue(): RpcResult<Unit> {
        val sid = currentSessionId.value
            ?: return RpcResult.Err(RpcError("session/not-found", "No session is open"))
        val api = apiOrNull()
            ?: return RpcResult.Err(RpcError("internal", "Not connected"))
        return when (val result = api.sessionResumeQueue(SessionResumeQueueRequest(sid))) {
            is RpcResult.Ok -> RpcResult.Ok(Unit)
            is RpcResult.Err -> result
        }
    }

    suspend fun respondApproval(sessionId: String, approvalId: String, allow: Boolean) {
        val api = apiOrNull() ?: return
        val request = synchronized(lock) { approvalRequests[approvalId] }
        if (request == null) {
            log("no pending approval for id $approvalId")
            return
        }
        val clientId = connectionManager.generation?.clientId
        if (clientId == null) {
            log("cannot answer approval $approvalId: no connection generation")
            return
        }
        val outcome = if (allow) ApprovalOutcome.ALLOWED_ONCE else ApprovalOutcome.REJECTED
        // The waterfall's own return value *is* the outcome string, so this claims the request
        // with a bare value rather than the object 0.1.1 posted to /api/respond.
        val result = api.answerEvent(
            clientId = clientId,
            eventId = request.eventId,
            outcome = RemoteEventOutcome.Result(value = JsonPrimitive(outcome)),
        )
        when (result) {
            is RpcResult.Ok -> clearApproval(request)
            is RpcResult.Err -> {
                // Keep the card visible so the user can retry. The request is only removed after
                // the host acknowledges the answer; otherwise a transient transport failure would
                // make an unanswered tool call disappear from the UI.
                setConnectionError(result.error.message)
                log("approval response failed for $approvalId: ${result.error.message}")
            }
        }
    }

    /** Remove an approval immediately after the host accepts the answer. */
    private fun clearApproval(request: ApprovalRequest) {
        synchronized(lock) {
            approvalRequests.remove(request.eventId)
            removePendingLocked(request.sessionId, "approval")
            emitSessionsLocked()
        }
        if (_pendingApproval.value?.approvalId == request.eventId) {
            _pendingApproval.value = null
        }
    }

    /**
     * Permanently disable the current blocking question's deadline at the person's request.
     *
     * The Host confirms the hold through the watch stream as well; this reflects the answer at
     * once so the countdown clears without waiting for the frame. False means no deadline is live
     * any more (expired or already held by someone else), which needs no error.
     */
    suspend fun holdQuestionTimeout(sessionId: String): Boolean {
        val question = pendingQuestionsBySession.value[sessionId] ?: return false
        val timeoutId = question.timeoutId ?: return false
        if (question.deadlineHeld) return true
        val api = apiOrNull() ?: return false
        return when (val result = api.userQuestionsHoldTimeout(sessionId, timeoutId)) {
            is RpcResult.Ok -> {
                if (result.value) {
                    updatePendingQuestion(sessionId, question.rpcId) {
                        it.copy(remainingMs = null, deadlineHeld = true)
                    }
                }
                result.value
            }
            is RpcResult.Err -> {
                setConnectionError(result.error.message)
                false
            }
        }
    }

    /**
     * Answers a pending question batch.
     *
     * The payload is serialized from a typed DTO rather than assembled by hand, and that is the
     * whole point of the type: `custom` belongs to the answer *item*, and the host's schema strips
     * keys it does not recognise instead of objecting to them. A `custom` written one level out
     * therefore reached the wire, was accepted, and simply never reached the model — the user's
     * typed answer deleted in transit with nothing to show for it.
     */


    suspend fun answerQuestions(sessionId: String, answer: AskUserQuestionAnswer, callId: String? = null): QuestionOutcome {
        if (callId != null && pendingQuestionsBySession.value[sessionId]?.callId != callId) {
            val continued = userQuestions.value?.active?.any { it.callId == callId && it.state == "continued" } == true
            if (!continued) return QuestionOutcome.Refused("not-pending")
            val api = apiOrNull() ?: return QuestionOutcome.Unsent("no connection is available")
            return when (val result = api.userQuestionsAnswer(sessionId, callId, answer)) {
                is RpcResult.Ok -> if (result.value) QuestionOutcome.Accepted else QuestionOutcome.Refused("not-pending")
                is RpcResult.Err -> QuestionOutcome.Unsent("${result.error.code}: ${result.error.message}")
            }
        }
        val eventId = pendingQuestionEvent(sessionId) ?: return QuestionOutcome.Refused("not-pending")
        val clientId = pendingQuestionClientId(sessionId)
            ?: return QuestionOutcome.Unsent("no event generation is available")
        val api = connectionManager.apiForEvent(clientId)
            ?: return QuestionOutcome.Unsent("event generation $clientId is no longer available")
        // The waterfall returns the answer object itself; there is no envelope around it now.
        val outcome = answerOutcome(
            api.answerEvent(
                clientId = clientId,
                eventId = eventId,
                outcome = RemoteEventOutcome.Result(
                    value = encodeToJsonElement(AskUserQuestionAnswer.serializer(), answer),
                ),
            ),
            "question response",
            sessionId,
        )
        if (outcome is QuestionOutcome.Accepted) clearQuestions(sessionId, eventId)
        return outcome
    }

    /** Remove a question panel after the host accepts the matching response. */
    private fun clearQuestions(sessionId: String, eventId: String) {
        questionDeadlineJobs.remove(eventId)?.cancel()
        synchronized(lock) {
            if (questionEventBySession[sessionId] != eventId) return
            questionEventBySession.remove(sessionId)
            questionClientBySession.remove(sessionId)
            removePendingLocked(sessionId, "question")
            removePendingLocked(sessionId, "plan-review")
            emitSessionsLocked()
        }
        removeQuestion(sessionId, eventId)
    }

    /**
     * Dismisses a pending question batch instead of answering it.
     *
     * Answering every item with an empty selection is a perfectly valid *answer*, and the model
     * reads it as "no preference". A dismissal fails the wait instead, and the host then settles
     * the tool call as cancelled. The code has to be exactly `cancelled`; the proxy refuses an
     * `ok:false` carrying any other.
     */
    suspend fun dismissQuestions(sessionId: String, callId: String? = null): QuestionOutcome {
        if (callId != null && pendingQuestionsBySession.value[sessionId]?.callId != callId) {
            return QuestionOutcome.Refused("continued questions require an answer")
        }
        val eventId = pendingQuestionEvent(sessionId) ?: return QuestionOutcome.Refused("not-pending")
        val clientId = pendingQuestionClientId(sessionId)
            ?: return QuestionOutcome.Unsent("no event generation is available")
        val api = connectionManager.apiForEvent(clientId)
            ?: return QuestionOutcome.Unsent("event generation $clientId is no longer available")
        // A rejection, not an empty answer, and not `next`: `next` would delegate to the host's
        // own later listeners, which is a different thing from the user closing the prompt.
        val outcome = answerOutcome(
            api.answerEvent(
                clientId = clientId,
                eventId = eventId,
                outcome = RemoteEventOutcome.Rejected(
                    error = RemoteEventRejection(
                        name = "UserQuestionError",
                        message = QUESTION_CANCELLED.message,
                        code = QUESTION_CANCELLED.code,
                    ),
                ),
            ),
            "question dismissal",
            sessionId,
        )
        if (outcome is QuestionOutcome.Accepted) clearQuestions(sessionId, eventId)
        return outcome
    }

    private fun pendingQuestionEvent(sessionId: String): String? {
        val eventId = synchronized(lock) { questionEventBySession[sessionId] }
        if (eventId == null) log("no pending question for session $sessionId")
        return eventId
    }

    private fun pendingQuestionClientId(sessionId: String): String? = synchronized(lock) {
        questionClientBySession[sessionId]
    }

    /**
     * Map one `$events/result` answer onto the store's outcome vocabulary.
     *
     * A failure here is not retried: upstream fails the whole connection generation on it and
     * replays the pending request on the next one, so a retry would answer the same question
     * twice.
     */
    private fun answerOutcome(
        result: RpcResult<JsonElement>,
        what: String,
        sessionId: String,
    ): QuestionOutcome = when (result) {
        is RpcResult.Ok -> QuestionOutcome.Accepted
        is RpcResult.Err -> {
            val error = result.error
            val reason = "${error.code}: ${error.message}"
            log("$what failed for $sessionId: $reason")
            if (error.code == "not-pending") {
                QuestionOutcome.Refused(reason)
            } else {
                QuestionOutcome.Unsent(reason)
            }
        }
    }


    /**
     * Choose the model for the Session on screen.
     *
     * A subagent child is addressed through its creator and takes its own route
     * (`subagents/selectModelByUser`); `session/selectModel` cannot serve it because a child may not
     * be activated as an ordinary Session. Only a continuable child accepts the choice, which is the
     * Web client's own rule and the reason a one-shot child's picker stays disabled.
     */
    suspend fun selectModel(provider: String, model: String, reasoningEffort: String? = null) {
        val sid = currentSessionId.value ?: return
        if (_models.value == null) return
        val api = apiOrNull() ?: return
        val address = currentSessionAddress.value
        val result: RpcResult<*> = if (address is SessionAddress.Subagent) {
            if (!canContinue(address)) return
            api.subagentSelectModelByUser(
                subagentSelectModelRequest(address, provider, model, reasoningEffort),
            )
        } else {
            api.sessionSelectModel(SessionSelectModelRequest(sid, provider, model, reasoningEffort))
        }
        when (result) {
            is RpcResult.Ok -> loadModels(sid)
            is RpcResult.Err -> {
                setConnectionError(result.error.message)
                loadModels(sid)
            }
        }
    }

    /**
     * Full-text search across message content.
     *
     * This optional server-side search matches message content across visible sessions. Deployments
     * may not mount or enable the query provider; a refusal disables further attempts for this
     * connection. It is only the content half of the drawer's search: the presentation layer also
     * matches Session titles, Workspace names, and Session ids locally, exactly as the Harness web
     * sidebar does, because `session/search` never looks at those fields.
     */
    suspend fun search(query: String) {
        val trimmed = query.trim()
        // The host schema is query.trim().min(1).max(500); a blank or overlong query is an
        // invalid payload, so never send one — a blank query just clears the result set.
        if (trimmed.isEmpty()) {
            _searchResults.value = emptyList()
            _searchHasMore.value = false
            return
        }
        if (!_contentSearchAvailable.value) {
            _searchResults.value = emptyList()
            _searchHasMore.value = false
            return
        }
        val api = apiOrNull() ?: run {
            // Disconnected: stale hits would otherwise sit under a query that never ran.
            _searchResults.value = emptyList()
            _searchHasMore.value = false
            return
        }
        val bounded = trimmed.take(SESSION_SEARCH_QUERY_MAX_CHARS)
        when (val r = api.sessionSearch(bounded)) {
            is RpcResult.Ok -> {
                _searchResults.value = r.value.items.map { it.sessionId to it.snippet }
                _searchHasMore.value = r.value.hasMore
            }
            is RpcResult.Err -> {
                _contentSearchAvailable.value = false
                _searchResults.value = emptyList()
                _searchHasMore.value = false
            }
        }
    }

    /**
     * Read one durable image by its complete reference.
     *
     * The request carries both the pre-0.2.2 `attachmentId` and the 0.2.2 `attachment` reference:
     * each Host generation discards the request member it does not declare, so one call serves
     * either and the image surface needs no capability probe.
     */
    suspend fun fetchAttachment(attachment: ImageAttachmentRef): ByteArray? {
        val sid = currentSessionId.value ?: return null
        val api = apiOrNull() ?: return null
        val request = SessionAttachmentRequest(
            sessionId = sid,
            attachmentId = attachment.attachmentId,
            attachment = attachment,
        )
        return when (val r = api.sessionAttachment(request)) {
            is RpcResult.Ok -> runCatching { Base64.decode(r.value.data, Base64.DEFAULT) }.getOrNull()
            is RpcResult.Err -> {
                setConnectionError(r.error.message)
                null
            }
        }
    }

    /** Refresh host-scoped permission choices for modern hosts; legacy choices remain projection-owned. */
    suspend fun refreshPermissionOptions() {
        if (!connectionManager.supportsPermissionPresetsCatalog) {
            permissionOptions.value = null
            return
        }
        val generation = connectionManager.generation ?: return
        val shouldRequest = synchronized(lock) {
            if (!shouldRefreshPermissionCatalog(generation.clientId, permissionCatalogRequestedGeneration)) false
            else {
                permissionCatalogRequestedGeneration = generation.clientId
                true
            }
        }
        if (!shouldRequest) return
        val api = apiOrNull() ?: run {
            synchronized(lock) { if (permissionCatalogRequestedGeneration == generation.clientId) permissionCatalogRequestedGeneration = null }
            return
        }
        val result = api.permissionPresetsCatalog()
        // An optional response from a retired host/carrier cannot overwrite current choices.
        if (connectionManager.generation !== generation) return
        when (result) {
            is RpcResult.Ok -> {
                val root = result.value as? JsonObject ?: return
                permissionOptions.value = (root["options"] as? JsonArray).orEmpty().mapNotNull { row ->
                    runCatching { decodeFromJsonElement(PresetOption.serializer(), row) }.getOrNull()
                }
            }
            is RpcResult.Err -> {
                synchronized(lock) {
                    if (permissionCatalogRequestedGeneration == generation.clientId) permissionCatalogRequestedGeneration = null
                }
                log("permissionPresets/catalog unavailable (${result.error.code}): ${result.error.message}")
            }
        }
    }

    /** Refresh the current session's projections without activating its Agent. */
    suspend fun refreshProjections(sessionId: String? = null) {
        if (!connectionManager.supportsSubagentCatalogProjection) return
        val targetSessionId = sessionId ?: currentSessionId.value ?: return
        val api = apiOrNull() ?: return
        val result = api.sessionProjections(SessionProjectionsRequest(targetSessionId))
        when (result) {
            is RpcResult.Ok -> {
                val baseline = result.value ?: return
                synchronized(lock) {
                    if (currentId != targetSessionId) return
                    val watermark = baseline.asOfSeq
                    if (baseline.watermarkComparableToLive && watermark != null) {
                        // The modern subagent catalog is driven solely by follow/control, not by
                        // this separate unary snapshot, which may finish after a newer stream frame.
                        baseline.values.forEach { (key, value) ->
                            if (key != "subagentCatalog") mergeProjectionLocked(key, watermark, value)
                        }
                        baseline.values["inbox"]?.let { applyInboxProjection(targetSessionId, it, watermark) }
                        publishControlProjectionsLocked(targetSessionId)
                    }
                }
            }
            is RpcResult.Err -> {
                if (result.error.code != "session/projections-unavailable") {
                    log("session/projections failed for $targetSessionId: ${result.error.code}")
                }
            }
        }
    }

    suspend fun listSkills() {
        val sid = currentSessionId.value ?: return
        loadSkills(sid)
    }

    private suspend fun subagentModeFromParent(
        api: DshApiClient,
        parentSessionId: String,
        childSessionId: String,
    ): String? {
        val request = currentCoroutineContext()
        val generation = connectionManager.generation
        if (connectionManager.subagentCatalogProtocolUndetermined) {
            // An explicit open can race background discovery; allow the in-flight retry to finish
            // rather than immediately claiming that a host with sessions has none.
            withTimeoutOrNull(12_000L) {
                connectionManager.harnessProtocolChanges.first {
                    it != dev.dsh.mobile.mesh.connection.HarnessProtocol.UNDETERMINED
                }
            }
            synchronized(sessionSwitchStateLock) {
                request.ensureActive()
                if (sessionSwitchJob !== request[Job] || connectionManager.generation !== generation || apiOrNull() !== api) return null
                if (connectionManager.subagentCatalogProtocolUndetermined) {
                    setConnectionError("Subagent API cannot be identified until the host has a session")
                    return null
                }
            }
        }
        request.ensureActive()
        if (subagentCatalogSource(connectionManager.supportsSubagentCatalogProjection) == SubagentCatalogSource.PROJECTION) {
            val result = api.sessionProjections(SessionProjectionsRequest(parentSessionId))
            return synchronized(sessionSwitchStateLock) {
                request.ensureActive()
                if (sessionSwitchJob !== request[Job] || connectionManager.generation !== generation || apiOrNull() !== api) return null
                when (result) {
                    is RpcResult.Ok -> {
                        val projection = result.value?.values?.get("subagentCatalog") ?: run {
                            setConnectionError("Subagent catalog projection is unavailable")
                            return null
                        }
                        decodeSubagentCatalogProjection(projection)
                            ?.firstOrNull { it.id == childSessionId }
                            ?.mode?.takeIf { it == "one-shot" || it == "continuable" }
                    }
                    is RpcResult.Err -> {
                        setConnectionError(result.error.message)
                        null
                    }
                }
            }
        }
        val result = api.subagentList(parentSessionId)
        return synchronized(sessionSwitchStateLock) {
            request.ensureActive()
            if (sessionSwitchJob !== request[Job] || connectionManager.generation !== generation || apiOrNull() !== api) return null
            when (result) {
                is RpcResult.Ok -> result.value.entries.firstOrNull { subagentEntryId(it) == childSessionId }
                    ?.let(::subagentEntryMode)
                is RpcResult.Err -> {
                    setConnectionError(result.error.message)
                    null
                }
            }
        }
    }

    suspend fun refreshSubagents() {
        val sid = currentSessionId.value ?: return
        val api = apiOrNull() ?: return
        if (connectionManager.subagentCatalogProtocolUndetermined) {
            // Discovery may still be retrying on a weak connection. Do not show a misleading
            // error for an automatic refresh; the protocol observer retries once it is known.
            return
        }
        // Modern hosts supply the selected session's catalog through follow/control. A separate
        // unary snapshot would introduce a second writer that can arrive after a newer stream frame.
        if (subagentCatalogSource(connectionManager.supportsSubagentCatalogProjection) == SubagentCatalogSource.PROJECTION) return
        val generation = connectionManager.generation ?: return
        val selection = synchronized(lock) {
            if (currentId != sid) return
            historyPageGeneration
        }
        when (val r = api.subagentList(sid)) {
            is RpcResult.Ok -> synchronized(lock) {
                if (currentId == sid && historyPageGeneration == selection &&
                    connectionManager.generation === generation &&
                    !connectionManager.supportsSubagentCatalogProjection &&
                    currentProjections["subagentCatalog"] == null
                ) _subagents.value = r.value.entries
            }
            is RpcResult.Err -> synchronized(lock) {
                if (currentId == sid && historyPageGeneration == selection &&
                    connectionManager.generation === generation &&
                    !connectionManager.supportsSubagentCatalogProjection &&
                    currentProjections["subagentCatalog"] == null
                ) setConnectionError(r.error.message)
            }
        }
    }

    suspend fun interruptSubagent(childSessionId: String) {
        val sid = currentSessionId.value ?: return
        val api = apiOrNull() ?: return
        when (val r = interruptLiveSubagent(api, childSessionId, sid)) {
            is RpcResult.Ok -> Unit
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }


    suspend fun openSubagentTranscript(childSessionId: String) {
        val sid = currentSessionId.value ?: return
        val entry = _subagents.value.firstOrNull { subagentEntryId(it) == childSessionId }
        val mode = when (entry) {
            is SubagentListEntry.ChildOneShot -> "one-shot"
            is SubagentListEntry.ChildContinuable -> "continuable"
            is SubagentListEntry.Projected -> entry.entry.mode.takeIf { it == "one-shot" || it == "continuable" }
            else -> null
        }
        _subagentMode.value = mode
        if (mode == null) {
            _subagentConversation.value = null
            log("subagent $childSessionId has no readable transcript mode")
            return
        }
        // Read this child's own tail, not the unrelated parent transcript's cursor.
        val generation = connectionManager.generation ?: return
        val mux = generation.mux
        val api = connectionManager.apiForEvent(generation.clientId) ?: return
        if (connectionManager.generation !== generation || apiOrNull() !== api) return
        val address = SessionAddress.Subagent(
            parentSessionId = sid,
            childSessionId = childSessionId,
            mode = mode,
        )
        val args = buildJsonObject {
            put(
                "request",
                encodeToJsonElement(
                    SessionFollowRequest.serializer(),
                    SessionFollowRequest(address = address, maxMessages = INITIAL_TRANSCRIPT_MESSAGE_COUNT),
                ),
            )
        }
        try {
            val page = readSessionEvents(
                api,
                SessionPageRequest(address = address, maxMessages = INITIAL_TRANSCRIPT_MESSAGE_COUNT),
                generation.clientId,
            ) {
                val frame = decodeOrNull(
                    SessionFollowFrameSerializer,
                    mux.openStream("session/follow", args).first(),
                )
                if (frame !is SessionFollowFrame.Snapshot) error("session/follow did not open with a snapshot")
                RpcResult.Ok(SessionPage(records = frame.records, hasMore = frame.hasMore))
            }
            if (connectionManager.generation !== generation || currentSessionId.value != sid) return
            when (page) {
                is RpcResult.Ok -> {
                    val envelopes = historyTail(expandRecords(page.value.records), INITIAL_TRANSCRIPT_MESSAGE_COUNT)
                    _subagentConversation.value = EventFold(childSessionId).fold(envelopes)
                        .copy(hasMore = page.value.hasMore)
                }
                is RpcResult.Err -> {
                    _subagentConversation.value = null
                    setConnectionError(page.error.message)
                }
            }
        } catch (failure: Throwable) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            if (connectionManager.generation !== generation || currentSessionId.value != sid) return
            _subagentConversation.value = null
            setConnectionError(failure.message)
        }
    }

    /**
     * `directoryPicker/list` for the workspace picker. Failures stay with the caller: a mistyped
     * folder path is an inline picker error, not a session-wide connection banner.
     */
    suspend fun listDirectory(path: String? = null): RpcResult<DirectoryListing>? =
        apiOrNull()?.hostListDirectory(path)

    suspend fun createWorkspace(path: String): Boolean {
        val api = apiOrNull() ?: return false
        return when (val r = api.workspaceCreate(WorkspaceCreateRequest(path))) {
            is RpcResult.Ok -> {
                // workspace/create is the same mutation used by the web client. Apply its value
                // immediately; workspace/follow remains authoritative and will reconcile the row.
                upsertWorkspace(r.value.workspace)
                true
            }
            is RpcResult.Err -> {
                setConnectionError(r.error.message)
                false
            }
        }
    }

    suspend fun renameWorkspace(id: String, title: String): RpcResult<Unit> {
        val api = apiOrNull()
            ?: return RpcResult.Err(RpcError("internal", "Not connected"))
        return when (val r = api.workspaceRename(WorkspaceRenameRequest(id, title))) {
            is RpcResult.Ok -> {
                applyWorkspaceValue(r.value)
                RpcResult.Ok(Unit)
            }
            is RpcResult.Err -> r
        }
    }

    /**
     * Replace one saved environment's folders with the complete new list, main folder first.
     * The unary answer is applied immediately; the authoritative follow frame reconciles it.
     */
    suspend fun updateWorkspaceEnvironment(
        environmentId: String,
        resources: List<EnvironmentResource>,
    ): RpcResult<Unit> {
        val generation = connectionManager.generation
        val api = apiOrNull()
            ?: return RpcResult.Err(RpcError("internal", "Not connected"))
        val result = api.workspaceUpdateEnvironment(EnvironmentUpdateRequest(environmentId, resources))
        if (generation != null && connectionManager.generation !== generation) {
            return RpcResult.Err(RpcError("internal", "The connection generation changed"))
        }
        return when (result) {
            is RpcResult.Ok -> {
                upsertEnvironment(result.value.environment)
                RpcResult.Ok(Unit)
            }
            is RpcResult.Err -> result
        }
    }

    /**
     * Ask the Host which supplied folders are unavailable right now and record the answer per
     * path. A timeout, refusal, or missing route leaves the recorded set unchanged.
     */
    suspend fun checkWorkspaceResources(resources: List<EnvironmentResource>): RpcResult<Unit> {
        if (resources.isEmpty()) return RpcResult.Ok(Unit)
        val generation = connectionManager.generation
        val api = apiOrNull()
            ?: return RpcResult.Err(RpcError("internal", "Not connected"))
        val serial = synchronized(lock) { ++workspaceDirectoryCheckSerial }
        val result = api.workspaceCheckResources(EnvironmentResourcesCheckRequest(resources))
        if (generation != null && connectionManager.generation !== generation) {
            return RpcResult.Err(RpcError("internal", "The connection generation changed"))
        }
        return when (result) {
            is RpcResult.Ok -> {
                val unavailable = result.value.unavailable.mapTo(hashSetOf()) { it.path }
                synchronized(lock) {
                    for (resource in resources) {
                        if ((workspaceDirectoryCheckSeq[resource.path] ?: 0L) > serial) continue
                        workspaceDirectoryCheckSeq[resource.path] = serial
                        if (resource.path in unavailable) {
                            unavailableDirectorySet.add(resource.path)
                        } else {
                            unavailableDirectorySet.remove(resource.path)
                        }
                    }
                    _unavailableWorkspaceDirectories.value = unavailableDirectorySet.toSet()
                }
                RpcResult.Ok(Unit)
            }
            is RpcResult.Err -> result
        }
    }

    suspend fun deleteWorkspace(id: String) {
        val api = apiOrNull() ?: return
        when (val r = api.workspaceDelete(WorkspaceDeleteRequest(id))) {
            is RpcResult.Ok -> removeWorkspace(id)
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }

    /** Commit on the Host so every workspace/follow subscriber, including Web, sees the order. */
    suspend fun reorderWorkspace(id: String, beforeId: String?): Boolean {
        val api = apiOrNull() ?: return false
        return when (val r = api.workspaceInsertBefore(WorkspaceInsertBeforeRequest(id, beforeId))) {
            is RpcResult.Ok -> {
                setWorkspaceOrder(r.value.workspaceIds)
                true
            }
            is RpcResult.Err -> {
                setConnectionError(r.error.message)
                false
            }
        }
    }

    suspend fun goalAction(action: String, objective: String? = null) {
        val sid = currentSessionId.value ?: return
        val api = apiOrNull() ?: return
        when (action) {
            "create" -> {
                val obj = objective
                if (obj.isNullOrBlank()) {
                    log("goal create requires an objective")
                    return
                }
                handleResult(
                    api.goalCreate(sid, buildJsonObject { put("objective", JsonPrimitive(obj)) }),
                )
            }
            "edit", "pause", "resume", "complete", "clear" -> {
                val ref = synchronized(lock) { goalRefFromProjectionLocked() }
                if (ref == null) {
                    log("goal $action requires a current goal (no goal projection)")
                    return
                }
                when (action) {
                    "edit" -> handleResult(
                        api.goalEdit(
                            sid,
                            ref,
                            buildJsonObject {
                                if (objective != null) put("objective", JsonPrimitive(objective))
                            },
                        ),
                    )
                    "pause" -> handleResult(api.goalPause(sid, ref))
                    "resume" -> handleResult(api.goalResume(sid, ref))
                    "complete" -> handleResult(api.goalComplete(sid, ref))
                    "clear" -> handleResult(api.goalClear(sid, ref))
                }
            }
            else -> log("unknown goal action $action")
        }
    }

    /**
     * Reload the session's slash-command catalog.
     *
     * A harness with no command registry answers 404 and a LAN-refused method answers 403; neither
     * is a connection fault, so this degrades the menu to its static fallback rather than raising a
     * failure banner on an otherwise healthy session.
     */
    suspend fun refreshCommands() {
        val sid = currentSessionId.value ?: return
        synchronized(lock) { commandsCache?.let { _commands.value = it; _commandsAvailable.value = true } }
        val api = apiOrNull() ?: return
        when (val r = api.commandsList(sid)) {
            is RpcResult.Ok -> synchronized(lock) {
                commandsCache = r.value
                if (currentId == sid) {
                    _commands.value = r.value
                    _commandsAvailable.value = true
                }
            }
            is RpcResult.Err -> {
                _commandsAvailable.value = false
                _commands.value = emptyList()
                log("commands/list unavailable (${r.error.code}): ${r.error.message}")
            }
        }
    }

    /**
     * Run one complete slash-command line, optionally carrying the composer's images.
     *
     * The typert remote is the *only* command write path: `session.prompt` does not inspect its
     * content, so a leading-slash prompt reaches the model as ordinary user text (this store used
     * to send commands that way, which is why picking a permission preset made the agent shell out
     * to figure out what `/permission` meant). See `docs/PROTOCOL.md`.
     *
     * The remote answers `undefined` when the line parses to no registered command, and the wire
     * codec folds an absent `value` slot into an empty object — so the discriminator is the
     * presence of `commandId`, not the emptiness of the value.
     *
     * [attachments] must be empty unless the command's descriptor declares it takes them — see
     * `CommandDescriptor.acceptsAttachments`. A host that admits them but whose handler will not
     * use them (`/plan off`, `/goal pause`) answers with an ordinary error result, which is the
     * harness's own division of labour and not worth mirroring here.
     */
    suspend fun runCommand(
        line: String,
        attachments: List<CommandSubmitAttachment> = emptyList(),
    ): CommandOutcome {
        val sid = currentSessionId.value ?: return CommandOutcome.Failed("no open session")
        val api = awaitConnectedApi() ?: return CommandOutcome.Failed("not connected")
        return when (val r = api.commandsExecute(sid, line, attachments)) {
            is RpcResult.Ok -> {
                val execution = r.value as? JsonObject
                val commandId = execution?.get("commandId")
                if (commandId == null || commandId is JsonNull) {
                    CommandOutcome.Unknown(line)
                } else {
                    val result = execution["result"] as? JsonObject
                    val text = (result?.get("text") as? JsonPrimitive)?.contentOrNull
                    if ((result?.get("kind") as? JsonPrimitive)?.contentOrNull == "error") {
                        CommandOutcome.Failed(text ?: "command failed")
                    } else {
                        CommandOutcome.Ok(text)
                    }
                }
            }
            is RpcResult.Err -> when (r.error.code) {
                // The attachments were refused, by the host or by the client's own guard. A
                // composer problem, so it must not raise the connection banner.
                ATTACHMENT_INVALID -> CommandOutcome.Failed(r.error.message)
                // No command gateway in this build (404) or the trust fence refused it (403).
                // Neither is a connection fault, so the menu retires rather than the session.
                "capability-unavailable", "forbidden" -> {
                    _commandsAvailable.value = false
                    _commands.value = emptyList()
                    log("commands/execute unavailable (${r.error.code}): ${r.error.message}")
                    CommandOutcome.Failed(r.error.message)
                }
                else -> {
                    setConnectionError(r.error.message)
                    CommandOutcome.Failed(r.error.message)
                }
            }
        }
    }

    /**
     * Switch the session's permission preset. The read side is the `permissions` projection, so
     * there is nothing to refresh — the harness pushes the new value back on a projection frame.
     */
    suspend fun setPermissionPreset(value: String): CommandOutcome {
        val sid = currentSessionId.value ?: return CommandOutcome.Failed("no open session")
        if (value == CUSTOM_PRESET) {
            return CommandOutcome.Failed("`$CUSTOM_PRESET` is a derived state, not a preset")
        }
        if (connectionManager.state.value.phase != ConnectionPhase.CONNECTED || connectionManager.connectedApi == null) {
            return CommandOutcome.Failed("harness connection is recovering; please try again")
        }
        _pendingPermission.value = value
        val outcome = runCommand("/permission $value")
        if (outcome !is CommandOutcome.Ok) _pendingPermission.value = null
        else modelPermissionCommandResults.tryEmit(ModelPermissionCommandResult(sid, value))
        return outcome
    }

    /**
     * Reload the host's plugin inventory.
     *
     * Host-scoped and read-only — the harness offers no way to change it from here. A deployment
     * that does not compose `@deepseek-ai/dsh-host-plugin-inventory` answers 404, which leaves the
     * flow null and takes the settings section off the screen: absence of the capability, not a
     * failure to report.
     */
    suspend fun refreshPlugins() {
        val api = apiOrNull() ?: return
        when (val r = api.pluginInventoryList()) {
            is RpcResult.Ok -> _plugins.value = r.value
            is RpcResult.Err -> {
                _plugins.value = null
                log("pluginInventory/list unavailable (${r.error.code}): ${r.error.message}")
            }
        }
    }

    /** Reload the agent-preset roster (host-scoped, so it survives session switches). */
    suspend fun refreshAgentPresets() {
        synchronized(lock) { agentPresetsCache?.let { _agentPresets.value = it } }
        val api = apiOrNull() ?: return
        when (val r = api.agentPresetList()) {
            is RpcResult.Ok -> synchronized(lock) {
                agentPresetsCache = r.value
                _agentPresets.value = r.value
            }
            is RpcResult.Err -> log("agentPreset.list unavailable (${r.error.code}): ${r.error.message}")
        }
    }

    /**
     * Pin an agent preset onto the open session. The harness only allows this while the session is
     * blank; on a started session it answers `agent-preset-locked`, which surfaces as a normal error.
     */
    suspend fun selectAgentPreset(agentPreset: String): Boolean {
        val sid = currentSessionId.value ?: return false
        val api = apiOrNull() ?: return false
        return when (val r = api.agentPresetSelect(sid, agentPreset)) {
            is RpcResult.Ok -> {
                refreshSessions()
                true
            }
            is RpcResult.Err -> {
                setConnectionError(r.error.message)
                false
            }
        }
    }

    /**
     * Save the open root session's Agent Team selection.
     *
     * The Host owns the resulting `agentTeam.enabled` projection, so this never writes an
     * optimistic local value: the details-page switch keeps its saved state until the projection
     * frame arrives. The Host refuses a change from a descendant (`TEAM_LEAD_REQUIRED`), which
     * surfaces as an ordinary failure; the UI does not offer the switch there at all.
     */
    suspend fun setAgentTeamEnabled(enabled: Boolean): CommandOutcome {
        val sid = currentSessionId.value ?: return CommandOutcome.Failed("no open session")
        val api = apiOrNull() ?: return CommandOutcome.Failed("not connected")
        return when (val result = api.agentTeamSetEnabled(sid, enabled)) {
            is RpcResult.Ok -> CommandOutcome.Ok(null)
            is RpcResult.Err -> CommandOutcome.Failed(result.error.message)
        }
    }

    /**
     * Stream the open session's log ZIP into [sink]. The caller owns [sink] and should close it;
     * the harness answers this as a plain attachment download, not an RPC.
     */
    suspend fun exportSessionTo(sink: OutputStream, includeDescendants: Boolean = false): Boolean {
        val sid = currentSessionId.value ?: return false
        val api = apiOrNull() ?: return false
        val result = api.sessionExport(sid, includeDescendants) { _, _, body -> body.copyTo(sink) }
        return when (result) {
            is RpcResult.Ok -> true
            is RpcResult.Err -> {
                setConnectionError(result.error.message)
                false
            }
        }
    }

    suspend fun exportSessionUrl(): String? {
        val sid = currentSessionId.value ?: return null
        val host = connectionManager.state.value.host ?: return null
        return "${host.baseUrl}/api/session.export?sessionId=$sid"
    }

    /** True while [sessionId] is the session currently open in the foreground. */
    fun isSessionOpen(sessionId: String): Boolean = currentSessionId.value == sessionId

    // ------------------------------------------------------------------ internal helpers
    private fun goalRefFromProjectionLocked(): GoalRef? {
        val value = currentProjections["goal"]?.value ?: return null
        // The projection is sent both as a bare GoalSnapshot and, on newer hosts, as
        // {"goal": GoalSnapshot}. The UI accepts both shapes; mutations must do the same or the
        // pause menu silently returns before sending goals/pause.
        val candidates = buildList {
            add(value)
            (value as? JsonObject)?.get("goal")?.let(::add)
        }
        return candidates.firstNotNullOfOrNull { candidate ->
            runCatching {
                val snapshot = decodeFromJsonElement(GoalSnapshot.serializer(), candidate)
                GoalRef(snapshot.id, snapshot.revision)
            }.getOrNull() ?: runCatching {
                decodeFromJsonElement(GoalRef.serializer(), candidate)
            }.getOrNull()
        }
    }

    private suspend fun loadSkills(sessionId: String) {
        synchronized(lock) { skillsCache[sessionId]?.let { _skills.value = it } }
        val api = apiOrNull() ?: return
        when (val r = api.skillList(SkillListRequest(sessionId))) {
            is RpcResult.Ok -> synchronized(lock) {
                skillsCache[sessionId] = r.value.skills
                if (currentId == sessionId) _skills.value = r.value.skills
            }
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }

    private suspend fun refreshModelCatalog() {
        synchronized(lock) { modelCatalogCache?.let { _models.value = it } }
        val api = apiOrNull() ?: return
        // Host-scoped: the catalog must be available before the first session is opened, because the
        // model sheet can be opened directly from the initial chat screen after a cold start.
        when (val r = api.modelCatalog()) {
            is RpcResult.Ok -> synchronized(lock) {
                modelCatalogCache = r.value
                _models.value = r.value
            }
            is RpcResult.Err -> setConnectionError(r.error.message)
        }
    }

    /**
     * Read the Host's execution-host option for one Session.
     *
     * The option has two wire generations, and the client picks one from a safe read, never from a
     * version string. `execHostOption/state` is the rc.3 form: it describes this Session's hosts
     * and committed selection. When that route is missing (the structured missing-route answer
     * only), the rc.4 `watchHosts` stream is opened instead; it is host-scoped and creates
     * nothing. A Host that exports neither is recorded for this connection so later Sessions skip
     * the read, and the option stays hidden. Any other failure hides the option too, matching the
     * Web client, whose initial read has no surface to report in.
     */
    private suspend fun refreshExecHostOption(sessionId: String) {
        val generation = connectionManager.generation ?: return
        if (execHostUnsupportedGeneration == generation.clientId) return
        if (execHostApiMode == ExecHostApiMode.REMOTE_WORKSPACE) {
            synchronized(lock) {
                if (currentSessionId.value != sessionId) return
                _execHostOption.value = ExecHostOptionView(
                    sessionId = sessionId,
                    hosts = execHostHosts,
                    selection = null,
                    apiMode = ExecHostApiMode.REMOTE_WORKSPACE,
                )
            }
            return
        }
        val api = apiOrNull() ?: return
        val serial = ++execHostOptionSerial
        when (val result = api.execHostOptionState(sessionId)) {
            is RpcResult.Ok -> synchronized(lock) {
                if (serial != execHostOptionSerial) return
                if (currentSessionId.value != sessionId || connectionManager.generation !== generation) return
                execHostApiMode = ExecHostApiMode.SESSION_SELECTION
                _execHostOption.value = ExecHostOptionView(
                    sessionId = sessionId,
                    hosts = result.value.hosts,
                    selection = result.value.selection,
                    apiMode = ExecHostApiMode.SESSION_SELECTION,
                )
            }
            is RpcResult.Err -> {
                // Only a named missing Remote export selects the other generation. A timeout,
                // an access refusal, or any other failure is not evidence that it is absent.
                if (missingUnaryRemoteEndpoint(result.error, "execHostOption/state")) {
                    startExecHostHostsWatch()
                }
                synchronized(lock) {
                    // The watch may already have published the rc.4 view; never clear it here.
                    if (serial == execHostOptionSerial && currentSessionId.value == sessionId &&
                        _execHostOption.value?.apiMode != ExecHostApiMode.REMOTE_WORKSPACE
                    ) {
                        _execHostOption.value = null
                    }
                }
            }
        }
    }

    /**
     * Follow the rc.4 `watchHosts` stream, the safe read that identifies the workspace-based
     * option.
     *
     * The first list switches the store to [ExecHostApiMode.REMOTE_WORKSPACE]. A Host that does
     * not export the stream is recorded as unsupported for this generation, so the option stays
     * hidden without another probe; any other stream failure only hides it.
     */
    private fun startExecHostHostsWatch() {
        val generation = connectionManager.generation ?: return
        if (execHostHostsJob != null) return
        if (execHostUnsupportedGeneration == generation.clientId) return
        execHostHostsJob = scope.launch {
            try {
                generation.mux.execHostOptionWatchHosts().collect { hosts ->
                    if (connectionManager.generation !== generation) return@collect
                    execHostApiMode = ExecHostApiMode.REMOTE_WORKSPACE
                    execHostHosts = hosts
                    synchronized(lock) {
                        val sessionId = currentSessionId.value ?: return@synchronized
                        _execHostOption.value = ExecHostOptionView(
                            sessionId = sessionId,
                            hosts = hosts,
                            selection = null,
                            apiMode = ExecHostApiMode.REMOTE_WORKSPACE,
                        )
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (connectionManager.generation !== generation) return@launch
                // A closed mux or an undecodable item ends this stream like a business failure:
                // hide the option, and record absence only from the structured missing-route answer.
                val error = (failure as? RemoteStreamException)?.error
                if (error != null && missingUnaryRemoteEndpoint(error, "execHostOption/watchHosts")) {
                    execHostUnsupportedGeneration = generation.clientId
                    execHostApiMode = ExecHostApiMode.UNSUPPORTED
                }
                synchronized(lock) { _execHostOption.value = null }
            } finally {
                if (connectionManager.generation === generation) execHostHostsJob = null
            }
        }
    }

    /**
     * Open or reuse one execution host's connection for the open Session.
     *
     * Progress (stage, log) goes to [execHostConnection]; a successful end leaves the same state
     * with [ExecHostConnectionProgress.active] false and no failure, which the UI uses to open the
     * directory browser. Opening may connect over SSH and install the daemon on the destination, so
     * it runs only from an explicit pick.
     */
    fun startExecHostConnect(handle: String, displayName: String) {
        val sessionId = currentSessionId.value ?: return
        val generation = connectionManager.generation ?: return
        execHostConnectJob?.cancel()
        _execHostConnection.value = ExecHostConnectionProgress(sessionId, handle, displayName)
        execHostConnectJob = scope.launch {
            try {
                generation.mux.execHostOptionConnect(handle).collect { progress ->
                    _execHostConnection.update { current ->
                        current?.takeIf { it.sessionId == sessionId && it.handle == handle }?.let { existing ->
                            when (progress) {
                                is ExecHostOptionConnectProgress.Stage -> existing.copy(stage = progress.stage)
                                is ExecHostOptionConnectProgress.Log ->
                                    existing.copy(lines = appendExecHostLog(existing.lines, progress.line))
                                else -> existing
                            }
                        } ?: current
                    }
                }
                _execHostConnection.update { current ->
                    current?.takeIf { it.sessionId == sessionId && it.handle == handle }
                        ?.copy(active = false, failure = null) ?: current
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val mapped = (failure as? RemoteStreamException)?.error?.let(ExecHostFailure::from)
                    ?: ExecHostFailure.Other(failure.message.orEmpty())
                _execHostConnection.update { current ->
                    current?.takeIf { it.sessionId == sessionId && it.handle == handle }
                        ?.copy(active = false, failure = mapped) ?: current
                }
            }
        }
    }

    /** Abort the current connection attempt (closing the progress dialog). */
    fun cancelExecHostConnect() {
        execHostConnectJob?.cancel()
        execHostConnectJob = null
        _execHostConnection.value = null
    }

    /** Forget a finished attempt (the dialog closed, or the browser opened for it). */
    fun dismissExecHostConnection() {
        _execHostConnection.value = null
    }

    /** Record that the open Session's following tool calls run on the local machine again. */
    suspend fun clearExecHostSelection(sessionId: String): ExecHostFailure? {
        val api = apiOrNull() ?: return ExecHostFailure.Disconnected
        return when (val result = api.execHostOptionClearSelection(sessionId)) {
            is RpcResult.Ok -> {
                _execHostOption.update { current ->
                    current?.takeIf { it.sessionId == sessionId }?.copy(selection = null) ?: current
                }
                null
            }
            is RpcResult.Err -> ExecHostFailure.from(result.error)
        }
    }

    /** Record the execution host and directory the Session's following tool calls run on. */
    suspend fun selectExecHost(sessionId: String, handle: String, cwd: String): ExecHostFailure? {
        val api = apiOrNull() ?: return ExecHostFailure.Disconnected
        return when (val result = api.execHostOptionSetSelection(sessionId, handle, cwd)) {
            is RpcResult.Ok -> {
                _execHostOption.update { current ->
                    current?.takeIf { it.sessionId == sessionId }?.copy(selection = result.value) ?: current
                }
                null
            }
            is RpcResult.Err -> ExecHostFailure.from(result.error)
        }
    }

    /**
     * Create (or find) the workspace of one directory on an execution host and register it.
     *
     * `dsh-v0.3.0-rc.4` replaced the per-Session selection with this: the returned workspace's
     * Sessions run their tool calls on that host, and the Host records the host and directory
     * when each Agent starts. The caller starts a Session in the returned workspace.
     *
     * @return the registered workspace, or null on failure (already reported).
     */
    suspend fun createRemoteWorkspace(handle: String, cwd: String): WorkspaceRow? {
        val api = apiOrNull() ?: return null
        val workspace = when (val created = api.execHostOptionCreateWorkspace(handle, cwd)) {
            is RpcResult.Ok -> created.value
            is RpcResult.Err -> {
                setConnectionError(created.error.message)
                return null
            }
        }
        return when (val registered = api.workspaceCreate(WorkspaceCreateRequest(workspace.path))) {
            is RpcResult.Ok -> {
                // workspace/create is the same mutation used by the web client. Apply its value
                // immediately; workspace/follow remains authoritative and will reconcile the row.
                upsertWorkspace(registered.value.workspace)
                registered.value.workspace.toRow()
            }
            is RpcResult.Err -> {
                setConnectionError(registered.error.message)
                null
            }
        }
    }

    /** List one execution host directory (its home when [path] is null); the browser owns the state. */
    suspend fun listExecHostDirectories(handle: String, path: String?): ExecHostListingResult {
        val api = apiOrNull() ?: return ExecHostListingResult.Failed(ExecHostFailure.Disconnected)
        return when (val result = api.execHostOptionListDirectories(handle, path)) {
            is RpcResult.Ok -> ExecHostListingResult.Loaded(result.value)
            is RpcResult.Err -> ExecHostListingResult.Failed(ExecHostFailure.from(result.error))
        }
    }

    private suspend fun loadModels(sessionId: String) {
        refreshModelCatalog()
        synchronized(lock) {
            if (currentId == sessionId) modelCatalogCache?.let { _models.value = it }
        }
    }

    /** Bound an opening or history page by visible messages and a hard event ceiling. */
    private fun historyTail(
        entries: List<SessionEventEnvelope>,
        messageLimit: Int,
    ): List<SessionEventEnvelope> = historyTailWindow(
        entries = entries,
        maxMessages = messageLimit,
        maxEvents = MAX_PAGE_EVENTS,
        isMessage = { it.type in SURFACE_EVENT_TYPES },
    )

    private fun subagentEntryId(entry: SubagentListEntry): String? = when (entry) {
        is SubagentListEntry.ChildOneShot -> entry.id
        is SubagentListEntry.ChildContinuable -> entry.id
        is SubagentListEntry.Projected -> entry.entry.id
        is SubagentListEntry.Diagnostic -> entry.id
        is UnknownSubagentListEntry -> null
    }

    /** Decodes the authoritative parent projection without synthesizing child identities. */
    private fun decodeSubagentCatalogProjection(value: JsonElement): List<SubagentCatalogProjectionEntry>? =
        runCatching {
            decodeFromJsonElement(ListSerializer(SubagentCatalogProjectionEntry.serializer()), value)
        }.onFailure { setConnectionError("Invalid subagentCatalog projection: ${it.message}") }.getOrNull()

    private fun subagentEntryMode(entry: SubagentListEntry): String? = when (entry) {
        is SubagentListEntry.ChildOneShot -> entry.mode
        is SubagentListEntry.ChildContinuable -> entry.mode
        is SubagentListEntry.Projected -> entry.entry.mode.takeIf { it == "one-shot" || it == "continuable" }
        else -> null
    }

    /**
     * Whether this connection's harness carries attachments on a slash command.
     *
     * Always true from harness 0.1.2: `commands/execute` declares the parameter unconditionally,
     * and the shape-derived capability check this used to perform depended on `host.describe`,
     * which no longer exists. Kept as a property so the composer's adjudication has one place to
     * consult if a future release makes it conditional again.
     */
    val commandAttachmentsSupported: Boolean get() = connectionManager.connectedApi != null

    private suspend fun awaitConnectedApi(timeoutMs: Long = 2_000L): DshApiClient? {
        fun readyApi(): DshApiClient? = connectionManager.connectedApi.takeIf {
            it != null && connectionManager.state.value.phase == ConnectionPhase.CONNECTED
        }
        val current = readyApi()
        if (current != null) return current

        // StateFlow replays the latest state to a new collector, so this is race-free even if the
        // connection reaches CONNECTED between the fast-path check and collection. Avoid 100ms
        // polling latency without extending the existing caller-visible wait budget.
        val connected = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
            connectionManager.state.first { readyApi() != null }
            readyApi()
        }
        if (connected != null) return connected
        log("not connected — ignoring request")
        return null
    }
    private fun apiOrNull(): DshApiClient? {
        val api = connectionManager.connectedApi
        if (api == null) log("not connected — ignoring request")
        return api
    }

    private fun <T> handleResult(result: RpcResult<T>) {
        when (result) {
            is RpcResult.Ok -> Unit
            is RpcResult.Err -> setConnectionError(result.error.message)
        }
    }

    private fun logFileUploadResult(
        attempt: String,
        startedAtNanos: Long,
        sentBytes: Long,
        result: RpcResult<FileUploadValue>,
    ) {
        val elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000
        when (result) {
            is RpcResult.Ok -> log("file upload attempt=$attempt succeeded elapsedMs=$elapsedMs sentBytes=$sentBytes")
            is RpcResult.Err -> log(
                "file upload attempt=$attempt failed elapsedMs=$elapsedMs sentBytes=$sentBytes " +
                    "errorCode=${result.error.code} error=${result.error.message}",
            )
        }
    }

    private fun log(message: String, throwable: Throwable? = null) {
        if (throwable != null) Log.w(TAG, message, throwable) else Log.w(TAG, message)
    }

    private companion object {
        const val TAG = "SessionStore"

        /**
         * The host's refusal of a prompt's or command's attachments (harness 0.1.3; it was
         * `attachment-error` through 0.1.2). Every business code is namespaced now.
         */
        const val ATTACHMENT_INVALID = "session/attachment-invalid"

        /** Largest file the base64 Remote fallback will carry; anything bigger needs the route. */
        const val MAX_ENCODED_UPLOAD_BYTES = 20L * 1024 * 1024
        const val FILE_UPLOAD_RETRY_DELAY_MS = 500L
        const val FILE_UPLOAD_API_WAIT_MS = 15_000L
        /** Recent visible messages requested on open/reconnect and per history page. */
        const val INITIAL_TRANSCRIPT_MESSAGE_COUNT = 20
        const val HISTORY_PAGE_SIZE = 50
        const val RPC_TIMEOUT_MS = 8_000L
        const val OPTIMISTIC_QUEUE_PROMPT_TIMEOUT_MS = 15_000L

        /** Ceiling on events folded per page, whatever the host sends. */
        const val MAX_PAGE_EVENTS = 4_000

        /** The event types that produce a visible message; everything else frames them. */
        val SURFACE_EVENT_TYPES = setOf("user/message", "assistant/message")

        /** Host-side wire bound for `session.search` (SESSION_SEARCH_QUERY_MAX_CHARS). */
        const val SESSION_SEARCH_QUERY_MAX_CHARS = 500

        /**
         * Floor on the gap between transcript rebuilds while a turn streams.
         *
         * One display frame. Nothing is gained by republishing a transcript faster than it can be
         * drawn, and the deltas of a single turn arrive far faster than that.
         */
        const val REBUILD_INTERVAL_MS = 50L
    }
}

internal enum class SubagentCatalogSource { PROJECTION, LEGACY_LIST }

internal fun subagentCatalogSource(supportsSubagentCatalogProjection: Boolean): SubagentCatalogSource =
    if (supportsSubagentCatalogProjection) SubagentCatalogSource.PROJECTION else SubagentCatalogSource.LEGACY_LIST
