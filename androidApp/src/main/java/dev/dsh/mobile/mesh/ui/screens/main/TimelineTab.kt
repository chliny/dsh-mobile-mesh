package dev.dsh.mobile.mesh.ui.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.TimelineReport
import dev.dsh.mobile.mesh.core.wire.dto.TimelineTask
import dev.dsh.mobile.mesh.core.wire.dto.TimelineTree
import dev.dsh.mobile.mesh.core.wire.dto.TimelineView
import dev.dsh.mobile.mesh.data.TimelineDisplaySettings
import dev.dsh.mobile.mesh.ui.components.StateDot
import dev.dsh.mobile.mesh.ui.components.StateDotState
import dev.dsh.mobile.mesh.ui.components.StatusBadge
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import dev.dsh.mobile.mesh.ui.theme.statusColors
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private enum class TimelinePane { Tasks, Reports }

/** One visible task row after applying the current collapse state. */
private data class TimelineTaskRow(
    val task: TimelineTask,
    val depth: Int,
    val hasChildren: Boolean,
)

private data class TimelineLeafCounts(val done: Int, val total: Int)

/**
 * The session's Timeline view, ported from the Web timeline plugin's right-sidebar panel: the
 * active task tree's progress and task rows, plus the timed reports the Host saved.
 *
 * Everything comes from the Host's `timeline` projection; this screen only derives weighted
 * progress and status (the same rules as the plugin's Web client) and never edits the plan.
 */
