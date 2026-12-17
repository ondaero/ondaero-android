// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

/**
 * Tasks made on this phone before it joined a hub (onboarding spec C5). On joining, they are held back, not sent:
 * the app asks once, "Move N tasks from this device to the hub?". Move sends them (their lists first); Keep leaves
 * them here, in lists of the phone's own ("On this device"), which the hub never hears of.
 */
object LocalTasks {
    /** What is held back: task ids and the phone's own list ids. */
    data class Held(val tasks: Set<String> = emptySet(), val lists: Set<String> = emptySet()) {
        val isEmpty get() = tasks.isEmpty() && lists.isEmpty()
    }

    /**
     * On joining. Only a [fresh] join holds anything back: with nothing kept from a hub, every task and list on the
     * phone was made here. Back to the hub left behind, the tasks are that hub's and go back to it as before.
     */
    fun hold(fresh: Boolean, tasks: List<Sync.Task>, lists: List<Sync.TaskList>, already: Held = Held()): Held {
        if (!fresh) return already
        return Held(
            already.tasks + tasks.map { it.id },
            already.lists + lists.filter { it.id.isNotEmpty() && it.spaceId == null }.map { it.id },
        )
    }

    /** How many tasks the question is about. */
    fun count(tasks: List<Sync.Task>, held: Held): Int = tasks.count { it.id in held.tasks }

    /** Ask once: only while there is something held and the question was not answered. */
    fun ask(tasks: List<Sync.Task>, held: Held, answered: Boolean): Boolean = !answered && count(tasks, held) > 0

    /**
     * Whether a task put here stays on the phone: it is in one of the phone's own lists, or it is held and in no
     * list (before the question was answered). A held task moved into a hub's list goes to the hub.
     */
    fun staysHere(id: String, listId: String?, held: Held): Boolean =
        (listId != null && listId in held.lists) || (id in held.tasks && listId == null)

    /** The hub's tasks (its welcome) with the phone's own still here. */
    fun withHeld(server: List<Sync.Task>, local: List<Sync.Task>, held: Held): List<Sync.Task> {
        val mine = local.filter { it.id in held.tasks }
        val ids = mine.map { it.id }.toSet()
        return (server.filter { it.id !in ids } + mine).sortedBy { it.createdMs }
    }

    /** The hub's lists with the phone's own still here. */
    fun withHeldLists(server: List<Sync.TaskList>, local: List<Sync.TaskList>, held: Held): List<Sync.TaskList> {
        val mine = local.filter { it.id in held.lists }
        val ids = mine.map { it.id }.toSet()
        return (server.filter { it.id !in ids } + mine).sortedBy { it.position }
    }

    /**
     * Keep on this device: held tasks in no list go into the phone's own list [ownList] (made only when needed);
     * the held set then names only what exists.
     */
    fun keep(
        tasks: List<Sync.Task>, lists: List<Sync.TaskList>, held: Held, ownList: () -> Sync.TaskList,
    ): Triple<List<Sync.Task>, List<Sync.TaskList>, Held> {
        val loose = tasks.filter { it.id in held.tasks && (it.listId == null || it.listId !in held.lists) }
            .map { it.id }.toSet()
        if (loose.isEmpty()) return Triple(tasks, lists, tidy(tasks, lists, held))
        val list = ownList()
        val moved = tasks.map { task -> if (task.id in loose) task.copy(listId = list.id) else task }
        val all = (lists + list).sortedBy { it.position }
        return Triple(moved, all, tidy(moved, all, Held(held.tasks, held.lists + list.id)))
    }

    /** The held ids that still name a task or list. */
    fun tidy(tasks: List<Sync.Task>, lists: List<Sync.TaskList>, held: Held): Held {
        val taskIds = tasks.map { it.id }.toSet()
        val listIds = lists.map { it.id }.toSet()
        return Held(held.tasks.filter { it in taskIds }.toSet(), held.lists.filter { it in listIds }.toSet())
    }
}
