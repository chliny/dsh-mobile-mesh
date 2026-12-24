package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.wire.dto.ScheduleCatalogEntry
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleSessionCreateSpec
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleTarget
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduleScreenTest {
    @Test fun expectedRecordOmitsCatalogBindingAndStatus() {
        val task = ScheduleCatalogEntry(
            id = "task-1", kind = "weekly", title = "Backup", prompt = "Back up files",
            scheduledAt = "2026-10-19T01:00:00.000Z", sessionId = "session-1", status = "active",
            time = "09:00:00.000", timeZone = "Asia/Shanghai", weekdays = listOf(1, 5),
        )
        val expected = task.expectedRecord()
        assertEquals("weekly", expected.getValue("kind").jsonPrimitive.content)
        assertEquals("Backup", expected.getValue("title").jsonPrimitive.content)
        assertFalse(expected.containsKey("status"))
        assertFalse(expected.containsKey("sessionId"))
        assertFalse(expected.containsKey("lastDelivery"))
        assertEquals("[1,5]", expected.getValue("weekdays").toString())
    }

    @Test fun dailyWeeklyAndCronRulesUseHostSelectorFields() {
        assertEquals("daily", scheduleTimingChange("daily", "09:00:00", "Asia/Shanghai", "")?.getValue("kind")?.jsonPrimitive?.content)
        val weekly = scheduleTimingChange("weekly", "09:00:00", "UTC", "5,1")!!
        assertEquals("[1,5]", (weekly.getValue("weekly") as kotlinx.serialization.json.JsonObject).getValue("weekdays").toString())
        assertEquals("cron", scheduleTimingChange("cron", "0 9 * * 1-5", "UTC", "")?.getValue("kind")?.jsonPrimitive?.content)
        assertEquals(null, scheduleTimingChange("weekly", "09:00:00", "UTC", "1,1"))
        assertEquals(null, scheduleTimingChange("every", "59", "UTC", ""))
    }

    @Test fun expectedRecordKeepsEveryRuleInterval() {
        val task = ScheduleCatalogEntry("task-2", "every", "Ping", "Check", "2026-10-19T01:00:00.000Z", "session-1", "inactive", everySeconds = 300)
        assertEquals(JsonPrimitive(300), task.expectedRecord().getValue("everySeconds"))
    }

    @Test fun systemBackUnwindsTheTaskPagesBeforeLeavingTheList() {
        assertEquals(ScheduleBackStep.CancelCreate, scheduleBackStep(creating = true, detailOpen = false))
        assertEquals(ScheduleBackStep.CloseDetail, scheduleBackStep(creating = false, detailOpen = true))
        // The catalog is the last page here: Back returns to the session list instead of exiting.
        assertEquals(ScheduleBackStep.LeaveScreen, scheduleBackStep(creating = false, detailOpen = false))
    }

    @Test fun editingAWorkspaceTargetEchoesTheHostCreateValues() {
        val current = ScheduleTarget(
            kind = "new_once",
            create = ScheduleSessionCreateSpec(workspaceId = "workspace-1", agentPreset = "standard"),
        )
        val changed = scheduleEditTarget(current, "new", null)
        assertEquals("new", changed.kind)
        assertEquals("workspace-1", changed.create?.workspaceId)
        assertEquals("standard", changed.create?.agentPreset)
        assertNull(changed.sessionId)

        val oldHost = scheduleEditTarget(ScheduleTarget("new_once"), "new", null)
        assertNull(oldHost.create)

        val session = scheduleEditTarget(current, "session", "session-2")
        assertEquals("session-2", session.sessionId)
        assertNull(session.create)
    }
}
