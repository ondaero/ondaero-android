// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardColumnsTest {
    private val todo = BoardColumn("todo", "To do")
    private val doing = BoardColumn("doing", "Doing")
    private val done = BoardColumn("done", "Done")
    private val three = listOf(todo, doing, done)
    private val on = TeamCapabilities(boardColumns = true)

    private fun task(id: String, column: String?, list: String = "work") =
        Sync.Task(id, id, false, 1, 1, listId = list, columnId = column)

    private fun list(columns: List<BoardColumn>) = Sync.TaskList("work", "Work", 0, false, 1, "home", columns)

    @Test fun quickEntryRequiresALiveColumnOnASupportedBoard() {
        assertTrue(BoardColumns.acceptsTask(list(three), on, doing.id))
        assertFalse(BoardColumns.acceptsTask(list(listOf(todo, done)), on, doing.id))
        assertFalse(BoardColumns.acceptsTask(list(three), null, doing.id))
        assertFalse(BoardColumns.acceptsTask(null, on, doing.id))
    }

    @Test
    fun movingAColumnKeepsItsIdAndCards() {
        val after = BoardColumns.shifted(three, doing.id, false)
        assertEquals(listOf(doing, todo, done), after)
        val cards = listOf(task("1", "todo"), task("2", "doing"))
        assertEquals(listOf("2", "1"), BoardColumns.group(cards, after).flatMap { it.second }.map { it.id })
        assertEquals(three, BoardColumns.shifted(after, doing.id, true))
        assertEquals(three, BoardColumns.shifted(three, "missing", true))
        assertEquals(three, BoardColumns.shifted(three, done.id, true))
        assertEquals(three, BoardColumns.shifted(three, todo.id, false))
    }

    @Test
    fun theCapabilityIsReadAndKept() {
        assertTrue(TeamCapabilities.of(JSONObject().put("board_columns", true)).boardColumns)
        assertFalse(TeamCapabilities.of(JSONObject().put("team", true)).boardColumns)
        assertFalse(TeamCapabilities.of(null).boardColumns)
        assertTrue(TeamCapabilities.of(on.json()).boardColumns)
    }

    @Test
    fun columnsAreReadInOrderAndCleaned() {
        val array = JSONArray()
            .put(JSONObject().put("id", "a").put("name", "  First  "))
            .put(JSONObject().put("id", "b").put("name", "   "))
            .put(JSONObject().put("id", "a").put("name", "Again"))
            .put(JSONObject().put("id", "").put("name", "No id"))
            .put(JSONObject().put("id", "c").put("name", "x".repeat(50)))
        val columns = BoardColumns.read(array)
        assertEquals(listOf("a", "c"), columns.map { it.id })
        assertEquals("First", columns[0].name)
        assertEquals(40, columns[1].name.length)
        assertEquals(emptyList<BoardColumn>(), BoardColumns.read(null))
        assertEquals(three, BoardColumns.read(BoardColumns.json(three)))
    }

    @Test
    fun aBoardShowsOnlyWithTheCapabilityAndColumns() {
        assertTrue(BoardColumns.shown(list(three), on))
        assertFalse(BoardColumns.shown(list(three), TeamCapabilities()))
        assertFalse(BoardColumns.shown(list(three), null))
        assertFalse(BoardColumns.shown(list(emptyList()), on))
        assertTrue(BoardColumns.canAdd(list(emptyList()), on))
        assertFalse(BoardColumns.canAdd(list(emptyList()), TeamCapabilities()))
        assertFalse(BoardColumns.canAdd(list((1..12).map { BoardColumn("$it", "$it") }), on))
    }

    @Test
    fun tasksWithNoOrAnUnknownColumnShowInTheFirst() {
        val tasks = listOf(task("1", null), task("2", "doing"), task("3", "gone"), task("4", "done"))
        val groups = BoardColumns.group(tasks, three)
        assertEquals(listOf("todo", "doing", "done"), groups.map { it.first.id })
        assertEquals(listOf("1", "3"), groups[0].second.map { it.id })
        assertEquals(listOf("2"), groups[1].second.map { it.id })
        assertEquals(listOf("4"), groups[2].second.map { it.id })
        assertNull(BoardColumns.columnOf(task("5", "doing"), emptyList()))
    }

    @Test
    fun columnsAreAddedRenamedAndDeleted() {
        assertEquals(three + BoardColumn("new", "Review"), BoardColumns.added(three, "new", "  Review "))
        assertEquals(three, BoardColumns.added(three, "new", "   "))
        assertEquals(12, BoardColumns.added((1..12).map { BoardColumn("$it", "$it") }, "new", "More").size)
        assertEquals("Started", BoardColumns.renamed(three, "doing", " Started ")[1].name)
        assertEquals(three, BoardColumns.renamed(three, "doing", ""))
        assertEquals(listOf(todo, done), BoardColumns.removed(three, "doing"))
        // The last column is never deleted.
        assertFalse(BoardColumns.canDelete(listOf(todo)))
        assertEquals(listOf(todo), BoardColumns.removed(listOf(todo), "todo"))
    }

    @Test
    fun aDeletedColumnsTasksMoveToTheFirstColumnLeft() {
        val tasks = listOf(task("1", "todo"), task("2", "doing"), task("3", null), task("4", "doing", list = "other"))
        assertEquals(doing, BoardColumns.firstOther(three, "todo"))
        assertEquals(todo, BoardColumns.firstOther(three, "doing"))
        // Deleting the first column takes the tasks with no column too.
        assertEquals(listOf("1", "3"), BoardColumns.tasksIn(tasks.take(3), three, "todo").map { it.id })
        val after = BoardColumns.reassigned(tasks, "work", listOf(todo, done))
        assertEquals(listOf("todo", "todo", null, "doing"), after.map { it.columnId })
        val first = BoardColumns.reassigned(tasks, "work", listOf(doing, done))
        assertEquals(listOf("doing", "doing", null, "doing"), first.map { it.columnId })
        assertEquals(listOf(null, null, null, "doing"), BoardColumns.reassigned(tasks, "work", emptyList()).map { it.columnId })
    }

    @Test
    fun aTaskPutKeepsItsColumnOnlyWhereTheHubKeepsColumns() {
        val task = task("1", "doing")
        assertEquals("doing", TaskFields.write(task).getString("column_id"))
        // An older hub: no key, so nothing is wiped.
        assertFalse(TaskFields.write(task, column = false).has("column_id"))
        assertTrue(TaskFields.write(task("2", null)).isNull("column_id"))
        assertEquals("doing", TaskFields.read(TaskFields.write(task), null).columnId)
        // A put from the hub without the key keeps the phone's column; with null it clears it.
        val json = TaskFields.write(task, column = false)
        assertEquals("doing", TaskFields.read(json, task).columnId)
        assertNull(TaskFields.read(json.put("column_id", JSONObject.NULL), task).columnId)
    }
}
