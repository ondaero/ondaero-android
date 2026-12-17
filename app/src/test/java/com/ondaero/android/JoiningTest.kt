// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JoiningTest {
    /** The same proof as the hub makes (ondaero_hub.joining.proof("abcd-efgh-jklm", "ab" * 32)). */
    @Test
    fun theProofIsTheHubs() {
        assertEquals("d9fc8857db169aa15617f5f3d8b49882a982dc9dd30898f538037598a975efb7", Joining.proof("abcd-efgh-jklm", "ab".repeat(32)))
    }

    @Test
    fun codesAreReadHoweverTyped() {
        assertEquals("ABCDEFGHJKLM", Joining.normal(" abcd-efgh jklm "))
    }

    @Test
    fun hostsComeOutOfAnyAddress() {
        assertEquals("10.0.0.5", Hub.hostOf("http://10.0.0.5:47800/x"))
        assertEquals("fd00::1", Hub.hostOf("[fd00::1]:80"))
        assertEquals("fd00::1", Hub.hostOf("fd00::1"))
        assertEquals("hub.local", Hub.hostOf("hub.local"))
        assertNull(Hub.hostOf("  "))
        assertEquals("[fd00::1]", Hub.bracketed("fd00::1"))
    }
}
