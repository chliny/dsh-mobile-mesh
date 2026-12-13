package dev.dsh.mobile.mesh.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Whether the Host still lets this Session's agent preset change.
 *
 * Harness 0.3.0 publishes `agentPresetSelectable`: a turn that starts under a recorded preset
 * fixes it for good, while a Session whose log records no preset — one an importer or an SDK
 * profile wrote — stays selectable whatever turns it holds. Older Hosts publish no such projection
 * and accepted a choice only while the Session was blank, so `blank` is the fallback there.
 * @param projections the Session's current projection values.
 * @param blank whether the Session has no started turn, used when the projection is absent.
 * @returns true when a preset may still be chosen.
 */
internal fun agentPresetSelectable(projections: Map<String, JsonElement>, blank: Boolean): Boolean =
    (projections["agentPresetSelectable"] as? JsonPrimitive)?.booleanOrNull ?: blank
