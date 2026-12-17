// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.*
import org.junit.Test

class QuickCapturePolicyTest {
    private val ownerList = Sync.TaskList("personal", "Personal", 0, true, 1, "mine")
    private val viewerList = Sync.TaskList("shared", "Team", 1, false, 1, "team")
    private val lists = listOf(ownerList, viewerList)
    private val spaces = listOf(Sync.Space("mine", "Personal", "owner"), Sync.Space("team", "Team", "viewer"))

    @Test fun linkedCaptureDoesNotRedirectExpiredOrReadOnlyDestination() {
        assertNull(TeamWire.captureDestination("shared", lists, spaces, standalone = false))
        assertNull(TeamWire.captureDestination("missing", lists, spaces, standalone = false))
        assertNull(TeamWire.captureDestination("personal", lists, emptyList(), standalone = false))
        assertEquals("personal", TeamWire.captureDestination(null, lists, spaces, standalone = false))
    }

    @Test fun standaloneBuiltInListRemainsAvailableAndLinkedUnknownDestinationDoesNot() {
        assertEquals("", TeamWire.captureDestination(null, emptyList(), emptyList(), standalone = true))
        assertNull(TeamWire.captureDestination(null, emptyList(), emptyList(), standalone = false))
    }
}