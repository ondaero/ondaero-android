// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import java.time.Instant
import java.time.ZoneId

/** The shared tasks as the Tasks screen groups them, by this phone's day. */
object TaskLists {
    data class Sections(
        /** Open, due before today ends (late ones first). */
        val today: List<Sync.Task>,
        /** Open, due after today, soonest first. */
        val later: List<Sync.Task>,
        /** Open, with no due time, newest first. */
        val undated: List<Sync.Task>,
        /** Done, the latest first. */
        val done: List<Sync.Task>,
    )

    /** `tasks` grouped at `now` (this phone's clock); their due times are the hub's, `offsetMs` ahead of the phone. */
    fun sections(tasks: List<Sync.Task>, now: Long, offsetMs: Long, zone: ZoneId = ZoneId.systemDefault()): Sections {
        val unique = tasks.distinctBy { it.id }
        val todayEnds = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone)
            .toInstant().toEpochMilli()
        val (open, done) = unique.partition { !it.done }
        val (dated, undated) = open.partition { it.dueMs != null }
        val (today, later) = dated.sortedBy { it.dueMs }.partition { it.dueMs!! - offsetMs < todayEnds }
        return Sections(today, later, undated.sortedByDescending { it.createdMs }, done.sortedByDescending { it.updatedMs })
    }
}
