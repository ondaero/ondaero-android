// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskListOpsTest {
    private fun list(id: String, default: Boolean = false, space: String? = null) =
        Sync.TaskList(id, id, 0, default, 10, space)

    private fun task(id: String, list: String?, done: Boolean = false) =
        Sync.Task(id, id, done, 1, 1, listId = list)

    private val spaces = listOf(Sync.Space("home", "Home", "owner"), Sync.Space("work", "Work", "viewer"))
    private val canDelete = TeamCapabilities(listDelete = true)

    @Test
    fun theDefaultAndBuiltInListsAreNeverDeleted() {
        assertFalse(TaskListOps.canDelete(list("tasks", default = true), spaces, standalone = true, canDelete))
        assertFalse(TaskListOps.canDelete(list("tasks", default = true), spaces, standalone = false, canDelete))
        assertFalse(TaskListOps.canDelete(list(""), spaces, standalone = true, canDelete))
        assertFalse(TaskListOps.canRename(list(""), spaces))
    }

    @Test
    fun aPhoneWithNoHubDeletesItsOwnListsAtOnce() {
        assertTrue(TaskListOps.canDelete(list("shop"), emptyList(), standalone = true, capabilities = null))
    }

    @Test
    fun atAHubOnlyWhenItSaysSoAndNeverForAViewer() {
        assertTrue(TaskListOps.canDelete(list("shop", space = "home"), spaces, false, canDelete))
        assertFalse(TaskListOps.canDelete(list("shop", space = "home"), spaces, false, TeamCapabilities()))
        assertFalse(TaskListOps.canDelete(list("shop", space = "home"), spaces, false, null))
        assertFalse(TaskListOps.canDelete(list("plan", space = "work"), spaces, false, canDelete))
        assertFalse(TaskListOps.canRename(list("plan", space = "work"), spaces))
        assertTrue(TaskListOps.canRename(list("shop", space = "home"), spaces))
    }

    @Test
    fun theFirstListOfASharedSpaceIsAnOrdinaryList() {
        // Only the person's own "Tasks" comes with the default flag; a shared space's first list may go.
        assertTrue(TaskListOps.canDelete(list("first", space = "home"), spaces, false, canDelete))
    }

    @Test
    fun clearCompletedTakesOnlyTheDoneTasksOfThatList() {
        val lists = listOf(list("tasks", default = true), list("shop"))
        val tasks = listOf(task("a", "shop", done = true), task("b", "shop"), task("c", "tasks", done = true),
            task("d", null, done = true), task("e", "gone", done = true))
        assertEquals(listOf("a"), TaskListOps.completed(tasks, lists[1], lists).map { it.id })
        // Clearing the inbox must never remove items belonging to a missing workspace.
        assertEquals(listOf("c", "d"), TaskListOps.completed(tasks, lists[0], lists).map { it.id })
    }

    @Test
    fun deletingAListTakesItsTasksAndNothingElse() {
        val lists = listOf(list("tasks", default = true), list("shop"))
        val tasks = listOf(task("a", "shop"), task("b", "tasks"), task("c", null))
        val store = TaskListOps.withoutList(lists, tasks, "shop")
        assertEquals(listOf("tasks"), store.lists.map { it.id })
        assertEquals(listOf("b", "c"), store.tasks.map { it.id })
        assertEquals(listOf("a"), TaskListOps.tasksOf(tasks, "shop").map { it.id })
    }

    @Test
    fun aWelcomeKeepsUnconfirmedDeletionsHiddenAndSettlesTheRest() {
        val lists = listOf(list("tasks", default = true), list("shop"))
        val tasks = listOf(task("a", "shop"), task("b", "tasks"))
        val (store, still) = TaskListOps.merge(lists, tasks, mapOf("shop" to 20L, "old" to 5L))
        assertEquals(listOf("tasks"), store.lists.map { it.id })
        assertEquals(listOf("b"), store.tasks.map { it.id })
        assertEquals(mapOf("shop" to 20L), still)
        val (restored, dropped) = TaskListOps.merge(lists, tasks, still, setOf("tasks"))
        assertEquals(lists, restored.lists)
        assertEquals(tasks, restored.tasks)
        assertTrue(dropped.isEmpty())
    }

    @Test
    fun theDeletionCarriesItsStampAndRequest() {
        val json = TaskListOps.deletion("shop", 42, "r1")
        assertEquals("list", json.getString("t"))
        assertEquals("delete", json.getString("op"))
        assertEquals("shop", json.getString("id"))
        assertEquals(42L, json.getLong("updated_ms"))
        assertEquals("r1", json.getString("request_id"))
    }

    @Test
    fun theHubsAnswerSaysWhyAListWasKept() {
        assertNull(TaskListOps.refusal(JSONObject("""{"t":"list_result","ok":true}""")))
        assertEquals(TaskListOps.Refusal.DefaultList,
            TaskListOps.refusal(JSONObject("""{"t":"list_result","ok":false,"error":"default_list"}""")))
        assertEquals(TaskListOps.Refusal.Forbidden,
            TaskListOps.refusal(JSONObject("""{"t":"list_result","ok":false,"error":"forbidden"}""")))
        assertEquals(TaskListOps.Refusal.Failed,
            TaskListOps.refusal(JSONObject("""{"t":"list_result","ok":false,"error":"internal"}""")))
        assertEquals(TaskListOps.Refusal.Failed, TaskListOps.refusal(JSONObject("""{"t":"list_result"}""")))
    }

    @Test
    fun theCapabilityIsReadFromTheWelcome() {
        assertTrue(TeamCapabilities.of(JSONObject("""{"list_delete":true}""")).listDelete)
        assertFalse(TeamCapabilities.of(JSONObject("""{"team":true}""")).listDelete)
        assertEquals(canDelete, TeamCapabilities.of(canDelete.json()))
    }
}
