package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.wire.dto.TimelineTask
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Timeline projection the Host publishes when the optional `@deepseek-ai/dsh-timeline`
 * plugin is enabled: the app must decode its view and derive the same weighted progress and
 * statuses the plugin's Web client shows, including group rollups and the incomplete cap.
 */
class TimelineProjectionTest {
    private val hostView = Json.parseToJsonElement(
        """{"trees":[{"id":"tree-1","title":"Ship timeline","description":"Bring timeline to Android",""" +
            """"createdAt":1000,"tasks":[""" +
            """{"id":"t1","parent":null,"title":"Inspect Web UI","description":"Read panel","status":"done","done":[1,1],"timeShare":1,"remaining":0,"mode":"serial","note":"","details":"","priority":null,"createdAt":1000,"updatedAt":1100},""" +
            """{"id":"g1","parent":null,"title":"Implement","description":"","status":"pending","done":[0,1],"timeShare":1,"remaining":null,"mode":"serial","note":"","details":"","priority":"P1","createdAt":1000,"updatedAt":1200},""" +
            """{"id":"t2","parent":"g1","title":"Core","description":"","status":"done","done":[1,1],"timeShare":1,"remaining":0,"mode":"serial","note":"","details":"","priority":"P0","createdAt":1000,"updatedAt":1200},""" +
            """{"id":"t3","parent":"g1","title":"UI","description":"","status":"active","done":[1,4],"timeShare":3,"remaining":30,"mode":"serial","note":"compose","details":"bars and tab","priority":null,"createdAt":1000,"updatedAt":1200},""" +
            """{"id":"t4","parent":null,"title":"Retired","description":"","status":"retired","done":[0,1],"timeShare":1,"remaining":null,"mode":"serial","note":"","details":"","priority":null,"createdAt":1000,"updatedAt":1200}]}],""" +
            """"annotations":[],"activeTreeId":"tree-1","reports":[{"id":"r1","level":1,"start":1760000000000,"end":1760003600000,""" +
            """"source":"model","toolCount":4,"covered":2,"summary":{"progress":["UI in progress"],"uncertainties":["Theme tokens"],"userActions":[]}}],"error":null}""",
    )

    @Test
    fun `weighted progress and status roll up from the host tree`() {
        val view = parseTimelineView(hostView)
        assertNotNull(view)
        val tree = view!!.trees.single()
        assertEquals("tree-1", view.activeTreeId)
        assertEquals("UI in progress", view.reports.single().summary.progress.single())

        val measures = measureTimelineTasks(tree.tasks, withParts = true)
        val group = measures["g1"]!!
        assertEquals(0.4375, group.progress, 1e-9)
        assertEquals("active", group.status)
        assertEquals(30.0, group.remaining!!, 1e-9)

        val root = measures[null]!!
        assertEquals(0.71875, root.progress, 1e-9)
        assertEquals("active", root.status)
        assertEquals(30.0, root.remaining!!, 1e-9)
        assertNull("a retired task is not measured or shown", measures["t4"])
        assertEquals(root.progress, root.parts!!.done, 1e-9)
        assertEquals(
            1.0,
            root.parts!!.done + root.parts!!.active + root.parts!!.pending + root.parts!!.blocked,
            1e-9,
        )
    }

    @Test
    fun `a done group is complete and an incomplete one stays below 100 percent`() {
        val done = measureTimelineTasks(listOf(TimelineTask(id = "done", status = "done")))[null]!!
        assertEquals("done", done.status)
        assertEquals(1.0, done.progress, 0.0)
        val almost = measureTimelineTasks(
            listOf(TimelineTask(id = "running", status = "active", done = listOf(0.99999, 1.0))),
        )[null]!!
        assertEquals("active", almost.status)
        assertTrue(almost.progress < 1.0)
        assertEquals("100.00", formatTimelineProgress(1.0))
        assertEquals("99.99", formatTimelineProgress(0.99999))
        assertEquals("50.00", formatTimelineProgress(0.5))
    }

    @Test
    fun `effective priority inherits from the parent unless the task names one`() {
        val tasks = listOf(
            TimelineTask(id = "g", priority = "P1"),
            TimelineTask(id = "inherited", parent = "g"),
            TimelineTask(id = "explicit", parent = "g", priority = "P0"),
        )
        val priorities = timelinePriorities(tasks)
        assertEquals("P1", priorities["inherited"])
        assertEquals("P0", priorities["explicit"])
    }

    @Test
    fun `a malformed timeline projection degrades to no view`() {
        assertNull(parseTimelineView(null))
        assertNull(parseTimelineView(Json.parseToJsonElement("""{"trees":"nope"}""")))
    }
}
