package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dsh.mobile.mesh.core.wire.dto.TimelineReport
import dev.dsh.mobile.mesh.core.wire.dto.TimelineReportSummary
import dev.dsh.mobile.mesh.core.wire.dto.TimelineTask
import dev.dsh.mobile.mesh.core.wire.dto.TimelineTree
import dev.dsh.mobile.mesh.core.wire.dto.TimelineView
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.data.TimelineDisplaySettings
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The Timeline entry beside Chat/Trajectory follows the Host's timeline projection, the floating
 * dock shows the active tree's weighted progress and toggles the Timeline view, and the view
 * renders task rows and timed reports.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TimelineUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `timeline chip appears beside chat and trajectory only while the plugin is enabled`() {
        val timelineAvailable = mutableStateOf(false)
        val trajectoryAvailable = mutableStateOf(true)
        var selected: ChatTab? = null
        compose.setContent {
            DshTheme {
                ChatTopBar(
                    title = "Session",
                    agentPresetLabel = null,
                    subagentCount = 0,
                    jobCount = 0,
                    detailsOpen = true,
                    tab = selected ?: ChatTab.Chat,
                    trajectoryAvailable = trajectoryAvailable.value,
                    timelineAvailable = timelineAvailable.value,
                    onOpenDrawer = {},
                    onOpenPresets = {},
                    onOpenSubagents = {},
                    onOpenJobs = {},
                    onOpenDetails = {},
                    onOpenFiles = {},
                    onOpenChanges = {},
                    onOpenTerminal = {},
                    terminalAvailable = false,
                    onTabChange = { selected = it },
                )
            }
        }
        compose.onAllNodesWithText("Timeline").assertCountEquals(0)
        compose.runOnIdle { timelineAvailable.value = true }
        compose.onNodeWithText("Timeline").performClick()
        compose.runOnIdle { assertEquals(ChatTab.Timeline, selected) }

        // With the code-work view off, Chat stays reachable beside the Timeline entry.
        compose.runOnIdle { trajectoryAvailable.value = false }
        compose.onNodeWithText("Chat").assertExists()
        compose.onNodeWithText("Timeline").assertExists()
        compose.onAllNodesWithText("Trajectory").assertCountEquals(0)
    }

    @Test
    fun `floating timeline bar shows the active tree and toggles the timeline view`() {
        val tree = TimelineTree(
            id = "tree-1",
            title = "Ship timeline",
            tasks = listOf(
                TimelineTask(id = "a", status = "done", done = listOf(1.0, 1.0)),
                TimelineTask(id = "b", status = "pending", done = listOf(0.0, 1.0)),
            ),
        )
        var clicks = 0
        compose.setContent {
            DshTheme {
                TimelineDock(tree = tree, showingTimeline = false, onToggle = { clicks++ })
            }
        }
        compose.onNodeWithText("Ship timeline").assertExists()
        compose.onNodeWithText("50.00%").assertExists()
        compose.onNodeWithText("Ship timeline").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun `timeline view shows task progress and switches to the timed reports`() {
        val view = TimelineView(
            trees = listOf(
                TimelineTree(
                    id = "tree-1",
                    title = "Ship timeline",
                    tasks = listOf(
                        TimelineTask(id = "a", title = "Inspect", status = "done", done = listOf(1.0, 1.0)),
                        TimelineTask(id = "b", title = "Ship UI", status = "active", done = listOf(1.0, 2.0)),
                    ),
                ),
            ),
            activeTreeId = "tree-1",
            reports = listOf(
                TimelineReport(
                    id = "report-1",
                    start = 1_760_000_000_000L,
                    end = 1_760_003_600_000L,
                    source = "model",
                    summary = TimelineReportSummary(
                        progress = listOf("UI half done"),
                        uncertainties = listOf("Theme choice"),
                    ),
                ),
            ),
        )
        compose.setContent {
            DshTheme {
                TimelineTab(view = view, listState = rememberLazyListState())
            }
        }
        compose.onNodeWithText("Ship timeline").assertExists()
        compose.onNodeWithText("75.00%").assertExists()
        compose.onNodeWithText("1/2 tasks done").assertExists()
        compose.onNodeWithText("Reports").performClick()
        compose.onNodeWithText("UI half done").assertExists()
        compose.onNodeWithText("Theme choice").assertExists()
    }

    @Test
    fun `floating timeline bar retires once the active tree is complete`() {
        val tree = TimelineTree(
            id = "tree-1",
            title = "Ship timeline",
            tasks = listOf(
                TimelineTask(id = "a", title = "Inspect", status = "done", done = listOf(1.0, 1.0)),
                TimelineTask(id = "b", title = "Ship", status = "done", done = listOf(1.0, 1.0)),
            ),
        )
        compose.setContent {
            DshTheme {
                TimelineDock(tree = tree, showingTimeline = false, onToggle = {})
            }
        }
        compose.onAllNodesWithText("Ship timeline").assertCountEquals(0)
        compose.onAllNodesWithText("100.00%").assertCountEquals(0)
    }

    @Test
    fun `floating timeline bar follows the plugin progress decimals`() {
        val tree = TimelineTree(
            id = "tree-1",
            title = "Ship timeline",
            tasks = listOf(
                TimelineTask(id = "a", status = "done", done = listOf(1.0, 1.0)),
                TimelineTask(id = "b", status = "active", done = listOf(1.0, 2.0)),
            ),
        )
        compose.setContent {
            DshTheme {
                TimelineDock(
                    tree = tree,
                    showingTimeline = false,
                    onToggle = {},
                    settings = TimelineDisplaySettings(progressDecimals = 1, segmentedProgress = false),
                )
            }
        }
        compose.onNodeWithText("75.0%").assertExists()
        compose.onAllNodesWithText("75.00%").assertCountEquals(0)
    }

    @Test
    fun `timeline display settings control progress decimals and the reports notice`() {
        val view = TimelineView(
            trees = listOf(
                TimelineTree(
                    id = "tree-1",
                    title = "Ship timeline",
                    tasks = listOf(
                        TimelineTask(id = "a", title = "Inspect", status = "done", done = listOf(1.0, 1.0)),
                        TimelineTask(id = "b", title = "Ship UI", status = "active", done = listOf(1.0, 2.0)),
                    ),
                ),
            ),
            activeTreeId = "tree-1",
            reports = listOf(
                TimelineReport(
                    id = "report-1",
                    start = 1_760_000_000_000L,
                    end = 1_760_003_600_000L,
                    source = "model",
                    summary = TimelineReportSummary(progress = listOf("Saved report")),
                ),
            ),
        )
        compose.setContent {
            DshTheme {
                TimelineTab(
                    view = view,
                    listState = rememberLazyListState(),
                    settings = TimelineDisplaySettings(progressDecimals = 0, segmentedProgress = false, reportsEnabled = false),
                )
            }
        }
        compose.onNodeWithText("75%").assertExists()
        compose.onAllNodesWithText("75.00%").assertCountEquals(0)
        compose.onNodeWithText("Reports").performClick()
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.timeline_reports_disabled))
            .assertExists()
        compose.onNodeWithText("Saved report").assertExists()
    }
}
