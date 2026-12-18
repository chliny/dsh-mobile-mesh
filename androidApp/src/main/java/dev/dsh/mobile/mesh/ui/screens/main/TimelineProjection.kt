package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.wire.decodeFromJsonElement
import dev.dsh.mobile.mesh.core.wire.dto.TimelineTask
import dev.dsh.mobile.mesh.core.wire.dto.TimelineView
import java.util.Locale
import kotlin.math.min
import kotlin.math.pow
import kotlinx.serialization.json.JsonElement

/**
 * Decode the Host's `timeline` projection view; null when the payload does not match the shape
 * this build knows. The projection key's presence is what marks the plugin enabled; a malformed
 * value degrades to no view rather than hiding the plugin or crashing the chat.
 */
internal fun parseTimelineView(element: JsonElement?): TimelineView? {
    if (element == null) return null
    return runCatching { decodeFromJsonElement(TimelineView.serializer(), element) }.getOrNull()
}

/** Weighted shares and leaf counts by displayed status, mirroring `ProgressParts` in `tasks.ts`. */
internal data class TimelineProgressParts(
    val done: Double = 0.0,
    val active: Double = 0.0,
    val pending: Double = 0.0,
    val blocked: Double = 0.0,
    val doneLeaves: Int = 0,
    val activeLeaves: Int = 0,
    val pendingLeaves: Int = 0,
    val blockedLeaves: Int = 0,
)

/**
 * One task's (or the virtual root's, key `null`) weighted progress, remaining duration in the
 * task's own units, and displayed status. Mirrors `measureAll` in the timeline plugin's
 * `tasks.ts` so the app's bars agree with the Web's.
 */
internal data class TimelineMeasure(
    val progress: Double,
    val remaining: Double?,
    val status: String,
    val parts: TimelineProgressParts? = null,
)

private fun remainderState(status: String): String =
    if (status == "active" || status == "blocked") status else "pending"

private fun leafProgress(task: TimelineTask): Double = when {
    task.status == "done" -> 1.0
    task.done.size < 2 || task.done[1] <= 0.0 -> 0.0
    else -> task.done[0] / task.done[1]
}

private fun leafParts(task: TimelineTask, progress: Double): TimelineProgressParts {
    val base = TimelineProgressParts(done = progress)
    return when (task.status) {
        "done" -> base.copy(doneLeaves = 1)
        else -> when (remainderState(task.status)) {
            "active" -> base.copy(active = 1.0 - progress, activeLeaves = 1)
            "blocked" -> base.copy(blocked = 1.0 - progress, blockedLeaves = 1)
            else -> base.copy(pending = 1.0 - progress, pendingLeaves = 1)
        }
    }
}

/**
 * Measure every non-retired task of one tree plus the virtual root (`null`), recursively. The
 * agent's stored `timeShare` weights sibling progress; explicit priorities do not affect progress.
 * A `done` group is exactly 100%; otherwise progress stays below 0.9999 so incomplete work never
 * reads as finished. Status precedence: all done, any active, any blocked, any paused, pending.
 */
