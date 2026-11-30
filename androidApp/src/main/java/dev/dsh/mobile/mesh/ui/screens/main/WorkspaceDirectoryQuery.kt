package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.wire.dto.DirectoryEntry

/**
 * How long the picker waits after the last keystroke before it asks the Host to resolve a typed
 * directory path: a pause between path segments must not fire a request per character.
 */
internal const val WORKSPACE_PATH_RESOLVE_DELAY_MS = 400L

/** What the new-workspace picker's single field currently addresses. */
internal sealed interface WorkspaceDirectoryQuery {
    /** A folder name fragment: filter the listed level. */
    data object Search : WorkspaceDirectoryQuery

    /** An absolute directory path the Host can list; [query] is the trimmed field text. */
    data class Path(val query: String, val path: String) : WorkspaceDirectoryQuery

    /** A path form this picker cannot resolve: relative, or `~` while the Host home is unknown. */
    data object UnresolvedPath : WorkspaceDirectoryQuery
}

/**
 * Classify one picker query.
 *
 * `directoryPicker/list` accepts fully qualified paths only (`/…`, `C:\…`, `\\server\share…`), so
 * a relative path can never be resolved: the client does not know the Host process's cwd. `~` is
 * expanded here because the Host does not expand it and its home is already on the wire.
 */
internal fun classifyWorkspaceDirectoryQuery(raw: String, home: String?): WorkspaceDirectoryQuery {
    val query = raw.trim()
    if (query.isEmpty() || !looksLikePath(query)) return WorkspaceDirectoryQuery.Search
    val expanded = expandHome(query, home) ?: return WorkspaceDirectoryQuery.UnresolvedPath
    if (!isAbsoluteHostPath(expanded)) return WorkspaceDirectoryQuery.UnresolvedPath
    return WorkspaceDirectoryQuery.Path(query, expanded)
}

/**
 * Rows of the listed level for the current field text.
 *
 * While the field still shows the exact path that opened this level, it names the directory rather
 * than filtering it: a `~` path never occurs in a child's absolute path, so filtering would empty
 * the list right after a successful jump. Editing the text turns it back into a search.
 */
internal fun filterWorkspaceDirectoryEntries(
    entries: List<DirectoryEntry>,
    query: String,
    resolvedQuery: String?,
): List<DirectoryEntry> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty() || needle == resolvedQuery?.trim()?.lowercase()) return entries
    return entries.filter { it.name.lowercase().contains(needle) || it.path.lowercase().contains(needle) }
}

private fun looksLikePath(query: String): Boolean =
    query == "." || query == ".." ||
        query.startsWith("./") || query.startsWith("../") ||
        query == "~" || query.startsWith("~/") || query.startsWith("~\\") ||
        query.contains('/') || query.contains('\\')

/** The Host path a `~` query addresses; null when it needs a home the client does not have. */
private fun expandHome(query: String, home: String?): String? {
    val rest = when {
        query == "~" -> return home?.trim()?.takeIf { it.isNotEmpty() }
        query.startsWith("~/") || query.startsWith("~\\") -> query.substring(2)
        else -> return query
    }
    val homeDir = home?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val separator = if (homeDir.startsWith("/")) "/" else "\\"
    return homeDir.trimEnd('/', '\\') + separator + rest
}

private val DRIVE_ABSOLUTE = Regex("""^[A-Za-z]:[\\/]""")
private val UNC_ABSOLUTE = Regex("""^[\\/]{2}[^\\/]+[\\/]+[^\\/]+""")

/**
 * Whether [path] is fully qualified on either Host platform: POSIX-absolute, drive-qualified, or a
 * complete UNC share. Mirrors the Host's own `fullyQualified` fence; rooted drive-less forms are
 * not absolute there either.
 */
private fun isAbsoluteHostPath(path: String): Boolean =
    path.startsWith("/") || DRIVE_ABSOLUTE.containsMatchIn(path) || UNC_ABSOLUTE.containsMatchIn(path)
