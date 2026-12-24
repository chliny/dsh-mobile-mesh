package dev.dsh.mobile.mesh.ui.screens.main

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceFileDownloadActionTest {
    @Test
    fun `click action downloads a png instead of navigating to preview`() {
        assertEquals(
            WorkspaceFileAction.Download("shot.png"),
            workspaceFileAction("shot.png", "/repo"),
        )
        assertEquals(
            WorkspaceFileAction.Download("/repo/out/shot.png"),
            workspaceFileAction("/repo/out/shot.png", "/repo"),
        )
        assertEquals(
            WorkspaceFileAction.Download("docs/report.pdf"),
            workspaceFileAction("docs/report.pdf", "/repo"),
        )
    }

    @Test
    fun `click action keeps preview for text and ignores unsafe paths`() {
        assertEquals(
            WorkspaceFileAction.Preview("src/Main.kt"),
            workspaceFileAction("src/Main.kt", "/repo"),
        )
        assertEquals(
            WorkspaceFileAction.Preview("README.md"),
            workspaceFileAction("README.md", "/repo"),
        )
        assertEquals(WorkspaceFileAction.Ignore, workspaceFileAction("../secret.png", "/repo"))
        assertEquals(WorkspaceFileAction.Ignore, workspaceFileAction("/other/shot.png", "/repo"))
    }
}
