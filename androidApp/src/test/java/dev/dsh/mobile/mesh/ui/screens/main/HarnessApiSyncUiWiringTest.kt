package dev.dsh.mobile.mesh.ui.screens.main

import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the UI entry points that the 0.4.0-alpha.1 wire additions are wired into. */
class HarnessApiSyncUiWiringTest {
    private fun source(path: String): String = java.io.File("src/main/java/dev/dsh/mobile/mesh/$path").readText()

    @Test
    fun `workspace header opens the environment-aware edit dialog`() {
        val drawer = source("ui/screens/main/ChatListDrawer.kt")
        assertTrue(drawer.contains("var editing by remember"))
        assertTrue(drawer.contains("if (editing) {\n        EditWorkspaceDialog("))
        assertTrue(drawer.contains("onEdit = {"))
        assertTrue(drawer.contains("chatlist_workspace_edit"))

        val dialog = source("ui/screens/main/WorkspaceEditDialog.kt")
        assertTrue(dialog.contains("store.renameWorkspace"))
        assertTrue(dialog.contains("store.updateWorkspaceEnvironment"))
        assertTrue(dialog.contains("store.checkWorkspaceResources"))
        assertTrue(dialog.contains("WorkspaceDirectoryPickerDialog"))
    }

    @Test
    fun `queue job worktree model and schedule surfaces use the new fields and actions`() {
        assertTrue(source("ui/screens/main/Docks.kt").contains("store.resumeQueue()"))
        assertTrue(source("ui/screens/main/Docks.kt").contains("chat_queue_resume_unsupported"))
        assertTrue(source("ui/screens/main/SheetJobs.kt").contains("job.description"))
        assertTrue(source("ui/screens/main/ForgeWorktreeDock.kt").contains("WorktreeBackend.WORKTREE_UI"))
        assertTrue(source("ui/screens/main/ForgeWorktreeDock.kt").contains("forge_worktree_fetch"))
        assertTrue(source("ui/screens/main/ScheduleScreen.kt").contains("scheduleEditTarget("))
        assertTrue(source("ui/screens/main/ScheduleScreen.kt").contains("schedule_workspace_deleted"))
        assertTrue(source("ui/screens/settings/HostModelsSettings.kt").contains("AuxiliaryPreferenceRow("))
        assertTrue(source("ui/screens/settings/HostModelsSettings.kt").contains("saveAuxiliaryModel("))
        assertTrue(source("ui/screens/settings/PluginBundleSettings.kt").contains("\"llm\" ->"))
    }
}
