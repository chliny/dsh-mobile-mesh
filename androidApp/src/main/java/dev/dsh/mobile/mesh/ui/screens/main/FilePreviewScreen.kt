package dev.dsh.mobile.mesh.ui.screens.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.data.PreviewState
import dev.dsh.mobile.mesh.ui.components.AppBottomSheet
import dev.dsh.mobile.mesh.ui.components.SheetDragDismiss
import dev.dsh.mobile.mesh.ui.components.AppToastHost
import dev.dsh.mobile.mesh.ui.components.KodeViewCode
import dev.dsh.mobile.mesh.ui.components.QuoteSelectionHost
import dev.dsh.mobile.mesh.ui.components.MarkdownText
import dev.dsh.mobile.mesh.ui.components.TextMateCodeHighlighter
import dev.dsh.mobile.mesh.ui.components.markdownImagePath
import dev.dsh.mobile.mesh.ui.components.rememberAppToast
import dev.dsh.mobile.mesh.ui.components.textMateGrammarAsset
import dev.dsh.mobile.mesh.ui.components.textMateGrammarAssetForScope
import dev.dsh.mobile.mesh.ui.rememberForgeStore
import dev.dsh.mobile.mesh.ui.rememberWorkspaceFilesStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext

/** Compiled once: preview paths are validated on every composition of the page. */
private val WINDOWS_PATH = Regex("^[A-Za-z]:[/\\\\].*")
private val WINDOWS_POSIX_PATH = Regex("^[A-Za-z]:/.*")

internal fun svgDataUrl(bytes: ByteArray): String =
    "data:image/svg+xml;base64,${java.util.Base64.getEncoder().encodeToString(bytes)}"

internal fun absoluteWorkspacePath(path: String, workspaceRoot: String?): String? = when {
    path.startsWith('/') || path.matches(WINDOWS_PATH) -> path
    workspaceRoot.isNullOrBlank() -> null
    else -> workspaceRoot.trimEnd('/', '\\') + "/" + path.trimStart('/', '\\')
}

internal suspend fun resolveMarkdownImage(
    source: String,
    baseDirectory: String?,
    store: dev.dsh.mobile.mesh.data.WorkspaceFilesStore,
    sessionId: String,
    workspaceRoot: String? = null,
): String? {
    val cleanSource = markdownImagePath(source) ?: return null
    if (cleanSource.startsWith("http://", ignoreCase = true) || cleanSource.startsWith("https://", ignoreCase = true) ||
        cleanSource.startsWith("data:", ignoreCase = true)) return cleanSource
    val path = markdownWorkspaceLinkPath(cleanSource)?.replace("\\", "/") ?: return null
    val imagePath = if (path.startsWith('/') || path.matches(WINDOWS_POSIX_PATH)) path
        else if (!baseDirectory.isNullOrBlank()) "$baseDirectory/$path" else path
    // The workspace file API returns bytes but no MIME type. WebView needs an image MIME for data URLs.
    val mime = when (path.substringAfterLast('.', "").lowercase()) {
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "avif" -> "image/avif"
        "ico" -> "image/x-icon"
        else -> return null
    }
    // The Host's file route needs the absolute path the Session's root resolves; the workspace RPC
    // accepts either form, so this only widens what can be read.
    val absolutePath = absoluteWorkspacePath(imagePath, workspaceRoot)
    val bytes = store.readImageBytes(sessionId, imagePath, absolutePath) ?: return null
    return if (mime == "image/svg+xml") svgDataUrl(bytes)
        else "data:$mime;base64,${java.util.Base64.getEncoder().encodeToString(bytes)}"
}

internal fun resolveMarkdownFileTarget(markdownPath: String, target: String): String? {
    val link = markdownWorkspaceLinkPath(target) ?: return null
    if (link.startsWith("/") || link.matches(WINDOWS_PATH)) return link
    val parent = markdownPath.substringBeforeLast('/', "")
    return java.nio.file.Paths.get(parent, link).normalize().toString()
}

