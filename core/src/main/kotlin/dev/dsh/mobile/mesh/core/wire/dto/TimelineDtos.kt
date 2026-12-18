package dev.dsh.mobile.mesh.core.wire.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The `timeline` Session projection of the optional `@deepseek-ai/dsh-timeline` plugin
 * (`packages/experimental/timeline/src/records.ts`, upstream baseline 0.3.0-rc.3).
 *
 * The Host registers the projection only while the plugin is enabled, so the key being present
 * in a Session's projection map is the app's capability signal. Everything here is display data:
 * statuses and progress are read-only and derived with the same weighting rules as the plugin's
 * own Web client.
 */
@Serializable
data class TimelineTask(
    @SerialName("id") val id: String,
    /** The containing task's id; null for a top-level task. */
    @SerialName("parent") val parent: String? = null,
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    /** `pending`, `active`, `paused`, `blocked`, `done`, or `retired`. */
    @SerialName("status") val status: String = "pending",
    /** Completed and total units the agent recorded; only a leaf's own progress uses it. */
    @SerialName("done") val done: List<Double> = listOf(0.0, 1.0),
    /** Relative effort among siblings; weighted progress uses it. */
    @SerialName("timeShare") val timeShare: Double = 1.0,
    @SerialName("remaining") val remaining: Double? = null,
    /** `serial` or `parallel`, deciding how child remaining durations combine. */
    @SerialName("mode") val mode: String = "serial",
    /** Short progress note from the agent. */
    @SerialName("note") val note: String = "",
    @SerialName("details") val details: String = "",
    /** User-assigned `P0`..`P3`; an explicit child priority overrides what a parent passes down. */
    @SerialName("priority") val priority: String? = null,
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("updatedAt") val updatedAt: Long = 0L,
)

@Serializable
data class TimelineTree(
    @SerialName("id") val id: String,
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("tasks") val tasks: List<TimelineTask> = emptyList(),
    @SerialName("createdAt") val createdAt: Long = 0L,
    @SerialName("lastTaskUpdate") val lastTaskUpdate: Long? = null,
)

/** Compact progress-check content of one timed report. */
@Serializable
data class TimelineReportSummary(
    @SerialName("progress") val progress: List<String> = emptyList(),
    @SerialName("uncertainties") val uncertainties: List<String> = emptyList(),
    @SerialName("userActions") val userActions: List<String> = emptyList(),
)

/** One interval or rollup report the Host's timeline keeps; `source` is `model` or `no-activity`. */
@Serializable
data class TimelineReport(
    @SerialName("id") val id: String,
    @SerialName("level") val level: Int = 0,
    @SerialName("start") val start: Long = 0L,
    @SerialName("end") val end: Long = 0L,
    @SerialName("source") val source: String = "model",
    @SerialName("toolCount") val toolCount: Int = 0,
    @SerialName("covered") val covered: Int = 0,
    @SerialName("summary") val summary: TimelineReportSummary = TimelineReportSummary(),
)

/**
 * The Host's timeline view (`viewSchema`). `annotations` and recovery state stay undecoded: the
 * app only presents trees and timed reports. `error` is the Host's own projection error text.
 */
@Serializable
data class TimelineView(
    @SerialName("trees") val trees: List<TimelineTree> = emptyList(),
    @SerialName("activeTreeId") val activeTreeId: String? = null,
    @SerialName("reports") val reports: List<TimelineReport> = emptyList(),
    @SerialName("error") val error: String? = null,
)
