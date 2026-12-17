// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.text.format.DateFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * A task's due time in words, by this phone's own day and language: "18:00", "tomorrow 9:30", "Fri 14:00", "12 Mar";
 * and the quick choices of a due time (this evening, tomorrow morning, next week).
 */
object Due {
    /** The words a due time is told in, in the phone's language. */
    data class Words(
        val locale: Locale, val today: String, val tomorrow: String, val yesterday: String,
        val clock24: Boolean = true,
    )

    fun words(context: Context) = Words(
        context.resources.configuration.locales[0],
        context.getString(R.string.due_today), context.getString(R.string.due_tomorrow),
        context.getString(R.string.due_yesterday), DateFormat.is24HourFormat(context),
    )

    fun short(ms: Long, words: Words, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): String {
        val at = Instant.ofEpochMilli(ms).atZone(zone)
        val day = at.toLocalDate()
        val clock = at.format(DateTimeFormatter.ofPattern(if (words.clock24) "H:mm" else "h:mm a", words.locale))
        return when {
            day == today -> clock
            day == today.plusDays(1) -> "${words.tomorrow} $clock"
            day == today.minusDays(1) -> "${words.yesterday} $clock"
            day.isAfter(today) && day.isBefore(today.plusDays(7)) ->
                "${at.format(DateTimeFormatter.ofPattern("EE", words.locale)).trimEnd('.')} $clock"
            else -> at.format(DateTimeFormatter.ofPattern("d MMM", words.locale)).trimEnd('.')
        }
    }

    fun long(ms: Long, words: Words, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): String {
        val said = short(ms, words, zone, today)
        return if (Instant.ofEpochMilli(ms).atZone(zone).toLocalDate() == today) "${words.today} $said" else said
    }

    /** Whether the time has passed. */
    fun late(ms: Long, now: Long) = ms < now

    // Quick choices, by this phone's clock.

    private val EVENING = LocalTime.of(18, 0)
    private val MORNING = LocalTime.of(9, 0)

    /** Today at 18:00, while there is an hour left before it; null later in the day. */
    fun evening(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val at = Instant.ofEpochMilli(now).atZone(zone)
        val evening = at.toLocalDate().atTime(EVENING).atZone(zone)
        return if (at.plusHours(1).isAfter(evening)) null else evening.toInstant().toEpochMilli()
    }

    /** Tomorrow at 9:00. */
    fun tomorrow(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atTime(MORNING).atZone(zone)
            .toInstant().toEpochMilli()

    /** Next Monday at 9:00 (a week on, if today is Monday). */
    fun nextWeek(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            .atTime(MORNING).atZone(zone).toInstant().toEpochMilli()
}