internal fun renderMarkdownPreview(path: String, line: Int?): Boolean = isMarkdownPath(path) && line == null

internal fun isMarkdownPath(path: String): Boolean = when (path.substringAfterLast('.', "").lowercase()) {
    "md", "markdown", "mdown", "mkd", "rmd" -> true
    else -> false
}

/** One selected run of displayed lines, kept as indices so appending a page does not move it. */
internal data class PreviewLineRange(val anchor: Int, val end: Int) {
    val start: Int get() = minOf(anchor, end)
    val last: Int get() = maxOf(anchor, end)
}

/** `12` or `12–14`, matching the range labels the forge diff uses. */
internal fun previewLineRangeLabel(start: Int, end: Int): String =
    if (start == end) start.toString() else "$start–$end"

/** One frozen comment target: the selected range plus the exact excerpt the reader saw. */
internal data class PreviewCommentTarget(
    /** Null for a rendered-Markdown selection, which has no stable source line range. */
    val startLine: Int? = null,
    val endLine: Int? = null,
    val excerpt: String,
) {
    /** `12`, `12–14`, or null when the selection is not line-addressed. */
    val rangeLabel: String? get() = if (startLine != null && endLine != null) {
        previewLineRangeLabel(startLine, endLine)
    } else {
        null
    }
}

/**
 * Map a displayed selection to file line numbers and its exact excerpt.
 *
 * The first displayed line is [lineOffset], not line 1: a preview opened at `path#L401` must
 * cite 401 even though the list starts at index zero. Returns null for a stale range that no
 * longer fits the visible text.
 */
internal fun previewCommentTarget(
    displayLines: List<String>,
    lineOffset: Int,
    range: PreviewLineRange,
): PreviewCommentTarget? {
    if (range.start < 0 || range.last >= displayLines.size) return null
    return PreviewCommentTarget(
        startLine = lineOffset + range.start,
        endLine = lineOffset + range.last,
        excerpt = displayLines.subList(range.start, range.last + 1).joinToString("\n"),
    )
}

/**
 * Freeze a rendered-Markdown selection.
 *
 * Rendered text is not line-addressed, so a source line range is cited only when the exact
 * selection occurs once in the source document; anything ambiguous keeps the file and the
 * selected content without inventing a location.
 */
