// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageTest {
    @Test
    fun theAppsLocaleIsReadBack() {
        assertEquals(Language.Choice.System, Language.choiceOf(null))
        assertEquals(Language.Choice.System, Language.choiceOf(""))
        assertEquals(Language.Choice.English, Language.choiceOf("en"))
        assertEquals(Language.Choice.English, Language.choiceOf("en-GB"))
        assertEquals(Language.Choice.Russian, Language.choiceOf("ru-RU,en"))
        assertEquals(Language.Choice.Ukrainian, Language.choiceOf("uk_UA"))
        assertEquals(Language.Choice.Ukrainian, Language.choiceOf("UK"))
        // A language the app does not have is the system's.
        assertEquals(Language.Choice.System, Language.choiceOf("de"))
    }

    @Test
    fun eachChoiceIsWrittenAsItsTag() {
        Language.Choice.entries.forEach { assertEquals(it, Language.choiceOf(Language.tagsOf(it))) }
        assertEquals("", Language.tagsOf(Language.Choice.System))
        assertEquals("uk", Language.tagsOf(Language.Choice.Ukrainian))
    }
}
