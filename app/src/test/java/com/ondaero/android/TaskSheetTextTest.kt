// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import com.ondaero.android.ui.withSubtask
import com.ondaero.android.ui.withTag
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskSheetTextTest {
    @Test
    fun aTypedTagGoesInOnceWithoutTheHash() {
        assertEquals(listOf("work"), withTag(emptyList(), " #work "))
        assertEquals(listOf("work"), withTag(listOf("work"), "Work"))
        assertEquals(listOf("work"), withTag(listOf("work"), "  "))
    }

    @Test
    fun aTypedSubtaskGoesAtTheEnd() {
        val one = withSubtask(emptyList(), " buy milk ")
        assertEquals("buy milk", one.single().title)
        val two = withSubtask(one, "call")
        assertEquals(listOf(0, 1), two.map { it.position })
        assertEquals(two, withSubtask(two, " "))
    }
}
