// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import com.ondaero.android.ui.focusWeek
import com.ondaero.android.ui.minutesWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class TimerMathTest {
    private val config = Sync.TimerConfig(focus = 25, shortBreak = 5, longBreak = 15, sessions = 2)

    @Test
    fun startsAFocusFromIdle() {
        val started = TimerMath.apply(TimerMath.idle(config), "start", 1_000)
        assertEquals("focus", started.phase)
        assertTrue(started.running)
        assertEquals(1_000 + 25 * 60_000L, started.endsAtMs)
    }

    @Test
    fun pausesAndResumesWithTheTimeLeft() {
        val started = TimerMath.apply(TimerMath.idle(config), "start", 0)
        val paused = TimerMath.apply(started, "pause", 10 * 60_000L)
        assertFalse(paused.running)
        assertEquals(15 * 60_000L, paused.remainingMs)
        val resumed = TimerMath.apply(paused, "start", 20 * 60_000L)
        assertEquals(35 * 60_000L, resumed.endsAtMs)
    }

    @Test
    fun aFinishedFocusGoesToABreakAndEverySecondToALongOne() {
        var timer = TimerMath.apply(TimerMath.idle(config), "start", 0)
        timer = TimerMath.tick(timer, 25 * 60_000L)
        assertEquals("short_break", timer.phase)
        assertTrue("breaks start by themselves", timer.running)
        assertEquals(1, timer.completed)
        timer = TimerMath.tick(timer, 30 * 60_000L)
        assertEquals("focus", timer.phase)
        assertFalse("a focus waits for the person", timer.running)
        timer = TimerMath.apply(timer, "start", 31 * 60_000L)
        timer = TimerMath.tick(timer, 56 * 60_000L)
        assertEquals("long_break", timer.phase)
    }

    @Test
    fun aSkippedFocusDoesNotCount() {
        val timer = TimerMath.apply(TimerMath.apply(TimerMath.idle(config), "start", 0), "skip", 60_000)
        assertEquals("short_break", timer.phase)
        assertEquals(0, timer.completed)
    }

    @Test
    fun theDumpIsWhatTheServerTakes() {
        val timer = TimerMath.apply(TimerMath.idle(config), "start", 0)
        val dump = TimerMath.dump(timer, 60_000)
        assertEquals("focus", dump["phase"])
        assertEquals(24 * 60_000L, dump["remaining_ms"])
        @Suppress("UNCHECKED_CAST")
        assertEquals(2, (dump["config"] as Map<String, Any>)["sessions_before_long_break"])
    }
}

class WordsTest {
    private val zone = ZoneId.of("Europe/Kyiv")
    private val today = LocalDate.of(2026, 12, 16)
    private val ru = Due.Words(java.util.Locale.forLanguageTag("ru"), "сегодня", "завтра", "вчера")

    private fun at(day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun dueTimesInWords() {
        assertEquals("18:00", Due.short(at(16, 18, 0), ru, zone, today))
        assertEquals("сегодня 18:00", Due.long(at(16, 18, 0), ru, zone, today))
        assertEquals("завтра 9:30", Due.short(at(17, 9, 30), ru, zone, today))
        assertTrue(Due.short(at(19, 14, 0), ru, zone, today).endsWith("14:00"))
        assertEquals("31 дек", Due.short(at(31, 10, 0), ru, zone, today))
    }

    @Test
    fun focusMinutesByDay() {
        val log = listOf(Sync.Focus(at(16, 10, 0), 25), Sync.Focus(at(16, 11, 0), 25), Sync.Focus(at(14, 9, 0), 50))
        val week = focusWeek(log, 0, zone, today)
        assertEquals(listOf(0, 0, 0, 0, 50, 0, 50), week)
        assertEquals("50 мин", minutesWords(50, "%1\$d мин", "%1\$d ч", "%1\$d ч %2\$d мин"))
        assertEquals("1 ч 40 мин", minutesWords(100, "%1\$d мин", "%1\$d ч", "%1\$d ч %2\$d мин"))
        assertEquals("2 ч", minutesWords(120, "%1\$d мин", "%1\$d ч", "%1\$d ч %2\$d мин"))
    }

    @Test
    fun linksAndFileNames() {
        assertTrue(Asks.link("https://example.com/a?b=c"))
        assertFalse(Asks.link("see https://example.com"))
        assertEquals("a_b_.txt", Asks.safeName("a/b:.txt"))
        assertNull(null)
    }
}

class TimerChoicesTest {
    private val config = Sync.TimerConfig(focus = 25, shortBreak = 5, longBreak = 15, sessions = 4)

