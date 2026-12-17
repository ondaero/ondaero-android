// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

/**
 * The shared timer moved on the phone itself while the server is away (hub/isle_hub/pomodoro.py, the same rules): the
 * phone keeps counting, and gives the server its timer whole ("set") once back.
 */
object TimerMath {
    private const val MINUTE = 60_000L

    fun duration(config: Sync.TimerConfig, phase: String): Long = when (phase) {
        "short_break" -> config.shortBreak
        "long_break" -> config.longBreak
        else -> config.focus
    }.coerceAtLeast(1) * MINUTE

    fun idle(config: Sync.TimerConfig = Sync.TimerConfig()) =
        Sync.Timer("idle", false, null, duration(config, "focus"), duration(config, "focus"), 0, config)

    /** `action` (start, pause, stop, skip, phase, config) at `now` (the server's clock), as the hub applies it. */
    fun apply(timer: Sync.Timer, action: String, now: Long, args: Map<String, Any?> = emptyMap()): Sync.Timer {
        val ticked = tick(timer, now)
        return when (action) {
            "start" -> when {
                ticked.running -> ticked
                ticked.phase == "idle" -> enter(ticked, "focus", now, running = true)
                else -> ticked.copy(running = true, endsAtMs = now + ticked.remainingMs)
            }
            "pause" -> if (ticked.running && ticked.endsAtMs != null) {
                ticked.copy(running = false, endsAtMs = null, remainingMs = (ticked.endsAtMs - now).coerceAtLeast(0))
            } else ticked
            "stop" -> idle(ticked.config)
            "skip" -> if (ticked.phase == "idle") ticked else advance(ticked, now, completed = false)
            "phase" -> when (val phase = args["phase"]) {
                "idle" -> idle(ticked.config)
                "focus", "short_break", "long_break" -> enter(ticked, phase as String, now, running = true)
                else -> ticked
            }
            "config" -> {
                val config = configOf(args)
                // The phase under way keeps its length; an idle timer shows the new focus at once.
                if (ticked.phase == "idle") idle(config).copy(completed = ticked.completed) else ticked.copy(config = config)
            }
            else -> ticked
        }
    }

    /** The phase that ran out by `now` ended, and the next one begun as the settings say. */
    fun tick(timer: Sync.Timer, now: Long): Sync.Timer {
        var shown = timer
        // Several may have ended while the phone was away: each in turn, from when the last one ended.
        repeat(16) {
            val ends = shown.endsAtMs
            if (!shown.running || ends == null || now < ends) return shown
            shown = advance(shown, ends, completed = true)
        }
        return shown
    }

    private fun advance(timer: Sync.Timer, now: Long, completed: Boolean): Sync.Timer {
        val config = timer.config
        return when (timer.phase) {
            "focus" -> {
                val done = timer.completed + if (completed) 1 else 0
                val long = completed && done % config.sessions.coerceAtLeast(1) == 0
                enter(timer.copy(completed = done), if (long) "long_break" else "short_break", now, config.autoBreaks)
            }
            "long_break" -> enter(timer.copy(completed = 0), "focus", now, config.autoFocus)
            else -> enter(timer, "focus", now, config.autoFocus)
        }
    }

    private fun enter(timer: Sync.Timer, phase: String, now: Long, running: Boolean): Sync.Timer {
        val length = duration(timer.config, phase)
        return timer.copy(
            phase = phase, running = running, endsAtMs = if (running) now + length else null,
            remainingMs = length, durationMs = length,
        )
    }

    /** The config as the hub takes it with "config": every key, as a missing one goes back to its default there. */
    fun configArgs(config: Sync.TimerConfig): Map<String, Any> = mapOf(
        "focus_minutes" to config.focus, "short_break_minutes" to config.shortBreak,
        "long_break_minutes" to config.longBreak, "sessions_before_long_break" to config.sessions,
        "auto_start_breaks" to config.autoBreaks, "auto_start_focus" to config.autoFocus,
    )

    /** The hub's Config.of: minutes and sessions 1–240, anything else its default. */
    fun configOf(args: Map<String, Any?>): Sync.TimerConfig {
        val base = Sync.TimerConfig()
        fun count(key: String, default: Int) = (args[key] as? Int)?.takeIf { it in 1..240 } ?: default
        fun flag(key: String, default: Boolean) = args[key] as? Boolean ?: default
        return Sync.TimerConfig(
            count("focus_minutes", base.focus), count("short_break_minutes", base.shortBreak),
            count("long_break_minutes", base.longBreak), count("sessions_before_long_break", base.sessions),
            flag("auto_start_breaks", base.autoBreaks), flag("auto_start_focus", base.autoFocus),
        )
    }

    /** The timer as the server keeps it (Pomodoro.dump), for "set". */
    fun dump(timer: Sync.Timer, now: Long): Map<String, Any?> = mapOf(
        "config" to configArgs(timer.config),
        "phase" to timer.phase,
        "ends_at_ms" to timer.endsAtMs,
        "started_at_ms" to if (timer.running) now else null,
        "remaining_ms" to (timer.endsAtMs?.let { (it - now).coerceAtLeast(0) } ?: timer.remainingMs),
        "duration_ms" to timer.durationMs,
        "completed_sessions" to timer.completed,
    )
}
