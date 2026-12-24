package dev.dsh.mobile.mesh.ui.screens.main

import android.graphics.BitmapFactory
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.MaterialTheme
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.ui.media.sampleSizeFor
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dsh.mobile.mesh.core.session.ConversationSnapshot
import dev.dsh.mobile.mesh.core.session.UserMessageNode
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionAnswer
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionHost
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionAnswerItem
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionOption
import dev.dsh.mobile.mesh.core.wire.dto.workingDirectoryHostOf
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.decodeFromJsonElement
import dev.dsh.mobile.mesh.core.wire.dto.PlanStateView
import dev.dsh.mobile.mesh.core.wire.dto.CommandSubmitAttachment
import dev.dsh.mobile.mesh.core.wire.dto.ImageLimitsView
import dev.dsh.mobile.mesh.data.CommandOutcome
import dev.dsh.mobile.mesh.data.PromptOutcome
import dev.dsh.mobile.mesh.data.QuestionOutcome
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.data.DirectoryLevel
import dev.dsh.mobile.mesh.data.ExecHostApiMode
import dev.dsh.mobile.mesh.data.NewSessionDraftScope
import dev.dsh.mobile.mesh.data.SessionStore
import dev.dsh.mobile.mesh.data.agentPresetSelectable
import dev.dsh.mobile.mesh.ui.screens.main.PendingAttachment
import dev.dsh.mobile.mesh.ui.components.ApprovalPanel
import dev.dsh.mobile.mesh.ui.components.startedStates
import dev.dsh.mobile.mesh.ui.components.ConnectionBanner
import dev.dsh.mobile.mesh.ui.components.AppToastHost
import dev.dsh.mobile.mesh.ui.components.PlanReviewPanel
import dev.dsh.mobile.mesh.ui.components.planReviewOf
import dev.dsh.mobile.mesh.ui.components.QuestionQuoteTarget
import dev.dsh.mobile.mesh.ui.components.QuestionsPanel
import dev.dsh.mobile.mesh.ui.components.rememberAppToast
import dev.dsh.mobile.mesh.ui.components.QuoteSelectionHost
import dev.dsh.mobile.mesh.ui.rememberChatDraftStore
import dev.dsh.mobile.mesh.ui.rememberNewSessionDraftStore
import dev.dsh.mobile.mesh.ui.rememberSessionStore
import dev.dsh.mobile.mesh.ui.rememberWorkspaceFilesStore
import dev.dsh.mobile.mesh.ui.theme.DsAnimations
import dev.dsh.mobile.mesh.ui.theme.DsType
import androidx.compose.ui.res.stringResource
import dev.dsh.mobile.mesh.R
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * The chat surface: chrome, transcript or trajectory, the persistent docks, and the composer.
 *
 * Everything below the tabs stays outside the tab swap on purpose — you can keep typing, and keep
 * answering an approval, while reading the trajectory, and the keyboard-attached surface never
 * animates out from under the cursor.
 */
private const val FILE_CACHE_CHECK_INTERVAL_MS = 10_000L

/** Every session-owned surface, including the docks, must use the same selected snapshot. */
internal fun conversationForSelectedSession(
    conversation: ConversationSnapshot?,
    sessionId: String?,
): ConversationSnapshot? = conversation?.takeIf { it.sessionId == sessionId }

/**
 * Whether the projection already holds a message the user sent.
 *
 * A new session's workspace draft is retired the moment it becomes a real conversation.
 * [ConversationSnapshot.blank] cannot answer that: it is cleared as soon as the journal holds any
 * record, and a fresh session already carries records that are not turns (its system prompt, for
 * one). Injected model context folds to hidden context nodes, so only a user message means the
 * user actually started the conversation.
 */
internal fun conversationStartedByUser(conversation: ConversationSnapshot?): Boolean =
    conversation?.nodes?.any { it is UserMessageNode } == true