    @Test
    fun aPhaseStartsAtOnce() {
        val timer = TimerMath.apply(TimerMath.idle(config), "phase", 1_000, mapOf("phase" to "long_break"))
        assertEquals("long_break", timer.phase)
        assertTrue(timer.running)
        assertEquals(1_000 + 15 * 60_000L, timer.endsAtMs)
        assertEquals("idle", TimerMath.apply(timer, "phase", 2_000, mapOf("phase" to "idle")).phase)
        assertEquals(timer, TimerMath.apply(timer, "phase", 1_000, mapOf("phase" to "nap")))
    }

    @Test
    fun newLengthsAsTheHubTakesThem() {
        val wanted = config.copy(focus = 50, shortBreak = 10, autoFocus = true)
        val idle = TimerMath.apply(TimerMath.idle(config), "config", 0, TimerMath.configArgs(wanted))
        assertEquals(wanted, idle.config)
        assertEquals(50 * 60_000L, idle.remainingMs)
        // A phase under way keeps its length.
        val running = TimerMath.apply(TimerMath.idle(config), "start", 0)
        val changed = TimerMath.apply(running, "config", 0, TimerMath.configArgs(wanted))
        assertEquals(25 * 60_000L, changed.endsAtMs)
        assertEquals(50, changed.config.focus)
        // Out of range or missing: the default, as the hub's Config.of.
        assertEquals(Sync.TimerConfig(), TimerMath.configOf(mapOf("focus_minutes" to 0, "short_break_minutes" to 500)))
    }

    @Test
    fun stepsLandOnTheirMultiples() {
        assertEquals(30, com.ondaero.android.ui.stepped(25, true, 5, 5..180))
        assertEquals(25, com.ondaero.android.ui.stepped(27, false, 5, 5..180))
        assertEquals(5, com.ondaero.android.ui.stepped(5, false, 5, 5..180))
        assertEquals(12, com.ondaero.android.ui.stepped(12, true, 1, 1..12))
    }
}

class TaskListsTest {
    private val zone = ZoneId.of("Europe/Kyiv")
    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun task(id: String, due: Long? = null, done: Boolean = false, created: Long = 0, updated: Long = 0) =
        Sync.Task(id, id, done, created, updated, due)

    @Test
    fun todayLaterUndatedAndDone() {
        val now = at(16, 12)
        val tasks = listOf(
            task("late", at(15, 9)), task("tonight", at(16, 20)), task("tomorrow", at(17, 9)),
            task("next", at(23, 9)), task("old", created = 1), task("new", created = 2),
            task("done1", done = true, updated = 5), task("done2", at(16, 8), done = true, updated = 9),
            task("new"),
        )
        val sections = TaskLists.sections(tasks, now, 0, zone)
        assertEquals(listOf("late", "tonight"), sections.today.map { it.id })
        assertEquals(listOf("tomorrow", "next"), sections.later.map { it.id })
        assertEquals(listOf("new", "old"), sections.undated.map { it.id })
        assertEquals(listOf("done2", "done1"), sections.done.map { it.id })
    }

    @Test
    fun quickDueTimes() {
        assertEquals(at(16, 18), Due.evening(at(16, 12), zone))
        assertNull("no evening an hour before it", Due.evening(at(16, 17, 30), zone))
        assertEquals(at(17, 9), Due.tomorrow(at(16, 23, 50), zone))
        // 16 Dec 2026 is a Wednesday: the next Monday is the 21st.
        assertEquals(at(21, 9), Due.nextWeek(at(16, 12), zone))
        assertEquals(at(28, 9), Due.nextWeek(at(21, 8), zone))
    }

    @Test
    fun dueWordsInEnglish() {
        val en = Due.Words(java.util.Locale.ENGLISH, "today", "tomorrow", "yesterday")
        val today = LocalDate.of(2026, 12, 16)
        assertEquals("tomorrow 9:00", Due.short(at(17, 9), en, zone, today))
        assertEquals("31 Dec", Due.short(at(31, 10), en, zone, today))
        assertEquals("today 18:00", Due.long(at(16, 18), en, zone, today))
    }

    @Test
    fun transferSizesReadAsPeopleSayThem() {
        assertEquals("512 B", Transfers.sizeText(512))
        assertEquals("3.4 KB", Transfers.sizeText(3_400))
        assertEquals("12 MB", Transfers.sizeText(12_000_000))
        assertEquals("1.2 GB", Transfers.sizeText(1_200_000_000))
    }

    @Test
    fun aTransferSaysHowFarItIs() {
        val going = Transfers.Transfer(1, Transfers.Way.Out, "a.pdf", "Laptop", size = 2000, done = 500)
        assertEquals(25, going.percent)
        assertEquals(1f, going.copy(state = Transfers.State.Done).fraction)
        assertEquals(0f, going.copy(size = 0).fraction)
    }
}
