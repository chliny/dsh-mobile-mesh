package dev.dsh.mobile.mesh.data

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetSelectionPolicyTest {
    @Test
    fun `host projection decides once it is published`() {
        // A turn under a recorded preset fixes it, whatever `blank` says.
        assertFalse(agentPresetSelectable(mapOf("agentPresetSelectable" to JsonPrimitive(false)), blank = true))
        // A Session that records no preset stays selectable after its first turn.
        assertTrue(agentPresetSelectable(mapOf("agentPresetSelectable" to JsonPrimitive(true)), blank = false))
    }

    @Test
    fun `an older host without the projection falls back to blankness`() {
        assertTrue(agentPresetSelectable(emptyMap(), blank = true))
        assertFalse(agentPresetSelectable(emptyMap(), blank = false))
    }
}
