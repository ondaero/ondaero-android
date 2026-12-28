// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.*
import org.junit.Test

class NotePartsTest {
    @Test fun windowsNote() {
        val raw = "Текст 🚀\nВторая строка\n↗ [Ondaero](ondaero://board/team-1)\n📌 [Ondaero](ondaero://file/photo_2)"
        val parts = NoteParts.parse(raw)
        assertEquals("Текст 🚀\nВторая строка", parts.text)
        assertEquals(listOf("team-1"), parts.boards)
        assertTrue(parts.pinned("photo_2"))
        assertEquals(raw, parts.encode())
        assertEquals(parts.text, parts.toggle(NoteParts.project("team-1")).toggle(NoteParts.pin("photo_2")).encode())
        assertEquals("new\n" + parts.refs.joinToString("\n"), NoteParts.rebase(parts.text, "new", raw))
        assertEquals(raw.replace(parts.text, "new"), NoteParts.rebase(parts.text, raw, "new"))
        assertTrue(NoteParts.parse("↗ [Ondaero](ondaero://board/../secret)").refs.isEmpty())
        assertFalse(parts.copy(text = "я".repeat(60000)).fits())
    }
}
