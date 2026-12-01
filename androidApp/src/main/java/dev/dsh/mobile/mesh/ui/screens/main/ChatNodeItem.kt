package dev.dsh.mobile.mesh.ui.screens.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.session.AssistantMessageNode
import dev.dsh.mobile.mesh.core.session.ChatNode
import dev.dsh.mobile.mesh.core.session.ChangesNode
import dev.dsh.mobile.mesh.core.session.CommandNode
import dev.dsh.mobile.mesh.core.session.CompactionNode
import dev.dsh.mobile.mesh.core.session.ContextMessageNode
import dev.dsh.mobile.mesh.core.session.GoalNode
import dev.dsh.mobile.mesh.core.session.OtherNode
import dev.dsh.mobile.mesh.core.session.PlanModeNode
import dev.dsh.mobile.mesh.core.session.ProducedFilesNode
import dev.dsh.mobile.mesh.core.session.QuestionReplyNode
import dev.dsh.mobile.mesh.core.session.PresentedFilesNode
import dev.dsh.mobile.mesh.core.session.RetryNode
import dev.dsh.mobile.mesh.core.session.TurnEndNode
import dev.dsh.mobile.mesh.core.session.SubagentNode
import dev.dsh.mobile.mesh.core.session.TitleNode
import dev.dsh.mobile.mesh.core.session.TodoNode
import dev.dsh.mobile.mesh.core.session.ToolCallNode
import dev.dsh.mobile.mesh.core.session.ToolResultNode
import dev.dsh.mobile.mesh.core.session.TurnErrorNode
import dev.dsh.mobile.mesh.core.session.TurnStartNode
import dev.dsh.mobile.mesh.core.session.UserMessageNode
import dev.dsh.mobile.mesh.core.session.WorkflowNode
import dev.dsh.mobile.mesh.ui.components.AttachmentImage
import dev.dsh.mobile.mesh.ui.components.DisclosureRow
import dev.dsh.mobile.mesh.ui.components.DisclosureState
import dev.dsh.mobile.mesh.ui.components.StatusBadge
import dev.dsh.mobile.mesh.ui.theme.statusColors
import dev.dsh.mobile.mesh.ui.components.FeatherIcons
import dev.dsh.mobile.mesh.ui.components.hasThinkingContent
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.ui.components.MarkdownText
import dev.dsh.mobile.mesh.ui.components.startedStates
import dev.dsh.mobile.mesh.ui.components.tickWhileVisible
import dev.dsh.mobile.mesh.ui.components.StateDot
import dev.dsh.mobile.mesh.ui.components.StateDotState
import dev.dsh.mobile.mesh.ui.components.ThinkingRow
import dev.dsh.mobile.mesh.ui.components.ToolCard
import dev.dsh.mobile.mesh.ui.components.UserBubble
import dev.dsh.mobile.mesh.ui.rememberWorkspaceFilesStore
import dev.dsh.mobile.mesh.ui.theme.DsAnimations
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Workspace links use the same preview callback as read/write tool rows. */
/** Compiled once: link parsing runs for every Markdown link the reader opens. */
private val URL_SCHEME_TARGET = Regex("^[A-Za-z][A-Za-z0-9+.-]*:.*")
private val WINDOWS_TARGET = Regex("^[A-Za-z]:[\\\\/].*")
private val FILE_LINE_FRAGMENT = Regex("L([1-9][0-9]*)(?:-L([1-9][0-9]*))?")
/** No fragment: the Web preview reads `path:line[:column]` or `path:line-endLine`. */
private val FILE_LINE_SUFFIX = Regex(":([0-9]+)(?::[0-9]+|-([0-9]+))?$")

internal fun markdownWorkspaceLinkPath(target: String): String? {
    val link = target.trim().trim('<', '>')
    if (link.isBlank() || link.startsWith('#') || link.startsWith("//")) return null
    if (link.startsWith("file:", ignoreCase = true)) {
        return runCatching { java.net.URI(link).takeIf { it.host.isNullOrBlank() }?.path }.getOrNull()?.takeIf { it.isNotBlank() }
    }
    // A Windows drive is a path; any other scheme belongs to the platform URI handler.
    if (link.matches(URL_SCHEME_TARGET) && !link.matches(WINDOWS_TARGET)) return null
    // A fragment carries its own line reference; the Web preview also reads a trailing
    // `:line` from links without one, so the path it opens must lose that suffix.
    val beforeFragment = link.substringBefore('#')
    val rawPath = beforeFragment.substringBefore('?').let { path ->
        if ('#' in link) path else path.replace(FILE_LINE_SUFFIX, "")
    }
    val path = runCatching {
        java.net.URLDecoder.decode(rawPath.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8)
    }.getOrNull()
    return path?.takeIf {
        it.isNotBlank() && it != "." && !it.startsWith("//") && !it.startsWith("\\\\") &&
            it.none { char -> char.isISOControl() } &&
            (!it.matches(URL_SCHEME_TARGET) || it.matches(WINDOWS_TARGET))
    }
}

