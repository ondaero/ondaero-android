// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.*
import org.junit.Test

class WorkspaceTest {
    private val home = Sync.TaskList("l", "Tasks", 0, true, 1, "personal")
    private val board = home.copy(id = "b", default = false, spaceId = "team")

    @Test fun ownerCanHaveBothPersonalAndSharedSpaces() {
        val personal = Sync.Space("personal", "Home", "owner")
        val team = Sync.Space("team", "Studio", "owner")
        val other = Sync.Space("other", "Other", "viewer")
        assertEquals(listOf(team, other), TeamWire.sharedSpaces(listOf(team, personal, other), listOf(board, home)))
        assertFalse(TeamWire.writableList(board, listOf(team.copy(role = "viewer")), false))
        assertTrue(TeamWire.writableList(board, listOf(team.copy(role = "editor")), false))
    }

    @Test fun sendAndRetryPreserveSpaceWithoutChangingColumns() {
        val put = TeamWire.listPut(board).getJSONObject("list")
        assertEquals("team", put.getString("space_id"))
        assertFalse(put.has("columns"))
        assertFalse(TeamWire.listPut(home.copy(spaceId = null)).getJSONObject("list").has("space_id"))
    }

    @Test fun inviteOnlyDistinctOtherPeopleOutsideTarget() {
        fun member(space: String, id: String) = Sync.Member(space, id, "Sam", "editor")
        val members = listOf(member("a","me"), member("a","x"), member("a","y"),
            member("b","x"), member("team","y"), member("b","z"))
        assertEquals(listOf("x", "z"), TeamWire.contacts(members, "me", "team").map { it.personId })
        assertTrue(TeamWire.contacts(members, null, "team").isEmpty())
    }
}
