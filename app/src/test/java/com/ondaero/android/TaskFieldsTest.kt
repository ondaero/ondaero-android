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

    private val ny = ZoneId.of("America/New_York")

    private fun at(text: String) = java.time.LocalDateTime.parse(text).atZone(ny).toInstant().toEpochMilli()

    @Test fun aDailyReminderKeepsItsHourAcrossTheClockChange() {
        assertEquals(at("2026-03-08T10:00"), TaskFields.nextReminder(at("2026-03-07T10:00"), "daily", at("2026-03-07T10:00"), ny))
    }

    @Test fun aMonthlyReminderOnThe31stFallsToTheLastDay() {
        assertEquals(at("2026-02-28T09:00"), TaskFields.nextReminder(at("2026-01-31T09:00"), "monthly", at("2026-01-31T09:00"), ny))
    }

    @Test fun aLongMissedReminderComesNextInTheFuture() {
        assertEquals(at("2026-12-17T08:00"), TaskFields.nextReminder(at("2026-12-01T08:00"), "daily", at("2026-12-16T09:00"), ny))
    }

    @Test fun noRepeatNoNext() {
        assertNull(TaskFields.nextReminder(at("2026-12-01T08:00"), "hourly", 0, ny))
    }

    @Test fun theRepeatIsReadAndWritten() {
        val task = TaskFields.read(JSONObject("""{"id":"a","title":"t","remind_repeat":"weekly"}"""), null)
        assertEquals("weekly", task.remindRepeat)
        assertEquals("weekly", TaskFields.write(task).getString("remind_repeat"))
        assertNull(TaskFields.read(JSONObject("""{"id":"a","remind_repeat":"often"}"""), null).remindRepeat)
    }

    @Test fun theTeamFieldsAreReadAndWrittenAndFilesNeverSent() {
        val json = JSONObject("""{"id":"a","title":"t","pinned":true,"tags":["work","x"],
            "subtasks":[{"id":"s2","title":"b","done":true,"position":1},{"id":"s1","title":"a","done":false,"position":0}],
            "assignee_ids":["p1"],"attachments":[{"id":"f","name":"n.pdf","size":10,"mime":"application/pdf","created_ms":1,"by":"p1"}]}""")
        val task = TaskFields.read(json, null)
        assertEquals(true, task.pinned)
        assertEquals(listOf("work", "x"), task.tags)
        assertEquals(listOf("s1", "s2"), task.subtasks.map { it.id })
        assertEquals(listOf("p1"), task.assigneeIds)
        assertEquals("n.pdf", task.attachments.single().name)
        val out = TaskFields.write(task)
        assertEquals(false, out.has("attachments"))
        assertEquals("p1", out.getJSONArray("assignee_ids").getString(0))
        assertEquals(2, out.getJSONArray("subtasks").length())
    }

    @Test fun anOlderHubKeepsTheTeamFields() {
        val old = TaskFields.read(JSONObject("""{"id":"a","title":"t","pinned":true,"tags":["w"]}"""), null)
        val again = TaskFields.read(JSONObject("""{"id":"a","title":"t2","done":true}"""), old)
        assertEquals(true, again.pinned)
        assertEquals(listOf("w"), again.tags)
    }
}