@Composable
internal fun TimelineTab(
    view: TimelineView?,
    listState: LazyListState,
    settings: TimelineDisplaySettings = TimelineDisplaySettings(),
    modifier: Modifier = Modifier,
) {
    if (view == null) {
        Box(
            modifier = modifier.fillMaxSize().padding(DsSpacing.comfortable),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.timeline_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    var pane by rememberSaveable { mutableStateOf(TimelinePane.Tasks) }
    Column(modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = pane.ordinal) {
            Tab(
                selected = pane == TimelinePane.Tasks,
                onClick = { pane = TimelinePane.Tasks },
                text = { Text(stringResource(R.string.timeline_tasks)) },
            )
            Tab(
                selected = pane == TimelinePane.Reports,
                onClick = { pane = TimelinePane.Reports },
                text = { Text(stringResource(R.string.timeline_reports)) },
            )
        }
        when (pane) {
            TimelinePane.Tasks -> TimelineTasksPane(view = view, listState = listState, settings = settings)
            TimelinePane.Reports -> TimelineReportsPane(view = view, listState = listState, settings = settings)
        }
    }
}

@Composable
private fun TimelineTasksPane(
    view: TimelineView,
    listState: LazyListState,
    settings: TimelineDisplaySettings,
) {
    var selectedTreeId by remember { mutableStateOf("") }
    var collapsedIds by remember { mutableStateOf(emptySet<String>()) }
    var expandedTaskId by remember { mutableStateOf<String?>(null) }
    val tree = view.trees.firstOrNull { it.id == selectedTreeId }
        ?: view.trees.firstOrNull { it.id == view.activeTreeId }
        ?: view.trees.firstOrNull()
    val tasks = tree?.tasks.orEmpty()
    val measures = remember(tasks, settings.segmentedProgress) {
        measureTimelineTasks(tasks, withParts = settings.segmentedProgress)
    }
    val priorities = remember(tasks) { timelinePriorities(tasks) }
    val rows = remember(tasks, collapsedIds) { flattenedTimelineRows(tasks, collapsedIds) }
    val leaves = remember(tasks) { timelineLeafCounts(tasks) }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (tree == null) {
            item(key = "empty") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(R.string.timeline_empty_tasks),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.timeline_plan_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            if (view.trees.size > 1) {
                item(key = "tree-picker") {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        view.trees.forEach { candidate ->
                            FilterChip(
                                selected = candidate.id == tree.id,
                                onClick = {
                                    selectedTreeId = candidate.id
                                    expandedTaskId = null
                                },
                                label = {
                                    Text(candidate.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                            )
                        }
                    }
                }
            }
            item(key = "overview-${tree.id}") {
                TimelineOverview(
                    tree = tree,
                    overall = measures[null],
                    leaves = leaves,
                    decimals = settings.progressDecimals,
                )
            }
            items(rows, key = { it.task.id }) { row ->
                TimelineTaskItem(
                    row = row,
                    measure = measures[row.task.id],
                    priority = priorities[row.task.id],
                    decimals = settings.progressDecimals,
                    expanded = expandedTaskId == row.task.id,
                    collapsed = row.task.id in collapsedIds,
                    onToggleCollapse = {
                        collapsedIds = if (row.task.id in collapsedIds) {
                            collapsedIds - row.task.id
                        } else {
                            collapsedIds + row.task.id
                        }
                    },
                    onToggleDetails = {
                        expandedTaskId = if (expandedTaskId == row.task.id) null else row.task.id
                    },
                )
            }
        }
    }
}

@Composable
private fun TimelineOverview(
    tree: TimelineTree,
    overall: TimelineMeasure?,
    leaves: TimelineLeafCounts,
    decimals: Int,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(tree.title, style = MaterialTheme.typography.titleMedium)
                    if (tree.description.isNotBlank()) {
                        Text(
                            tree.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TimelineStatusBadge(overall?.status ?: "pending")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TimelineProgressBar(
                    measure = overall,
                    modifier = Modifier.weight(1f).height(8.dp),
                )
                Text(
                    "${formatTimelineProgress(overall?.progress ?: 0.0, decimals)}%",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Text(
                stringResource(R.string.timeline_leaf_tasks, leaves.done, leaves.total),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TimelineTaskItem(
    row: TimelineTaskRow,
    measure: TimelineMeasure?,
    priority: String?,
    decimals: Int,
    expanded: Boolean,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onToggleDetails: () -> Unit,
) {
    val task = row.task
    val status = measure?.status ?: task.status
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onToggleDetails)
            .padding(start = (row.depth * 16).dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (row.hasChildren) {
                IconButton(onClick = onToggleCollapse, modifier = Modifier.size(28.dp)) {
                    Icon(
                        if (collapsed) Icons.AutoMirrored.Filled.KeyboardArrowRight
                        else Icons.Filled.KeyboardArrowDown,
                        contentDescription = stringResource(
                            if (collapsed) R.string.timeline_show_subtasks else R.string.timeline_hide_subtasks,
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                StateDot(timelineDotState(status), size = 10.dp)
            }
        }
        Column(
            modifier = Modifier.weight(1f).padding(start = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                if (priority != null) TimelinePriorityBadge(priority)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TimelineStatusBadge(status)
                TimelineProgressBar(
                    measure = measure,
                    modifier = Modifier.weight(1f).height(6.dp),
                )
                Text(
                    "${formatTimelineProgress(measure?.progress ?: 0.0, decimals)}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (task.note.isNotBlank()) {
                Text(
                    task.note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                if (task.description.isNotBlank()) {
                    Text(
                        task.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (task.details.isNotBlank()) {
                    Text(task.details, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun TimelineStatusBadge(status: String) {
    val container = when (status) {
        "done" -> statusColors.successContainer
        "active" -> MaterialTheme.colorScheme.primaryContainer
        "blocked" -> statusColors.warningContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val content = when (status) {
        "done" -> MaterialTheme.colorScheme.onSurface
        "active" -> MaterialTheme.colorScheme.onPrimaryContainer
        "blocked" -> statusColors.warningText
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    StatusBadge(
        text = stringResource(timelineStatusLabel(status)),
        containerColor = container,
        contentColor = content,
    )
}

@Composable
private fun TimelinePriorityBadge(priority: String) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Text(
            priority,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private fun timelineDotState(status: String): StateDotState = when (status) {
    "active" -> StateDotState.Running
    "done" -> StateDotState.Done
    "blocked" -> StateDotState.Warning
    else -> StateDotState.Idle
}

private fun timelineStatusLabel(status: String): Int = when (status) {
    "active" -> R.string.timeline_status_active
    "paused" -> R.string.timeline_status_paused
    "blocked" -> R.string.timeline_status_blocked
    "done" -> R.string.timeline_status_done
    else -> R.string.timeline_status_pending
}

/** Flatten the visible, non-retired task hierarchy into depth-first rows. */
private fun flattenedTimelineRows(tasks: List<TimelineTask>, collapsed: Set<String>): List<TimelineTaskRow> {
    val active = tasks.filter { it.status != "retired" }
    val children = active.groupBy { it.parent }
    val rows = ArrayList<TimelineTaskRow>()
    val visited = HashSet<String>()
    fun walk(task: TimelineTask, depth: Int) {
        if (!visited.add(task.id)) return
        val nested = children[task.id].orEmpty()
        rows += TimelineTaskRow(task = task, depth = depth, hasChildren = nested.isNotEmpty())
        if (task.id !in collapsed) nested.forEach { walk(it, depth + 1) }
    }
    children[null].orEmpty().forEach { walk(it, 0) }
    return rows
}

/** Completed and total leaf tasks (tasks that are nobody's parent), as the Web counts them. */
private fun timelineLeafCounts(tasks: List<TimelineTask>): TimelineLeafCounts {
    val active = tasks.filter { it.status != "retired" }
    val parentIds = active.mapNotNull { it.parent }.toSet()
    val leaves = active.filter { it.id !in parentIds }
    return TimelineLeafCounts(done = leaves.count { it.status == "done" }, total = leaves.size)
}

@Composable
private fun TimelineReportsPane(
    view: TimelineView,
    listState: LazyListState,
    settings: TimelineDisplaySettings,
) {
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    val reports = remember(view.reports) {
        view.reports.filter { it.source != "no-activity" }.sortedByDescending { it.end }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!settings.reportsEnabled) {
            item(key = "reports-disabled") {
                Text(
                    stringResource(R.string.timeline_reports_disabled),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!view.error.isNullOrBlank()) {
            item(key = "error") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        "${stringResource(R.string.timeline_report_failed)} ${view.error}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
        if (reports.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.timeline_empty_reports),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
        items(reports, key = { it.id }) { report ->
            TimelineReportCard(report = report, locale = locale)
        }
    }
}

@Composable
private fun TimelineReportCard(report: TimelineReport, locale: Locale) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                reportRange(report, locale),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (report.summary.progress.isNotEmpty()) {
                Text(
                    stringResource(R.string.timeline_progress),
                    style = MaterialTheme.typography.labelMedium,
                )
                report.summary.progress.forEach { TimelineReportLine(it) }
            }
            if (report.summary.uncertainties.isNotEmpty()) {
                Text(
                    stringResource(R.string.timeline_report_uncertainties),
                    style = MaterialTheme.typography.labelMedium,
                )
                report.summary.uncertainties.forEach { TimelineReportLine(it) }
            }
            if (report.summary.userActions.isNotEmpty()) {
                Text(
                    stringResource(R.string.timeline_report_user_actions),
                    style = MaterialTheme.typography.labelMedium,
                )
                report.summary.userActions.forEach { TimelineReportLine(it) }
            }
        }
    }
}

@Composable
private fun TimelineReportLine(line: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("•", style = MaterialTheme.typography.bodySmall)
        Text(line, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

private fun reportRange(report: TimelineReport, locale: Locale): String {
    val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale)
    return "${format.format(Date(report.start))} – ${format.format(Date(report.end))}"
}

/**
 * The floating Timeline bar above the composer, ported from the Web's TaskDock: the active task
 * tree's title, weighted segmented progress, percentage, and a tap target that switches between
 * the conversation and the Timeline tab.
 */
@Composable
internal fun TimelineDock(
    tree: TimelineTree,
    showingTimeline: Boolean,
    onToggle: () -> Unit,
    settings: TimelineDisplaySettings = TimelineDisplaySettings(),
    modifier: Modifier = Modifier,
) {
    val measure = remember(tree.tasks, settings.segmentedProgress) {
        measureTimelineTasks(tree.tasks, withParts = settings.segmentedProgress)[null]
    }
    // The floating bar belongs to work in progress: once the active tree is entirely done it
    // retires on its own, while the Timeline tab keeps the record.
    if (measure?.status == "done") return
    val actionLabel = stringResource(if (showingTimeline) R.string.timeline_hide else R.string.timeline_open)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .clickable(onClickLabel = actionLabel, role = Role.Button, onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        tree.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${formatTimelineProgress(measure?.progress ?: 0.0, settings.progressDecimals)}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TimelineProgressBar(
                    measure = measure,
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                )
            }
            Icon(
                if (showingTimeline) Icons.Filled.Close else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Segmented weighted progress: completed, active, pending, and blocked shares from the Host's
 * task tree, matching the Web bar's status colours with the app's Material 3 status palette.
 */
@Composable
internal fun TimelineProgressBar(
    measure: TimelineMeasure?,
    modifier: Modifier = Modifier,
) {
    val progress = (measure?.progress ?: 0.0).coerceIn(0.0, 1.0)
    val parts = measure?.parts
    val status = measure?.status ?: "pending"
    val track = MaterialTheme.colorScheme.surfaceVariant
    val done = statusColors.success
    val active = statusColors.running
    val blocked = statusColors.warning
    val single = when (status) {
        "done" -> done
        "active" -> active
        "blocked" -> blocked
        else -> MaterialTheme.colorScheme.outline
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(track)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress.toFloat(), 0f..1f) },
    ) {
        if (parts != null) {
            Row(Modifier.fillMaxSize()) {
                listOf(
                    parts.done to done,
                    parts.active to active,
                    parts.pending to Color.Transparent,
                    parts.blocked to blocked,
                ).forEach { (fraction, color) ->
                    val weight = fraction.coerceAtLeast(0.0).toFloat()
                    if (weight > 0f) {
                        Box(Modifier.weight(weight).fillMaxHeight().background(color))
                    }
                }
            }
        } else if (progress > 0.0) {
            Box(
                Modifier.fillMaxWidth(progress.toFloat()).fillMaxHeight().background(single),
            )
        }
    }
}
