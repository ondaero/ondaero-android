// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONObject

/**
 * What may be done to a whole list, and what deleting one leaves behind: pure, so [Sync] and the screens stay thin
 * and this is tested.
 *
 * A list is deleted with its tasks. The hub (with `team_capabilities.list_delete`) does it on
 * `{"t":"list","op":"delete","id","updated_ms","request_id"}` and answers the asking device with `list_result`; on
 * success the space's devices get `task` op delete for each task, then `list` op delete. It refuses a person's own
 * default list (`default_list`) and a viewer (`forbidden`). With no hub, the phone's own lists go at once.
 */
object TaskListOps {
    /** The phone's own list with no hub: no id, never deleted or renamed. */
    fun builtIn(list: Sync.TaskList): Boolean = list.id.isEmpty()

    /** Whether this person may only look at the list (a viewer of its space). */
    fun viewOnly(list: Sync.TaskList, spaces: List<Sync.Space>): Boolean =
        list.spaceId != null && spaces.firstOrNull { it.id == list.spaceId }?.role == "viewer"

    fun canRename(list: Sync.TaskList, spaces: List<Sync.Space>): Boolean =
        !builtIn(list) && !viewOnly(list, spaces)

    /**
     * Whether "Delete list…" is offered: never for the default or built-in list, nor for a viewer; with no hub
     * always (the list is this phone's alone), with one only when it says it can.
     */
    fun canDelete(
        list: Sync.TaskList,
        spaces: List<Sync.Space>,
        standalone: Boolean,
        capabilities: TeamCapabilities?,
    ): Boolean = when {
        builtIn(list) || list.default || list.spaceId?.startsWith("board:") == true -> false
        standalone -> true
        viewOnly(list, spaces) -> false
        else -> capabilities?.listDelete == true
    }

    /** The tasks that go with a list when it is deleted. */
    fun tasksOf(tasks: List<Sync.Task>, listId: String): List<Sync.Task> = tasks.filter { it.listId == listId }

    /** The done tasks "Clear completed" removes from a list (the default one takes the tasks with no list too). */
    fun completed(tasks: List<Sync.Task>, list: Sync.TaskList?, lists: List<Sync.TaskList>): List<Sync.Task> =
        TaskViews.inList(tasks, list, lists).filter { it.done }

    /** The store once a list is gone: the list and its tasks removed, everything else as it was. */
    data class Store(val lists: List<Sync.TaskList>, val tasks: List<Sync.Task>)

    fun withoutList(lists: List<Sync.TaskList>, tasks: List<Sync.Task>, listId: String): Store =
        Store(lists.filter { it.id != listId }, tasks.filter { it.listId != listId })

    /**
     * The hub's welcome beside the deletions it has not confirmed yet: those lists and their tasks stay gone here
     * (the hub deletes them once it hears again); a deletion the hub no longer has the list for is settled.
     */
    fun merge(
        lists: List<Sync.TaskList>,
        tasks: List<Sync.Task>,
        pending: Map<String, Long>,
        writableLists: Set<String>? = null,
    ): Pair<Store, Map<String, Long>> {
        val still = pending.filterKeys { id -> (writableLists == null || id in writableLists) && lists.any { it.id == id } }
        val keptLists = lists.filter { it.id !in still }
        val keptTasks = tasks.filter { it.listId == null || it.listId !in still }
        return Store(keptLists, keptTasks) to still
    }

    /** The message that asks the hub to delete a list; it answers this device with `list_result` and the id. */
    fun deletion(id: String, stamp: Long, requestId: String): JSONObject =
        JSONObject().put("t", "list").put("op", "delete").put("id", id).put("updated_ms", stamp)
            .put("request_id", requestId)

    /** Why the hub kept a list: what the person is told. */
    enum class Refusal { DefaultList, Forbidden, Failed }

    /**
     * The hub's `list_result` for one of this device's deletions: null when it was done. On a refusal the hub sends
     * the list and its tasks again, so the phone's own deletion is simply dropped and those puts bring them back.
     */
    fun refusal(result: JSONObject): Refusal? = if (result.optBoolean("ok")) null else when (result.optString("error")) {
        "default_list" -> Refusal.DefaultList
        "forbidden" -> Refusal.Forbidden
        else -> Refusal.Failed
    }
}
