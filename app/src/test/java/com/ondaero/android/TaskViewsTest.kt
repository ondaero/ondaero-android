// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class TaskViewsTest {

    @Test fun threeDaySelectionKeepsItsRangeAcrossNewYear() {
        val first = LocalDate.of(2026, 12, 31)
        val expected = List(3) { first.plusDays(it.toLong()) }
        expected.forEachIndexed { index, selected ->
            val mode = TaskPrefs.CalendarMode.ThreeDays
            assertEquals(expected, TaskViews.calendarDays(selected, mode, DayOfWeek.MONDAY, index))
            assertEquals(expected.map { it.plusDays(3) },
                TaskViews.calendarDays(selected.plusDays(3), mode, DayOfWeek.MONDAY, index))
        }
    }

    @Test fun calendarModesRespectSelectionAndWeekStart() {
        val sunday = LocalDate.of(2026, 12, 20)
        val week = TaskPrefs.CalendarMode.Week
        assertEquals(sunday, TaskViews.calendarDays(sunday, week, DayOfWeek.SUNDAY, 0).first())
        assertEquals(sunday, TaskViews.calendarDays(sunday, week, DayOfWeek.MONDAY, 0).last())
        assertEquals(listOf(sunday), TaskViews.calendarDays(sunday, TaskPrefs.CalendarMode.Day, DayOfWeek.MONDAY, 0))
        val schedule = TaskViews.calendarDays(sunday, TaskPrefs.CalendarMode.Schedule, DayOfWeek.MONDAY, 0)
        assertEquals(sunday, schedule.first())
        assertEquals(sunday.plusDays(13), schedule.last())
    }


    @Test fun emptyScheduleStillShowsAnchorWhenMovingWithinTheSameMonth() {
        val today = LocalDate.of(2026, 12, 1)
        val selected = today.plusDays(7)
        val following = selected.plusDays(7)
        assertTrue(TaskViews.showScheduleDay(selected, selected, today, hasItems = false))
        assertTrue(TaskViews.showScheduleDay(following, following, today, hasItems = false))
        assertFalse(TaskViews.showScheduleDay(following, selected, today, hasItems = false))
        assertTrue(TaskViews.showScheduleDay(today, selected, today, hasItems = false))
        assertTrue(TaskViews.showScheduleDay(following, selected, today, hasItems = true))
    }

    private val today = LocalDate.of(2026, 12, 17)
    private val lists = listOf(
        Sync.TaskList("tasks", "Tasks", 0, true, 0),
        Sync.TaskList("work", "Work projects", 1, false, 0),
    )

    private fun task(
        id: String, due: LocalDate? = null, plan: LocalDate? = null, list: String? = null, done: Boolean = false,
        time: String? = null,
    ) = Sync.Task(id, id, done, id.hashCode().toLong(), 1, listId = list, dueDate = due?.toString(), dueTime = time,
        planDay = plan?.toString())

    @Test fun boardStatusCombinesWithSearchAndPersonalPlanning() {
        val cards = listOf(task("open"), task("today", plan = today),
            task("carried", plan = today.minusDays(1)).copy(pinned = true),
            task("closed", done = true, plan = today), task("late", due = today.minusDays(1)))
        fun ids(status: TaskViews.Filter, showDone: Boolean, query: String = "") =
            TaskViews.arrange(cards, today, TaskViews.Sort.Title, status, showDone, query).map { it.id }
        assertEquals(5, ids(TaskViews.Filter.All, TaskPrefs.Prefs().showDone).size)
        assertEquals(4, ids(TaskViews.Filter.All, false).size)
        assertEquals(listOf("closed"), ids(TaskViews.Filter.Completed, false))
        assertEquals(listOf("carried", "late", "open", "today"), ids(TaskViews.Filter.Active, true))
        assertEquals(listOf("carried", "today"), ids(TaskViews.Filter.MyDay, true))
        assertEquals(listOf("today"), ids(TaskViews.Filter.MyDay, false, "Today"))
        assertEquals(listOf("late"), ids(TaskViews.Filter.Late, true))
        assertEquals(emptyList<String>(), ids(TaskViews.Filter.Completed, false, "open"))
    }

    @Test fun pickOpenTasksAcrossListsWithoutDuplicatingToday() {
        val first = task("Buy coffee", list = "work")
        val second = task("Call").copy(note = "payment reminder")
        val open = TaskViews.availableForToday(listOf(first, first, second, task("done", done = true),
            task("planned", plan = today), task("carry", plan = today.minusDays(1)).copy(pinned = true)), today)
        assertEquals(listOf(first, second), open)
        assertEquals(listOf(first), TaskViews.filterForToday(open, lists, "  COFFEE ", null))
        assertEquals(listOf(first), TaskViews.filterForToday(open, lists, "projects", "work"))
        assertEquals(listOf(second), TaskViews.filterForToday(open, lists, "PAYMENT", "tasks"))
        assertTrue(TaskViews.filterForToday(open, lists, "coffee", "tasks").isEmpty())
    }

    @Test
    fun myDayIsOnlyWhatWasChosen() {
        val tasks = listOf(task("chosen", plan = today), task("due", due = today), task("old", plan = today.minusDays(1)))
        assertEquals(listOf("chosen"), TaskViews.myDay(tasks, today, false).map { it.id })
    }

    @Test
    fun suggestionsAreLateSoonOrLeftOverAndNotInMyDay() {
        val tasks = listOf(
            task("late", due = today.minusDays(2)), task("tomorrow", due = today.plusDays(1)),
            task("later", due = today.plusDays(5)), task("left", plan = today.minusDays(1)),
            task("chosen", due = today, plan = today), task("done", due = today, done = true),
        )
        assertEquals(setOf("late", "tomorrow", "left"), TaskViews.suggestions(tasks, today).map { it.id }.toSet())
    }

    @Test
    fun aTaskWithNoListIsInTheDefault() {
        val tasks = listOf(task("a"), task("b", list = "work"), task("c", list = "gone"))
        assertEquals(listOf("a"), TaskViews.inList(tasks, lists[0], lists).map { it.id })
        assertEquals(listOf("b"), TaskViews.inList(tasks, lists[1], lists).map { it.id })
    }

    @Test
    fun theWeekStartsWithWhatIsLate() {
        val week = TaskViews.week(listOf(task("late", due = today.minusDays(1)), task("fri", due = today.plusDays(1))), today)
        assertEquals(7, week.size)
        assertEquals(listOf("late"), week[0].second.map { it.id })
        assertEquals(listOf("fri"), week[1].second.map { it.id })
    }

    @Test
    fun hiddenDoneTasksAreFilteredNotGone() {
        val tasks = listOf(task("open"), task("done", done = true))
        val shown = TaskViews.arrange(tasks, today, TaskViews.Sort.Due, TaskViews.Filter.All, false, "")
        assertEquals(listOf("open"), shown.map { it.id })
        assertEquals(2, tasks.size)
        val all = TaskViews.arrange(tasks, today, TaskViews.Sort.Due, TaskViews.Filter.All, true, "")
        assertEquals(listOf("open", "done"), all.map { it.id })
    }

    @Test
    fun searchSaysWhichListATaskIsIn() {
        val found = TaskViews.search(listOf(task("work report", list = "work")), lists, "work")
        assertEquals("work", found[0].list?.id)
        assertNull(found[0].task)
        assertEquals("work report", found[1].task?.id)
        assertEquals("Work projects", found[1].list?.name)
    }

    @Test
    fun eveningAndTomorrow() {
        assertEquals(today.atTime(19, 0), TaskViews.thisEvening(today.atTime(9, 0), 19))
        assertEquals(today.atTime(21, 0), TaskViews.thisEvening(today.atTime(20, 10), 19))
        assertNull(TaskViews.thisEvening(today.atTime(22, 30), 19))
        assertEquals(today.plusDays(1).atTime(9, 0), TaskViews.tomorrow(today.atTime(23, 0), 9))
    }

    @Test
    fun weeksStartAsThePhonesRegionHasIt() {
        assertEquals(DayOfWeek.SUNDAY, TaskPrefs.weekStart(java.util.Locale.US))
        assertEquals(DayOfWeek.MONDAY, TaskPrefs.weekStart(java.util.Locale.GERMANY))
        assertEquals(LocalDate.of(2026, 12, 14), TaskViews.weekStart(today, DayOfWeek.MONDAY))
        assertEquals(LocalDate.of(2026, 12, 13), TaskViews.weekStart(today, DayOfWeek.SUNDAY))
        assertTrue(TaskViews.on(listOf(task("t", due = today)), today, false).isNotEmpty())
    }

    @Test
    fun aPinnedTaskStaysInMyDayAndComesFirst() {
        val pinned = task("pinned", plan = today.minusDays(2)).copy(pinned = true)
        val tasks = listOf(task("chosen", plan = today), pinned, task("old", plan = today.minusDays(1)))
        assertEquals(listOf("pinned", "chosen"), TaskViews.myDay(tasks, today, false).map { it.id })
        assertTrue(TaskViews.suggestions(tasks, today).none { it.id == "pinned" })
    }
}
