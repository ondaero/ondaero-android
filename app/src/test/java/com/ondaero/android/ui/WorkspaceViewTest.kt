// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import com.ondaero.android.Sync
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceViewTest {
    private val lists = listOf(
        Sync.TaskList("home", "Home", 0, true, 0, "private"),
        Sync.TaskList("one", "One", 1, false, 0, "A"),
        Sync.TaskList("two", "Two", 2, false, 0, "A"),
        Sync.TaskList("third", "Third", 3, false, 0, "B"),
        Sync.TaskList("guest", "Guest", 4, false, 0, "board:guest"),
    )
    private val tasks = (lists.map { it.id } + listOf(null, "removed")).mapIndexed { i, list ->
        Sync.Task(i.toString(), "task", false, 1, 1, listId = list)
    }

    @Test fun personalIncludesLegacyTasksButNotUnknownBoards() {
        assertEquals(listOf("0", "5"), workspaceTasks(tasks, lists, "").map { it.id })
        assertEquals(tasks, workspaceTasks(tasks, lists, null))
    }

    @Test fun teamCombinesOnlyItsOwnBoards() {
        assertEquals(listOf("1", "2"), workspaceTasks(tasks, lists, "A").map { it.id })
        assertEquals(emptyList<Sync.Task>(), workspaceTasks(tasks, lists, "revoked"))
        assertEquals(listOf("guest"), workspaceLists(lists, "board:guest").map { it.id })
    }

    @Test fun overlappingAccessShowsOnePersonAndExcludesOtherBoards() {
        val owner = Sync.Member("A", "p", "Anne", "owner")
        val guest = Sync.Member("board:one", "q", "Bill", "viewer")
        val members = listOf(owner.copy(spaceId = "board:one"), guest, owner, guest.copy(spaceId = "board:two", personId = "z"))
        assertEquals(listOf(owner, guest), boardMembers(members, "A", "one"))
        assertEquals(listOf(members.first(), guest), boardMembers(members, "board:one", "one"))
    }
}
