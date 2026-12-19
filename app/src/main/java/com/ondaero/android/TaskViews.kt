// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * What each planner screen shows of the tasks: pure, so the screens stay thin and this is tested. One task is in
 * one list and may also be in My day; every screen shows the same task, never a copy.
 */
object TaskViews {

    /** Selecting another day in the three-day strip keeps its first day in place. */
    internal fun calendarDays(
        day: LocalDate, mode: TaskPrefs.CalendarMode, first: DayOfWeek, threeDayOffset: Int,
    ): List<LocalDate> {
        val (start, count) = when (mode) {
            TaskPrefs.CalendarMode.Schedule -> day to 14
            TaskPrefs.CalendarMode.Day -> day to 1
            TaskPrefs.CalendarMode.ThreeDays -> day.minusDays(threeDayOffset.toLong()) to 3
            TaskPrefs.CalendarMode.Week -> weekStart(day, first) to 7
        }
        return List(count) { start.plusDays(it.toLong()) }
    }

    /** Schedule skips unused dates, except the current anchor and today, which provide navigation feedback. */
    internal fun showScheduleDay(date: LocalDate, anchor: LocalDate, today: LocalDate, hasItems: Boolean): Boolean =
        hasItems || date == anchor || date == today

    /** The list a task is in: its own, or the default only when no list was specified. */
    fun listOf(task: Sync.Task, lists: List<Sync.TaskList>): Sync.TaskList? =
        if (task.listId.isNullOrEmpty()) lists.firstOrNull { it.default } else lists.firstOrNull { it.id == task.listId }

    fun inList(tasks: List<Sync.Task>, list: Sync.TaskList?, lists: List<Sync.TaskList>): List<Sync.Task> =
        if (list == null) tasks else tasks.filter { listOf(it, lists)?.id == list.id }

    fun due(task: Sync.Task): LocalDate? = task.dueDate?.let(TaskFields::dateOf)

    /**
     * My day: what the person chose for today, nothing else; a pinned task chosen for an earlier day stays until it
     * is done or unpinned. Pinned ones first.
     */
    fun myDay(tasks: List<Sync.Task>, today: LocalDate, showDone: Boolean): List<Sync.Task> =
        tasks.filter { task ->
            val day = task.planDay?.let(TaskFields::dateOf)
            val chosen = day == today || (task.pinned && !task.done && day != null && day.isBefore(today))
            chosen && (showDone || !task.done)
        }.sortedWith(compareByDescending<Sync.Task> { it.pinned }.then(byDue))

    /**
     * What My day could take, for the person to pick: open tasks not in it that are late, due today or tomorrow,
     * planned for an earlier day and left. Never added by itself.
     */
    fun suggestions(tasks: List<Sync.Task>, today: LocalDate): List<Sync.Task> = tasks.filter { task ->
        if (task.done || task.planDay == today.toString() || task.pinned) return@filter false
        val due = due(task)
        val leftOver = task.planDay?.let(TaskFields::dateOf)?.isBefore(today) == true
        leftOver || (due != null && !due.isAfter(today.plusDays(1)))
    }.sortedWith(byDue)

    /** The picker never offers a completed task or one already visible on Today, including carried pins. */
    fun availableForToday(tasks: List<Sync.Task>, today: LocalDate): List<Sync.Task> {
        val shown = myDay(tasks, today, false).mapTo(hashSetOf()) { it.id }
        return tasks.filter { !it.done && it.id !in shown }.distinctBy { it.id }
    }

    fun filterForToday(tasks: List<Sync.Task>, lists: List<Sync.TaskList>, query: String, listId: String?): List<Sync.Task> {
        val text = query.trim()
        return tasks.filter { task ->
            val list = listOf(task, lists)
            (listId == null || list?.id == listId) && (text.isEmpty() ||
                task.title.contains(text, ignoreCase = true) || task.note.contains(text, ignoreCase = true) ||
                list?.name?.contains(text, ignoreCase = true) == true)
        }
    }

