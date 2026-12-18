package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class LanguageTagTest {
    @Test fun theHubIsToldTheAppsLanguage() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
            assertEquals("ru-RU", Hub.language())
            Locale.setDefault(Locale.ENGLISH)
            assertEquals("en", Hub.language())
        } finally {
            Locale.setDefault(before)
        }
    }
}
