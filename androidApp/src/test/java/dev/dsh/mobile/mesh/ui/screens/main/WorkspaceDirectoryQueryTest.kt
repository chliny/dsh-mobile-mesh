package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.wire.dto.DirectoryEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The new-workspace picker's single field must tell a folder search apart from a directory path the
 * Host can list, and keep the opened directory's children visible while that path still fills it.
 * `directoryPicker/list` takes fully qualified paths only, and a `~` path never matches a child's
 * absolute path, so both halves of that rule are user-visible.
 */
class WorkspaceDirectoryQueryTest {
    private fun entry(name: String) = DirectoryEntry(
        name = name,
        path = "/home/me/proj/$name",
        hidden = false,
    )

    @Test
    fun `absolute paths resolve without client rewriting`() {
        assertEquals(
            WorkspaceDirectoryQuery.Path("/home/me/proj", "/home/me/proj"),
            classifyWorkspaceDirectoryQuery("/home/me/proj", "/home/me"),
        )
        assertEquals(
            WorkspaceDirectoryQuery.Path("C:\\work", "C:\\work"),
            classifyWorkspaceDirectoryQuery("C:\\work", "C:\\Users\\me"),
        )
        assertEquals(
            WorkspaceDirectoryQuery.Path("\\\\server\\share", "\\\\server\\share"),
            classifyWorkspaceDirectoryQuery("\\\\server\\share", "C:\\Users\\me"),
        )
    }

    @Test
    fun `tilde opens the host home`() {
        assertEquals(
            WorkspaceDirectoryQuery.Path("~", "/home/me"),
            classifyWorkspaceDirectoryQuery("~", "/home/me"),
        )
        assertEquals(
            WorkspaceDirectoryQuery.Path("~/proj", "/home/me/proj"),
            classifyWorkspaceDirectoryQuery("  ~/proj  ", "/home/me"),
        )
        assertEquals(
            WorkspaceDirectoryQuery.Path("~\\proj", "C:\\Users\\me\\proj"),
            classifyWorkspaceDirectoryQuery("~\\proj", "C:\\Users\\me"),
        )
    }

    @Test
    fun `relative paths are reported instead of sent to the host`() {
        assertEquals(
            WorkspaceDirectoryQuery.UnresolvedPath,
            classifyWorkspaceDirectoryQuery("foo/bar", "/home/me"),
        )
        assertEquals(
            WorkspaceDirectoryQuery.UnresolvedPath,
            classifyWorkspaceDirectoryQuery("./src", "/home/me"),
        )
        assertEquals(
            WorkspaceDirectoryQuery.UnresolvedPath,
            classifyWorkspaceDirectoryQuery("..", "/home/me"),
        )
        assertEquals(
            WorkspaceDirectoryQuery.Search,
            classifyWorkspaceDirectoryQuery("proj", "/home/me"),
        )
    }

    @Test
    fun `a resolved path keeps the opened directory's children visible`() {
        val entries = listOf(entry("src"), entry("docs"))
        assertEquals(
            entries,
            filterWorkspaceDirectoryEntries(entries, "~/proj", "~/proj"),
        )
        assertEquals(
            listOf(entries.first()),
            filterWorkspaceDirectoryEntries(entries, "src", "~/proj"),
        )
    }
}
