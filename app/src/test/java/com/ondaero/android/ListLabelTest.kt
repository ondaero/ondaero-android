// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import com.ondaero.android.ui.ListLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class ListLabelTest {
    @Test fun sharedPrefixAndToggle() {
        for (icon in ListLabel.symbols + listOf("👩🏽‍💻", "❤️")) {
            val label = ListLabel.parse("$icon  Список")
            assertEquals(ListLabel(icon, "Список"), label)
            assertEquals("Список", label.toggle(icon))
            assertEquals("📌 Список", ListLabel.parse("💻 Список").toggle("📌"))
        }
        assertEquals(ListLabel("🚀", ""), ListLabel.parse("🚀"))
    }

    @Test fun preserveOrdinaryText() {
        for (name in listOf("", "A team", "Work 💻", "📌text", "🔥🔥 Срочно", "© Company")) {
            assertEquals(ListLabel(null, name), ListLabel.parse(name))
        }
    }
}