private fun markdownLinkHasExternalScheme(target: String): Boolean =
    target.trim().startsWith("//") ||
        (target.trim().matches(URL_SCHEME_TARGET) &&
            !target.trim().matches(WINDOWS_TARGET))

internal data class FileLineTarget(val path: String, val line: Int?)

/** Match the Web preview's 1-based line navigation: `#Lstart[-Lend]`, or `path:line` without a fragment. */
internal fun markdownFileLineTarget(target: String): FileLineTarget? {
    val path = markdownWorkspaceLinkPath(target) ?: return null
    if ('#' !in target) {
        val link = target.trim().trim('<', '>')
        if (link.startsWith("file:", ignoreCase = true)) return null
        val match = FILE_LINE_SUFFIX.find(link.substringBefore('?')) ?: return null
        val line = match.groupValues[1].toIntOrNull()
        val end = match.groupValues[2].takeIf(String::isNotEmpty)?.toIntOrNull() ?: line
        val valid = line != null && line >= 1 && end != null && end >= line
        return FileLineTarget(path, line.takeIf { valid })
    }
    val fragment = target.substringAfter('#', missingDelimiterValue = "")
    val match = FILE_LINE_FRAGMENT.matchEntire(fragment) ?: return null
    val line = match.groupValues[1].toIntOrNull() ?: return null
    val end = match.groupValues[2].takeIf(String::isNotEmpty)?.toIntOrNull() ?: line
    if (end < line) return null
    return FileLineTarget(path, line)
}

internal fun openMarkdownLink(context: ChatNodeContext, target: String, onOpenUri: (String) -> Unit) {
    val path = markdownWorkspaceLinkPath(target)
    if (path != null) {
        if (target.substringAfter('#', "").startsWith('L') && markdownFileLineTarget(target) == null) return
        val line = markdownFileLineTarget(target)?.line
        if (line != null && context.onOpenFileAtLine != null) context.onOpenFileAtLine.invoke(path, basename(path), line)
        else context.onOpenFile?.invoke(path, basename(path))
    } else if (!target.trim().startsWith('#') && markdownLinkHasExternalScheme(target)) {
        onOpenUri(target)
    }
}

/** Everything one transcript row needs that is not on the node itself. */
internal fun openWorkspacePath(context: ChatNodeContext, path: String, title: String, onOpen: ((String, String) -> Unit)?) {
    val target = safePreviewPath(path, context.cwd) ?: return
    onOpen?.invoke(target, title)
}

internal data class ChatNodeContext(
    val nodes: List<ChatNode>,
    val sessionId: String? = null,
    val disclosures: DisclosureScope,
    val store: dev.dsh.mobile.mesh.data.SessionStore? = null,
    val running: Boolean,
    val cwd: String?,
    val presentation: dev.dsh.mobile.mesh.data.TranscriptPresentation = dev.dsh.mobile.mesh.data.TranscriptPresentation(),
    /** Host account home, used only to abbreviate a leftover home-rooted path as `~`. */
    val home: String? = null,
    val onOpenFile: ((String, String) -> Unit)? = null,
    val onOpenFileAtLine: ((String, String, Int) -> Unit)? = null,
    /** Preview only an absolute address supplied by a Host change record, not Markdown links. */
    val onOpenChangedFile: ((String, String) -> Unit)? = null,
    val onOpenChangedDiff: ((Long, Int, String, String, Int, Int) -> Unit)? = null,
    val onOpenSubagent: (String) -> Unit,
    val onBranchFrom: (Long) -> Unit,
    val onFeedback: (Long, Boolean) -> Unit,
    val onActionFeedback: (String) -> Unit = {},
    val hasMore: Boolean = false,
    /** Last node seq in the window; the streaming flag of the final assistant row reads it. */
    val lastNodeSeq: Long? = null,
    /** Oldest node seq in the window; a prepend changes it and re-keys rows that scan the list. */
    val oldestEventSeq: Long? = null,
    /**
     * Tool results keyed by call id, or null when the caller did not build the index.
     *
     * A tool card needs its result, and scanning [nodes] for it ran once per visible card per
     * composition — the transcript re-composes at the streaming cadence, so that scan was paid
     * every frame of a long answer. The transcript builds this index once per node list; previews
     * and tests that construct a context directly keep the scan through null.
     */
    val toolResultsByCallId: Map<String, ToolResultNode>? = null,
    /**
     * The connection phase the transcript is rendered under.
     *
     * Every assistant message used to subscribe to `ConnectionManager.state` just to key its
     * image resolver. The page already collects the phase, so one value is passed down instead
     * of one subscription per visible message.
     */
    val connectionPhase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
) {
    /**
     * One disclosure row's open/closed flag.
     *
     * Held by the session rather than by this composition, because the composition does not
     * survive a trip to the full diff, a file preview, the terminal or the workspace browser.
     */
    @Composable
    fun disclosure(key: String): DisclosureBinding = rememberDisclosure(disclosures, key)

    /**
     * Equality for composition skipping, deliberately not structural equality over [nodes].
     *
     * The node list is a fresh instance after every streaming fold, and comparing it element by
     * element made every visible row fail the skip check on each rebuild — the whole viewport
     * re-composed at the streaming cadence. Rows are keyed and updated by their own `node`, so the
     * list itself is excluded; the window boundaries ([lastNodeSeq], [oldestEventSeq]) and the small
     * tool-result index (which decides a card's result) are compared instead. Callbacks are excluded
     * for the same reason: the page recreates them every composition, and what they capture is
     * already represented by [sessionId] and [store].
     */
    override fun equals(other: Any?): Boolean = this === other || (
        other is ChatNodeContext &&
            sessionId == other.sessionId &&
            disclosures == other.disclosures &&
            store === other.store &&
            running == other.running &&
            cwd == other.cwd &&
            home == other.home &&
            presentation == other.presentation &&
            hasMore == other.hasMore &&
            lastNodeSeq == other.lastNodeSeq &&
            oldestEventSeq == other.oldestEventSeq &&
            connectionPhase == other.connectionPhase &&
            toolResultsByCallId == other.toolResultsByCallId
        )

    override fun hashCode(): Int {
        var result = sessionId?.hashCode() ?: 0
        result = 31 * result + disclosures.hashCode()
        result = 31 * result + (store?.hashCode() ?: 0)
        result = 31 * result + running.hashCode()
        result = 31 * result + (cwd?.hashCode() ?: 0)
        result = 31 * result + (home?.hashCode() ?: 0)
        result = 31 * result + presentation.hashCode()
        result = 31 * result + hasMore.hashCode()
        result = 31 * result + (lastNodeSeq?.hashCode() ?: 0)
        result = 31 * result + (oldestEventSeq?.hashCode() ?: 0)
        result = 31 * result + connectionPhase.hashCode()
        result = 31 * result + (toolResultsByCallId?.hashCode() ?: 0)
        return result
    }
}