    /** The next seven days from `from`, each with its open tasks due then (the first takes what is late). */
    fun week(tasks: List<Sync.Task>, from: LocalDate): List<Pair<LocalDate, List<Sync.Task>>> =
        (0L until 7L).map { from.plusDays(it) }.map { day ->
            day to tasks.filter { task ->
                val due = due(task) ?: return@filter false
                !task.done && (due == day || (day == from && due.isBefore(from)))
            }.sortedWith(byDue)
        }

    /** Tasks due on a day, for the calendar: all-day ones first, then by time. */
    fun on(tasks: List<Sync.Task>, day: LocalDate, showDone: Boolean): List<Sync.Task> =
        tasks.filter { due(it) == day && (showDone || !it.done) }.sortedWith(byDue)

    enum class Sort { Due, Added, Title }

    enum class Filter { All, Dated, Undated, Late, Active, Completed, MyDay }

    fun arrange(
        tasks: List<Sync.Task>,
        today: LocalDate,
        sort: Sort,
        filter: Filter,
        showDone: Boolean,
        query: String,
    ): List<Sync.Task> {
        val words = query.trim().lowercase()
        val source = if (filter == Filter.MyDay) myDay(tasks, today, false) else tasks
        return source.filter { task ->
            (showDone || filter == Filter.Completed || !task.done) && when (filter) {
                Filter.Active -> !task.done
                Filter.Completed -> task.done
                Filter.MyDay -> true
                Filter.All -> true
                Filter.Dated -> task.dueDate != null
                Filter.Undated -> task.dueDate == null
                Filter.Late -> !task.done && due(task)?.isBefore(today) == true
            } && (words.isEmpty() || task.title.lowercase().contains(words) || task.note.lowercase().contains(words))
        }.sortedWith(
            when (sort) {
                Sort.Due -> byDue
                Sort.Added -> compareBy { it.createdMs }
                Sort.Title -> compareBy { it.title.lowercase() }
            },
        ).sortedBy { it.done }
    }

    /** One result of the search: a task with the list it was found in, or a list by its name. */
    data class Found(val task: Sync.Task?, val list: Sync.TaskList?)

    fun search(tasks: List<Sync.Task>, lists: List<Sync.TaskList>, query: String): List<Found> {
        val words = query.trim().lowercase()
        if (words.isEmpty()) return emptyList()
        val named = lists.filter { it.name.lowercase().contains(words) }.map { Found(null, it) }
        val found = tasks.filter { it.title.lowercase().contains(words) || it.note.lowercase().contains(words) }
            .sortedBy { it.done }
            .map { Found(it, listOf(it, lists)) }
        return named + found
    }

    /** "This evening": today at the evening hour, or the next full hour once that has passed; none after 22:00. */
    fun thisEvening(now: LocalDateTime, hour: Int): LocalDateTime? {
        val evening = now.toLocalDate().atTime(hour, 0)
        if (now.isBefore(evening)) return evening
        val next = now.withMinute(0).withSecond(0).withNano(0).plusHours(1)
        return next.takeIf { it.toLocalDate() == now.toLocalDate() && it.hour <= 22 }
    }

    fun tomorrow(now: LocalDateTime, hour: Int): LocalDateTime = now.toLocalDate().plusDays(1).atTime(hour, 0)

    fun millis(at: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()) = at.atZone(zone).toInstant().toEpochMilli()

    /** The first day of the week a day is in. */
    fun weekStart(day: LocalDate, first: DayOfWeek): LocalDate =
        day.minusDays(((day.dayOfWeek.value - first.value + 7) % 7).toLong())

    private val byDue: Comparator<Sync.Task> = compareBy<Sync.Task>(
        { it.dueDate == null }, { it.dueDate }, { it.dueTime == null }, { it.dueTime?.let(TaskFields::timeOf) ?: LocalTime.MAX },
    ).thenBy { it.createdMs }
}
