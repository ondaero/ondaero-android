package com.ondaero.android.ui

import com.ondaero.android.Sync
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TaskPresentationTest {
    private val today = LocalDate.of(2026, 12, 31)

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
