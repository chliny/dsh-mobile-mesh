package dev.dsh.mobile.mesh.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.ui.theme.statusColors
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.session.ChangesNode
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.dto.ChangesDiff
import dev.dsh.mobile.mesh.core.wire.dto.ChangesDiffHunk
import dev.dsh.mobile.mesh.ui.components.DisclosureRow
import dev.dsh.mobile.mesh.ui.components.KodeViewCode
import dev.dsh.mobile.mesh.ui.components.TextMateCodeHighlighter
import dev.dsh.mobile.mesh.ui.components.rememberSharedTextMateHighlighter
import dev.dsh.mobile.mesh.ui.components.textMateGrammarAsset

internal data class DiffHighlightLine(val marker: Char?, val source: String, val chunkIndex: Int)
internal data class DiffHighlightPlan(val lines: List<DiffHighlightLine>, val chunks: List<String>, val markers: List<Char>, val resetAt: Set<Int>)

/** Build one unified diff stream; marker rows and tokenizer consume the same order. */
internal fun buildDiffHighlightPlan(hunks: List<ChangesDiffHunk>, maxLines: Int = 12): DiffHighlightPlan {
    val chunks = mutableListOf<String>()
    val resets = mutableSetOf<Int>()
    val mapped = mutableListOf<DiffHighlightLine>()
    var remaining = maxLines
    hunks.forEach { hunk ->
        val lines = hunk.lines.take(remaining)
        if (lines.isNotEmpty()) resets += chunks.size
        for (line in lines) {
            val marker = line.firstOrNull()?.takeIf { it == '+' || it == '-' || it == ' ' }
            val source = if (marker == null) line else line.drop(1)
            val index = chunks.size
            chunks += source
            mapped += DiffHighlightLine(marker, source, index)
        }
        remaining -= lines.size
    }
    return DiffHighlightPlan(mapped, chunks, mapped.map { it.marker ?: ' ' }, resets)
}

@Composable
internal fun ChangesRow(node: ChangesNode, context: ChatNodeContext) {
    // Web hides only the code-diff card in the reduced view; presented files stay visible.
    if (!context.presentation.codeWorkViewEnabled) return
    val store = context.store ?: return
    val sessionId = context.sessionId ?: return
    // Seeded from what the harness already answered for this event, so a row rebuilt by coming back
    // from the diff page has its content on the first frame instead of a loading line and a refetch.
    var summary by remember(sessionId, node.seq) { mutableStateOf(store.changesSummaryNow(sessionId, node.seq)) }
    var error by remember(sessionId, node.seq) { mutableStateOf<dev.dsh.mobile.mesh.core.wire.RpcError?>(null) }
    // "Full diff" leaves this screen entirely, so the row has to read its flag from the session
    // rather than from this composition — otherwise it is collapsed again on the way back.
    val expanded = context.disclosure(DisclosureKeys.changes(node.seq))
    val onContentExpanded = LocalTranscriptContentExpanded.current
    LaunchedEffect(sessionId, node.seq) {
        if (summary != null) return@LaunchedEffect
        when (val result = store.loadChangesSummary(sessionId, node.seq)) {
            is RpcResult.Ok -> summary = result.value
            is RpcResult.Err -> error = result.error
        }
    }
    val title = stringResource(R.string.chat_changes)
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        DisclosureRow(
            title = title,
            summary = summary?.let { stringResource(R.string.chat_changes_count, it.total, it.added, it.deleted) }
                ?: error?.let { changesErrorText(it.code, it.message) } ?: stringResource(R.string.chat_changes_loading),
            expanded = expanded.expanded,
            onToggle = {
                if (!expanded.expanded) onContentExpanded?.invoke()
                expanded.onToggle()
            },
        ) {
            summary?.let { changes ->
                val openFile = if (changes.cwd.isNullOrEmpty()) context.onOpenFile else context.onOpenChangedFile
                changes.files.forEachIndexed { index, file ->
                    ChangedFileRow(
                        store, sessionId, node.seq, index, file.path, file.display, file.added, file.deleted,
                        onOpenFile = if (openFile == null) null else { _, title -> openFile(changes.previewPath(file), title) },
                        onOpenDiff = { context.onOpenChangedDiff?.invoke(node.seq, index, file.path, file.display, file.added, file.deleted) },
                        disclosure = context.disclosure(DisclosureKeys.changedFile(node.seq, index)),
                    )
                }
            }
        }
    }
}

