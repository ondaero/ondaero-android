// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.DayOfWeek

/**
 * The planner's own settings, kept on this phone: each one changes what a screen does, and each survives a restart.
 * Remote and pairing settings are not here; they belong to Devices.
 */
object TaskPrefs {
    enum class Start { Today, Lists, Calendar }

    enum class CalendarMode { Schedule, Day, ThreeDays, Week }

    /** Time as the phone shows it, or always 24-hour, or always 12-hour. */
    enum class Clock { System, H24, H12 }

    data class Prefs(
        val start: Start = Start.Today,
        /** Where a task typed outside a list goes: a list's id, or null for the hub's default list. */
        val defaultList: String? = null,
        val showDone: Boolean = false,
        val weekStart: DayOfWeek = DayOfWeek.MONDAY,
        val clock: Clock = Clock.System,
        val calendarMode: CalendarMode = CalendarMode.Schedule,
        /** A reminder makes a sound (its own channel), or comes silently. */
        val sound: Boolean = true,
        /** "Tomorrow" and "this evening", for a reminder: hours of the day. */
        val morningHour: Int = 9,
        val eveningHour: Int = 19,
    )

    private const val FILE = "task-prefs"
    private val _prefs = MutableStateFlow(Prefs())
    val prefs: StateFlow<Prefs> = _prefs
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        _prefs.value = Prefs(
            start = enumOr(p.getString("start", null), Start.Today),
            defaultList = p.getString("default_list", null),
            showDone = p.getBoolean("show_done", false),
            weekStart = enumOr(p.getString("week_start", null), DayOfWeek.MONDAY),
            clock = enumOr(p.getString("clock", null), Clock.System),
            calendarMode = enumOr(p.getString("calendar_mode", null), CalendarMode.Schedule),
            sound = p.getBoolean("sound", true),
            morningHour = p.getInt("morning_hour", 9).coerceIn(5, 12),
            eveningHour = p.getInt("evening_hour", 19).coerceIn(16, 23),
        )
    }

    fun change(context: Context, how: (Prefs) -> Prefs) {
        val next = how(_prefs.value)
        _prefs.value = next
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("start", next.start.name)
            .putString("default_list", next.defaultList)
            .putBoolean("show_done", next.showDone)
            .putString("week_start", next.weekStart.name)
            .putString("clock", next.clock.name)
            .putString("calendar_mode", next.calendarMode.name)
            .putBoolean("sound", next.sound)
            .putInt("morning_hour", next.morningHour)
            .putInt("evening_hour", next.eveningHour)
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        name?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: fallback
}
