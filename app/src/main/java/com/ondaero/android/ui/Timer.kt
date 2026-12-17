// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TimerMath
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/** A timer phase's name in the phone's language. */
@Composable
fun phaseLabel(phase: String): String = stringResource(phaseText(phase))

fun phaseText(phase: String) = when (phase) {
    "focus" -> R.string.phase_focus
    "short_break" -> R.string.phase_short_break
    "long_break" -> R.string.phase_long_break
    else -> R.string.phase_idle
}

/** Minutes as "25 min", "1 h 40 min", in the phone's language. */
@Composable
fun minutesText(minutes: Int): String =
    minutesWords(minutes, stringResource(R.string.unit_min), stringResource(R.string.unit_h),
        stringResource(R.string.unit_h_min))

/**
 * The shared timer, big: its phase and time left in a ring that starts and pauses at a tap, reset and skip at its
 * sides, a phase to start at once while it waits, its lengths, and today's focus.
 */
@Composable
fun TimerCard(timer: Sync.Timer?, modifier: Modifier) {
    val palette = LocalPalette.current
    val look = LocalLook.current
    val context = LocalContext.current
    var lengths by remember { mutableStateOf(false) }
    GlassCard(modifier) {
        if (timer == null) {
            Text(stringResource(R.string.phase_idle), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.timer_waiting), color = palette.secondary)
            return@GlassCard
        }
        @Suppress("UNUSED_VARIABLE") val now = rememberNow(timer.running)
        val left = timer.left(Sync.offsetMs)
        val idle = timer.phase == "idle"
        val phaseColor = if (timer.phase.endsWith("break")) palette.good else palette.accent
        val toggleLabel = stringResource(when {
            timer.running -> R.string.timer_pause
            idle -> R.string.timer_start
            else -> R.string.timer_resume
        })
        val toggle = { Sync.timer(if (timer.running) "pause" else "start") }

        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(phaseLabel(timer.phase), label = "phase") { name ->
                Text(name, style = MaterialTheme.typography.titleMedium.copy(color = phaseColor))
            }
            Spacer(Modifier.weight(1f))
            // Sessions done before the long break, as dots.
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val every = timer.config.sessions.coerceAtLeast(1)
                repeat(every.coerceAtMost(12)) { index ->
                    val on = index < timer.completed % every
                    Box(Modifier.size(7.dp).clip(CircleShape)
                        .background(if (on) phaseColor else palette.secondary.copy(alpha = 0.35f)))
                }
            }
            Spacer(Modifier.width(6.dp))
            val lengthsLabel = stringResource(R.string.timer_lengths)
            Box(
                Modifier.size(40.dp).clip(CircleShape).springPress({ lengths = true })
                    .semantics { contentDescription = lengthsLabel },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Tune, null, tint = palette.secondary, modifier = Modifier.size(20.dp)) }
        }

        // The ring: the time left inside, the part done around; a tap starts or pauses.
        val progress = if (timer.durationMs > 0 && !idle) 1f - (left.toFloat() / timer.durationMs).coerceIn(0f, 1f) else 0f
        val shown by animateFloatAsState(progress, Motion.spring(look), label = "progress")
        val track = palette.text.copy(alpha = 0.08f)
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(228.dp).clip(CircleShape).springPress(toggle, Feel.Confirm)
                    .semantics { contentDescription = toggleLabel }
                    .drawBehind {
                        val stroke = 10.dp.toPx()
                        val inset = stroke / 2
                        val arc = Size(size.width - stroke, size.height - stroke)
                        drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                        if (shown > 0f) {
                            drawArc(phaseColor, -90f, 360f * shown, false, Offset(inset, inset), arc,
                                style = Stroke(stroke, cap = StrokeCap.Round))
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        clock(left),
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 60.sp, lineHeight = 64.sp,
                            fontFeatureSettings = "tnum"),
                    )
                    val ends = timer.endsAtMs
                    Text(
                        when {
                            timer.running && ends != null -> stringResource(R.string.timer_ends_at,
                                DateFormat.getTimeFormat(context).format(Date(ends - Sync.offsetMs)))
                            idle -> stringResource(R.string.timer_ready)
                            else -> stringResource(R.string.timer_paused)
                        },
                        style = MaterialTheme.typography.bodyMedium, color = palette.secondary,
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            RoundControl(Icons.Rounded.RestartAlt, stringResource(R.string.timer_reset), enabled = !idle,
                feel = Feel.Reject) { Sync.timer("stop") }
            Spacer(Modifier.width(28.dp))
            Box(
                Modifier.size(76.dp).springPress(toggle, Feel.Confirm).clip(CircleShape).background(phaseColor)
                    .semantics { contentDescription = toggleLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (timer.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = palette.onAccent,
                    modifier = Modifier.size(38.dp))
            }
            Spacer(Modifier.width(28.dp))
            RoundControl(Icons.Rounded.SkipNext, stringResource(R.string.timer_skip), enabled = !idle) {
                Sync.timer("skip")
            }
        }

        // While it waits, any phase can start at once (the hub's "phase").
        AnimatedVisibility(!timer.running, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            PhaseChoices(timer.config)
        }

        val log by Sync.focusLog.collectAsStateWithLifecycle()
        val zone = ZoneId.systemDefault()
        val today = focusWeek(log, Sync.offsetMs, zone, LocalDate.now(zone)).last()
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.timer_today, minutesText(today)), style = MaterialTheme.typography.bodyMedium,
                color = palette.secondary, modifier = Modifier.weight(1f))
            if (timer.phase == "focus") {
                val every = timer.config.sessions.coerceAtLeast(1)
                Text(stringResource(R.string.timer_session, timer.completed % every + 1, every),
                    style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
            }
        }
    }
    if (lengths && timer != null) LengthsDialog(timer.config) { lengths = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhaseChoices(config: Sync.TimerConfig) {
    val palette = LocalPalette.current
    Column(Modifier.padding(top = 16.dp)) {
        Text(stringResource(R.string.timer_start_now), style = MaterialTheme.typography.labelMedium,
            color = palette.secondary, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((phase, minutes) in listOf("focus" to config.focus, "short_break" to config.shortBreak,
                "long_break" to config.longBreak)) {
                val color = if (phase == "focus") palette.accent else palette.good
                Text(
                    "${phaseLabel(phase)} · ${minutesText(minutes)}",
                    style = MaterialTheme.typography.labelLarge, color = color,
                    modifier = Modifier.clip(RoundedCornerShape(14.dp))
                        .springPress({ Sync.timer("phase", mapOf("phase" to phase)) }, Feel.Confirm)
                        .background(color.copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }
    }
}

/** A round glass button beside the big one; dimmed when it has nothing to do. */
@Composable
private fun RoundControl(icon: ImageVector, label: String, enabled: Boolean, feel: Feel = Feel.Tap, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier.size(54.dp).springPress(if (enabled) onClick else null, feel).clip(CircleShape)
            .background(palette.text.copy(alpha = if (palette.dark) 0.10f else 0.06f))
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = palette.text.copy(alpha = if (enabled) 1f else 0.3f), modifier = Modifier.size(26.dp))
    }
}

/** `value` a step up or down, onto the step's multiples, within `range`. */
fun stepped(value: Int, up: Boolean, step: Int, range: IntRange): Int =
    (if (up) (value / step + 1) * step else ((value - 1) / step) * step).coerceIn(range)

/** The timer's lengths, shared by every device (the hub's "config"). */
@Composable
private fun LengthsDialog(config: Sync.TimerConfig, close: () -> Unit) {
    var draft by remember { mutableStateOf(config) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.lengths_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Stepper(stringResource(R.string.lengths_focus), minutesText(draft.focus)) { up ->
                    draft = draft.copy(focus = stepped(draft.focus, up, 5, 5..180))
                }
                Stepper(stringResource(R.string.lengths_short), minutesText(draft.shortBreak)) { up ->
                    draft = draft.copy(shortBreak = stepped(draft.shortBreak, up, 1, 1..60))
                }
                Stepper(stringResource(R.string.lengths_long), minutesText(draft.longBreak)) { up ->
                    draft = draft.copy(longBreak = stepped(draft.longBreak, up, 5, 5..90))
                }
                Stepper(stringResource(R.string.lengths_sessions), "${draft.sessions}") { up ->
                    draft = draft.copy(sessions = stepped(draft.sessions, up, 1, 1..12))
                }
                Toggle(stringResource(R.string.lengths_auto_breaks), draft.autoBreaks) {
                    draft = draft.copy(autoBreaks = it)
                }
                Toggle(stringResource(R.string.lengths_auto_focus), draft.autoFocus) {
                    draft = draft.copy(autoFocus = it)
                }
                Text(stringResource(R.string.lengths_shared), style = MaterialTheme.typography.bodySmall,
                    color = LocalPalette.current.secondary, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = {
            TextButton({
                if (draft != config) Sync.timer("config", TimerMath.configArgs(draft))
                close()
            }) { Text(stringResource(R.string.devices_save)) }
        },
        dismissButton = {
            Row {
                TextButton({ draft = Sync.TimerConfig() }) { Text(stringResource(R.string.lengths_defaults)) }
                TextButton(close) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

@Composable
private fun Stepper(label: String, value: String, step: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        StepButton(Icons.Rounded.Remove, stringResource(R.string.lengths_less)) { step(false) }
        Text(value, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = palette.text, modifier = Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        StepButton(Icons.Rounded.Add, stringResource(R.string.lengths_more)) { step(true) }
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier.size(36.dp).springPress(onClick, Feel.Tick).clip(CircleShape)
            .background(palette.text.copy(alpha = if (palette.dark) 0.10f else 0.06f))
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = palette.text, modifier = Modifier.size(18.dp)) }
}

