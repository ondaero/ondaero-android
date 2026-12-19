// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

/**
 * Task changes the hub has not confirmed yet, kept on the phone so that a task written with no hub, or offline,
 * survives a restart and reaches the hub once it is there.
 *
 * Each entry is a task id: `null` for a put (the task as it is on the phone now), or the deletion's stamp. The
 * hub tells every device of each change, this phone too; its word for an id, as new as the phone's change or
 * newer, confirms it. Last change wins, by `updated_ms`, as at the hub.
 */
object TaskOutbox {
    /** The hub's whole list (its welcome) beside the phone's unconfirmed changes: what to show, and what is still to send. */
    fun merge(
        server: List<Sync.Task>,
        local: List<Sync.Task>,
        pending: Map<String, Long?>,
        writableLists: Set<String>? = null,
    ): Pair<List<Sync.Task>, Map<String, Long?>> {
        val tasks = server.associateBy { it.id }.toMutableMap()
        val mine = local.associateBy { it.id }
        val still = LinkedHashMap<String, Long?>()
        for ((id, deletedMs) in pending) {
            val theirs = tasks[id]
            if (writableLists != null && !theirs?.listId.isNullOrEmpty() && theirs?.listId !in writableLists) continue
            if (deletedMs != null) {
                if (theirs == null) continue
                if (theirs.updatedMs < deletedMs) {
                    tasks.remove(id)
                    still[id] = deletedMs
                }
            } else {
                val task = mine[id] ?: continue
                // Reconnect may revoke the list or downgrade us to a viewer. Only a genuinely
                // unassigned task may use the legacy default destination.
                if (writableLists != null && !task.listId.isNullOrEmpty() && task.listId !in writableLists) continue
                if (theirs == null || task.updatedMs > theirs.updatedMs) {
                    tasks[id] = task
                    still[id] = null
                }
            }
        }
        return tasks.values.sortedBy { it.createdMs } to still
    }

    /** Whether the hub's put or delete of an id at `updatedMs` settles the phone's change to it. */
    fun settles(pending: Map<String, Long?>, local: List<Sync.Task>, id: String, updatedMs: Long): Boolean {
        if (id !in pending) return false
        val deletedMs = pending[id]
        val mine = deletedMs ?: local.firstOrNull { it.id == id }?.updatedMs ?: return true
        return updatedMs >= mine
    }
}
