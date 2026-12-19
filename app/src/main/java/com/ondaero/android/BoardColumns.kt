// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONArray
import org.json.JSONObject

/** A column of a list's board (hub `team_capabilities.board_columns`): its id and its name, in the list's order. */
data class BoardColumn(val id: String, val name: String)

/**
 * A list's board columns as the hub keeps them (board-columns spec): pure, so [Sync] and the screens stay thin and
 * this is tested. A list with no columns has no board; a task whose `column_id` is null or not one of its list's
 * columns shows in the first column. Columns are sent only to a hub that announces them, and only whole, in a list
 * put; a list put without `columns` leaves them as they are.
 */
object BoardColumns {
    const val NAME_MAX = 40
    const val COLUMNS_MAX = 12
    private const val ID_MAX = 64

    /** The hub's `columns` array: names trimmed and cut, empty names and repeated ids dropped, at most [COLUMNS_MAX]. */
    fun read(array: JSONArray?): List<BoardColumn> {
        if (array == null) return emptyList()
        val seen = HashSet<String>()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.mapNotNull { json ->
            val id = json.optString("id").take(ID_MAX)
            val name = clean(json.optString("name"))
            if (id.isEmpty() || name.isEmpty() || !seen.add(id)) null else BoardColumn(id, name)
        }.take(COLUMNS_MAX)
    }

    fun json(columns: List<BoardColumn>): JSONArray =
        JSONArray(columns.map { JSONObject().put("id", it.id).put("name", it.name) })

    /** A column's name as the hub keeps it. */
    fun clean(name: String): String = name.trim().take(NAME_MAX).trim()

    /** Whether the list is shown as columns: only when the hub keeps columns and the list has some. */
    fun shown(list: Sync.TaskList?, capabilities: TeamCapabilities?): Boolean =
        capabilities?.boardColumns == true && list != null && list.columns.isNotEmpty()

    fun acceptsTask(list: Sync.TaskList?, capabilities: TeamCapabilities?, columnId: String): Boolean =
        shown(list, capabilities) && list?.columns?.any { it.id == columnId } == true

    /** Whether "Add column" is offered (the hub keeps columns; the list is not full). */
    fun canAdd(list: Sync.TaskList, capabilities: TeamCapabilities?): Boolean =
        capabilities?.boardColumns == true && list.id.isNotEmpty() && list.columns.size < COLUMNS_MAX

    /** Delete is offered only while another column is left. */
    fun canDelete(columns: List<BoardColumn>): Boolean = columns.size >= 2

    /** The column a task shows in: its own when its list has it, else the first (none for a list with no columns). */
    fun columnOf(task: Sync.Task, columns: List<BoardColumn>): String? =
        columns.firstOrNull { it.id == task.columnId }?.id ?: columns.firstOrNull()?.id

    /** The tasks under each column, in the columns' order, each in the order given. */
    fun group(tasks: List<Sync.Task>, columns: List<BoardColumn>): List<Pair<BoardColumn, List<Sync.Task>>> {
        val by = tasks.groupBy { columnOf(it, columns) }
        return columns.map { it to by[it.id].orEmpty() }
    }

    fun added(columns: List<BoardColumn>, id: String, name: String): List<BoardColumn> {
        val clean = clean(name)
        if (clean.isEmpty() || columns.size >= COLUMNS_MAX) return columns
        return columns + BoardColumn(id, clean)
    }

    /** A neighbour move by stable ID. A stale menu at either edge is harmless. */
    fun shifted(columns: List<BoardColumn>, id: String, right: Boolean): List<BoardColumn> {
        val from = columns.indexOfFirst { it.id == id }
        val to = from + if (right) 1 else -1
        if (from < 0 || to !in columns.indices) return columns
        return columns.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun renamed(columns: List<BoardColumn>, id: String, name: String): List<BoardColumn> {
        val clean = clean(name)
        if (clean.isEmpty()) return columns
        return columns.map { if (it.id == id) it.copy(name = clean) else it }
    }

    fun removed(columns: List<BoardColumn>, id: String): List<BoardColumn> =
        if (canDelete(columns)) columns.filter { it.id != id } else columns

    /** Where a deleted column's tasks go: the first column that is left. */
    fun firstOther(columns: List<BoardColumn>, id: String): BoardColumn? = columns.firstOrNull { it.id != id }

    /** Of a list's tasks, those that show in a column (done ones too): what deleting it moves. */
    fun tasksIn(tasks: List<Sync.Task>, columns: List<BoardColumn>, columnId: String): List<Sync.Task> =
        tasks.filter { columnOf(it, columns) == columnId }

    /**
     * The tasks once a list's columns are [after], as the hub moves them: each task of the list whose column is gone
     * goes to the first column left, or to none when no column is left. Others stay as they are.
     */
    fun reassigned(tasks: List<Sync.Task>, listId: String, after: List<BoardColumn>): List<Sync.Task> {
        val ids = after.map { it.id }.toSet()
        val first = after.firstOrNull()?.id
        return tasks.map { task ->
            if (task.listId == listId && task.columnId != null && task.columnId !in ids) task.copy(columnId = first) else task
        }
    }
}
