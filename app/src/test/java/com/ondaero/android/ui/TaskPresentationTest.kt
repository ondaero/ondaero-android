package com.ondaero.android.ui

import com.ondaero.android.Sync
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TaskPresentationTest {
    private val today = LocalDate.of(2026, 12, 31)

    @Test fun matchingListNamesShowTheRightWorkspace() {
        val home = Sync.TaskList("default", "Launch", 0, true, 1, "me")
        val team = home.copy(id = "board", default = false, spaceId = "team")
        val lists = listOf(home, team)
        val spaces = listOf(Sync.Space("me", "Home", "owner"), Sync.Space("team", "🚀 Studio", "editor"))
        assertEquals("Launch", home.taskPath(lists, spaces))
        assertEquals("🚀 Studio › Launch", team.taskPath(lists, spaces))
        assertEquals("Launch", team.taskPath(lists, emptyList()))
        val tasks = listOf(Sync.Task("a", "Ship", false, 1, 2, listId = home.id),
            Sync.Task("b", "Ship", false, 1, 2, listId = team.id))
        assertEquals("a", workspaceTasks(tasks, lists, "").single().id)
        assertEquals("b", workspaceTasks(tasks, lists, "team").single().id)
    }

    @Test fun liveSheetKeepsLocalFieldsAndMergesSubtasksById() {
        val first = Sync.Subtask("a", "Plan", false, 0)
        val second = Sync.Subtask("b", "Review", false, 1)
        val base = Draft("Task", null, null, null, null, null, null, false, emptyList(),
            listOf(first, second), emptyList(), false, "")
        val extra = Sync.Subtask("c", "Ship", false, 2)
        val latest = base.copy(title = "Updated", subtasks = listOf(first.copy(done = true), extra))
        assertEquals(latest, base.rebase(base, latest))
        val local = base.copy(note = "typing", subtasks = listOf(first.copy(title = "Draft"), second, extra))
        val result = local.rebase(base, latest)
        assertEquals("typing", result.note)
        assertEquals("Updated", result.title)
        assertEquals(listOf(first.copy(title = "Draft", done = true), extra), result.subtasks)
        assertEquals(listOf(extra), base.copy(subtasks = listOf(second)).rebase(base, latest).subtasks)
    }

    @Test fun recognizesOnlyTrailingQualifiers() {
        assertEquals(Capture("Отчёт", today.plusDays(1), "09:30", listOf(PC_TAG, "работа")),
            captureTask("Отчёт завтра 9:30 #работа @ПК", today, PHONE_TAG))
        assertEquals(Capture("Report", today, null, listOf(PHONE_TAG)), captureTask("Report today @phone", today))
        assertEquals("Звонок завтра 25:67", captureTask("Звонок завтра 25:67", today).title)
        assertEquals("Today is Thursday", captureTask("Today is Thursday", today).title)
        assertEquals(today, captureTask("Звіт сьогодні", today).date)
    }

    @Test fun defaultDeviceDoesNotOverwriteAnExplicitChoice() {
        assertEquals(listOf(PHONE_TAG), captureTask("Call", today, PHONE_TAG).tags)
        assertEquals(listOf(PC_TAG), captureTask("Call @phone @pc", today, PHONE_TAG).tags)
        assertEquals(listOf("office"), captureTask("Call #office #office", today).tags)
    }

    @Test fun groupsByDeadlineAndCompletionWithinDevice() {
        val task = Sync.Task("1", "Call", false, 1, 2, tags = listOf(PC_TAG))
        val rows = listOf(task, task.copy(id = "2", done = true), task.copy(id = "3", dueDate = "2027-01-01"),
            task.copy(id = "4", dueDate = "2026-12-30"), task.copy(id = "5", tags = listOf(PHONE_TAG)))
        assertEquals(listOf(TaskGroup.Late, TaskGroup.Tomorrow, TaskGroup.Undated, TaskGroup.Done),
            taskGroups(rows, PC_TAG, today).keys.toList())
        assertEquals("5", taskGroups(rows, PHONE_TAG, today).values.flatten().single().id)
        assertEquals(5, taskGroups(rows, null, today).values.flatten().size)
    }
}