/**
 * Tool results keyed by call id, the first occurrence winning — a call has exactly one result.
 *
 * Built once per node list: [ChatNodeContext.toolResultsByCallId] hands this to every tool card so
 * none of them scans the transcript again on composition.
 */
internal fun toolResultsByCallId(nodes: List<ChatNode>): Map<String, ToolResultNode> =
    nodes.filterIsInstance<ToolResultNode>().distinctBy { it.callId }.associateBy { it.callId }

/**
 * One node of the conversation. The `when` is exhaustive over [ChatNode] on purpose: a harness that
 * grows a new event type still renders, because the fold produces an `OtherNode` rather than
 * dropping it, and this shows it rather than a gap in the transcript.
 */
@Composable
internal fun ChatNodeItem(node: ChatNode, context: ChatNodeContext) {
    val uriHandler = LocalUriHandler.current
    val onOpenLink: (String) -> Unit = { target -> openMarkdownLink(context, target, uriHandler::openUri) }
    when (node) {
        // Turn boundaries are structure, not content — the transcript shows the work, not the frame.
        is TurnStartNode -> Unit

        is UserMessageNode -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            node.blocks.filter { it.kind == "image" }.forEach { block ->
                parseImageRef(block)?.let { ref ->
                    AttachmentImage(
                        attachment = ref,
                        contentDescription = ref.name,
                    )
                }
            }
            // A file is a chip, not a preview: the host stores it verbatim and the model reads it
            // through its file tools, so there is nothing to render but what it is called.
            node.blocks.filter { it.kind == "file" }.forEach { block ->
                parseFileRef(block)?.let { ref ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        FileChip(
                            name = ref.name,
                            bytes = ref.bytes,
                            modifier = Modifier.clickable(enabled = context.onOpenFile != null && parseWorkspaceFilePath(block)?.isNotBlank() == true) {
                                val path = parseWorkspaceFilePath(block)?.takeIf { it.isNotBlank() }
                                if (path != null) context.onOpenFile?.invoke(path, ref.name)
                            },
                        )
                    }
                }
            }
            val text = node.displayText()
            if (text.isNotBlank()) MarkdownUserBubble(text, onOpenLink)
        }

        is QuestionReplyNode -> QuestionReplyBubble(node, onOpenLink)

        is ContextMessageNode -> ContextInjectionRow(node, context, onOpenLink)

        is AssistantMessageNode -> AssistantMessage(node, context)

        is ToolCallNode -> ToolCallRow(node, context)

        // Rendered inside the matching ToolCallNode's card; not a standalone row.
        is ToolResultNode -> Unit

        is TurnEndNode -> when (node.reasonKind) {
            "completed" -> Unit
            "aborted", "interrupted" -> StatusBadge(
                stringResource(R.string.chat_stopped),
                containerColor = statusColors.warningContainer,
                contentColor = statusColors.warningText,
            )
            "error" -> Row(verticalAlignment = Alignment.CenterVertically) {
                StateDot(StateDotState.Error, size = 8.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.chat_error_turn) + node.reasonDetail?.let { " · $it" }.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            "max-tokens" -> StatusBadge(
                stringResource(R.string.chat_max_tokens),
                containerColor = statusColors.warningContainer,
                contentColor = statusColors.warningText,
            )
            else -> Unit
        }

        is TodoNode -> parseTodos(node.todos)?.let { TodoDock(it, DisclosureKeys.transcriptTodo(node.seq), context.disclosures) }

        is GoalNode -> parseGoal(node.data)?.let { GoalSummary(it) }

        is ProducedFilesNode -> ProducedFilesRow(node.paths, context)

        is PresentedFilesNode -> PresentedFilesRow(node, context)

        is ChangesNode -> ChangesRow(node, context)

        is PlanModeNode -> StatusBadge(
            stringResource(if (node.active) R.string.plan_mode_on else R.string.plan_mode_off),
            containerColor = statusColors.warningContainer,
            contentColor = statusColors.warningText,
        )

        is CompactionNode -> CompactionRow(node, context, onOpenLink)

        is RetryNode -> RetryRow(node, context)

        is TurnErrorNode -> Row(verticalAlignment = Alignment.CenterVertically) {
            StateDot(StateDotState.Error, size = 8.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.chat_error_turn) + " · " + node.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            node.code?.let { Text(" · $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }

        is CommandNode -> CommandRow(node, context)

        is WorkflowNode -> WorkflowRow(node, context)

        is TitleNode -> Text(node.title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        is SubagentNode -> Text(
            stringResource(R.string.subagents_title),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Unknown event types stay visible — that is the compatibility contract — but the
        // structural ones are not "unknown", they are bookkeeping, and printing `step/start` /
        // `step/end` between every tool call buried the actual work in noise.
        // `plugin:` records are client-plugin bookkeeping (for example the forge worktree
        // request). The panel that owns them already shows their effect; the transcript must not
        // print the record type between turns.
        is OtherNode -> if (node.type !in STRUCTURAL_EVENT_TYPES && !node.type.startsWith("plugin:")) {
            Text(node.type, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun retryDelayMs(node: RetryNode): Long? =
    (node.data as? kotlinx.serialization.json.JsonObject)
        ?.get("delayMs")
        ?.jsonPrimitive
        ?.longOrNull

internal fun retryDelaySeconds(delayMs: Long): Long = (delayMs + 999L).coerceAtLeast(0L) / 1_000L

@Composable
private fun RetryRow(node: RetryNode, context: ChatNodeContext) {
    val expanded = context.disclosure(DisclosureKeys.retry(node.seq))
    val delayMs = retryDelayMs(node)
    val title = if (delayMs != null) {
        stringResource(R.string.chat_model_request_retried_with_delay, node.attempts, node.maxAttempts, retryDelaySeconds(delayMs))
    } else {
        stringResource(R.string.chat_model_request_retried, node.attempts, node.maxAttempts)
    }
    DisclosureRow(
        title = title,
        icon = FeatherIcons.AlertTriangle,
        expanded = expanded.expanded,
        onToggle = expanded.onToggle,
        state = DisclosureState.Idle,
    ) {
        val details = node.failures.ifEmpty { listOf(node.data.toString()) }
        Column(
            Modifier.fillMaxWidth().padding(start = 26.dp, top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            details.forEachIndexed { index, failure ->
                Text(
                    if (details.size > 1) "${index + 1}. $failure" else failure,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** A Markdown-rendered user message bubble. */
@Composable
private fun MarkdownUserBubble(text: String, onOpenLink: (String) -> Unit) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = minOf(525.dp, maxWidth * 0.82f))
                .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.large)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            MarkdownText(text, onOpenLink = onOpenLink)
        }
    }
}

@Composable
private fun QuestionReplyBubble(node: QuestionReplyNode, onOpenLink: (String) -> Unit) {
    val skipped = stringResource(R.string.questions_skip)
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = minOf(525.dp, maxWidth * 0.82f))
                .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.large)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (node.questions.isEmpty()) {
                MarkdownText(node.text, onOpenLink = onOpenLink)
            } else node.questions.forEach { question ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    question.header?.takeIf { it.isNotBlank() && it != question.question }?.let { header ->
                        Text(header, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MarkdownText(question.question, onOpenLink = onOpenLink)
                    val answer = node.answers.firstOrNull { it.id == question.id }
                    val values = answer?.selected.orEmpty() + listOfNotNull(answer?.custom?.trim()?.takeIf { it.isNotEmpty() })
                    MarkdownText(values.joinToString(", ").ifEmpty { skipped }, onOpenLink = onOpenLink)
                }
            }
        }
    }
}

@Composable
private fun ContextInjectionRow(node: ContextMessageNode, context: ChatNodeContext, onOpenLink: (String) -> Unit) {
    val text = node.displayText()
    val expanded = context.disclosure(DisclosureKeys.contextInjection(node.seq))
    DisclosureRow(
        title = stringResource(R.string.chat_context_injection),
        summary = node.sourceKind,
        icon = FeatherIcons.Info,
        expanded = expanded.expanded,
        onToggle = expanded.onToggle,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
                .padding(10.dp),
        ) {
            MarkdownText(text, onOpenLink = onOpenLink)
        }
    }
}

/** Event types that carry no user-facing content; they frame the transcript rather than fill it. */
internal val STRUCTURAL_EVENT_TYPES = setOf(
    "step/start",
    "step/end",
    "request/header",
    "request/context",
    "session/end-seed",
    "session/title-llm-request",
    "agent/inbox/spliced",
    // Job lifecycle is already available in the server-owned Jobs panel. Rendering every
    // registration and settlement again in chat floods long-running sessions.
    "job/registered",
    "job/settled",
    "assistant/chunk",
    // A model attempt that settled without a message (harness 0.1.3): replay data, not content.
    "assistant/attempt",
)

/**
 * One stored file in a message: its display name and exact size, nothing more.
 *
 * There is no preview and no download — the harness keeps the bytes for the agent's file tools,
 * and the reference the log carries is a content digest rather than a path or a URL. The chip
 * says what was sent, which is all a transcript needs.
 */
@Composable
internal fun FileChip(name: String, bytes: Long, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            Icons.Outlined.Description,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Column {
            Text(
                name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(fileSizeText(bytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------------------
// Assistant messages
// ---------------------------------------------------------------------------

@Composable
private fun WaitingForModel(context: ChatNodeContext) {
    var elapsedSeconds by remember { mutableStateOf(0L) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(context.running, lifecycle) {
        if (!context.running) return@LaunchedEffect
        val started = System.currentTimeMillis()
        tickWhileVisible(lifecycle.startedStates()) {
            elapsedSeconds = ((System.currentTimeMillis() - started) / 1000L).coerceAtLeast(0L)
        }
    }
    ThinkingRow(
        summary = stringResource(R.string.chat_deep_diving),
        elapsedLabel = stringResource(R.string.chat_waiting_seconds, elapsedSeconds),
        expanded = false,
        onToggle = null,
        streaming = true,
    )
}

@Composable
private fun AssistantMessage(node: AssistantMessageNode, context: ChatNodeContext) {
    val workspaceFiles = rememberWorkspaceFilesStore()
    val imageResolver: suspend (String) -> String? = remember(workspaceFiles, context.sessionId, context.cwd, context.connectionPhase) {
        // The Host resolves relative transcript images against this Session's file root; the
        // absolute form lets its `/api/file` route serve them the way the web client does.
        { source -> context.sessionId?.let { resolveMarkdownImage(source, null, workspaceFiles, it, workspaceRoot = context.cwd) } }
    }
    // Relative image paths mean different bytes in different workspaces; keep their caches apart.
    val imageCacheScope = remember(context.sessionId, context.cwd) { "${context.sessionId}:${context.cwd}" }
    val uriHandler = LocalUriHandler.current
    val onOpenLink: (String) -> Unit = { target -> openMarkdownLink(context, target, uriHandler::openUri) }
    val isLast = context.lastNodeSeq == node.seq
    // A message the harness marked as a cancelled turn's prefix arrives before that turn's end,
    // so `running` is still true for a frame. Without this the last thing the user sees after
    // tapping stop is the answer apparently still being written.
    val streaming = context.running && isLast && !node.interrupted
    val stableRowKey = transcriptNodeRowKey(node)
    var actionsVisible by remember(stableRowKey) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !streaming) { actionsVisible = !actionsVisible },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        node.blocks.forEachIndexed { index, block ->
            when (block.kind) {
                "text" -> MarkdownText(
                    block.text.orEmpty(),
                    imageResolver = imageResolver,
                    imageCacheScope = imageCacheScope,
                    streaming = streaming,
                    onOpenLink = onOpenLink,
                )
                // A streaming assistant message keeps re-rendering its blocks, so a reasoning block that has been
                // opened has to be able to stay open across those renders as well as across a trip
                // away from the transcript.
                "reasoning" -> if (hasThinkingContent(block.text)) {
                    val reasoning = context.disclosure(DisclosureKeys.reasoning(stableRowKey, index))
                    ThinkingRow(
                        summary = if (streaming || context.presentation.settledReasoningPreview)
                            block.text?.lineSequence()?.firstOrNull() ?: stringResource(R.string.chat_thinking)
                        else stringResource(R.string.chat_thinking),
                        expanded = reasoning.expanded,
                        onToggle = reasoning.onToggle,
                        streaming = streaming,
                    )
                    AnimatedVisibility(visible = reasoning.expanded) {
                        MarkdownText(block.text.orEmpty(), streaming = streaming, onOpenLink = onOpenLink)
                    }
                }
                // Tool calls arrive as their own nodes and render as cards; the inline block is a
                // duplicate reference, so it stays quiet here.
                "tool-call", "tool-result" -> Unit
                "image" -> parseImageRef(block)?.let { ref ->
                    AttachmentImage(
                        attachment = ref,
                        contentDescription = ref.name,
                    )
                }
                "file" -> parseFileRef(block)?.let { ref -> FileChip(
                            name = ref.name,
                            bytes = ref.bytes,
                            modifier = Modifier.clickable(enabled = context.onOpenFile != null && parseWorkspaceFilePath(block)?.isNotBlank() == true) {
                                val path = parseWorkspaceFilePath(block)?.takeIf { it.isNotBlank() }
                                if (path != null) context.onOpenFile?.invoke(path, ref.name)
                            },
                        ) }
                else -> block.text?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (node.interrupted) {
            StatusBadge(
                stringResource(R.string.chat_stopped),
                containerColor = statusColors.warningContainer,
                contentColor = statusColors.warningText,
            )
        }
        AnimatedVisibility(
            visible = actionsVisible && !streaming,
            enter = fadeIn(DsAnimations.fade),
            exit = fadeOut(DsAnimations.fade),
        ) {
            MessageActionsRow(node, context)
        }
    }
}

/**
 * Per-message actions, revealed on tap rather than always shown — a transcript with a row of icons
 * under every message reads as clutter, and these are all occasional.
 */
@Composable
private fun MessageActionsRow(node: AssistantMessageNode, context: ChatNodeContext) {
    val copiedLabel = stringResource(R.string.common_copied)
    val forkLabel = stringResource(R.string.chat_fork_created)
    val feedbackLabel = stringResource(R.string.chat_feedback_sent)
    val clipboard = LocalClipboardManager.current
    Row(
        modifier = Modifier.padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionIcon(Icons.Filled.ContentCopy, stringResource(R.string.chat_copy_message)) {
            clipboard.setText(AnnotatedString(node.plainText))
            context.onActionFeedback(copiedLabel)
        }
        ActionIcon(Icons.AutoMirrored.Outlined.CallSplit, stringResource(R.string.chat_branch_message)) {
            context.onBranchFrom(node.seq)
            context.onActionFeedback(forkLabel)
        }
        ActionIcon(Icons.Filled.ThumbUp, stringResource(R.string.chat_feedback_up)) {
            context.onFeedback(node.seq, true)
            context.onActionFeedback(feedbackLabel)
        }
        ActionIcon(Icons.Filled.ThumbDown, stringResource(R.string.chat_feedback_down)) {
            context.onFeedback(node.seq, false)
            context.onActionFeedback(feedbackLabel)
        }
    }
}

@Composable
private fun ActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Icon(
        icon,
        contentDescription = label,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .size(28.dp)
            .clickable(onClick = onClick)
            .padding(6.dp),
    )
}

internal fun producedFileRows(paths: List<String>): List<String> = paths.filter { it.isNotBlank() }

internal fun producedFileLabel(path: String): String = basename(path).ifBlank { path }

@Composable
private fun ProducedFilesRow(paths: List<String>, context: ChatNodeContext) {
    val rows = producedFileRows(paths)
    if (rows.isEmpty()) return
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.chat_produced_files), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        rows.forEach { path ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable(enabled = context.onOpenFile != null && path.isNotBlank()) { openWorkspacePath(context, path, basename(path), context.onOpenFile) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    producedFileLabel(path),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PresentedFilesRow(node: PresentedFilesNode, context: ChatNodeContext) {
    val rows = node.files.filter { it.path.isNotEmpty() }
    if (rows.isEmpty()) return
    val expanded = context.disclosure(DisclosureKeys.presentedFiles(node.seq))
    val visible = if (expanded.expanded) rows else rows.take(4)
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.chat_delivered_files), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        visible.forEach { file ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable(enabled = context.onOpenFile != null) {
                        openWorkspacePath(context, file.path, producedFileLabel(file.path), context.onOpenFile)
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Text(producedFileLabel(file.path), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    file.description?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (rows.size > 4) {
            Text(
                stringResource(if (expanded.expanded) R.string.chat_delivered_files_collapse else R.string.chat_delivered_files_expand, rows.size),
                modifier = Modifier.clickable { expanded.toggle() }.padding(start = 10.dp, top = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Tool calls
// ---------------------------------------------------------------------------

@Composable
private fun ToolCallRow(node: ToolCallNode, context: ChatNodeContext) {
    val indexedResult = context.toolResultsByCallId
    val result = if (indexedResult != null) {
        indexedResult[node.callId]
    } else {
        context.nodes
            .filterIsInstance<ToolResultNode>()
            .firstOrNull { it.callId == node.callId }
    }

    if (node.name == "todo_write" && todoCallSummary(node.arguments) != null) {
        TodoWriteRow(node, result, context)
        return
    }

    // Both models are pure functions of the call and its result. The transcript re-composes this
    // card while the answer streams, so re-parsing the arguments JSON on every frame is waste.
    val card = remember(node, result, context.running, context.cwd, context.home) {
        buildToolCardView(
            call = node,
            result = result,
            running = result == null && context.running,
            cwd = context.cwd,
            home = context.home,
        )
    }
    // The row header is derived here rather than taken from the card: only this layer knows the
    // tool's name and the session's cwd, which is what turns an absolute path into `app\build.gradle.kts`.
    val row = remember(node.name, node.arguments, context.cwd) {
        toolRowModel(
            toolName = node.name,
            argumentsJson = node.arguments,
            cwd = context.cwd,
            viewTitle = null,
        )
    }
    val localizedToolTitle = stringResource(row.variant.titleResource())
    val expanded = context.disclosure(DisclosureKeys.toolCall(node.callId))
    val directFilePath = directFilePathForTool(row.variant, card)
    // The leading slot carries the outcome: a red dot for a failed call, the tool glyph otherwise.
    val state = toolDisclosureState(card, result, context.running)
    ToolCard(
        view = card,
        expanded = expanded.expanded,
        onToggle = {
            if (directFilePath != null && context.onOpenFile != null) {
                openWorkspacePath(context, directFilePath, basename(directFilePath), context.onOpenFile)
            } else {
                expanded.toggle()
            }
        },
        titleOverride = row.title ?: localizedToolTitle,
        summaryOverride = row.summary,
        iconOverride = row.variant.featherIcon(),
        state = state,
        onOpenFile = { path, title -> openWorkspacePath(context, path, title, context.onOpenFile) },
    )
    if (result?.isError == true) {
        // Tool failures are actionable only when the host's full message survives to the transcript.
        Text(
            toolResultText(result) ?: stringResource(R.string.common_error),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(start = 26.dp),
        )
    }
}

@Composable
private fun TodoWriteRow(node: ToolCallNode, result: ToolResultNode?, context: ChatNodeContext) {
    val summary = remember(node.arguments) { todoCallSummary(node.arguments) }
    val diff = remember(node, context.oldestEventSeq, context.lastNodeSeq, context.hasMore, result?.isError) {
        if (result?.isError == true) null else todoDiff(node, context.nodes, context.hasMore)
    }
    val header = summary?.let {
        buildString {
            append(stringResource(R.string.chat_todo_completed_total, it.completed, it.total))
            it.activeContent?.let { content -> append(" · "); append(content) }
            if (it.activeExtra > 0) { append(" · "); append(stringResource(R.string.chat_todo_more_active, it.activeExtra)) }
        }
    }
    val changeSummary = diff?.takeUnless { it.unavailable }?.let { change ->
        listOfNotNull(
            change.added.takeIf { it > 0 }?.let { stringResource(R.string.chat_todo_diff_added, it) },
            change.updated.takeIf { it > 0 }?.let { stringResource(R.string.chat_todo_diff_updated, it) },
            change.removed.takeIf { it > 0 }?.let { stringResource(R.string.chat_todo_diff_removed, it) },
        ).joinToString(" · ").ifEmpty { stringResource(R.string.chat_todo_diff_no_changes) }
    }
    val expanded = context.disclosure(DisclosureKeys.todo(node.callId))
    DisclosureRow(
        title = stringResource(R.string.chat_todo_title),
        summary = listOfNotNull(header, changeSummary).joinToString(" · ").ifBlank { node.name },
        icon = FeatherIcons.CheckSquare,
        expanded = expanded.expanded,
        onToggle = expanded.onToggle,
        state = when {
            result?.isError == true -> DisclosureState.Error
            result == null && context.running -> DisclosureState.Running
            else -> DisclosureState.Idle
        },
    ) {
        if (diff != null) {
            Text(
                stringResource(when {
                    diff.unavailable -> R.string.chat_todo_diff_unavailable
                    diff.initial -> R.string.chat_todo_diff_initial
                    else -> R.string.chat_todo_diff_compare
                }),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 28.dp, top = 4.dp),
            )
            diff.items.forEach { TodoDetailRow(it) }
            if (diff.unchanged.isNotEmpty()) {
                val unchanged = context.disclosure(DisclosureKeys.todoUnchanged(node.callId))
                Text(
                    stringResource(R.string.chat_todo_diff_unchanged, diff.unchanged.size),
                    modifier = Modifier.clickable(onClick = unchanged.onToggle).padding(start = 28.dp, top = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (unchanged.expanded) diff.unchanged.forEach { TodoDetailRow(it) }
            }
        } else {
            Text(node.arguments, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 28.dp, top = 4.dp))
        }
        if (result?.isError == true) Text(
            toolResultText(result) ?: stringResource(R.string.common_error),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 28.dp),
        )
    }
}

@Composable
private fun TodoDetailRow(item: TodoDetailItem) {
    val statusLabel = stringResource(when (item.status) {
        "completed" -> R.string.chat_todo_status_completed
        "in_progress" -> R.string.chat_todo_status_in_progress
        else -> R.string.chat_todo_status_pending
    })
    val changeLabel = item.change?.let { stringResource(when (it) {
        TodoChange.Added -> R.string.chat_todo_change_added
        TodoChange.Updated -> R.string.chat_todo_change_updated
        TodoChange.Moved -> R.string.chat_todo_change_moved
        TodoChange.Removed -> R.string.chat_todo_change_removed
    }) }
    Row(Modifier.fillMaxWidth().padding(start = 28.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        StateDot(todoStatusDot(item.status), size = 8.dp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(item.content, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(listOfNotNull(changeLabel, statusLabel,
                item.previousStatus?.let { previous ->
                    val label = stringResource(when (previous) {
                        "completed" -> R.string.chat_todo_status_completed
                        "in_progress" -> R.string.chat_todo_status_in_progress
                        else -> R.string.chat_todo_status_pending
                    })
                    stringResource(R.string.chat_todo_previous_status, label)
                }).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------------------
// Compaction / commands / workflow
// ---------------------------------------------------------------------------

internal fun directFilePathForTool(variant: ToolRowVariant, card: dev.dsh.mobile.mesh.ui.components.ToolCardView): String? = when (variant) {
    ToolRowVariant.Read, ToolRowVariant.Write -> when (card) {
        is dev.dsh.mobile.mesh.ui.components.ToolCardView.ReadCard -> card.path
        is dev.dsh.mobile.mesh.ui.components.ToolCardView.DiffCard -> card.diffs.firstOrNull()?.path
        else -> null
    }
    else -> null
}

@Composable
private fun CompactionRow(node: CompactionNode, context: ChatNodeContext, onOpenLink: (String) -> Unit) {
    val summaryText = remember(node.data) {
        runCatching {
            val data = node.data as? JsonObject
            val checkpoint = data?.get("checkpoint") as? JsonObject
            val blocks = (data?.get("summary") as? JsonArray)
                ?: (checkpoint?.get("content") as? JsonArray)
            blocks?.mapNotNull { (it as? JsonObject)?.get("text").asString() }
                ?.joinToString("\n")
                ?.takeIf { it.isNotBlank() }
                ?: data?.get("text").asString()
                ?: data?.get("summaryText").asString()
        }.getOrNull()
    }
    val summaryPreview = summaryText?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
    val expanded = context.disclosure(DisclosureKeys.compaction(node.seq))
    DisclosureRow(
        title = stringResource(R.string.chat_compaction),
        summary = summaryPreview ?: stringResource(R.string.chat_compaction_summary),
        icon = FeatherIcons.Archive,
        expanded = expanded.expanded,
        onToggle = if (!summaryText.isNullOrBlank()) expanded.onToggle else null,
    ) {
        if (!summaryText.isNullOrBlank()) MarkdownText(summaryText, onOpenLink = onOpenLink)
    }
}

@Composable
private fun CommandRow(node: CommandNode, context: ChatNodeContext) {
    val data = node.data as? JsonObject
    val name = data?.get("name").asString() ?: node.kind
    val text = data?.get("text").asString()
    val expanded = context.disclosure(DisclosureKeys.command(node.seq))
    DisclosureRow(
        title = "/$name",
        summary = text,
        icon = FeatherIcons.Terminal,
        expanded = expanded.expanded,
        onToggle = expanded.onToggle,
    ) {
        Text(
            node.data.toString(),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 28.dp, top = 2.dp),
        )
    }
}

@Composable
private fun WorkflowRow(
    node: WorkflowNode,
    context: ChatNodeContext,
) {
    val data = node.data
    val obj = data as? JsonObject ?: return
    val name = obj["name"].asString()
    val status = obj["status"].asString() ?: obj["stopReason"].asString() ?: obj["outcome"].asString()
    val members = remember(data) { parseWorkflowMembers(data) }
    val expanded = context.disclosure(DisclosureKeys.workflow(node.seq))
    DisclosureRow(
        title = stringResource(R.string.workflow_title),
        summary = listOfNotNull(name, workflowStatusLabel(status)).joinToString(" · ").ifEmpty { null },
        icon = FeatherIcons.GitBranch,
        expanded = expanded.expanded,
        onToggle = expanded.onToggle,
    ) {
        members.forEach { member ->
            val memberChildId = member.childId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 28.dp, top = 2.dp)
                    .then(
                        if (memberChildId != null) {
                            Modifier.clickable { context.onOpenSubagent(memberChildId) }
                        } else {
                            Modifier
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StateDot(workflowMemberDot(member.status), size = 8.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    member.label ?: memberChildId.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                member.status?.let {
                    Text(
                        workflowStatusLabel(it) ?: it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
