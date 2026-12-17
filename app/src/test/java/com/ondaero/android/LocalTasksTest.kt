// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import com.ondaero.android.LocalTasks.Held
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTasksTest {
    private fun task(id: String, list: String? = null, created: Long = 1) = Sync.Task(id, id, false, created, created, listId = list)
    private fun list(id: String, position: Int = 0, space: String? = null) = Sync.TaskList(id, id, position, false, 1, spaceId = space)

    @Test fun aFreshJoinHoldsBackEverythingMadeHere() {
        val held = LocalTasks.hold(true, listOf(task("a"), task("b", "groceries")), listOf(list("groceries"), list("")))
        assertEquals(Held(setOf("a", "b"), setOf("groceries")), held)
        assertTrue(LocalTasks.ask(listOf(task("a"), task("b", "groceries")), held, answered = false))
    }

    @Test fun backToTheHubLeftBehindNothingIsHeldAndNothingAsked() {
        val held = LocalTasks.hold(false, listOf(task("a")), listOf(list("l")))
        assertTrue(held.isEmpty)
        assertFalse(LocalTasks.ask(listOf(task("a")), held, answered = false))
    }

    @Test fun nothingMadeHereNothingAsked() {
        val held = LocalTasks.hold(true, emptyList(), emptyList())
        assertFalse(LocalTasks.ask(emptyList(), held, answered = false))
    }

    @Test fun askOnlyOnce() {
        val held = Held(setOf("a"))
        assertFalse(LocalTasks.ask(listOf(task("a")), held, answered = true))
        assertEquals(1, LocalTasks.count(listOf(task("a"), task("hub")), held))
    }

    @Test fun theHubsWelcomeKeepsThePhonesOwnTasksAndLists() {
        val held = Held(setOf("mine"), setOf("own"))
        val tasks = LocalTasks.withHeld(listOf(task("hub", created = 2)), listOf(task("mine", "own", created = 1), task("gone")), held)
        assertEquals(listOf("mine", "hub"), tasks.map { it.id })
        val lists = LocalTasks.withHeldLists(listOf(list("tasks", 0)), listOf(list("own", 5), list("old")), held)
        assertEquals(listOf("tasks", "own"), lists.map { it.id })
    }

    @Test fun whatStaysOnThePhone() {
        val held = Held(setOf("a"), setOf("own"))
        assertTrue(LocalTasks.staysHere("a", null, held))
        assertTrue(LocalTasks.staysHere("new", "own", held))
        assertFalse(LocalTasks.staysHere("a", "hub-list", held))
        assertFalse(LocalTasks.staysHere("new", null, held))
    }

    @Test fun keepPutsLooseTasksInTheirOwnList() {
        val held = Held(setOf("a", "b"), setOf("groceries"))
        val tasks = listOf(task("a"), task("b", "groceries"), task("hub", "tasks"))
        val (kept, lists, next) = LocalTasks.keep(tasks, listOf(list("tasks"), list("groceries", 1)), held) { list("here", 2) }
        assertEquals("here", kept.first { it.id == "a" }.listId)
        assertEquals("groceries", kept.first { it.id == "b" }.listId)
        assertEquals("tasks", kept.first { it.id == "hub" }.listId)
        assertEquals(listOf("tasks", "groceries", "here"), lists.map { it.id })
        assertEquals(Held(setOf("a", "b"), setOf("groceries", "here")), next)
    }

    @Test fun keepMakesNoListWhenEveryTaskHasOne() {
        var made = false
        val held = Held(setOf("b"), setOf("groceries"))
        val (_, lists, _) = LocalTasks.keep(listOf(task("b", "groceries")), listOf(list("groceries")), held) { made = true; list("x") }
        assertFalse(made)
        assertEquals(listOf("groceries"), lists.map { it.id })
    }
}
