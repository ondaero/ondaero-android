// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PrivatePlannerTest {
    private val day = LocalDate.parse("2026-12-17")
    private val shared = Sync.Task("one", "Shared task", false, 1, 1,
        planDay = day.toString(), pinned = true)

    @Test fun linkedTaskCannotAppearFromAnotherPersonsLegacyPlanOrPin() {
        val projected = TeamWire.plannerTask(shared, emptyMap(), standalone = false)
        assertNull(projected.planDay)
        assertFalse(projected.pinned)
        assertTrue(TaskViews.myDay(listOf(projected), day, false).isEmpty())
    }

    @Test fun onlyConfirmedPrivatePlanProjectsAndSharedPayloadStaysUntouched() {
        val plan = day.plusDays(1)
        val projected = TeamWire.plannerTask(shared, mapOf(shared.id to plan.toString()), standalone = false)
        assertEquals(listOf(shared.id), TaskViews.myDay(listOf(projected), plan, false).map { it.id })
        assertEquals(day.toString(), shared.planDay)
        assertTrue(shared.pinned)
    }

    @Test fun standaloneKeepsLocalLegacyPlanner() {
        assertEquals(shared, TeamWire.plannerTask(shared, emptyMap(), standalone = true))
    }
}