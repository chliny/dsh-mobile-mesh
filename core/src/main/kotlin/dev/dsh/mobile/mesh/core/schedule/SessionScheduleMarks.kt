package dev.dsh.mobile.mesh.core.schedule

import dev.dsh.mobile.mesh.core.wire.dto.ScheduleCatalogEntry

/**
 * Enabled automation tasks per Session they deliver into, keyed by Session id.
 *
 * The Session list shows one clock mark for a Session the Host currently delivers tasks into, so
 * this folds the Host catalog the same way the Web sidebar does: only an enabled task with a fixed
 * delivery Session counts. A paused or ended task delivers nothing, and a `new` target receives a
 * fresh Session per delivery, so neither binds a row. A `new_once` task counts once the Host has
 * reserved its Session, and Hosts before 0.2.2 name that Session in `sessionId` instead of
 * `target` — [ScheduleCatalogEntry.deliverySessionId] reads both generations.
 *
 * @returns Session id to enabled-task count, in catalog order.
 */
fun List<ScheduleCatalogEntry>.enabledTaskCountsByDeliverySession(): Map<String, Int> {
    val counts = LinkedHashMap<String, Int>()
    for (entry in this) {
        if (!entry.enabled) continue
        val sessionId = entry.deliverySessionId?.takeIf { it.isNotBlank() } ?: continue
        counts[sessionId] = (counts[sessionId] ?: 0) + 1
    }
    return counts
}
