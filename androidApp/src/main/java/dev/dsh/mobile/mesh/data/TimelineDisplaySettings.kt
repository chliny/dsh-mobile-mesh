package dev.dsh.mobile.mesh.data

import dev.dsh.mobile.mesh.core.wire.dto.SettingsDescribeValue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Display preferences the optional Timeline plugin publishes in its settings namespace
 * (`timeline-experimental`; upstream `packages/experimental/timeline/src/config.ts`).
 *
 * The defaults are the plugin's own schema defaults, so an older Host or a namespace that is not
 * yet in `settings.describe` keeps the Web's default presentation.
 */
data class TimelineDisplaySettings(
    /** Decimal places shown for progress; the plugin offers 0..3, default 2. */
    val progressDecimals: Int = 2,
    /** Completed/active/pending/blocked shares on the bar (true) or one status-coloured fill. */
    val segmentedProgress: Boolean = true,
    /** Whether the Host generates new timed reports; saved reports stay readable when off. */
    val reportsEnabled: Boolean = true,
) {
    companion object {
        /** Settings namespace the plugin registers as its loader entry id. */
        internal const val NAMESPACE = "timeline-experimental"
    }
}

/** Read the Timeline plugin's display settings; absent or malformed fields keep the defaults. */
internal fun timelineDisplaySettingsOf(describe: SettingsDescribeValue): TimelineDisplaySettings {
    val section = describe.namespaces.firstOrNull { it.ns == TimelineDisplaySettings.NAMESPACE }?.value as? JsonObject
        ?: return TimelineDisplaySettings()
    return TimelineDisplaySettings(
        progressDecimals = ((section["progressDecimals"] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
            ?: 2).coerceIn(0, 3),
        segmentedProgress = (section["segmentedProgress"] as? JsonPrimitive)?.booleanOrNull ?: true,
        reportsEnabled = (section["reportsEnabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
    )
}
