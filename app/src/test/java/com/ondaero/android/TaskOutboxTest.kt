// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskOutboxTest {
    private fun task(id: String, updated: Long, title: String = id) = Sync.Task(id, title, false, 1, updated)

    @Test
    fun aTaskWrittenOfflineSurvivesTheHubsList() {
        val mine = task("new", 5)
        val (tasks, still) = TaskOutbox.merge(listOf(task("old", 1)), listOf(mine), mapOf("new" to null))
        assertEquals(setOf("old", "new"), tasks.map { it.id }.toSet())
        assertEquals(mapOf<String, Long?>("new" to null), still)
    }

    @Test
    fun theNewerChangeWins() {
        val (older, keep) = TaskOutbox.merge(listOf(task("a", 10, "hub")), listOf(task("a", 5, "phone")), mapOf("a" to null))
        assertEquals("hub", older.single().title)
        assertTrue(keep.isEmpty())
        val (newer, send) = TaskOutbox.merge(listOf(task("a", 5, "hub")), listOf(task("a", 10, "phone")), mapOf("a" to null))
        assertEquals("phone", newer.single().title)
        assertEquals(setOf("a"), send.keys)
    }

    @Test
    fun anOfflineDeletionStaysDeleted() {
        val (tasks, still) = TaskOutbox.merge(listOf(task("a", 3)), emptyList(), mapOf("a" to 7L))
        assertTrue(tasks.isEmpty())
        assertEquals(mapOf<String, Long?>("a" to 7L), still)
        val (back, none) = TaskOutbox.merge(listOf(task("a", 9)), emptyList(), mapOf("a" to 7L))
        assertEquals(1, back.size)
        assertTrue(none.isEmpty())
    }

    @Test
    fun theHubsEchoConfirms() {
        val local = listOf(task("a", 10))
        assertFalse(TaskOutbox.settles(mapOf("a" to null), local, "a", 9))
        assertTrue(TaskOutbox.settles(mapOf("a" to null), local, "a", 10))
        assertTrue(TaskOutbox.settles(mapOf("b" to 4L), local, "b", 4))
        assertFalse(TaskOutbox.settles(emptyMap(), local, "a", 10))
    }
}
