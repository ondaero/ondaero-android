package com.ondaero.android

import org.junit.Assert.*
import org.junit.Test

class WebNoteTest {
    @Test fun windows() {
        val raw = "🚀 [Сайт](https://example.org/a(b)?a=1&b=2) http://example.org/test."
        val saved = raw + "\n" + NoteParts.project("a")
        val parts = NoteParts.parse(saved)
        val shown = webNote(parts.text)
        assertEquals("🚀 Сайт http://example.org/test.", shown.text)
        assertEquals(listOf("https://example.org/a(b)?a=1&b=2","http://example.org/test"),shown.spans.map { it.url })
        assertEquals("Сайт",shown.text.substring(shown.spans.first().start,shown.spans.first().end))
        assertEquals(saved,parts.encode())
    }
    @Test fun unsafe() {
        assertTrue(webNote("[bad](javascript:x) file:///x intent://bad https://a@b").spans.isEmpty())
    }
}
