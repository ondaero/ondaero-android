// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONObject

/**
 * The team half of the hub's words (0.10.0) with no phone around it: what a comment looks like going out and
 * coming in, whose a task may be, and whether a task put from the hub replaces the phone's copy. [Sync] sends and
 * keeps; this decides, so that several devices can be played through it in tests.
 */
object TeamWire {
    /** Keep the destination on retries. Omit unchanged columns so a rename cannot reset the board. */
    fun listPut(list: Sync.TaskList, columns: Boolean = false) = JSONObject().put("t", "list").put("op", "put").put("list",
        JSONObject().put("id", list.id).put("name", list.name).put("position", list.position)
            .put("updated_ms", list.updatedMs)
            .apply { list.spaceId?.let { put("space_id", it) } }
            .apply { if (columns) put("columns", BoardColumns.json(list.columns)) })

    fun sharedSpaces(spaces: List<Sync.Space>, lists: List<Sync.TaskList>): List<Sync.Space> {
        val personal = lists.firstOrNull { it.default }?.spaceId
        return spaces.filter { it.id.isNotBlank() && it.id != personal }
    }

    fun contacts(members: List<Sync.Member>, self: String?, space: String): List<Sync.Member> {
        if (self.isNullOrBlank()) return emptyList()
        val present = members.filter { it.spaceId == space }.mapTo(mutableSetOf(self)) { it.personId }
        return members.filter { it.personId.isNotBlank() && present.add(it.personId) }.sortedBy { it.name }
    }

    fun writableList(list: Sync.TaskList, spaces: List<Sync.Space>, standalone: Boolean): Boolean =
        if (list.spaceId == null) standalone
        else spaces.any { it.id == list.spaceId && (it.role == "owner" || it.role == "editor") }

    fun captureDestination(id: String?, lists: List<Sync.TaskList>, spaces: List<Sync.Space>, standalone: Boolean): String? {
        val exact = if (id.isNullOrEmpty()) lists.firstOrNull { it.default } else lists.firstOrNull { it.id == id }
        if (exact != null && writableList(exact, spaces, standalone)) return exact.id
        if (exact != null && !id.isNullOrEmpty()) return null
        // Empty string is the offline built-in list: with no hub and no list chosen, also when the default list is one
        // kept from a hub left behind. Null means an invalid/missing destination, never a fallback.
        return "".takeIf { standalone && id.isNullOrEmpty() }
    }

    /** A linked task may use only a server-confirmed personal plan, never the shared legacy field. */
    fun plannerTask(task: Sync.Task, plans: Map<String, String>, standalone: Boolean): Sync.Task =
        if (standalone) task else task.copy(planDay = plans[task.id], pinned = false)

    /** A new comment from this device; the hub adds who wrote it. */
    fun commentPut(id: String, taskId: String, text: String, now: Long): JSONObject =
        JSONObject().put("t", "comment").put("op", "put").put("comment", JSONObject()
            .put("id", id).put("task_id", taskId).put("text", text.trim())
            .put("created_ms", now).put("updated_ms", now))

    fun commentDelete(id: String): JSONObject = JSONObject().put("t", "comment").put("op", "delete").put("id", id)

    fun commentOf(json: JSONObject) = Sync.Comment(
        json.optString("id"), json.optString("task_id"), json.optString("text"), json.optString("by"),
        json.optString("by_name"), json.optLong("created_ms"), json.optLong("updated_ms"),
    )

    /** A task's comments with one more (or one changed) from the hub, oldest first. */
    fun withComment(comments: List<Sync.Comment>, comment: Sync.Comment): List<Sync.Comment> =
        (comments.filter { it.id != comment.id } + comment).sortedBy { it.createdMs }

    /** The space a task is in: its list's, else the default list's. */
    fun spaceOf(task: Sync.Task, lists: List<Sync.TaskList>, spaces: List<Sync.Space>): Sync.Space? {
        val list = lists.firstOrNull { it.id == task.listId } ?: lists.firstOrNull { it.default }
        return spaces.firstOrNull { it.id == list?.spaceId }
    }

    /** Everyone in a task's space who may be given it (owners and editors). */
    fun assignable(task: Sync.Task, lists: List<Sync.TaskList>, spaces: List<Sync.Space>, members: List<Sync.Member>) =
        spaceOf(task, lists, spaces)?.let { space -> members.filter { it.spaceId == space.id && it.role != "viewer" } }
            .orEmpty()

    /**
     * Whether the hub's version of a task replaces the phone's: always, except that an older one (an echo of an
     * earlier put, say) never undoes a change the hub has not had yet.
     */
    fun takes(mine: Sync.Task?, theirs: Sync.Task, waiting: Boolean): Boolean =
        !(waiting && mine != null && mine.updatedMs > theirs.updatedMs)
}
