// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmScheduleTest {
    private val zone = ZoneId.of("Europe/Kyiv")
    private val start = ZonedDateTime.of(2026, 3, 28, 9, 32, 0, 0, zone)
    private val at = start.toInstant().toEpochMilli()
    private val task = Sync.Task("example", "Daily", false, 1, 1, remindAtMs = at, remindRepeat = "daily")

    @Test
    fun dailyReminderKeepsWallTimeAcrossSummerTimeAndMissedDays() {
        for (days in listOf(1L, 4L)) {
            val now = start.plusDays(days - 1).plusMinutes(15).toInstant().toEpochMilli()
            assertEquals(start.plusDays(days).toInstant().toEpochMilli(),
                TaskFields.nextReminder(at, task.remindRepeat, now, zone))
        }
    }

    @Test
    fun reminderIsIndependentOfDueDateAndUsesClockOffset() {
        assertEquals(at - 500L, Alarms.moment(task.copy(dueDate = "2026-03-28", dueTime = "10:00"), 500L))
        assertNull(Alarms.moment(task.copy(done = true), 0))
        assertNull(Alarms.moment(task.copy(remindAtMs = null, dueDate = "2026-03-28"), 0))
    }

    @Test
    fun snoozeChoicesLeaveTheNextDailyOccurrenceAlone() {
        val now = start.withHour(23).withMinute(55)
        assertEquals(now.plusMinutes(15), snoozeTime(ReminderSheet.Snooze.Quarter, now))
        assertEquals(now.plusHours(1), snoozeTime(ReminderSheet.Snooze.Hour, now))
        assertEquals(now.plusHours(3), snoozeTime(ReminderSheet.Snooze.ThreeHours, now))
        assertEquals(start.plusDays(1).withMinute(0), snoozeTime(ReminderSheet.Snooze.Tomorrow, now))
        assertNull(snoozeTime(ReminderSheet.Snooze.Custom, now))
        assertEquals(at, task.remindAtMs)
    }

    @Test
    fun lockChecklistNeedsSeparatePermissionAndVisibleTitle() {
        val prefs = TaskPrefs.Prefs(lockTitle = true)
        assertFalse(prefs.showChecklist(true))
        assertTrue(prefs.showChecklist(false))
        assertTrue(prefs.copy(lockSteps = true).showChecklist(true))
        assertFalse(prefs.copy(lockSteps = true, lockTitle = false).showChecklist(true))
    }

    @Test
    fun checkingTheLastStepLeavesTheReminderAndParentOpen() {
        val original = task.copy(subtasks = listOf(Sync.Subtask("a", "A", true, 0), Sync.Subtask("b", "B", false, 1)))
        val checked = original.markStep("b", true)
        assertTrue(checked.subtasks.all { it.done })
        assertFalse(checked.done)
        assertEquals(original, checked.markStep("b", false))
        assertSame(checked, checked.markStep("a", true))
        assertSame(checked, checked.markStep("removed", false))
        val completed = original.copy(done = true)
        assertSame(completed, completed.markStep("b", true))
    }

    @Test
    fun completedAndOtherPeoplesTasksDoNotRing() {
        assertTrue(Alarms.eligible(task, null))
        val shared = task.copy(assigneeIds = listOf("me"))
        assertFalse(Alarms.eligible(shared, null))
        assertFalse(Alarms.eligible(shared, "someone"))
        assertTrue(Alarms.eligible(shared, "me"))
        assertFalse(Alarms.eligible(shared.copy(done = true), "me"))
    }
}