internal fun measureTimelineTasks(
    tasks: List<TimelineTask>,
    withParts: Boolean = true,
): Map<String?, TimelineMeasure> {
    val children = HashMap<String?, MutableList<TimelineTask>>()
    for (task in tasks) {
        if (task.status == "retired") continue
        children.getOrPut(task.parent) { mutableListOf() }.add(task)
    }
    val result = HashMap<String?, TimelineMeasure>()
    fun visit(id: String?, mode: String): TimelineMeasure? {
        val rows = children[id] ?: return null
        if (rows.isEmpty()) return null
        val values = rows.map { task ->
            val child = visit(task.id, task.mode)
            val progress = child?.progress ?: leafProgress(task)
            val remaining = child?.remaining ?: if (task.status == "done") 0.0 else task.remaining
            val status = child?.status ?: task.status
            val parts = if (!withParts) {
                null
            } else {
                child?.parts ?: leafParts(task, progress)
            }
            val value = TimelineMeasure(progress, remaining, status, parts)
            result[task.id] = value
            task to value
        }
        val largest = rows.maxOf { it.timeShare }.takeIf { it > 0.0 } ?: 1.0
        val total = values.sumOf { (task, _) -> task.timeShare / largest }
        val states = values.map { it.second.status }
        val status = when {
            states.all { it == "done" } -> "done"
            "active" in states -> "active"
            "blocked" in states -> "blocked"
            "paused" in states -> "paused"
            else -> "pending"
        }
        val progress = if (status == "done") {
            1.0
        } else {
            min(0.9999, values.sumOf { (task, value) -> (task.timeShare / largest) * value.progress } / total)
        }
        val remaining = when {
            values.any { it.second.remaining == null } -> null
            mode == "parallel" -> values.maxOfOrNull { it.second.remaining ?: 0.0 } ?: 0.0
            else -> values.sumOf { it.second.remaining ?: 0.0 }
        }
        var parts: TimelineProgressParts? = null
        if (withParts) {
            var done = 0.0
            var active = 0.0
            var pending = 0.0
            var blocked = 0.0
            var doneLeaves = 0
            var activeLeaves = 0
            var pendingLeaves = 0
            var blockedLeaves = 0
            for ((task, value) in values) {
                val childParts = value.parts ?: continue
                val weight = (task.timeShare / largest) / total
                done += weight * childParts.done
                active += weight * childParts.active
                pending += weight * childParts.pending
                blocked += weight * childParts.blocked
                doneLeaves += childParts.doneLeaves
                activeLeaves += childParts.activeLeaves
                pendingLeaves += childParts.pendingLeaves
                blockedLeaves += childParts.blockedLeaves
            }
            // A finished group is exactly complete; otherwise scale the remaining shares to the
            // gap left by completed work without losing their relative proportions.
            done = progress
            val rest = active + pending + blocked
            if (rest == 0.0) {
                val remainder = 1.0 - progress
                when (remainderState(status)) {
                    "active" -> active = remainder
                    "blocked" -> blocked = remainder
                    else -> pending = remainder
                }
            } else {
                val scale = (1.0 - progress) / rest
                active *= scale
                pending *= scale
                blocked *= scale
            }
            parts = TimelineProgressParts(
                done = done,
                active = active,
                pending = pending,
                blocked = blocked,
                doneLeaves = doneLeaves,
                activeLeaves = activeLeaves,
                pendingLeaves = pendingLeaves,
                blockedLeaves = blockedLeaves,
            )
        }
        val measure = TimelineMeasure(progress, remaining, status, parts)
        result[id] = measure
        return measure
    }
    visit(null, "serial")
    return result
}

/** Effective priority per task: an explicit priority, else the nearest parent's, else null. */
internal fun timelinePriorities(tasks: List<TimelineTask>): Map<String, String?> {
    val byId = tasks.associateBy { it.id }
    val result = HashMap<String, String?>()
    val visiting = HashSet<String>()
    fun effective(task: TimelineTask): String? {
        if (task.id in result) return result[task.id]
        if (!visiting.add(task.id)) return task.priority
        val parent = task.parent?.let(byId::get)
        val priority = task.priority ?: parent?.let(::effective)
        visiting.remove(task.id)
        result[task.id] = priority
        return priority
    }
    for (task in tasks) effective(task)
    return result
}

/**
 * Progress percentage with at most [decimals] decimal places. Incomplete work never rounds up to
 * 100: the cap matches the Web's `formatProgress` (`100 - 10^-decimals`).
 */
internal fun formatTimelineProgress(value: Double, decimals: Int = 2): String {
    val digits = decimals.coerceIn(0, 6)
    val clamped = value.coerceIn(0.0, 1.0)
    val percent = clamped * 100.0
    val cap = if (value < 1.0) 100.0 - 10.0.pow(-digits) else 100.0
    return String.format(Locale.US, "%.${digits}f", min(percent, cap))
}
