package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallTest {
    @Test
    fun `a phone says the same each time, in the hub's form, and not the system's id`() {
        val said = Hub.install("a1b2c3d4e5f60718")!!
        assertEquals(said, Hub.install("A1B2C3D4E5F60718"))
        assertTrue(said.matches(Regex("[0-9a-f]{64}")))
        assertTrue("a1b2c3d4e5f60718" !in said)
        assertNotEquals(said, Hub.install("a1b2c3d4e5f60719"))
    }

    @Test
    fun `an id that many phones share, or none, says nothing`() {
        for (id in listOf(null, "", "unknown", "0000000000000000", "9774d56d682e549c", "9774D56D682E549C")) {
            assertNull(id, Hub.install(id))
        }
    }
}
