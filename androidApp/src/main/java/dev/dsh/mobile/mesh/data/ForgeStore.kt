package dev.dsh.mobile.mesh.data

import android.util.Log
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.missingRemoteEndpoint
import dev.dsh.mobile.mesh.core.forge.FileLineComment
import dev.dsh.mobile.mesh.core.forge.FileSelectionComment
import dev.dsh.mobile.mesh.core.forge.ForgeReviewComment
import dev.dsh.mobile.mesh.core.forge.ForgeReviewSelection
import dev.dsh.mobile.mesh.core.forge.ForgeReviewSource
import dev.dsh.mobile.mesh.core.forge.formatFileLineComment
import dev.dsh.mobile.mesh.core.forge.formatFileSelectionComment
import dev.dsh.mobile.mesh.core.forge.formatForgeReviewComment
import dev.dsh.mobile.mesh.core.forge.formatForgeThreadQuote
import dev.dsh.mobile.mesh.core.wire.HostGeneration
import dev.dsh.mobile.mesh.core.wire.RemoteStreamException
import dev.dsh.mobile.mesh.core.wire.RpcError
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.decodeFromJsonElement
import dev.dsh.mobile.mesh.core.wire.dto.ForgeBaseBranches
import dev.dsh.mobile.mesh.core.wire.dto.ForgeBranches
import dev.dsh.mobile.mesh.core.wire.dto.ForgeChangeRequestDiff
import dev.dsh.mobile.mesh.core.wire.dto.ForgeChangeRequestListState
import dev.dsh.mobile.mesh.core.wire.dto.ForgeChangeRequestSnapshot
import dev.dsh.mobile.mesh.core.wire.dto.ForgeChangeRequestStatesFrame
import dev.dsh.mobile.mesh.core.wire.dto.ForgeCommitList
import dev.dsh.mobile.mesh.core.wire.dto.ForgeCommitRange
import dev.dsh.mobile.mesh.core.wire.dto.ForgeLocalCommits
import dev.dsh.mobile.mesh.core.wire.dto.ForgeLocalDiff
import dev.dsh.mobile.mesh.core.wire.dto.ForgeLocalScope
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewData
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewThread
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewResult
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewWriteResult
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewerCandidate
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewerRef
import dev.dsh.mobile.mesh.core.wire.dto.ForgeViewedFiles
import dev.dsh.mobile.mesh.core.wire.dto.ForgePanelState
import dev.dsh.mobile.mesh.core.wire.dto.WorktreeBaseBranch
import dev.dsh.mobile.mesh.core.wire.dto.WorktreeBases
import dev.dsh.mobile.mesh.core.wire.dto.WorktreeUiState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Everything one Session's forge panel surface renders. */
enum class WorktreeBackend { UNKNOWN, LEGACY, WORKTREE_UI }

/** One branch offering returned by `worktreeUi/worktreeBases` or legacy `forgePanel/branches`. */
data class WorktreeBranchChoice(
    /** Display name shown in the picker. */
    val name: String,
    /** Value sent back as `from`: a full Git ref on worktreeUi or the legacy short name. */
    val ref: String,
)

/** Branch choices for the worktree base picker, with the value the branch list displays. */
data class WorktreeBranchChoices(
    val current: String? = null,
    val branches: List<WorktreeBranchChoice> = emptyList(),
)

data class ForgeStoreState(
    val sessionId: String? = null,
    /** Null before the first stream frame; false when the Host does not compose the plugin. */
    val available: Boolean? = null,
    val loading: Boolean = false,
    val panel: ForgePanelState? = null,
    /** State from the separate `worktreeUi/follow` stream when the Host has the newer split. */
    val worktreeUi: WorktreeUiState? = null,
    /** Which worktree Remote generation this session uses; UNKNOWN until proved. */
    val worktreeBackend: WorktreeBackend = WorktreeBackend.UNKNOWN,
    /** A stream/decode failure; unary failures stay with their call sites. */
    val streamError: RpcError? = null,
    val disconnected: Boolean = false,
)

/**
 * Process-scoped access to the optional `forgePanel` Remote ("Change requests & worktrees").
 *
 * The Host remains authoritative for every Git and code-host fact: this store opens the same
 * per-Session state stream the Web panel reads, forwards unary calls verbatim, and never derives
 * changes or worktree state locally.
 *
 * The stream opens only while a surface observes a Session. A connection generation change
 * replaces it; a Host without the plugin answers `gateway/invocation-unavailable`, which sets
 * [ForgeStoreState.available] to false so entry points can hide instead of reporting a fault.
 */