internal fun markdownCommentTarget(source: String, lineOffset: Int, selected: String): PreviewCommentTarget? {
    val text = selected.replace("\r\n", "\n").replace('\r', '\n').trim()
    if (text.isEmpty()) return null
    val normalized = source.replace("\r\n", "\n").replace('\r', '\n')
    val first = normalized.indexOf(text)
    val unique = first >= 0 && normalized.indexOf(text, first + 1) < 0
    if (!unique) return PreviewCommentTarget(excerpt = text)
    val startLine = lineOffset + normalized.take(first).count { it == '\n' }
    val endLine = startLine + text.count { it == '\n' }
    return PreviewCommentTarget(startLine = startLine, endLine = endLine, excerpt = text)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePreviewScreen(
    workspaceKey: String,
    sessionId: String,
    path: String,
    title: String,
    line: Int? = null,
    commentEnabled: Boolean = false,
    onBack: () -> Unit,
    onOpenFile: (String, String, Int?) -> Unit,
) {
    val store = rememberWorkspaceFilesStore()
    val forgeStore = rememberForgeStore()
    val state by store.state.collectAsStateWithLifecycle()
    val previewListState = androidx.compose.runtime.key(path, line) { rememberLazyListState() }
    val context = LocalContext.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val assets = context.applicationContext.assets
    val grammarAsset = textMateGrammarAsset(path)
    val themeAsset = if (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES) "textmate-dark.json" else "textmate-light.json"
    val preview = state.preview
    val displayLines = (preview as? PreviewState.Text)?.displayLines.orEmpty()
    val lineOffset = (preview as? PreviewState.Text)?.value?.offset ?: 1
    val firstLine = displayLines.firstOrNull()
    val version = (preview as? PreviewState.Text)?.value?.version
    // Which source line the reader last touched, so the screen-level quote toolbar can comment on
    // the same line even though each line owns only its own SelectionContainer.
    val quoteLine = remember { LineIndexHolder() }
    val imageResolver: suspend (String) -> String? = remember(store, sessionId, path, version) {
        val directory = path.replace("\\", "/").substringBeforeLast('/', "")
        val resolve: suspend (String) -> String? = { source -> resolveMarkdownImage(source, directory, store, sessionId) }
        resolve
    }
    val highlightIdentity = listOf(workspaceKey, sessionId, path, themeAsset, version, firstLine)
    val loaded by produceState<Pair<List<String?>, TextMateCodeHighlighter?>?>(null, workspaceKey, sessionId, path, themeAsset, version, firstLine) {
        value = highlightIdentity to if (firstLine != null && grammarAsset != null) withContext(Dispatchers.Default) {
            runCatching { TextMateCodeHighlighter(assets.open(grammarAsset), assets.open(themeAsset)) { scope ->
                textMateGrammarAssetForScope(scope)?.let(assets::open)
            } }
                .onFailure { android.util.Log.w("CodeHighlight", "Failed to load TextMate grammar for $path", it) }
                .getOrNull()
        } else null
    }
    val textMate = loaded?.takeIf { it.first == highlightIdentity }?.second
    var refreshing by remember { mutableStateOf(false) }
    var selection by remember(path, line) { mutableStateOf<PreviewLineRange?>(null) }
    // The requested line is located once; pages appended above it must not snap the reader back.
    var lineLocated by remember(workspaceKey, sessionId, path, line) { mutableStateOf(false) }
    var lineLoadThrough by remember(workspaceKey, sessionId, path, line) { mutableStateOf(-1) }
    // A page can shrink after a refresh; a stale range would index past the new line list.
    val activeSelection = selection?.takeIf { it.last < displayLines.size }
    var commentTarget by remember { mutableStateOf<PreviewCommentTarget?>(null) }
    var commentBody by remember { mutableStateOf("") }
    val (toastMessage, showToast) = rememberAppToast()
    val commentAddedLabel = stringResource(R.string.forge_comment_added)
    val commentEmptyLabel = stringResource(R.string.forge_comment_empty)
    BackHandler(onBack = onBack)
    LaunchedEffect(workspaceKey, sessionId, path, line) {
        selection = null
        commentTarget = null
        lineLocated = false
        lineLoadThrough = -1
        store.reset(workspaceKey)
        // A requested line is a scroll target, not a read offset: the Web preview reads from the
        // top and loads pages forward so the lines above the target stay readable. A line target
        // also shows Markdown as source lines rather than a rendered document.
        store.readText(workspaceKey, sessionId, path, sourceLines = line != null)
    }
    // A refreshed Host version can move lines; a selection captured against the old text must
    // not be submitted as if it still described the new one.
    LaunchedEffect(version) {
        selection = null
        commentTarget = null
        quoteLine.value = null
    }
    // Load forward from the first page until the requested line is present, then position it once.
    LaunchedEffect(preview, workspaceKey, sessionId, path, line, commentEnabled) {
        val text = preview as? PreviewState.Text ?: return@LaunchedEffect
        val target = line ?: return@LaunchedEffect
        val loadedThrough = text.value.offset + text.value.lines - 1
        if (target > loadedThrough && !text.value.eof && text.value.lines > 0 && lineLoadThrough != loadedThrough) {
            lineLoadThrough = loadedThrough
            store.loadNextPreviewPage(workspaceKey, sessionId, path)
            return@LaunchedEffect
        }
        if (!lineLocated) {
            val index = target - text.value.offset
            if (index in 0 until text.displayLines.size) {
                // The comment hint occupies the first LazyColumn item when comments are enabled.
                previewListState.scrollToItem(if (commentEnabled) index + 1 else index)
                lineLocated = true
            }
        }
    }
    LaunchedEffect(preview, workspaceKey, sessionId, path) {
        snapshotFlow {
            val layout = previewListState.layoutInfo
            layout.visibleItemsInfo.lastOrNull()?.index to layout.totalItemsCount
        }.distinctUntilChanged().filter { (last, total) ->
            last != null && total > 0 && last >= total - 3
        }.collectLatest {
            if (preview is PreviewState.Text && !preview.value.eof) {
                store.loadNextPreviewPage(workspaceKey, sessionId, path)
            }
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(start = 4.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        QuoteSelectionHost(
            onQuoteText = if (commentEnabled) {
                { selected ->
                    if (renderMarkdownPreview(path, line)) {
                        val source = (preview as? PreviewState.Text)?.value?.text
                        if (source != null) {
                            markdownCommentTarget(source, lineOffset, selected)?.let { target ->
                                commentTarget = target
                                commentBody = ""
                            }
                        }
                    } else {
                        quoteLine.value?.let { index ->
                            if (index in displayLines.indices) {
                                previewCommentTarget(displayLines, lineOffset, PreviewLineRange(index, index))?.let { target ->
                                    commentTarget = target
                                    commentBody = ""
                                }
                            }
                        }
                    }
                }
            } else {
                null
            },
            actionLabel = stringResource(R.string.forge_comment_action),
            modifier = Modifier.weight(1f),
        ) {
            PullToRefreshBox(
            isRefreshing = refreshing || preview is PreviewState.Loading,
            onRefresh = {
                refreshing = true
                selection = null
                commentTarget = null
                lineLocated = false
                lineLoadThrough = -1
                store.readText(workspaceKey, sessionId, path, sourceLines = line != null)
                refreshing = false
            },
            // The comment bar below must keep its own height; fillMaxSize here would let the
            // pull-to-refresh content consume the whole Column and push that bar off screen.
            modifier = Modifier.fillMaxSize(),
        ) {
            when (preview) {
                null, PreviewState.Loading -> Text(stringResource(R.string.common_loading))
                is PreviewState.Text -> LazyColumn(
                    state = previewListState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                ) {
                    if (renderMarkdownPreview(path, line)) {
                        item {
                            SelectionContainer {
                                MarkdownText(
                                    preview.value.text,
                                    modifier = Modifier.fillMaxWidth(),
                                    imageResolver = imageResolver,
                                    imageCacheScope = "preview:$workspaceKey:$sessionId:$path",
                                    onOpenLink = { target ->
                                        resolveMarkdownFileTarget(path, target)?.let { linkedPath ->
                                            onOpenFile(linkedPath, linkedPath.substringAfterLast('/'), markdownFileLineTarget(target)?.line)
                                        } ?: runCatching { uriHandler.openUri(target) }
                                    },
                                )
                            }
                        }
                    } else {
                        if (commentEnabled && displayLines.isNotEmpty()) {
                            item(key = "comment-hint") {
                                Text(
                                    stringResource(R.string.forge_comment_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 6.dp),
                                )
                            }
                        }
                        itemsIndexed(displayLines, key = { index, _ -> index }) { index, lineText ->
                            PreviewCodeLine(
                                number = lineOffset + index,
                                text = lineText,
                                path = path,
                                textMate = textMate,
                                lines = displayLines,
                                index = index,
                                sourceVersion = version,
                                selected = selection?.let { range -> index in range.start..range.last } == true,
                                selectable = commentEnabled,
                                onSelect = {
                                    val current = selection
                                    selection = when {
                                        current == null -> PreviewLineRange(index, index)
                                        current.anchor == index && current.end == index -> null
                                        else -> current.copy(end = index)
                                    }
                                },
                                onLineTouched = { quoteLine.value = index },
                            )
                        }
                    }
                    state.previewPageError?.let { message ->
                        item(key = "preview-page-error") {
                            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
                        }
                    }
                }
                is PreviewState.Bytes -> Text(stringResource(R.string.workspace_files_binary), color = MaterialTheme.colorScheme.onSurfaceVariant)
                is PreviewState.Failed -> Text(preview.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!renderMarkdownPreview(path, line)) {
            activeSelection?.let { range ->
                if (commentEnabled && displayLines.isNotEmpty()) {
                    val start = lineOffset + range.start
                    val end = lineOffset + range.last
                    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "${path.substringAfterLast('/')} ${previewLineRangeLabel(start, end)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Button(
                                onClick = {
                                    previewCommentTarget(displayLines, lineOffset, range)?.let { target ->
                                        commentTarget = target
                                        commentBody = ""
                                    }
                                },
                            ) { Text(stringResource(R.string.forge_comment_action)) }
                        }
                    }
                }
            }
        }
        }
        AppToastHost(toastMessage to showToast, modifier = Modifier.fillMaxWidth())
    }

    commentTarget?.let { target ->
        // The excerpt's own scroll state: a downward drag over it must scroll to its top first, and
        // only a gesture that begins inside the excerpt at the top may pull the card down. The
        // bounds gate keeps downward drags in the input field (text selection) out of the sheet.
        val excerptScroll = remember(target) { ScrollState(0) }
        var excerptBounds by remember { mutableStateOf(Rect.Zero) }
        val targetLabel = listOfNotNull(path.substringAfterLast('/'), target.rangeLabel).joinToString(" ")
        AppBottomSheet(
            title = stringResource(R.string.forge_comment_title, targetLabel),
            onDismiss = { commentTarget = null },
            dragDismiss = SheetDragDismiss.FromTop(
                atTop = { !excerptScroll.canScrollBackward },
                startsIn = { excerptBounds.contains(it) },
            ),
        ) {
            Text(path, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 150.dp)
                    .onGloballyPositioned { excerptBounds = it.boundsInWindow() },
            ) {
                Text(
                    target.excerpt,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.verticalScroll(excerptScroll).padding(8.dp),
                )
            }
            OutlinedTextField(
                value = commentBody,
                onValueChange = { commentBody = it },
                placeholder = { Text(stringResource(R.string.forge_comment_placeholder)) },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { commentTarget = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (commentBody.isBlank()) {
                            showToast(commentEmptyLabel)
                        } else {
                            val start = target.startLine
                            val end = target.endLine
                            if (start != null && end != null) {
                                forgeStore.addFileCommentReference(
                                    sessionId = sessionId,
                                    path = path,
                                    startLine = start,
                                    endLine = end,
                                    excerpt = target.excerpt,
                                    body = commentBody.trim(),
                                )
                            } else {
                                forgeStore.addFileSelectionReference(
                                    sessionId = sessionId,
                                    path = path,
                                    excerpt = target.excerpt,
                                    body = commentBody.trim(),
                                )
                            }
                            showToast(commentAddedLabel)
                            commentTarget = null
                            selection = null
                        }
                    },
                ) { Text(stringResource(R.string.forge_comment_add_to_input)) }
            }
        }
    }
}

private class LineIndexHolder(var value: Int? = null)

/** One numbered source line; the gutter is the hit target for comment selection. */
@Composable
private fun PreviewCodeLine(
    number: Int,
    text: String,
    path: String,
    textMate: TextMateCodeHighlighter?,
    lines: List<String>,
    index: Int,
    sourceVersion: String?,
    selected: Boolean,
    selectable: Boolean,
    onSelect: () -> Unit,
    onLineTouched: () -> Unit = {},
) {
    val gutterColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent
    Row(
        Modifier
            .fillMaxWidth()
            .background(background)
            .pointerInput(number) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) onLineTouched()
                    }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .width(48.dp)
                .then(if (selectable) Modifier.clickable(onClick = onSelect) else Modifier)
                .padding(vertical = 1.dp, horizontal = 4.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Text(
                number.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = gutterColor,
                maxLines = 1,
            )
        }
        SelectionContainer(modifier = Modifier.weight(1f)) {
            KodeViewCode(
                code = text,
                pathOrLanguage = path,
                textMate = textMate,
                chunks = lines,
                chunkIndex = index,
                sourceVersion = sourceVersion,
                modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
            )
        }
    }
}
