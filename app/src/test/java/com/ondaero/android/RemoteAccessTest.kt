// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteAccessTest {
    private val pc = Sync.Device("pc", "Laptop", "windows", null, false, true)

    @Test fun disconnectedHubNeverShowsCachedComputers() {
        Sync.Status.entries.filterNot { it == Sync.Status.Online }.forEach {
            assertTrue(RemoteAccess.computers(it, listOf(pc), "phone").isEmpty())
        }
    }

    @Test fun onlyReachableComputersWithControlsQualify() {
        val unusable = listOf(pc.copy(id = "me"), pc.copy(kind = "phone"), pc.copy(online = false),
            pc.copy(legacy = true), pc.copy(accepts = emptyList()), pc.copy(accepts = listOf("file", "clip")))
        assertTrue(RemoteAccess.computers(Sync.Status.Online, emptyList(), "me").isEmpty())
        assertTrue(RemoteAccess.computers(Sync.Status.Online, unusable, "me").isEmpty())
        val volume = pc.copy(id = "audio", name = "Audio", accepts = listOf("volume"))
        assertEquals(listOf(volume, pc), RemoteAccess.computers(Sync.Status.Online, unusable + pc + volume + pc, "me"))
    }
}