@Composable
internal fun ChangedFileRow(store: dev.dsh.mobile.mesh.data.SessionStore, sessionId: String, seq: Long, index: Int, path: String, display: String, added: Int, deleted: Int, onOpenFile: ((String, String) -> Unit)?, onOpenDiff: (() -> Unit)? = null, full: Boolean = false, disclosure: DisclosureBinding? = null) {
    // The full-diff page has no file header; transcript files start closed independently of the parent.
    val expanded = full || disclosure?.expanded == true
    val onContentExpanded = LocalTranscriptContentExpanded.current
    // Same reasoning as the summary above, and the full-diff page reads this same entry: the reader
    // opens a diff here and comes back to it here, so one answer serves both.
    val cached = store.changesDiffNow(sessionId, seq, index)
    var diff by remember(sessionId, seq, index) { mutableStateOf(cached) }
    var error by remember(sessionId, seq, index) { mutableStateOf<dev.dsh.mobile.mesh.core.wire.RpcError?>(null) }
    var loading by remember(sessionId, seq, index) { mutableStateOf(cached == null) }
    LaunchedEffect(sessionId, seq, index, expanded) {
        if (!expanded || diff != null) return@LaunchedEffect
        loading = true
        when (val result = store.loadChangesDiff(sessionId, seq, index)) {
            is RpcResult.Ok -> diff = result.value
            is RpcResult.Err -> error = result.error
        }
        loading = false
    }
    val grammarAsset = textMateGrammarAsset(path)
    val darkMode = isSystemInDarkTheme()
    val themeAsset = if (darkMode) "textmate-dark.json" else "textmate-light.json"
    // Shared per grammar+theme: parsing the grammar and compiling its Joni regexes is the
    // expensive half, and every expanded changed file used to parse its own copy.
    val textMate = if (expanded && diff is ChangesDiff.Text && grammarAsset != null) {
        rememberSharedTextMateHighlighter(grammarAsset, themeAsset)
    } else null
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (!full) Row(Modifier.fillMaxWidth().clickable {
            if (!expanded) onContentExpanded?.invoke()
            disclosure?.onToggle?.invoke()
        }) {
            Text(if (expanded) "▾" else "▸", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(
                Icons.Outlined.Description,
                contentDescription = display,
                modifier = Modifier.padding(start = 4.dp).clickable(enabled = onOpenFile != null) { onOpenFile?.invoke(path, display) },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(display, modifier = Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            Text("+$added -$deleted", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onOpenDiff != null) Text("完整差异 ↗", modifier = Modifier.padding(start = 8.dp).clickable(onClick = onOpenDiff), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (expanded) when (val value = diff) {
            is ChangesDiff.Text -> {
                val plan = remember(value, full) { buildDiffHighlightPlan(value.hunks, if (full) Int.MAX_VALUE else 12) }
                ChangedDiffLines(
                    plan = plan,
                    path = value.path,
                    textMate = textMate,
                    darkMode = darkMode,
                    sourceVersion = value,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is ChangesDiff.Unavailable -> Text(value.kind, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 24.dp))
            null -> if (loading || error != null) Text(
                error?.let { changesErrorText(it.code, it.message) } ?: stringResource(R.string.chat_changes_loading),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 24.dp),
            )
        }
    }
}

/**
 * One changed file's unified diff lines.
 *
 * The selection boundary is the code block itself: the full-diff page and the transcript put no
 * SelectionContainer around this content, so without one a long press on a line never painted a
 * selection and the source could not be copied out of the diff. The scroll container stays outside
 * the selection scope, the same arrangement the file preview uses.
 */
@Composable
internal fun ChangedDiffLines(
    plan: DiffHighlightPlan,
    path: String,
    textMate: TextMateCodeHighlighter?,
    darkMode: Boolean,
    sourceVersion: Any?,
    modifier: Modifier = Modifier,
) {
    SelectionContainer(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            plan.lines.forEach { line ->
                val markerColor = when (line.marker) {
                    '+' -> statusColors.success
                    '-' -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val background = when (line.marker) {
                    '+' -> statusColors.successContainer
                    '-' -> statusColors.dangerContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
                Row(Modifier.fillMaxWidth().padding(start = 24.dp).background(background)) {
                    Text("${line.marker ?: ' '} ", style = MaterialTheme.typography.bodySmall, color = markerColor)
                    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface)) {
                        KodeViewCode(
                            code = line.source,
                            pathOrLanguage = path,
                            textMate = textMate,
                            chunks = plan.chunks,
                            chunkIndex = line.chunkIndex,
                            resetAt = plan.resetAt,
                            diffMarkers = plan.markers,
                            sourceVersion = sourceVersion,
                            darkMode = darkMode,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun changesErrorText(code: String, fallback: String): String = when (code) {
    "changes/resource-unavailable" -> stringResource(R.string.chat_changes_expired)
    "changes/route-unavailable" -> stringResource(R.string.chat_changes_unsupported)
    else -> fallback
}