@Composable
internal fun ChatScreen(
    readingPositions: TranscriptReadingPositions,
    transcriptListStates: TranscriptListStates,
    disclosures: TranscriptDisclosures,
    onOpenDetails: () -> Unit,
    onOpenDrawer: () -> Unit,
    detailsOpen: Boolean,
    connectionPhase: ConnectionPhase,
    reconnectAttempt: Int,
    onReconnect: () -> Unit,
    tab: ChatTab,
    onTabChange: (ChatTab) -> Unit,
    onOpenFiles: () -> Unit = {},
    onOpenTerminal: () -> Unit = {},
    onOpenChanges: () -> Unit = {},
    changesAvailable: Boolean = false,
    terminalAvailable: Boolean = false,
    fileScope: SessionFileScope? = null,
    onOpenFile: (String, String) -> Unit = { _, _ -> },
    onOpenFileAtLine: (String, String, Int) -> Unit = { _, _, _ -> },
    onOpenChangedFile: (String, String) -> Unit = { _, _ -> },
    onOpenChangedDiff: (Long, Int, String, String, Int, Int) -> Unit = { _, _, _, _, _, _ -> },
    onOpenSubagent: (String) -> Unit = {},
) {
    val store = rememberSessionStore()
    val draftStore = rememberChatDraftStore()
    val newSessionDraftStore = rememberNewSessionDraftStore()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val toast = rememberAppToast()
    val promptSubmissionGate = remember { PromptSubmissionGate() }
    val queueInsertedLabel = stringResource(R.string.chat_queue_inserted)
    val quoteAddedLabel = stringResource(R.string.forge_comment_added)

    val conversation by store.currentConversation.collectAsStateWithLifecycle()
    val currentSessionId by store.currentSessionId.collectAsStateWithLifecycle()
    val newSessionDraftScopes by store.newSessionDraftScopes.collectAsStateWithLifecycle()
    val sessions by store.sessions.collectAsStateWithLifecycle()
    val models by store.models.collectAsStateWithLifecycle()
    val skills by store.skills.collectAsStateWithLifecycle()
    val commands by store.commands.collectAsStateWithLifecycle()
    val commandsAvailable by store.commandsAvailable.collectAsStateWithLifecycle()
    val execHostOption by store.execHostOption.collectAsStateWithLifecycle()
    val execHostConnection by store.execHostConnection.collectAsStateWithLifecycle()
    val subagents by store.subagents.collectAsStateWithLifecycle()
    val jobs by store.jobs.collectAsStateWithLifecycle()
    val jobOutputById by store.jobOutputById.collectAsStateWithLifecycle()
    val sessionAddress by store.currentSessionAddress.collectAsStateWithLifecycle()
    val connectionError by store.connectionError.collectAsStateWithLifecycle()
    val loadingOlder by store.loadingOlder.collectAsStateWithLifecycle()
    val loadOlderFailed by store.loadOlderFailed.collectAsStateWithLifecycle()
    val pendingApproval by store.pendingApproval.collectAsStateWithLifecycle()
    val pendingQuestions by store.visibleQuestions.collectAsStateWithLifecycle()
    val permissions by store.permissions.collectAsStateWithLifecycle()
    val pendingPermission by store.pendingPermission.collectAsStateWithLifecycle()
    val agentPresets by store.agentPresets.collectAsStateWithLifecycle()
    val remoteAgentPresetLabels by store.remoteAgentPresetLabels.collectAsStateWithLifecycle()
    val sessionStats by store.sessionStats.collectAsStateWithLifecycle()
    val tokenUsage by store.tokenUsage.collectAsStateWithLifecycle()
    val contextBreakdown by store.contextBreakdown.collectAsStateWithLifecycle()
    val imageLimits by store.imageLimits.collectAsStateWithLifecycle()
    val transcriptPresentation by store.transcriptPresentation.collectAsStateWithLifecycle()
    val timelineDisplaySettings by store.timelineDisplaySettings.collectAsStateWithLifecycle()
    val modsBand by store.modsBand.collectAsStateWithLifecycle()
    var modsBandBusy by remember(currentSessionId) { mutableStateOf(false) }
    var execHostBrowsing by remember(currentSessionId) { mutableStateOf<ExecHostOptionHost?>(null) }
    var execHostNotice by remember(currentSessionId) { mutableStateOf<String?>(null) }

    // Flow emissions can arrive in different frames after a switch. Never pass the old
    // conversation (including its nodes, gap and trajectory) to the newly selected session.
    val visibleConversation = conversationForSelectedSession(conversation, currentSessionId)
    // Decode each projection once per value, not once per composition: the transcript recomposes
    // at the streaming cadence and these projections rarely change.
    val planProjection = visibleConversation?.projections?.get("plan")
    val visiblePlan = remember(planProjection) {
        planProjection?.let { value ->
            runCatching { decodeFromJsonElement(PlanStateView.serializer(), value) }.getOrNull()
        }
    }
    val currentSession = sessions.firstOrNull { it.sessionId == currentSessionId }
    val childAddress = sessionAddress as? dev.dsh.mobile.mesh.core.wire.dto.SessionAddress.Subagent
    val subagentReadOnly = childAddress?.mode == "one-shot"
    val title = currentSession?.title
        ?: currentSession?.cwd?.let { basename(it) }
        ?: currentSessionId.orEmpty()

    // New sessions are drafted per workspace, not per session id: the Host may hand back another
    // reusable blank session, and the session list removes this screen from composition entirely.
    // The scope is frozen at first composition; only the session actually starting a turn retires
    // the workspace draft. Merely losing the Host-side mapping (a blank session being replaced or
    // the connection being prepared) must not discard it.
    val sessionStarted =
        currentSession?.blank == false || conversationStartedByUser(visibleConversation)
    val execHostForSession = execHostOption?.takeIf { it.sessionId == currentSessionId }
    val execHostConnectionForSession = execHostConnection?.takeIf { it.sessionId == currentSessionId }
    // rc.4 fixes a Session's execution host when it starts in a workspace, so the committed value
    // is a read-only projection there instead of a per-Session selection the client can change.
    val execHostRemoteWorkspace = execHostForSession?.apiMode == ExecHostApiMode.REMOTE_WORKSPACE
    val execHostProjection = if (execHostRemoteWorkspace) {
        workingDirectoryHostOf(visibleConversation?.projections.orEmpty())
    } else {
        null
    }
    LaunchedEffect(
        execHostConnectionForSession?.active,
        execHostConnectionForSession?.failure,
        execHostConnectionForSession?.handle,
    ) {
        val connection = execHostConnectionForSession ?: return@LaunchedEffect
        if (!connection.active && connection.failure == null) {
            // The connection opened: the browser starts at the host's home, as the Web client's does.
            execHostBrowsing = execHostForSession?.hosts?.firstOrNull { it.handle == connection.handle }
                ?: ExecHostOptionHost(connection.handle, connection.displayName)
            store.dismissExecHostConnection()
        }
    }
    // The plus sheet's execution-host picker: only while a new Session can still choose one (the
    // Host lists a host or there is a selection to undo, and no turn has started yet).
    val execHostOptionModel = if (!sessionStarted && currentSessionId != null && execHostForSession != null &&
        (execHostForSession.hosts.isNotEmpty() || execHostForSession.selection != null)
    ) {
        val selection = execHostForSession.selection
        val selectedHost = selection?.let { sel -> execHostForSession.hosts.firstOrNull { it.handle == sel.host } }
        val projectedName = execHostProjection?.let { host ->
            execHostForSession.hosts.firstOrNull { it.handle == host.id }?.displayName ?: host.id
        }
        ExecHostOptionModel(
            label = if (execHostRemoteWorkspace) {
                projectedName ?: stringResource(R.string.exec_host_local)
            } else {
                selectedHost?.displayName ?: selection?.host ?: stringResource(R.string.exec_host_local)
            },
            currentLabel = when {
                execHostRemoteWorkspace && execHostProjection != null ->
                    stringResource(R.string.exec_host_current, projectedName ?: execHostProjection.id, execHostProjection.cwd)
                execHostRemoteWorkspace -> stringResource(R.string.exec_host_current_local)
                selection == null -> stringResource(R.string.exec_host_current_local)
                selectedHost == null ->
                    stringResource(R.string.exec_host_current_stale, selection.host, selection.cwd)
                else -> stringResource(R.string.exec_host_current, selectedHost.displayName, selection.cwd)
            },
            hosts = execHostForSession.hosts,
            busy = execHostConnectionForSession?.active == true,
            canClear = !execHostRemoteWorkspace,
        )
    } else {
        null
    }
    val initialNewSessionScope = remember(currentSessionId) {
        if (sessionStarted) null else currentSessionId?.let { newSessionDraftScopes[it] }
    }
    val activeNewSessionScope = initialNewSessionScope?.takeIf { !sessionStarted }
    val restoredNewSessionDraft = remember(currentSessionId) {
        initialNewSessionScope?.let(newSessionDraftStore::get)
    }
    // References added from the forge changes view wait here while that page owns the screen.
    // Applying them at composition keeps one draft source: the workspace draft for a blank
    // Session, the per-session store afterwards.
    val pendingComposerText = remember(currentSessionId) {
        currentSessionId?.let(draftStore::takePending).orEmpty()
    }

    var draft by remember(currentSessionId) {
        val restored = if (initialNewSessionScope != null) {
            // The workspace draft is authoritative for a new session. Falling back to the
            // per-session store here would re-introduce a draft when the Host reuses a blank
            // session id that was once used for a different workspace.
            restoredNewSessionDraft?.text.orEmpty()
        } else {
            currentSessionId?.let(draftStore::get).orEmpty()
        }
        mutableStateOf(mergePendingComposerText(restored, pendingComposerText))
    }
    fun quoteToDraft(text: String) {
        draft = appendQuoteToDraft(draft, text)
    }
    val quoteFromPanel: ((String) -> Unit)? = if (currentSessionId != null && !subagentReadOnly) {
        { text ->
            quoteToDraft(text)
            toast.second(quoteAddedLabel)
        }
    } else {
        null
    }
    // The question card owns its free-form answer, so its quote handler is registered here and
    // the screen-level toolbar routes a selection into that field instead of the composer.
    val questionQuoteTarget = remember { QuestionQuoteTarget() }
    val quoteFromRoot: ((String) -> Unit)? = if (currentSessionId != null && !subagentReadOnly) {
        { selected ->
            val questionHandler = questionQuoteTarget.handler
            if (questionHandler != null) {
                questionHandler(selected)
            } else {
                quoteToDraft(selected)
                toast.second(quoteAddedLabel)
            }
        }
    } else {
        null
    }
    var mode by rememberSaveable(currentSessionId) { mutableStateOf("queue") }
    // The Host registers the `timeline` projection only while the Timeline plugin is enabled, so
    // the key's presence is the capability signal; decode once per projection value.
    val timelineProjection = visibleConversation?.projections?.get("timeline")
    val timelineAvailable = timelineProjection != null
    val timelineView = remember(timelineProjection) { parseTimelineView(timelineProjection) }
    val visibleTab = when {
        tab == ChatTab.Timeline -> if (timelineAvailable) ChatTab.Timeline else ChatTab.Chat
        tab == ChatTab.Trajectory -> if (transcriptPresentation.codeWorkViewEnabled) ChatTab.Trajectory else ChatTab.Chat
        else -> ChatTab.Chat
    }
    LaunchedEffect(transcriptPresentation.codeWorkViewEnabled) {
        if (!transcriptPresentation.codeWorkViewEnabled && tab == ChatTab.Trajectory) onTabChange(ChatTab.Chat)
    }
    // Secondary tabs are views of this conversation, not separate destinations: system Back returns
    // to the conversation first, exactly like the chat chip. On Chat itself MainScreen handles Back
    // (session list or the parent session).
    BackHandler(enabled = visibleTab != ChatTab.Chat) { onTabChange(ChatTab.Chat) }
    val attachmentsBySession = remember { mutableStateMapOf<String, List<PendingAttachment>>() }
    // A restored file chip can only cite a receipt minted in its own blank session. When the Host
    // answers with a different one, Ready no longer means anything: upload the same content URI
    // again before letting a send through.
    val reuploadFileIds = remember(currentSessionId) {
        if (restoredNewSessionDraft == null) emptySet()
        else restoredNewSessionDraft.attachments
            .filterIsInstance<PendingAttachment.File>()
            .filter { file ->
                file.state !is FileUploadState.Ready ||
                    restoredNewSessionDraft.sessionId != currentSessionId
            }
            .mapTo(HashSet()) { it.id }
    }
    val attachments = remember(currentSessionId) {
        mutableStateListOf<PendingAttachment>().apply {
            if (initialNewSessionScope == null) {
                currentSessionId?.let { addAll(attachmentsBySession[it].orEmpty()) }
            } else {
                restoredNewSessionDraft?.attachments.orEmpty().forEach { attachment ->
                    add(
                        if (attachment is PendingAttachment.File && attachment.id in reuploadFileIds) {
                            attachment.copy(state = FileUploadState.Uploading(0))
                        } else {
                            attachment
                        },
                    )
                }
            }
        }
    }

    /**
     * Mirror the composer into the right draft bucket.
     *
     * [activeNewSessionScope] is the workspace draft while the session is still blank; once the
     * first turn starts it becomes null and the ordinary per-session stores take over without
     * re-reading them, so text typed while the first message was in flight is not dropped.
     */
    fun persistComposerState(text: String, pending: List<PendingAttachment>) {
        val sessionId = currentSessionId ?: return
        val scope = activeNewSessionScope
        if (scope != null) {
            newSessionDraftStore.set(scope, NewSessionDraft(text, pending, sessionId))
        } else {
            // Never mirror a blank session into the session-keyed store: a Host that later reuses
            // that id for another workspace would otherwise find the old draft waiting there.
            draftStore.set(sessionId, text)
            if (pending.isEmpty()) attachmentsBySession.remove(sessionId)
            else attachmentsBySession[sessionId] = pending
        }
    }
    LaunchedEffect(currentSessionId, activeNewSessionScope, attachments) {
        if (currentSessionId == null) return@LaunchedEffect
        snapshotFlow { draft to attachments.toList() }.collect { (text, pending) ->
            persistComposerState(text, pending)
        }
    }
    // Retire the workspace draft once the first turn made this an ordinary session. The switch to
    // the per-session stores happens in the collector above; this only removes the workspace copy.
    LaunchedEffect(currentSessionId, initialNewSessionScope, sessionStarted) {
        val scope = initialNewSessionScope ?: return@LaunchedEffect
        if (sessionStarted) newSessionDraftStore.clear(scope)
    }

    var sheet by remember { mutableStateOf<ChatSheet?>(null) }
    var permissionConfirmation by remember { mutableStateOf<String?>(null) }

    // A fresh list for each session prevents the previous session's layout from being mistaken for
    // the new one's position while its snapshot is still loading. The anchor lives in AppRoot,
    // because this page leaves composition while the session list or file browser is open.
    val chatListState = transcriptListStates.forSession(currentSessionId)
    val trajectoryListState = rememberLazyListState()
    val timelineListState = rememberLazyListState()
    // Every expanded row on this surface reads and writes through here, so opening the full diff of
    // a changed file — which unmounts this whole screen — cannot leave the transcript collapsed.
    val disclosureScope = DisclosureScope(disclosures, currentSessionId)

    val workspaceFiles = rememberWorkspaceFilesStore()
    val fileState by workspaceFiles.state.collectAsStateWithLifecycle()
    val selectedFileScope = fileScope?.takeIf { it.sessionId == currentSessionId }
    val workspaceKey = selectedFileScope?.cacheKey
    val workingDirectory = selectedFileScope?.workingDirectory
    // The caret can sit before or after unrelated text, so the composer owns the active @ query.
    var mentionQuery by remember(currentSessionId) { mutableStateOf<String?>(null) }
    val currentReferences = fileState.takeIf {
        it.workspaceKey == workspaceKey && it.referenceSessionId == currentSessionId && it.referenceQuery == mentionQuery
    }
    val fileCandidates = currentReferences?.fileReferences.orEmpty()
    val sessionCandidates = currentReferences?.sessionReferences.orEmpty()
    fun queryFileReferences(query: String?) {
        mentionQuery = query
        if (query == null) return
        val key = workspaceKey ?: return
        val sid = currentSessionId ?: return
        workspaceFiles.searchReferences(key, sid, query)
    }
    LaunchedEffect(workspaceKey, currentSessionId, lifecycle) {
        val key = workspaceKey
        val sid = currentSessionId
        if (key == null || sid == null) return@LaunchedEffect
        refreshWorkspaceFilesWhileActive(
            active = lifecycle.startedStates(),
            intervalMs = FILE_CACHE_CHECK_INTERVAL_MS,
            isStale = { workspaceFiles.isStale(key) },
            refresh = { workspaceFiles.list(key, sid, ".", reload = true) },
        )
    }
    val commandFailed = stringResource(R.string.err_command_failed)
    val unknownCommand = stringResource(R.string.err_command_unknown)

    fun report(outcome: CommandOutcome) {
        when (outcome) {
            is CommandOutcome.Ok -> outcome.text?.takeIf { it.isNotBlank() }?.let { toast.second(it) }
            is CommandOutcome.Unknown -> toast.second(unknownCommand.format(outcome.line))
            is CommandOutcome.Failed -> toast.second(commandFailed.format(outcome.message))
        }
    }

    val answerRefused = stringResource(R.string.questions_answer_refused)
    val answerUnsent = stringResource(R.string.questions_answer_unsent)

    /**
     * What to tell the user about a question response, or null when the harness took it.
     *
     * A refusal is worth naming rather than swallowing: the host's wait stays open and the tool
     * call that opened it stays blocked, so a card that quietly did nothing would leave the session
     * stuck with no explanation.
     */
    fun refusalOf(outcome: QuestionOutcome): String? = when (outcome) {
        is QuestionOutcome.Accepted -> null
        is QuestionOutcome.Refused -> answerRefused.format(outcome.reason)
        is QuestionOutcome.Unsent -> answerUnsent.format(outcome.reason)
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val resolver = context.contentResolver
            val mediaType = resolver.getType(uri)
            val bytes = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (bytes == null || bytes.isEmpty() || mediaType == null) {
                // Nothing came back from the provider at all — a read failure, not a refusal.
                toast.second(context.getString(R.string.err_attachment_failed))
                return@launch
            }
            // The host publishes its own attachment bounds, and its defaults stand in until the
            // projection arrives. Checking them here means a refusal lands while the picture is
            // still in hand, and names the same limit the host would have named. Files are not
            // counted: the image bounds are the image bounds, and a file is admitted on upload.
            val limits = imageLimits ?: ImageLimitsView()
            val images = attachments.filterIsInstance<PendingAttachment.Image>()
            val pick = decodePick(bytes)
            val rejection = limits.admitBatch(
                pendingCount = images.size,
                pendingBytes = images.sumOf { it.bytes.toLong() },
                addedBytes = bytes.size,
            ) ?: limits.admitImage(
                declaredMediaType = mediaType,
                detectedMediaType = pick.detectedMediaType,
                bytes = bytes.size,
                width = pick.width,
                height = pick.height,
            )
            if (rejection != null) {
                toast.second(imageRejectionText(context, rejection, limits))
                return@launch
            }
            attachments.add(
                PendingAttachment.Image(
                    mediaType = mediaType,
                    base64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
                    preview = pick.preview,
                    bytes = bytes.size,
                    width = pick.width,
                    height = pick.height,
                ),
            )
        }
    }

    /** Replace one pending file by identity; a chip that was removed meanwhile is left removed. */
    fun updateFile(id: String, transform: (PendingAttachment.File) -> PendingAttachment.File) {
        val index = attachments.indexOfFirst { it is PendingAttachment.File && it.id == id }
        if (index >= 0) attachments[index] = transform(attachments[index] as PendingAttachment.File)
    }

    /**
     * Stream one picked file to the host and settle its chip.
     *
     * The upload starts the moment the file is picked, as the web client's does, so by the time
     * the message is sent the receipt is usually already there; the chip shows progress until it
     * is, and the send affordance waits for it.
     */
    fun startUpload(file: PendingAttachment.File, transferLease: AutoCloseable? = null) {
        updateFile(file.id) { it.copy(state = FileUploadState.Uploading(0)) }
        scope.launch {
            val result = store.uploadFile(
                name = file.name,
                size = file.size,
                open = { runCatching { context.contentResolver.openInputStream(file.uri) }.getOrNull() },
                onProgress = { sent -> updateFile(file.id) { it.copy(state = FileUploadState.Uploading(sent)) } },
                fileTransferLease = transferLease,
            )
            updateFile(file.id) {
                when (result) {
                    is RpcResult.Ok -> it.copy(state = FileUploadState.Ready(result.value.receiptId, result.value.file))
                    is RpcResult.Err -> it.copy(state = FileUploadState.Failed(result.error.message))
                }
            }
        }
    }

    // A draft restored into a different blank session still holds the picked documents. Re-stage
    // them in the session that is actually open now; until then their chips stay uploading and the
    // composer refuses to send a receipt this session never minted.
    LaunchedEffect(currentSessionId) {
        if (reuploadFileIds.isEmpty()) return@LaunchedEffect
        attachments
            .filterIsInstance<PendingAttachment.File>()
            .filter { it.id in reuploadFileIds }
            .forEach { startUpload(it) }
    }

    var documentPickerLease by remember { mutableStateOf<AutoCloseable?>(null) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val transferLease = documentPickerLease
        documentPickerLease = null
        if (uri == null) {
            transferLease?.close()
            return@rememberLauncherForActivityResult
        }
        val (name, size) = describeDocument(context.contentResolver, uri)
        if (name == null) {
            transferLease?.close()
            toast.second(context.getString(R.string.err_file_read_failed))
            return@rememberLauncherForActivityResult
        }
        val file = PendingAttachment.File(
            id = UUID.randomUUID().toString(),
            uri = uri,
            name = name,
            size = size,
            state = FileUploadState.Uploading(0),
        )
        attachments.add(file)
        startUpload(file, transferLease)
    }

    fun launchFilePicker() {
        documentPickerLease?.close()
        documentPickerLease = store.acquireFileTransferLease()
        try {
            filePicker.launch(arrayOf("*/*"))
        } catch (failure: Exception) {
            documentPickerLease?.close()
            documentPickerLease = null
            throw failure
        }
    }

    fun removeSubmittedAttachments(submitted: List<PendingAttachment>) {
        submitted.forEach { item ->
            val index = attachments.indexOfFirst { it === item }
            if (index >= 0) attachments.removeAt(index)
        }
    }

    fun send(text: String, submittedAttachments: List<PendingAttachment>, sendMode: String) {
        val pending = submittedAttachments
        val sessionId = currentSessionId
        if (text.isBlank() && pending.isEmpty()) return
        if (sessionId != null && text.isNotBlank() && !promptSubmissionGate.tryAcquire(sessionId, text)) return
        val images = pending.filterIsInstance<PendingAttachment.Image>()
        val files = pending.filterIsInstance<PendingAttachment.File>()
        // A file without a receipt cannot be cited. The send affordance already waits for the
        // chips, but a keyboard send lands here too.
        if (files.any { it.state !is FileUploadState.Ready }) {
            draft = text
            toast.second(
                context.getString(
                    if (files.any { it.state is FileUploadState.Failed }) R.string.chat_attachment_upload_failed
                    else R.string.chat_attachment_still_uploading,
                ),
            )
            return
        }
        val receipts = files.mapNotNull { it.receiptId }
        // Server-registered commands use the command gateway; dedicated Android command surfaces
        // use their existing server-backed model and permission state. A catalog miss stays a
        // prompt so the Host can resolve it as a skill.
        val nativeCommands = buildSet {
            if (models != null) add("model")
            if (permissions != null) add("permission")
        }
        when (val submission = adjudicate(text, commands, pending.size, store.commandAttachmentsSupported, nativeCommands)) {
            is Submission.Refused -> {
                sessionId?.let { promptSubmissionGate.release(it, text) }
                // Nothing is sent and nothing is dropped. The composer clears the draft on its way
                // here, so put it back, and leave the attachments alone — a refusal the user cannot
                // act on without re-picking every one is not much of a refusal.
                draft = text
                val message = when (submission.reason) {
                    RefusalReason.COMMAND_TAKES_NO_ATTACHMENTS -> R.string.err_command_no_images
                    RefusalReason.HOST_TOO_OLD -> R.string.err_command_images_host
                }
                toast.second(context.getString(message, submission.command))
            }

            is Submission.Command -> {
                sessionId?.let { promptSubmissionGate.release(it, text) }
                removeSubmittedAttachments(pending)
                val submitted = images.map { it.encoded().asSubmit() } +
                    receipts.map { CommandSubmitAttachment.File(it) }
                scope.launch {
                    val outcome = store.runCommand(submission.line, submitted)
                    // An attachment-carrying command consumes its attachments only on success, as
                    // the harness client does: an error result is something to correct, and
                    // correcting it should not start with picking every file again. A plain
                    // command that fails keeps today's behaviour, because its whole submission was
                    // the line. The restore only lands in a composer nobody has touched meanwhile —
                    // the call is in flight while the user can still type and pick.
                    if (submitted.isNotEmpty() && outcome is CommandOutcome.Failed) {
                        if (draft.isBlank()) draft = text
                        if (attachments.isEmpty()) attachments.addAll(pending)
                    }
                    report(outcome)
                }
            }

            is Submission.NativeCommand -> {
                sessionId?.let { promptSubmissionGate.release(it, text) }
                when (submission.name) {
                    "model" -> sheet = ChatSheet.Models
                    "permission" -> {
                        if (pending.isNotEmpty()) {
                            draft = text
                            toast.second(context.getString(R.string.err_command_no_images, "permission"))
                        } else {
                            sheet = ChatSheet.Permission
                        }
                    }
                }
            }

            is Submission.Prompt -> {
                removeSubmittedAttachments(pending)
                scope.launch {
                    // One call, whatever the count. The host admits a prompt's images as a single
                    // batch, and that batch is the only thing its per-message count and total-size
                    // bounds are measured against — sending one image per call made a single
                    // message into several and put both limits permanently out of reach. Files
                    // ride the same call as receipts; a receipt the host refuses stays staged,
                    // so restoring the chips is enough to try again.
                    val outcome = if (pending.isEmpty()) {
                        store.prompt(text, sendMode)
                    } else {
                        store.promptWithAttachments(text, sendMode, images.map { it.encoded() }, receipts)
                    }
                    sessionId?.let { promptSubmissionGate.release(it, text) }
                    if (outcome is PromptOutcome.Rejected) {
                        if (draft.isBlank()) draft = text
                        if (attachments.isEmpty()) attachments.addAll(pending)
                        toast.second(
                            imageRejectionText(context, outcome.rejection, imageLimits, outcome.reason),
                        )
                    }
                }
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // The activity draws edge to edge, so every top-level surface has to consume the insets
        // itself or the chrome ends up underneath the status bar. safeDrawing covers the status
        // bar, the gesture area and the keyboard in one modifier.
        QuoteSelectionHost(
            onQuoteText = quoteFromRoot,
            modifier = Modifier.fillMaxSize(),
        ) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            ChatTopBar(
                title = title,
                agentPresetLabel = currentSession?.agentPreset?.let {
                    agentPresetLabel(it, agentPresets, remoteAgentPresetLabels[it])
                },
                subagentCount = subagents.size,
                jobCount = jobs.size,
                detailsOpen = detailsOpen,
                tab = visibleTab,
                trajectoryAvailable = transcriptPresentation.codeWorkViewEnabled,
                timelineAvailable = timelineAvailable,
                changesAvailable = changesAvailable,
                onOpenDrawer = onOpenDrawer,
                onOpenPresets = {
                    scope.launch { store.refreshAgentPresets() }
                    sheet = ChatSheet.Presets
                },
                onOpenSubagents = {
                    sheet = ChatSheet.Subagents
                    scope.launch { store.refreshSessions() }
                },
                onOpenJobs = { sheet = ChatSheet.Jobs },
                onOpenDetails = onOpenDetails,
                onOpenFiles = onOpenFiles,
                onOpenChanges = onOpenChanges,
                onOpenTerminal = onOpenTerminal,
                terminalAvailable = terminalAvailable,
                onTabChange = onTabChange,
            )

            connectionError?.let { ConnectionBanner(it, onRetry = onReconnect) }
            if (connectionPhase == ConnectionPhase.RECONNECTING || visibleConversation?.gap == true) {
                ConnectionBanner(
                    stringResource(R.string.common_reconnecting_attempt, reconnectAttempt.coerceAtLeast(1)),
                    onRetry = onReconnect,
                )
            }

            val conversationNodes = visibleConversation?.nodes ?: emptyList()
            // One index per node list instead of one scan per visible tool card per composition:
            // an answer streams at the rebuild cadence, so the scan used to run on every frame.
            val toolResults = remember(conversationNodes) { toolResultsByCallId(conversationNodes) }
            val nodeContext = ChatNodeContext(
                nodes = conversationNodes,
                hasMore = visibleConversation?.hasMore == true,
                lastNodeSeq = conversationNodes.lastOrNull()?.seq,
                oldestEventSeq = visibleConversation?.oldestEventSeq,
                sessionId = currentSessionId,
                disclosures = disclosureScope,
                store = store,
                onOpenFile = onOpenFile,
                onOpenFileAtLine = onOpenFileAtLine,
                onOpenChangedFile = onOpenChangedFile,
                onOpenChangedDiff = onOpenChangedDiff,
                running = visibleConversation?.running == true,
                cwd = workingDirectory,
                presentation = transcriptPresentation,
                toolResultsByCallId = toolResults,
                connectionPhase = connectionPhase,
                onOpenSubagent = onOpenSubagent,
                onBranchFrom = { seq ->
                    scope.launch {
                        currentSessionId?.let {
                            store.forkSession(it, seq)
                            toast.second(context.getString(R.string.chat_fork_created))
                        }
                    }
                },
                onFeedback = { _, positive ->
                    scope.launch { report(store.runCommand(if (positive) "/feedback +1" else "/feedback -1")) }
                },
                onActionFeedback = { message -> toast.second(message) },
            )

            val approval = pendingApproval?.takeIf { it.sessionId == currentSessionId }
            val questions = pendingQuestions?.takeIf { it.sessionId == currentSessionId }
            val decisionPending = approval != null || questions != null

            AnimatedContent(
                targetState = visibleTab,
                transitionSpec = {
                    val forward = targetState.ordinal > initialState.ordinal
                    (
                        slideInHorizontally { width -> if (forward) width / 6 else -width / 6 } +
                            fadeIn(DsAnimations.fade)
                        )
                        .togetherWith(fadeOut(DsAnimations.fade)) using SizeTransform(clip = false)
                },
                modifier = Modifier.weight(1f),
                label = "chatTab",
            ) { current ->
                when (current) {
                    ChatTab.Chat -> ChatTranscript(
                        conversation = visibleConversation,
                        loading = visibleConversation == null && currentSessionId != null,
                        loadingOlder = loadingOlder,
                        loadOlderFailed = loadOlderFailed,
                        context = nodeContext,
                        presentation = transcriptPresentation,
                        listState = chatListState,
                        readingPositions = readingPositions,
                        onLoadOlder = { sessionId -> store.loadOlder(sessionId) },
                        onRestoreOlder = { sessionId -> store.loadOlderForReadingPosition(sessionId) },
                        // The Web only offers quoting in a writable conversation. Here that is the
                        // same condition the composer uses, minus the pending-decision takeover.
                        onQuoteText = if (currentSessionId != null && !subagentReadOnly && !decisionPending) {
                            { selected -> quoteToDraft(selected) }
                        } else {
                            null
                        },
                    )
                    ChatTab.Trajectory -> TrajectoryTab(
                        conversation = visibleConversation,
                        stats = sessionStats,
                        usage = tokenUsage,
                        cwd = workingDirectory,
                        listState = trajectoryListState,
                        disclosureScope = disclosureScope,
                    )
                    ChatTab.Timeline -> TimelineTab(
                        view = timelineView,
                        listState = timelineListState,
                        settings = timelineDisplaySettings,
                    )
                }
            }

            // Pending decisions take over the input area. Keeping the composer and its docks below
            // them measures those siblings first and clips the decision actions on small screens.
            if (!decisionPending) visibleConversation?.let { conv ->
                val todoProjection = conv.projections["todos"]
                val goalProjection = conv.projections["goal"]
                val todos = remember(todoProjection) { parseTodos(todoProjection) }
                val goal = remember(goalProjection) { parseGoal(goalProjection) }
                val timelineTree = remember(timelineView) {
                    timelineView?.let { view -> view.trees.firstOrNull { it.id == view.activeTreeId } }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    timelineTree?.let { tree ->
                        TimelineDock(
                            tree = tree,
                            showingTimeline = visibleTab == ChatTab.Timeline,
                            onToggle = {
                                onTabChange(if (visibleTab == ChatTab.Timeline) ChatTab.Chat else ChatTab.Timeline)
                            },
                            settings = timelineDisplaySettings,
                        )
                    }
                    todos?.let { TodoDock(it, DisclosureKeys.dock("todo"), disclosureScope) }
                    goal?.let { GoalBar(it, store) }
                    QueueDock(
                        queue = conv.queue,
                        store = store,
                        running = conv.running,
                        queueSubmissionPending = conv.queueSubmissionPending,
                        disclosureScope = disclosureScope,
                        onInsertQueued = { item ->
                            draft = item.messageText
                            currentSessionId?.let { sessionId -> draftStore.set(sessionId, item.messageText) }
                            toast.second(queueInsertedLabel)
                        },
                    )
                }
            }

            // Server-initiated requests take over the bottom of the screen: they block the turn,
            // so burying them behind a scroll would strand the session.
            if (approval != null) {
                ApprovalPanel(
                    toolName = approval.toolName,
                    reason = approval.reason,
                    onAllow = {
                        scope.launch { store.respondApproval(approval.sessionId, approval.approvalId, true) }
                    },
                    onReject = {
                        scope.launch { store.respondApproval(approval.sessionId, approval.approvalId, false) }
                    },
                )
            }
            if (questions != null) {
                questions.remainingMs?.let { remaining ->
                    Text(
                        stringResource(R.string.question_expires_in, (remaining + 999L) / 1_000L),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                var planBusy by remember(questions.rpcId) { mutableStateOf(false) }
                // A plan review rides the question channel but is a different decision, so it gets
                // the card built for it. The narrowing decides which — and hands back anything the
                // card could not answer in full, because the card answers one question and the host
                // refuses an answer batch shorter than the request it resolves.
                val review = remember(questions.rpcId) { planReviewOf(questions.items) }
                if (review != null) {
                    fun settle(block: suspend () -> QuestionOutcome) {
                        planBusy = true
                        scope.launch {
                            refusalOf(block())?.let {
                                planBusy = false
                                toast.second(it)
                            }
                        }
                    }
                    fun decide(option: AskUserQuestionOption) = settle {
                        store.answerQuestions(
                            questions.sessionId,
                            AskUserQuestionAnswer(
                                listOf(AskUserQuestionAnswerItem(review.id, listOf(option.label))),
                            ),
                            questions.callId,
                        )
                    }
                    PlanReviewPanel(
                        review = review,
                        busy = planBusy,
                        onApprove = { decide(review.approve) },
                        onDecline = { review.decline?.let { decide(it) } },
                        // Wanting to talk it over first is not one of the options the asker stated,
                        // so it ends the request rather than answering it with the refusal.
                        onDiscuss = {
                            planBusy = true
                            scope.launch {
                                val outcome = store.dismissQuestions(questions.sessionId, questions.callId)
                                if (shouldClearComposerDraftAfterQuestionDismiss(outcome)) {
                                    draft = ""
                                    draftStore.clear(questions.sessionId)
                                } else {
                                    planBusy = false
                                    refusalOf(outcome)?.let { toast.second(it) }
                                }
                            }
                        },
                    )
                } else {
                    QuestionsPanel(
                        requestKey = questions.rpcId,
                        questions = questions.items,
                        onSubmit = { answer ->
                            refusalOf(store.answerQuestions(questions.sessionId, answer, questions.callId))
                        },
                        onDismiss = { refusalOf(store.dismissQuestions(questions.sessionId, questions.callId)) },
                        quoteTarget = questionQuoteTarget,
                        remainingMs = questions.remainingMs,
                        deadlineHeld = questions.deadlineHeld,
                        onHoldDeadline = questions.timeoutId?.let {
                            { scope.launch { store.holdQuestionTimeout(questions.sessionId) } }
                        },
                    )
                }
            }

            if (!decisionPending && connectionPhase == ConnectionPhase.CONNECTED && !subagentReadOnly) {
                ModsBand(modsBand, modsBandBusy) { generation, actionId ->
                    modsBandBusy = true
                    scope.launch {
                        try {
                            store.pressModsBand(generation, actionId)?.let(toast.second)
                        } finally {
                            modsBandBusy = false
                        }
                    }
                }
            }

            if (!decisionPending && connectionPhase == ConnectionPhase.CONNECTED &&
                currentSessionId != null && !subagentReadOnly
            ) {
                ForgeWorktreeDock(
                    sessionId = currentSessionId!!,
                    showToast = toast.second,
                )
            }

            if (!decisionPending) Composer(
                draft = draft,
                onDraftChange = {
                    draft = it
                    persistComposerState(it, attachments.toList())
                },
                attachments = attachments,
                onRemoveAttachment = { index -> attachments.removeAt(index) },
                onRetryAttachment = { index ->
                    (attachments.getOrNull(index) as? PendingAttachment.File)?.let { startUpload(it) }
                },
                permissions = permissions,
                pendingPermission = pendingPermission,
                onPermissionPick = { value -> scope.launch { report(store.setPermissionPreset(value)) } },
                contextBreakdown = contextBreakdown,
                contextPressure = null,
                models = models,
                onOpenModels = { sheet = ChatSheet.Models },
                running = visibleConversation?.running == true,
                enabled = currentSessionId != null && !subagentReadOnly,
                onOpenSheet = { sheet = ChatSheet.Commands },
                commands = commands,
                skills = skills,
                permissionsCatalogPresent = permissions != null,
                modelsCatalogPresent = models != null,
                onNativeCommand = { name ->
                    when (name) {
                        "model" -> sheet = ChatSheet.Models
                        "permission" -> sheet = ChatSheet.Permission
                    }
                },
                onAddFiles = { launchFilePicker() },
                fileCandidates = fileCandidates,
                sessionCandidates = sessionCandidates,
                referenceSessionId = currentSessionId,
                onFileQueryChange = ::queryFileReferences,
                onSend = { text, submittedAttachments, sendMode ->
                    send(text, submittedAttachments, sendMode ?: mode)
                },
                onStop = { scope.launch { store.cancelTurn() } },
                execHostNotice = execHostNotice,
            )

            if (subagentReadOnly && !decisionPending) {
                Text(
                    stringResource(R.string.subagents_readonly),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!decisionPending) StatsFooter(stats = sessionStats, usage = tokenUsage, disclosureScope = disclosureScope)
        }
        AppToastHost(toast, modifier = Modifier.fillMaxWidth())
    }

    when (sheet) {
        ChatSheet.Commands -> CommandSheet(
            commands = commands,
            commandsAvailable = commandsAvailable,
            skills = skills,
            modelsAvailable = models != null,
            permissionsAvailable = permissions != null,
            mode = mode,
            running = visibleConversation?.running == true,
            canAttach = currentSessionId != null,
            plan = visiblePlan,
            canChangePlan = currentSessionId != null && !subagentReadOnly && connectionPhase == ConnectionPhase.CONNECTED,
            onTogglePlan = { active ->
                scope.launch { report(store.runCommand(if (active) "/plan" else "/plan off")) }
            },
            onModeChange = { mode = it },
            execHost = execHostOptionModel,
            onExecHostPick = { handle ->
                currentSessionId?.let { sessionId ->
                    execHostNotice = null
                    if (handle == null) {
                        // The rc.4 option has no per-Session selection to clear; only an older
                        // Host offers returning the Session to the local machine.
                        if (!execHostRemoteWorkspace) {
                            scope.launch {
                                store.clearExecHostSelection(sessionId)?.let { failure ->
                                    execHostNotice = execHostFailureText(context, failure, null)
                                }
                            }
                        }
                    } else {
                        execHostForSession?.hosts?.firstOrNull { it.handle == handle }?.let { host ->
                            store.startExecHostConnect(host.handle, host.displayName)
                        }
                    }
                }
            },
            onAttach = { imagePicker.launch("image/*") },
            onAttachFile = { launchFilePicker() },
            // The sheet only auto-runs commands that take no input at all, and a command that
            // takes no input takes no attachments either — so a pending attachment refuses here
            // for the same reason it refuses at the composer, rather than being silently dropped.
            onRunCommand = { line ->
                when (line) {
                    "/model" -> sheet = ChatSheet.Models
                    "/permission" -> sheet = ChatSheet.Permission
                    else -> {
                        val name = line.removePrefix("/").substringBefore(' ')
                        if (attachments.isEmpty()) {
                            scope.launch { report(store.runCommand(line)) }
                        } else {
                            toast.second(context.getString(R.string.err_command_no_images, name))
                        }
                    }
                }
            },
            onPrefillDraft = { prefix -> draft = prefix },
            onDismiss = { sheet = null },
        )
        ChatSheet.Models -> ModelsSheet(models = models, store = store, onDismiss = { sheet = null })
        ChatSheet.Permission -> permissions?.let { selection ->
            PermissionMenu(
                select = selection,
                current = selection.currentValue,
                onDismiss = { sheet = null },
                onPick = { value ->
                    sheet = null
                    if (requiresPermissionConfirmation(value)) {
                        permissionConfirmation = value
                    } else {
                        scope.launch { report(store.setPermissionPreset(value)) }
                    }
                },
            )
        }
        ChatSheet.Presets -> PresetsSheet(
            presets = if (transcriptPresentation.codeWorkViewEnabled) agentPresets else agentPresets?.let { catalog ->
                catalog.copy(presets = catalog.presets.filterNot { it.isShippedPreset() && it.id in setOf("ptc", "minimal") })
            },
            currentPreset = currentSession?.agentPreset,
            selectable = agentPresetSelectable(conversation?.projections.orEmpty(), currentSession?.blank ?: false),
            store = store,
            onDismiss = { sheet = null },
        )
        ChatSheet.Subagents -> SubagentsSheet(
            entries = subagents,
            sessions = sessions,
            onOpenSubagent = { childId ->
                onOpenSubagent(childId)
                sheet = null
            },
            onDismiss = { sheet = null },
        )
        ChatSheet.Jobs -> currentSessionId?.let { sessionId ->
            JobsSheet(
                sessionId = sessionId,
                jobs = jobs,
                outputById = jobOutputById,
                onObserve = store::setJobOutputFollowed,
                onQuoteText = quoteFromPanel,
                onDismiss = { sheet = null },
            )
        }
        null -> Unit
    }
    permissionConfirmation?.let { value ->
        PermissionRiskConfirmDialog(
            preset = value,
            onDismiss = { permissionConfirmation = null },
            onConfirm = {
                permissionConfirmation = null
                scope.launch { report(store.setPermissionPreset(value)) }
            },
        )
    }
    execHostConnectionForSession?.let { connection ->
        ExecHostConnectDialog(
            progress = connection,
            onCancel = { store.cancelExecHostConnect() },
            onRetry = { store.startExecHostConnect(connection.handle, connection.displayName) },
        )
    }
    execHostBrowsing?.let { host ->
        val sessionId = currentSessionId
        if (sessionId != null) {
            ExecHostDirectoryBrowser(
                host = host,
                listDirectories = { path -> store.listExecHostDirectories(host.handle, path) },
                onOpen = { path ->
                    execHostBrowsing = null
                    if (execHostRemoteWorkspace) {
                        scope.launch {
                            val workspace = store.createRemoteWorkspace(host.handle, path) ?: return@launch
                            // The new workspace owns its own new-session draft scope. Carry what
                            // the user already typed there so switching does not drop it.
                            store.connectedHostId?.let { hostId ->
                                newSessionDraftStore.set(
                                    NewSessionDraftScope(hostId = hostId, workspaceId = workspace.workspaceId),
                                    NewSessionDraft(text = draft, attachments = attachments.toList(), sessionId = null),
                                )
                            }
                            store.createSession(workspaceId = workspace.workspaceId)
                        }
                    } else {
                        scope.launch {
                            store.selectExecHost(sessionId, host.handle, path)?.let { failure ->
                                execHostNotice = execHostFailureText(context, failure, host.displayName)
                            }
                        }
                    }
                },
                onDismiss = { execHostBrowsing = null },
            )
        }
    }
    }
}

/** Merge frozen composer references into whatever draft the Session already holds. */
internal fun mergePendingComposerText(base: String, pending: String): String = when {
    pending.isBlank() -> base
    base.isBlank() -> pending
    else -> base.trimEnd() + "\n\n" + pending
}

/** Which sheet, if any, is open over the chat surface. */
private enum class ChatSheet { Commands, Models, Permission, Presets, Subagents, Jobs }

/**
 * A picked document's display name and size, as its provider reports them.
 *
 * The name falls back to the last path segment when the provider offers none, and the size to
 * `-1` — the upload route accepts a chunked body, so an unknown length costs only the progress
 * ring. A null name means the provider answered nothing at all, which is a read failure.
 */
private fun describeDocument(resolver: android.content.ContentResolver, uri: android.net.Uri): Pair<String?, Long> {
    var name: String? = null
    var size = -1L
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (!cursor.moveToFirst()) return@use
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
    }
    return (name ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }) to size
}


/**
 * What a bounds pass over the picked bytes tells us: the image's intrinsic size, the media type
 * its bytes actually are, and a thumbnail for the composer strip.
 *
 * A [width] of zero means the bytes did not parse as an image at all.
 */
private data class DecodedPick(
    val width: Int,
    val height: Int,
    val detectedMediaType: String?,
    val preview: ImageBitmap?,
)

/**
 * Measure and thumbnail a picked image in one pass.
 *
 * The bounds pass was always here for the thumbnail's sample size; it also answers the two
 * questions the host's admission asks — how large is this, and is it really the type its provider
 * claims — so the picker can refuse an image before spending a round trip on it rather than after.
 */
private fun decodePick(bytes: ByteArray): DecodedPick {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
    val width = bounds.outWidth.coerceAtLeast(0)
    val height = bounds.outHeight.coerceAtLeast(0)
    val preview = if (width <= 0) {
        null
    } else {
        runCatching {
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSizeFor(width, PREVIEW_WIDTH_PX)
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        }.getOrNull()
    }
    return DecodedPick(width, height, bounds.outMimeType, preview)
}

/** The composer thumbnail is 56dp; decoding much past that is wasted memory. */
private const val PREVIEW_WIDTH_PX = 224
