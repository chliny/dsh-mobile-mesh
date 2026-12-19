package dev.dsh.mobile.mesh.data

import dev.dsh.mobile.mesh.core.wire.dto.SettingsDescribeValue
import dev.dsh.mobile.mesh.core.wire.dto.SettingsNamespaceView
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Timeline plugin's `timeline-experimental` settings shape the app's progress and reports UI. */
class TimelineDisplaySettingsTest {
    private fun describe(vararg sections: Pair<String, String>) = SettingsDescribeValue(
        writable = true,
        hasDocument = true,
        namespaces = sections.mapIndexed { index, (ns, value) ->
            SettingsNamespaceView(ns, Json.parseToJsonElement("{}"), Json.parseToJsonElement(value), applies = "live", revision = index.toLong())
        },
    )

    @Test
    fun `display settings read the timeline namespace instead of hardcoded defaults`() {
        val settings = timelineDisplaySettingsOf(
            describe("timeline-experimental" to """{"progressDecimals":0,"segmentedProgress":false,"reportsEnabled":false,"allowTodo":true}"""),
        )
        assertEquals(TimelineDisplaySettings(progressDecimals = 0, segmentedProgress = false, reportsEnabled = false), settings)
    }

    @Test
    fun `missing or malformed timeline settings keep the plugin defaults`() {
        assertEquals(TimelineDisplaySettings(), timelineDisplaySettingsOf(describe()))
        assertEquals(
            TimelineDisplaySettings(progressDecimals = 2, segmentedProgress = false, reportsEnabled = true),
            timelineDisplaySettingsOf(
                describe("timeline-experimental" to """{"progressDecimals":"unknown","segmentedProgress":false}"""),
            ),
        )
        assertEquals(
            TimelineDisplaySettings(progressDecimals = 3),
            timelineDisplaySettingsOf(describe("timeline-experimental" to """{"progressDecimals":9}""")),
        )
    }
}
