// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class TaskFieldsTest {
    private val zone = ZoneId.of("Europe/Kyiv")

    private fun task(json: String, old: Sync.Task? = null) = TaskFields.read(JSONObject(json), old)

    @Test
    fun readsTheNewFields() {
        val t = task("""{"id":"a","title":"Report","done":false,"created_ms":1,"updated_ms":2,"list_id":"work",
            "note":"n","due_date":"2026-12-18","due_time":null,"plan_day":"2026-12-17","remind_at_ms":500}""")
        assertEquals("work", t.listId)
        assertEquals("2026-12-18", t.dueDate)
        assertNull(t.dueTime)
        assertEquals("2026-12-17", t.planDay)
        assertEquals(500L, t.remindAtMs)
    }

    @Test
    fun anOlderHubDoesNotClearWhatItDoesNotKnow() {
        val mine = task("""{"id":"a","title":"Report","done":false,"created_ms":1,"updated_ms":2,"list_id":"work",
            "due_date":"2026-12-18","plan_day":"2026-12-17","remind_at_ms":500}""")
        // Protocol 2's seven fields only, the same due as before (none).
        val back = task("""{"id":"a","title":"Report","done":true,"done_at_ms":3,"created_ms":1,"updated_ms":3,
            "due_ms":null}""", mine)
        assertEquals(true, back.done)
        assertEquals("work", back.listId)
        assertEquals("2026-12-17", back.planDay)
        assertEquals(500L, back.remindAtMs)
        assertEquals("2026-12-18", back.dueDate)
    }

    @Test
    fun aMomentFromAnOlderDeviceBecomesADateAndTime() {
        val ms = TaskFields.moment("2026-12-18", "09:30", zone)!!
        assertEquals("2026-12-18" to "09:30", TaskFields.split(ms, zone))
    }

    @Test
    fun aDateAloneHasNoMoment() {
        assertNull(TaskFields.moment("2026-12-18", null, zone))
    }

    @Test
    fun whatThePhoneSendsReadsBackTheSame() {
        val t = Sync.Task("a", "Report", false, 1, 2, null, "work", "note", "2026-12-18", "10:00", "2026-12-17", 9)
        assertEquals(t, TaskFields.read(TaskFields.write(t), null))
    }
}