@Singleton
class ForgeStore @Inject constructor(
    private val connectionManager: ConnectionManager,
    private val chatDraftStore: ChatDraftStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(ForgeStoreState())
    val state: StateFlow<ForgeStoreState> = _state.asStateFlow()

    private var followJob: Job? = null
    @Volatile private var followToken: Long = 0L
    private val _changeRequestStates = MutableStateFlow<Map<String, ForgeChangeRequestListState>>(emptyMap())

    /** Latest host-wide change-request states, keyed by URL, for the session-list icons. */
    val changeRequestStates: StateFlow<Map<String, ForgeChangeRequestListState>> = _changeRequestStates.asStateFlow()
    private var statesJob: Job? = null
    @Volatile private var statesToken: Long = 0L
    private val commentSerial = mutableMapOf<String, Int>()
    private val threadSerial = mutableMapOf<String, Int>()
    /** Local (non-code-host) reviewed marks, keyed by session/scope/path to the reviewed digest. */
    private val localViewed = mutableMapOf<String, String>()

    /** Digest of the change last marked reviewed in one local scope, or null. */
    @Synchronized
    fun localViewedDigest(scopeKey: String, path: String): String? = localViewed["$scopeKey|$path"]

    /** Toggle one local reviewed mark; returns the new viewed state. */
    @Synchronized
    fun toggleLocalViewed(scopeKey: String, path: String, digest: String): Boolean {
        val key = "$scopeKey|$path"
        return if (localViewed[key] == digest) {
            localViewed.remove(key)
            false
        } else {
            localViewed[key] = digest
            true
        }
    }

    /**
     * Subscribe to one Session's panel state and return an ownership token.
     *
     * A second observe for the same Session replaces the stream but keeps the last published
     * snapshot, so navigating between the changes list and one file does not flash an empty page.
     *
     * @return token to pass to [release]
     */
    @Synchronized
    fun observe(sessionId: String): Long {
        val token = ++followToken
        val sameSession = _state.value.sessionId == sessionId
        if (!sameSession) {
            _state.value = ForgeStoreState(sessionId = sessionId, loading = true)
        } else if (_state.value.panel == null) {
            _state.update { it.copy(loading = true) }
        }
        followJob?.cancel()
        followJob = scope.launch { follow(sessionId, token) }
        return token
    }

    /** Stop the stream when its surface leaves, unless a newer observer already owns it. */
    @Synchronized
    fun release(token: Long) {
        if (token != followToken) return
        followJob?.cancel()
        followJob = null
    }

    /**
     * Subscribe to the host-wide change-request states used by session-list icons.
     *
     * This is a second logical stream because its scope is the whole Host, not one Session. It
     * opens only while the session list observes it; the last map stays readable for a quick
     * re-entry and a baseline frame replaces it on the next run.
     */
    @Synchronized
    fun observeChangeRequestStates(): Long {
        val token = ++statesToken
        statesJob?.cancel()
        statesJob = scope.launch { followChangeRequestStates(token) }
        return token
    }

    @Synchronized
    fun releaseChangeRequestStates(token: Long) {
        if (token != statesToken) return
        statesJob?.cancel()
        statesJob = null
    }

    private suspend fun followChangeRequestStates(token: Long): Unit = coroutineScope {
        var generationJob: Job? = null
        fun open(generation: HostGeneration) {
            generationJob?.cancel()
            generationJob = launch { collectChangeRequestStates(generation, token) }
        }
        connectionManager.generation?.let(::open)
        connectionManager.connectedGenerations.collect { generation ->
            if (token == statesToken) open(generation)
        }
    }

    private suspend fun collectChangeRequestStates(generation: HostGeneration, token: Long) {
        if (token != statesToken) return
        try {
            generation.mux.openStream("forgePanel/changeRequestStates").collect { item ->
                if (token != statesToken) return@collect
                val frame = runCatching {
                    decodeFromJsonElement(ForgeChangeRequestStatesFrame.serializer(), item)
                }.getOrNull() ?: return@collect
                _changeRequestStates.update { current ->
                    val next = if (frame.type == "baseline") mutableMapOf() else current.toMutableMap()
                    frame.states.forEach { next[it.url] = it }
                    next
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RemoteStreamException) {
            if (missingRemoteEndpoint(failure.error.code, failure.error.details, "forgePanel/changeRequestStates")) {
                _changeRequestStates.value = emptyMap()
            }
        } catch (_: Throwable) {
            // Session-list decoration is best-effort; the list remains usable without it.
        }
    }

    private fun isCurrent(sessionId: String, token: Long): Boolean =
        token == followToken && _state.value.sessionId == sessionId

    private suspend fun follow(sessionId: String, token: Long): Unit = coroutineScope {
        var generationJob: Job? = null
        fun open(generation: HostGeneration) {
            generationJob?.cancel()
            generationJob = launch { collectPanel(sessionId, generation, token) }
        }
        // A generation published before this surface subscribed is the current carrier; later
        // replacements arrive on connectedGenerations.
        connectionManager.generation?.let(::open)
        connectionManager.connectedGenerations.collect { generation ->
            if (isCurrent(sessionId, token)) open(generation)
        }
    }

    private suspend fun collectPanel(sessionId: String, generation: HostGeneration, token: Long) {
        if (!isCurrent(sessionId, token)) return
        _state.update {
            if (it.sessionId == sessionId) {
                it.copy(
                    loading = it.panel == null,
                    worktreeUi = null,
                    worktreeBackend = WorktreeBackend.UNKNOWN,
                )
            } else it
        }
        coroutineScope {
            val worktreeJob = launch { collectWorktreeUi(sessionId, generation, token) }
            try {
                collectForgePanel(sessionId, generation, token)
            } finally {
                worktreeJob.cancel()
            }
        }
    }

    private suspend fun collectForgePanel(sessionId: String, generation: HostGeneration, token: Long) {
        try {
            val args = buildJsonObject { put("sessionId", JsonPrimitive(sessionId)) }
            generation.mux.openStream("forgePanel/follow", args).collect { item ->
                if (!isCurrent(sessionId, token)) return@collect
                val panel = runCatching {
                    decodeFromJsonElement(ForgePanelState.serializer(), item)
                }.getOrNull()
                if (panel == null) {
                    _state.update {
                        if (it.sessionId != sessionId) it else it.copy(
                            available = true,
                            loading = false,
                            streamError = RpcError("forge/decode-failed", "The forge panel state could not be decoded"),
                            disconnected = false,
                        )
                    }
                } else {
                    _state.update {
                        if (it.sessionId != sessionId) it else it.copy(
                            available = true,
                            loading = false,
                            panel = panel,
                            streamError = null,
                            disconnected = false,
                        )
                    }
                }
            }
            if (isCurrent(sessionId, token)) {
                _state.update { if (it.sessionId == sessionId) it.copy(loading = false, disconnected = true) else it }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RemoteStreamException) {
            if (!isCurrent(sessionId, token)) return
            if (missingRemoteEndpoint(failure.error.code, failure.error.details, "forgePanel/follow")) {
                _state.update {
                    if (it.sessionId == sessionId) it.copy(
                        available = false,
                        loading = false,
                        panel = null,
                        worktreeUi = null,
                        worktreeBackend = WorktreeBackend.UNKNOWN,
                        streamError = null,
                        disconnected = false,
                    ) else it
                }
            } else {
                _state.update {
                    if (it.sessionId == sessionId) it.copy(
                        loading = false,
                        streamError = failure.error,
                        disconnected = true,
                    ) else it
                }
            }
        } catch (failure: Throwable) {
            if (!isCurrent(sessionId, token)) return
            _state.update {
                if (it.sessionId == sessionId) it.copy(
                    loading = false,
                    streamError = RpcError("forge/stream-failed", failure.message ?: "The forge panel stream failed"),
                    disconnected = true,
                ) else it
            }
        }
    }

    /**
     * Follow the newer optional `worktreeUi` state stream.
     *
     * A structured missing route proves this Host predates the split, so worktree actions keep
     * using the legacy `forgePanel` methods visible in [ForgePanelState.worktree]. Any other
     * stream failure is inconclusive: the backend stays UNKNOWN and the worktree controls stay
     * hidden instead of being called on the wrong generation.
     */
    private suspend fun collectWorktreeUi(sessionId: String, generation: HostGeneration, token: Long) {
        if (!isCurrent(sessionId, token)) return
        try {
            val args = buildJsonObject { put("sessionId", JsonPrimitive(sessionId)) }
            generation.mux.openStream("worktreeUi/follow", args).collect { item ->
                if (!isCurrent(sessionId, token)) return@collect
                val state = runCatching {
                    decodeFromJsonElement(WorktreeUiState.serializer(), item)
                }.getOrNull() ?: return@collect
                _state.update {
                    if (it.sessionId == sessionId) {
                        it.copy(worktreeBackend = WorktreeBackend.WORKTREE_UI, worktreeUi = state)
                    } else it
                }
            }
            if (isCurrent(sessionId, token)) {
                _state.update {
                    if (it.sessionId == sessionId) {
                        it.copy(worktreeUi = null, worktreeBackend = WorktreeBackend.UNKNOWN)
                    } else it
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: RemoteStreamException) {
            if (!isCurrent(sessionId, token)) return
            if (missingRemoteEndpoint(failure.error.code, failure.error.details, "worktreeUi/follow")) {
                _state.update {
                    if (it.sessionId == sessionId) {
                        it.copy(worktreeUi = null, worktreeBackend = WorktreeBackend.LEGACY)
                    } else it
                }
            } else {
                Log.w("ForgeStore", "worktreeUi/follow ended without proof of support", failure)
            }
        } catch (failure: Throwable) {
            if (isCurrent(sessionId, token)) {
                Log.w("ForgeStore", "worktreeUi/follow failed", failure)
            }
        }
    }

    // ------------------------------------------------------------------ unary actions

    private fun offline(): RpcResult.Err = RpcResult.Err(RpcError("forge/offline", "Not connected to the Host"))

    private fun RpcResult<*>.asUnit(): RpcResult<Unit> = when (this) {
        is RpcResult.Ok -> RpcResult.Ok(Unit)
        is RpcResult.Err -> this
    }

    suspend fun refresh(sessionId: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        val result = api.forgePanelRefresh(sessionId).asUnit()
        if (result is RpcResult.Ok && backendFor(sessionId) == WorktreeBackend.WORKTREE_UI) {
            // Newer Hosts inspect the worktree source through their own stream refresh route.
            api.worktreeUiRevisit(sessionId)
        }
        return result
    }

    suspend fun branches(sessionId: String): RpcResult<WorktreeBranchChoices> {
        val api = connectionManager.connectedApi ?: return offline()
        return when (backendFor(sessionId)) {
            WorktreeBackend.WORKTREE_UI -> when (val result = api.worktreeUiBases(sessionId)) {
                is RpcResult.Ok -> RpcResult.Ok(result.value.toChoices())
                is RpcResult.Err -> result
            }
            WorktreeBackend.LEGACY -> when (val result = api.forgePanelBranches(sessionId)) {
                is RpcResult.Ok -> RpcResult.Ok(result.value.toChoices())
                is RpcResult.Err -> result
            }
            WorktreeBackend.UNKNOWN -> RpcResult.Err(
                RpcError("worktree/unavailable", "The Host worktree capability has not been identified yet"),
            )
        }
    }

    suspend fun baseBranches(sessionId: String, query: String): RpcResult<ForgeBaseBranches> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelDiffBases(sessionId, query)
    }

    suspend fun localDiff(sessionId: String, scope: ForgeLocalScope): RpcResult<ForgeLocalDiff> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelLocalDiff(sessionId, scope)
    }

    suspend fun localCommits(sessionId: String, base: String?): RpcResult<ForgeLocalCommits> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelLocalCommits(sessionId, base)
    }

    suspend fun changeRequestDiff(
        sessionId: String,
        url: String,
        commits: ForgeCommitRange?,
    ): RpcResult<ForgeChangeRequestDiff> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelChangeRequestDiff(sessionId, url, commits)
    }

    suspend fun changeRequestCommits(sessionId: String, url: String): RpcResult<ForgeCommitList?> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelChangeRequestCommits(sessionId, url)
    }

    suspend fun requestWorktree(sessionId: String, from: String?, name: String? = null): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return when (backendFor(sessionId)) {
            WorktreeBackend.WORKTREE_UI -> api.worktreeUiRequestWorktree(sessionId, from, name).asUnit()
            WorktreeBackend.LEGACY -> api.forgePanelRequestWorktree(sessionId, from).asUnit()
            WorktreeBackend.UNKNOWN -> RpcResult.Err(
                RpcError("worktree/unavailable", "The Host worktree capability has not been identified yet"),
            )
        }
    }

    suspend fun cancelWorktree(sessionId: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return when (backendFor(sessionId)) {
            WorktreeBackend.WORKTREE_UI -> api.worktreeUiCancelWorktree(sessionId).asUnit()
            WorktreeBackend.LEGACY -> api.forgePanelCancelWorktree(sessionId).asUnit()
            WorktreeBackend.UNKNOWN -> RpcResult.Err(
                RpcError("worktree/unavailable", "The Host worktree capability has not been identified yet"),
            )
        }
    }

    suspend fun retryWorktree(sessionId: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return when (backendFor(sessionId)) {
            WorktreeBackend.WORKTREE_UI -> api.worktreeUiRetryWorktree(sessionId, fetch = true).asUnit()
            WorktreeBackend.LEGACY -> api.forgePanelRetryWorktree(sessionId).asUnit()
            WorktreeBackend.UNKNOWN -> RpcResult.Err(
                RpcError("worktree/unavailable", "The Host worktree capability has not been identified yet"),
            )
        }
    }

    suspend fun stopCreation(sessionId: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return when (backendFor(sessionId)) {
            WorktreeBackend.WORKTREE_UI -> api.worktreeUiStopCreation(sessionId).asUnit()
            WorktreeBackend.LEGACY -> api.forgePanelStopCreation(sessionId).asUnit()
            WorktreeBackend.UNKNOWN -> RpcResult.Err(
                RpcError("worktree/unavailable", "The Host worktree capability has not been identified yet"),
            )
        }
    }

    suspend fun restoreWorktree(sessionId: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return when (backendFor(sessionId)) {
            WorktreeBackend.WORKTREE_UI -> api.worktreeUiRestoreWorktree(sessionId).asUnit()
            WorktreeBackend.LEGACY -> api.forgePanelRestoreWorktree(sessionId).asUnit()
            WorktreeBackend.UNKNOWN -> RpcResult.Err(
                RpcError("worktree/unavailable", "The Host worktree capability has not been identified yet"),
            )
        }
    }

    suspend fun continueInProject(sessionId: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return when (backendFor(sessionId)) {
            WorktreeBackend.WORKTREE_UI -> api.worktreeUiContinueInProject(sessionId).asUnit()
            WorktreeBackend.LEGACY -> api.forgePanelContinueInProject(sessionId).asUnit()
            WorktreeBackend.UNKNOWN -> RpcResult.Err(
                RpcError("worktree/unavailable", "The Host worktree capability has not been identified yet"),
            )
        }
    }

    private fun backendFor(sessionId: String): WorktreeBackend =
        _state.value.takeIf { it.sessionId == sessionId }?.worktreeBackend ?: WorktreeBackend.UNKNOWN

    private fun WorktreeBases.toChoices(): WorktreeBranchChoices {
        val seen = LinkedHashSet<String>()
        val rows = buildList {
            current?.let { add(it) }
            defaults.forEach { add(WorktreeBaseBranch(it.ref, it.name)) }
            addAll(local)
            remotes.forEach { addAll(it.branches) }
        }.filter { seen.add(it.ref) }
            .map { WorktreeBranchChoice(name = it.name.ifBlank { it.ref }, ref = it.ref) }
        return WorktreeBranchChoices(current = current?.name, branches = rows)
    }

    private fun ForgeBranches.toChoices(): WorktreeBranchChoices =
        WorktreeBranchChoices(
            current = current,
            branches = branches.map { WorktreeBranchChoice(name = it, ref = it) },
        )

    suspend fun dismiss(sessionId: String, url: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelDismiss(sessionId, url).asUnit()
    }

    suspend fun checks(sessionId: String, url: String, headSha: String): RpcResult<ForgeChangeRequestSnapshot> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelChangeRequestChecks(sessionId, url, headSha)
    }

    suspend fun rerunChecks(sessionId: String, url: String, headSha: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelRerunChecks(sessionId, url, headSha).asUnit()
    }

    suspend fun viewedFiles(sessionId: String, url: String, headSha: String): RpcResult<ForgeViewedFiles?> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelChangeRequestViewed(sessionId, url, headSha)
    }

    suspend fun setFileViewed(
        sessionId: String,
        url: String,
        path: String,
        viewed: Boolean,
        headSha: String,
    ): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelSetFileViewed(sessionId, url, path, viewed, headSha).asUnit()
    }

    suspend fun review(sessionId: String, url: String, headSha: String, fresh: Boolean = false): RpcResult<ForgeReviewData> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelChangeRequestReview(sessionId, url, headSha, fresh)
    }

    suspend fun reviewWrite(sessionId: String, url: String, write: JsonObject): RpcResult<ForgeReviewWriteResult> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelChangeRequestReviewWrite(sessionId, url, write)
    }

    suspend fun submitReview(sessionId: String, url: String, request: JsonObject): RpcResult<ForgeReviewResult> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelSubmitReview(sessionId, url, request)
    }

    suspend fun markReady(sessionId: String, url: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelMarkReady(sessionId, url).asUnit()
    }

    suspend fun merge(sessionId: String, url: String, method: String, headSha: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelMerge(sessionId, url, method, headSha).asUnit()
    }

    suspend fun updateBranch(sessionId: String, url: String, method: String, headSha: String): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelUpdateBranch(sessionId, url, method, headSha).asUnit()
    }

    suspend fun requestReviews(sessionId: String, url: String, reviewers: List<ForgeReviewerRef>): RpcResult<Unit> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelRequestReviews(sessionId, url, reviewers).asUnit()
    }

    suspend fun reviewerCandidates(sessionId: String, url: String, query: String): RpcResult<List<ForgeReviewerCandidate>> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelReviewerCandidates(sessionId, url, query)
    }

    suspend fun localText(sessionId: String, scope: ForgeLocalScope, path: String): RpcResult<String> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelLocalText(sessionId, scope, path)
    }

    suspend fun changeRequestText(sessionId: String, url: String, commit: String, path: String): RpcResult<String> {
        val api = connectionManager.connectedApi ?: return offline()
        return api.forgePanelChangeRequestText(sessionId, url, commit, path)
    }

    // ------------------------------------------------------------------ composer references

    /**
     * Freeze one line comment into the Session composer.
     *
     * The reference numbering is per Session so several comments added from different files read
     * as one list. ChatScreen merges the waiting text into whichever draft bucket owns the Session
     * when it comes back on screen.
     *
     * @return the one-based reference number assigned
     */
    fun addCommentReference(sessionId: String, source: ForgeReviewSource, comment: ForgeReviewComment): Int {
        val index = nextCommentReferenceIndex(sessionId)
        chatDraftStore.appendPending(
            sessionId,
            formatForgeReviewComment(ForgeReviewSelection(source, comment), index),
        )
        return index
    }

    /**
     * Freeze one file-content line selection into the Session composer.
     *
     * It shares the per-Session numbering with diff comments so several references added while
     * browsing files read as one list.
     *
     * @return the one-based reference number assigned
     */
    fun addFileCommentReference(
        sessionId: String,
        path: String,
        startLine: Int,
        endLine: Int,
        excerpt: String,
        body: String,
    ): Int {
        val index = nextCommentReferenceIndex(sessionId)
        chatDraftStore.appendPending(
            sessionId,
            formatFileLineComment(FileLineComment(path, startLine, endLine, excerpt, body), index),
        )
        return index
    }

    /**
     * Freeze one rendered-Markdown selection into the Session composer.
     *
     * A rendered document has no stable source line range, so the same `## File Comment` shape
     * carries the file and the selected content instead of inventing lines. It shares the per-
     * Session numbering with code-file comments.
     *
     * @return the one-based reference number assigned
     */
    fun addFileSelectionReference(
        sessionId: String,
        path: String,
        excerpt: String,
        body: String,
    ): Int {
        val index = nextCommentReferenceIndex(sessionId)
        chatDraftStore.appendPending(
            sessionId,
            formatFileSelectionComment(FileSelectionComment(path, excerpt, body), index),
        )
        return index
    }

    /** Allocate the next per-Session comment reference number. */
    private fun nextCommentReferenceIndex(sessionId: String): Int = synchronized(commentSerial) {
        val next = (commentSerial[sessionId] ?: 0) + 1
        commentSerial[sessionId] = next
        next
    }

    /**
     * Freeze one review thread into the Session composer as a `## Review Thread` reference.
     *
     * @return the one-based thread reference number assigned
     */
    fun addThreadReference(sessionId: String, thread: ForgeReviewThread, url: String): Int {
        val index = synchronized(threadSerial) {
            val next = (threadSerial[sessionId] ?: 0) + 1
            threadSerial[sessionId] = next
            next
        }
        chatDraftStore.appendPending(sessionId, formatForgeThreadQuote(thread, url, index))
        return index
    }
}
