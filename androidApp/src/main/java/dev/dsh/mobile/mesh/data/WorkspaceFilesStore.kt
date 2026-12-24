package dev.dsh.mobile.mesh.data

import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.HarnessProtocol
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.RpcError
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.TransportFailures
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceDirectoryEntry
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceDirectoryListing
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFileBytes
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFileText
import dev.dsh.mobile.mesh.core.wire.dto.SessionReferenceCandidate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Every workspace-files directory request must carry a non-empty path; `.` is the API root. */
internal fun normalizeWorkspaceFilesRequestPath(path: String): String =
    when {
        path.isEmpty() -> "."
        path.startsWith("/") -> path.trimStart('/').ifEmpty { "." }
        else -> path
    }

internal fun validWorkspaceFilePath(path: String): String? = path.takeIf { it.isNotEmpty() }

internal data class DirectoryListRequest(val workspaceKey: String, val sessionId: String, val path: String)

/** An explicit refresh must replace even an identical in-flight list request. */
internal fun shouldReuseDirectoryList(
    existing: DirectoryListRequest?,
    requested: DirectoryListRequest,
    reload: Boolean,
): Boolean = !reload && existing == requested

/** Decode the server's candidate rows without letting one malformed row cancel the companion search. */
internal fun decodeFileReferenceRows(value: JsonElement): List<WorkspaceDirectoryEntry> {
    val entries = ((value as? JsonArray) ?: (value as? JsonObject)?.get("items") as? JsonArray).orEmpty()
    return entries.mapNotNull { item ->
        val row = item as? JsonObject ?: return@mapNotNull null
        val path = (row["path"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val kind = (row["kind"] as? JsonPrimitive)?.contentOrNull ?: "file"
        WorkspaceDirectoryEntry(name = path, type = kind)
    }
}

private const val MAX_MARKDOWN_IMAGE_BYTES = 2 * 1024 * 1024

private fun isMarkdownPreviewPath(path: String): Boolean =
    path.substringAfterLast('.', "").lowercase() in setOf("md", "markdown", "mdown", "mkd", "rmd")

private val DOWNLOAD_ONLY_FILE_EXTENSIONS = setOf(
    "7z", "a", "aab", "aac", "apk", "avif", "avi", "bin", "bmp", "bz2", "cab", "class", "dat", "db",
    "deb", "dll", "dmg", "doc", "docx", "dylib", "eot", "epub", "exe", "fig", "flac", "gif", "gz",
    "heic", "heif", "ico", "ipa", "iso", "jar", "jpeg", "jpg", "m4a", "m4v", "mkv", "mov", "mp3",
    "mp4", "mpeg", "mpg", "o", "obj", "odg", "odp", "ods", "odt", "ogg", "opus", "otf", "pdf",
    "png", "ppt", "pptx", "psd", "pyd", "pyc", "rar", "raw", "rpm", "sketch", "so", "sqlite",
    "sqlite3", "swf", "tar", "tgz", "tif", "tiff", "ttf", "war", "wasm", "wav", "webm", "webp",
    "wma", "wmv", "woff", "woff2", "xcf", "xls", "xlsx", "xz", "zip",
)

/**
 * A file the preview page cannot present as text.
 *
 * Its bytes belong in the user's chosen download location instead of a text page holding decoded
 * binary. Known text formats, including Markdown and source files, keep the preview entry.
 */
internal fun isWorkspaceDownloadFile(path: String): Boolean {
    val name = path.substringAfterLast('/').substringAfterLast('\\')
    return name.substringAfterLast('.', "").lowercase() in DOWNLOAD_ONLY_FILE_EXTENSIONS
}

sealed interface DirectoryLevel {
    data object Loading : DirectoryLevel
    data class Ready(val listing: WorkspaceDirectoryListing) : DirectoryLevel
    data class Failed(val code: String, val message: String) : DirectoryLevel
}

data class WorkspaceFilesState(
    val workspaceKey: String? = null,
    val levels: Map<String, DirectoryLevel> = emptyMap(),
    val preview: PreviewState? = null,
    val previewPath: String? = null,
    val previewSessionId: String? = null,
    val previewLoadingMore: Boolean = false,
    val previewPageError: String? = null,
    /** The preview renders source lines instead of a rendered Markdown document. */
    val previewSourceLines: Boolean = false,
    val referenceSessionId: String? = null,
    val referenceQuery: String? = null,
    val referenceSerial: Long = 0,
    val fileReferences: List<WorkspaceDirectoryEntry> = emptyList(),
    val sessionReferences: List<SessionReferenceCandidate> = emptyList(),
)

/**
 * Split one server page into displayed lines.
 *
 * The Host joins a page's lines with `\n` and never adds a trailing separator, so an empty
 * final element is a real blank line. A page holding one blank line has empty text but a
 * non-zero declared line count; [declaredLines] keeps that line visible. Page boundaries are
 * handled by [appendWorkspacePageText], not by this function.
 */
internal fun previewPageLines(text: String, declaredLines: Int = 0): List<String> {
    if (text.isEmpty()) return if (declaredLines > 0) List(declaredLines) { "" } else emptyList()
    return text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
}

/** Split a whole-file text into logical lines; a trailing newline does not start a new line. */
internal fun workspaceFileLines(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
    val lines = normalized.split('\n').toMutableList()
    if (normalized.endsWith('\n')) lines.removeAt(lines.lastIndex)
    return lines
}

/**
 * Join two server pages without merging their boundary lines.
 *
 * Each page carries only internal separators, so a boundary always needs exactly one `\n` even
 * when the previous page's last line was blank.
 */
internal fun appendWorkspacePageText(first: String, second: String): String = when {
    first.isEmpty() -> second
    second.isEmpty() -> first
    else -> "$first\n$second"
}

/** Publish one server result without losing the other concurrent reference response. */
internal fun WorkspaceFilesState.withReferenceResult(
    workspaceKey: String,
    sessionId: String,
    query: String,
    serial: Long,
    files: List<WorkspaceDirectoryEntry>? = null,
    sessions: List<SessionReferenceCandidate>? = null,
): WorkspaceFilesState = if (this.workspaceKey == workspaceKey && referenceSessionId == sessionId &&
    referenceQuery == query && referenceSerial == serial) {
    copy(fileReferences = files ?: fileReferences, sessionReferences = sessions ?: sessionReferences)
} else this

internal fun WorkspaceFilesState.canLoadNextPreviewPage(sessionId: String, path: String, hasApi: Boolean): Boolean =
    hasApi && previewSessionId == sessionId && previewPath == path && previewPageError == null &&
        preview is PreviewState.Text && !preview.value.eof && !previewLoadingMore

/** A later page failure does not revoke the earlier text the server already supplied. */
internal fun WorkspaceFilesState.withPreviewError(error: RpcError, append: Boolean): WorkspaceFilesState =
    if (append && preview is PreviewState.Text) copy(previewPageError = error.message)
    else copy(preview = PreviewState.Failed(error.code, error.message), previewPageError = null)

/** Serializes publication with replacement requests, including non-cooperative replies. */
internal class RequestGenerationFence {
    private var generation = 0L

    @Synchronized fun next(): Long = ++generation

    @Synchronized fun runIfCurrent(serial: Long, action: () -> Unit): Boolean {
        if (serial != generation) return false
        action()
        return true
    }
}

sealed interface PreviewState {
    data object Loading : PreviewState
    data class Text(
        val value: WorkspaceFileText,
        /** Chunked, append-only line list; empty for Markdown, which renders [value.text]. */
        val displayLines: PreviewLines = PreviewLines.EMPTY,
    ) : PreviewState {
        companion object {
            /** A code page, whose lines are rendered one by one. */
            fun forCode(value: WorkspaceFileText): Text =
                Text(value, PreviewLines.of(previewPageLines(value.text, value.lines)))

            /** A Markdown page, whose whole text is rendered and whose line list would duplicate it. */
            fun forMarkdown(value: WorkspaceFileText): Text = Text(value)
        }
    }
    data class Bytes(val value: WorkspaceFileBytes) : PreviewState
    data class Failed(val code: String, val message: String) : PreviewState
}

/** Workspace-scoped file access. Directory and reference caches are shared by all sessions in a workspace. */
@Singleton
/** Keep at most this many workspaces' directory listings; a reader rarely revisits more. */
private const val MAX_CACHED_WORKSPACES = 8

class WorkspaceFilesStore @Inject constructor(
    private val connectionManager: ConnectionManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(WorkspaceFilesState())
    val state: StateFlow<WorkspaceFilesState> = _state.asStateFlow()
    // Bounded: a browser can visit many workspaces, and every visited directory used to be kept
    // for the life of the process. Evicting a whole workspace only costs a re-list.
    private val listingCache = object : LinkedHashMap<String, MutableMap<String, DirectoryLevel.Ready>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableMap<String, DirectoryLevel.Ready>>): Boolean =
            size > MAX_CACHED_WORKSPACES
    }
    private val refreshedAt = mutableMapOf<String, Long>()
    private val cacheLock = Any()
    private var treeJob: Job? = null
    private var treeRequest: TreeRequest? = null
    private var previewJob: Job? = null
    private val previewFence = RequestGenerationFence()
    private val directoryFence = RequestGenerationFence()
    private var referenceSearchJob: Job? = null
    private var requestSerial = 0L

    fun reset(workspaceKey: String?) {
        directoryFence.next()
        treeJob?.cancel()
        treeJob = null
        treeRequest = null
        previewFence.next()
        previewJob?.cancel()
        referenceSearchJob?.cancel()
        requestSerial++
        val cached = workspaceKey?.let { key -> synchronized(cacheLock) { listingCache[key].orEmpty().toMap() } }.orEmpty()
        _state.value = WorkspaceFilesState(workspaceKey = workspaceKey, levels = cached)
    }

    fun isStale(workspaceKey: String, now: Long = System.currentTimeMillis()): Boolean = synchronized(cacheLock) {
        now - (refreshedAt[workspaceKey] ?: 0L) >= CACHE_TTL_MS
    }

    fun searchReferences(workspaceKey: String, sessionId: String, query: String) {
        if (_state.value.workspaceKey != workspaceKey) reset(workspaceKey)
        referenceSearchJob?.cancel()
        val serial = ++requestSerial
        _state.value = _state.value.copy(
            referenceSessionId = sessionId, referenceQuery = query, referenceSerial = serial,
            fileReferences = emptyList(), sessionReferences = emptyList(),
        )
        val api = connectionManager.connectedApi ?: return
        referenceSearchJob = scope.launch {
            // Both lists come from their owning server Remotes. A missing optional session
            // resolver does not prevent file references from being offered on older Hosts.
            val files = launch {
                val result = api.fileReferencesList(sessionId, query)
                if (result is RpcResult.Ok) {
                    val entries = decodeFileReferenceRows(result.value)
                    _state.update { current ->
                        current.withReferenceResult(workspaceKey, sessionId, query, serial, files = entries)
                    }
                }
            }
            val sessions = launch {
                val result = api.sessionReferenceCandidates(sessionId, query)
                if (result is RpcResult.Ok) _state.update { current ->
                    current.withReferenceResult(workspaceKey, sessionId, query, serial, sessions = result.value)
                }
            }
            files.join()
            sessions.join()
        }
    }

    fun list(workspaceKey: String, sessionId: String, path: String, reload: Boolean = false) {
        val safePath = normalizeWorkspaceFilesRequestPath(path)
        if (_state.value.workspaceKey != workspaceKey) reset(workspaceKey)
        if (!reload && _state.value.levels[safePath] is DirectoryLevel.Ready) return
        val api = connectionManager.connectedApi ?: return
        val requestKey = DirectoryListRequest(workspaceKey, sessionId, safePath)
        if (shouldReuseDirectoryList(treeRequest?.key, requestKey, reload)) return
        treeJob?.cancel()
        val request = TreeRequest(requestKey, directoryFence.next())
        treeRequest = request
        _state.value = _state.value.copy(levels = _state.value.levels + (safePath to DirectoryLevel.Loading))
        treeJob = scope.launch {
            try {
                when (val result = api.workspaceFilesList(sessionId, safePath)) {
                    is RpcResult.Ok -> directoryFence.runIfCurrent(request.serial) {
                        val ready = DirectoryLevel.Ready(result.value)
                        synchronized(cacheLock) {
                            listingCache.getOrPut(workspaceKey) { mutableMapOf() }[safePath] = ready
                            refreshedAt[workspaceKey] = System.currentTimeMillis()
                            refreshedAt.keys.retainAll(listingCache.keys)
                        }
                        updateIfCurrent(request) { copy(levels = levels + (safePath to ready)) }
                    }
                    is RpcResult.Err -> directoryFence.runIfCurrent(request.serial) {
                        updateIfCurrent(request) {
                            copy(levels = levels + (safePath to DirectoryLevel.Failed(result.error.code, result.error.message)))
                        }
                    }
                }
            } finally {
                if (treeRequest == request) treeRequest = null
            }
        }
    }

    /**
     * Read one image, preferring the Host's `/api/file` route and falling back to the workspace RPC.
     *
     * The route is the same one the web client renders workspace images with: it needs an absolute
     * path (the Session's file root joined to a transcript-relative destination) and answers the
     * bytes with their MIME type. An older Host, or a destination whose absolute path is unknown,
     * takes the byte-window RPC instead, bounded by [MAX_MARKDOWN_IMAGE_BYTES].
     */
    suspend fun readImageBytes(sessionId: String, path: String, absolutePath: String? = null): ByteArray? {
        val safePath = validWorkspaceFilePath(path) ?: return null
        if (absolutePath != null) {
            // The route enforces the Host's own image limit; the RPC window below is its fallback.
            connectionManager.readWorkspaceImage(absolutePath)?.let { return it }
        }
        val api = connectionManager.connectedApi ?: return null
        // The legacy readAll endpoint has no byte-range cap; never fetch an unbounded image.
        if (connectionManager.harnessProtocol == HarnessProtocol.LEGACY_SUBAGENTS) return null
        val bytes = readByteWindow(api, sessionId, safePath)
        if (bytes == null) {
            android.util.Log.w(
                "WorkspaceFilesStore",
                "Image read failed session=$sessionId path=$safePath absolute=$absolutePath",
            )
        }
        return bytes
    }

    /**
     * Read a non-text workspace file for downloading, preferring the Host's `/api/file` route and
     * falling back to the complete-file RPC for older Hosts or an absolute path that is unknown.
     */
    suspend fun readDownloadBytes(sessionId: String, path: String, absolutePath: String? = null): ByteArray? {
        val safePath = validWorkspaceFilePath(path) ?: return null
        if (absolutePath != null) {
            connectionManager.readWorkspaceFile(absolutePath)?.let { return it }
        }
        val api = connectionManager.connectedApi ?: return null
        return when (val result = api.workspaceFilesReadAll(sessionId, safePath)) {
            is RpcResult.Ok -> result.value.bytesData()
            is RpcResult.Err -> null
        }
    }

    /** The byte-window read, retrying the older argument shape and then the full-file route. */
    private suspend fun readByteWindow(api: DshApiClient, sessionId: String, path: String): ByteArray? {
        val attempts = listOf<suspend () -> RpcResult<WorkspaceFileBytes>>(
            { api.workspaceFilesReadBytes(sessionId, path, length = MAX_MARKDOWN_IMAGE_BYTES) },
            { api.workspaceFilesReadBytes(sessionId, path, length = MAX_MARKDOWN_IMAGE_BYTES, legacyRange = true) },
            { api.workspaceFilesReadAll(sessionId, path) },
        )
        for (attempt in attempts) {
            when (val result = attempt()) {
                is RpcResult.Ok -> {
                    val value = result.value
                    if (value.offset == 0 && value.eof && value.data.size <= MAX_MARKDOWN_IMAGE_BYTES) {
                        return value.data.takeIf { it.isNotEmpty() }
                    }
                }
                // A path the Host does not have will not answer differently for another argument shape.
                is RpcResult.Err -> if (result.error.code == "workspace-file/not-found") return null
            }
        }
        return null
    }

    fun readText(
        workspaceKey: String,
        sessionId: String,
        path: String,
        offset: Int = 1,
        limit: Int = PREVIEW_PAGE_LINES,
        sourceLines: Boolean = false,
    ) {
        val safePath = validWorkspaceFilePath(path) ?: return
        // Markdown renders its whole document; a source-line preview (opened at a line) needs the
        // line list instead, exactly like a code page.
        val keepWholeText = isMarkdownPreviewPath(safePath) && !sourceLines
        _state.value = _state.value.copy(previewSourceLines = sourceLines)
        readPreview(workspaceKey, sessionId, safePath, keepWholeText = keepWholeText) { api ->
            when (val result = api.workspaceFilesRead(sessionId, safePath, offset = offset, limit = limit)) {
                is RpcResult.Ok -> result
                is RpcResult.Err -> {
                    // The text endpoint rejects legacy-encoded source; fetch authoritative bytes and
                    // decode locally only when the failure is the Host's answer rather than a broken
                    // carrier. Retrying a timed-out request with another route cannot help.
                    if (TransportFailures.of(result.error) != null) result
                    else when (val raw = api.workspaceFilesReadAll(sessionId, safePath)) {
                        is RpcResult.Err -> result
                        is RpcResult.Ok -> RpcResult.Ok(legacyTextPage(raw.value, offset))
                    }
                }
            }
        }
    }

    /**
     * Rebuild a text page from the complete bytes of a file the UTF-8 text route refused.
     *
     * The whole decoded file is in hand, so the page runs to the end and reports EOF. This also
     * keeps paging away from the UTF-8-only text route, which would reject every next page.
     */
    private fun legacyTextPage(raw: WorkspaceFileBytes, offset: Int): WorkspaceFileText {
        val allLines = workspaceFileLines(decodeWorkspaceText(raw.bytesData()))
        val start = (offset - 1).coerceIn(0, allLines.size)
        val pageLines = allLines.subList(start, allLines.size)
        return WorkspaceFileText(
            absolutePath = raw.absolutePath,
            version = raw.version,
            bytes = raw.bytes,
            offset = if (pageLines.isEmpty()) 1 else start + 1,
            text = pageLines.joinToString("\n"),
            lines = pageLines.size,
            eof = true,
        )
    }

    fun loadNextPreviewPage(workspaceKey: String, sessionId: String, path: String) {
        val safePath = validWorkspaceFilePath(path) ?: return
        val api = connectionManager.connectedApi
        val state = _state.value
        if (!state.canLoadNextPreviewPage(sessionId, safePath, hasApi = api != null)) return
        val current = state.preview as PreviewState.Text
        _state.value = state.copy(previewLoadingMore = true)
        // Append in the same mode the preview was opened in: a Markdown source-line page keeps
        // its line list, while a rendered Markdown page keeps whole text.
        readPreview(
            workspaceKey,
            sessionId,
            safePath,
            append = true,
            keepWholeText = isMarkdownPreviewPath(safePath) && !state.previewSourceLines,
            api = api,
            onFinished = {
                _state.value = _state.value.copy(previewLoadingMore = false)
            },
        ) { api ->
            api.workspaceFilesRead(
                sessionId,
                safePath,
                offset = current.value.offset + current.value.lines,
                limit = PREVIEW_PAGE_LINES,
            )
        }
    }

    fun readBytes(workspaceKey: String, sessionId: String, path: String) {
        val safePath = validWorkspaceFilePath(path) ?: return
        readPreview(workspaceKey, sessionId, safePath) { api -> api.workspaceFilesReadAll(sessionId, safePath) }
    }

    private fun <T> readPreview(
        workspaceKey: String,
        sessionId: String,
        path: String,
        append: Boolean = false,
        keepWholeText: Boolean = true,
        api: DshApiClient? = connectionManager.connectedApi,
        onFinished: () -> Unit = {},
        request: suspend (DshApiClient) -> RpcResult<T>,
    ) {
        val serial = previewFence.next()
        previewJob?.cancel()
        val activeApi = api ?: return
        if (!append) _state.value = _state.value.copy(
            preview = PreviewState.Loading,
            previewPath = path,
            previewSessionId = sessionId,
            previewLoadingMore = false,
            previewPageError = null,
        )
        previewJob = scope.launch {
            try {
                when (val result = request(activeApi)) {
                    is RpcResult.Ok -> previewFence.runIfCurrent(serial) {
                        updateIfCurrent(workspaceKey) {
                            copy(
                                preview = if (append) appendPreview(preview, previewValue(result.value, keepWholeText), keepWholeText) else previewValue(result.value, keepWholeText),
                                previewPageError = null,
                            )
                        }
                    }
                    is RpcResult.Err -> previewFence.runIfCurrent(serial) {
                        updateIfCurrent(workspaceKey) { withPreviewError(result.error, append) }
                    }
                }
            } finally {
                previewFence.runIfCurrent(serial, onFinished)
            }
        }
    }

    private fun appendPreview(existing: PreviewState?, next: PreviewState, keepWholeText: Boolean): PreviewState = when {
        existing is PreviewState.Text && next is PreviewState.Text -> PreviewState.Text(
            value = next.value.copy(
                version = existing.value.version,
                offset = existing.value.offset,
                // Markdown renders the whole document; code keeps only its line list so a long
                // file is not stored twice under both forms.
                text = if (keepWholeText) appendWorkspacePageText(existing.value.text, next.value.text) else "",
                lines = existing.value.lines + next.value.lines,
                eof = next.value.eof,
            ),
            displayLines = if (keepWholeText) PreviewLines.EMPTY else existing.displayLines.append(next.displayLines),
        )
        else -> next
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> previewValue(value: T, keepWholeText: Boolean): PreviewState = when (value) {
        is WorkspaceFileText ->
            if (keepWholeText) PreviewState.Text.forMarkdown(value) else PreviewState.Text.forCode(value)
        is WorkspaceFileBytes -> PreviewState.Bytes(value)
        else -> error("Unsupported workspace preview type: ${value!!::class}")
    }

    private data class TreeRequest(val key: DirectoryListRequest, val serial: Long)

    private fun updateIfCurrent(request: TreeRequest, transform: WorkspaceFilesState.() -> WorkspaceFilesState) {
        if (_state.value.workspaceKey == request.key.workspaceKey && treeRequest?.serial == request.serial) {
            _state.value = transform(_state.value)
        }
    }

    private fun updateIfCurrent(workspaceKey: String, transform: WorkspaceFilesState.() -> WorkspaceFilesState) {
        if (_state.value.workspaceKey == workspaceKey) _state.value = transform(_state.value)
    }

    private companion object {
        const val CACHE_TTL_MS = 30_000L
        const val PREVIEW_PAGE_LINES = 400
    }
}
