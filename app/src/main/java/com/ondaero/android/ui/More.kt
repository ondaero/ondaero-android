// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.BuildConfig
import com.ondaero.android.Hub
import com.ondaero.android.R
import androidx.compose.ui.res.stringResource
import com.ondaero.android.Sync
import com.ondaero.android.Updates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar

// Focus statistics

/** Minutes of finished focus on each of the last seven days (today last), by this phone's day. */
fun focusWeek(log: List<Sync.Focus>, offsetMs: Long, zone: ZoneId, today: LocalDate): List<Int> =
    (6 downTo 0).map { back ->
        val day = today.minusDays(back.toLong())
        log.filter { Instant.ofEpochMilli(it.endMs - offsetMs).atZone(zone).toLocalDate() == day }.sumOf { it.minutes }
    }

/** Minutes in words, by the units' patterns ("%1$d min", "%1$d h", "%1$d h %2$d min"). */
fun minutesWords(minutes: Int, min: String, hours: String, both: String) =
    when {
        minutes < 60 -> min.format(minutes)
        minutes % 60 == 0 -> hours.format(minutes / 60)
        else -> both.format(minutes / 60, minutes % 60)
    }

@Composable
fun FocusCard(modifier: Modifier) {
    val palette = LocalPalette.current
    val look = LocalLook.current
    val log by Sync.focusLog.collectAsStateWithLifecycle()
    val zone = ZoneId.systemDefault()
    val week = focusWeek(log, Sync.offsetMs, zone, LocalDate.now(zone))
    val most = (week.maxOrNull() ?: 0).coerceAtLeast(25)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    GlassCard(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.focus_today), style = MaterialTheme.typography.labelLarge, color = palette.secondary)
                Text(minutesText(week.last()), style = MaterialTheme.typography.headlineMedium)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(stringResource(R.string.focus_week), style = MaterialTheme.typography.labelLarge, color = palette.secondary)
                Text(minutesText(week.sum()), style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom) {
            week.forEachIndexed { index, minutes ->
                val share by animateFloatAsState((minutes / most.toFloat()).coerceIn(0.04f, 1f),
                    Motion.spring(look), label = "bar")
                val day = LocalDate.now(zone).minusDays((6 - index).toLong())
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(share * 0.75f).clip(RoundedCornerShape(6.dp))
                        .background(if (index == 6) palette.accent else palette.accent.copy(alpha = 0.35f)))
                    Text(day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, locale).trimEnd('.'), style = MaterialTheme.typography.labelSmall,
                        color = palette.secondary, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

// Today's calendar, from the phone's own calendars (the Google account already on it)

data class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean)

private fun today(context: Context): List<Event> {
    val untitled = context.getString(R.string.calendar_untitled)
    val start = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
        android.content.ContentUris.appendId(it, start)
        android.content.ContentUris.appendId(it, start + 24 * 3600_000L)
    }.build()
    val events = mutableListOf<Event>()
    context.contentResolver.query(
        uri,
        arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY),
        "${CalendarContract.Instances.VISIBLE} = 1", null, "${CalendarContract.Instances.BEGIN} ASC",
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            events += Event(cursor.getString(0) ?: untitled, cursor.getLong(1), cursor.getLong(2),
                cursor.getInt(3) == 1)
        }
    }
    val now = System.currentTimeMillis()
    return events.filter { it.allDay || it.end > now }.take(6)
}

@Composable
fun CalendarCard(modifier: Modifier) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    var allowed by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED)
    }
    var events by remember { mutableStateOf<List<Event>?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(allowed) {
        while (allowed) {
            events = withContext(Dispatchers.IO) { runCatching { today(context) }.getOrNull() }
            delay(5 * 60_000L)
        }
    }
    GlassCard(modifier, onClick = if (allowed) null else ({ ask.launch(Manifest.permission.READ_CALENDAR) })) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.CalendarMonth, palette.accent)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.pl_today), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        when {
            !allowed -> Text(stringResource(R.string.calendar_allow), color = palette.secondary)
            events == null -> Text("…", color = palette.secondary)
            events!!.isEmpty() -> Text(stringResource(R.string.calendar_none), color = palette.secondary)
            else -> events!!.forEach { event ->
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).height(30.dp).clip(RoundedCornerShape(2.dp)).background(palette.accent))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(event.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        val format = DateFormat.getTimeFormat(context)
                        Text(if (event.allDay) stringResource(R.string.pl_cal_all_day) else
                            "${format.format(event.begin)} – ${format.format(event.end)}",
                            style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
                    }
                }
            }
        }
    }
}

// The remote's extras: the computer's apps' sound, its power, the presentation clicker

/** The computer the volume buttons turn pages on, while the Remote tab is open; none when off. */
object Presenter {
    val target = MutableStateFlow<String?>(null)
}

@Composable
fun RemoteExtras(computer: Sync.Device) {
    val palette = LocalPalette.current
    val mixers by Sync.mixers.collectAsStateWithLifecycle()
    val presenting by Presenter.target.collectAsStateWithLifecycle()
    var mixer by remember(computer.accepts) { mutableStateOf(false) }
    var power by remember(computer.accepts) { mutableStateOf<String?>(null) }
    val send = { name: String, args: Map<String, Any> -> Sync.command(computer.id, name, args) }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (computer.runs("mixer")) GlassButton(null, Icons.Rounded.Equalizer, controlLabel(R.string.link_mixer), prominent = mixer) {
            mixer = !mixer
            if (mixer) Sync.askMixer(computer.id)
        }
        if (computer.runs("key")) GlassButton(null, Icons.Rounded.Slideshow, controlLabel(R.string.link_slides), prominent = presenting == computer.id) {
            Presenter.target.value = if (presenting == computer.id) null else computer.id
        }
        Spacer(Modifier.weight(1f))
        if (computer.runs("power")) GlassButton(null, Icons.Rounded.Bedtime, controlLabel(R.string.power_sleep)) { power = "sleep" }
        if (computer.runs("power")) GlassButton(null, Icons.Rounded.PowerSettingsNew, controlLabel(R.string.power_off), danger = true) { power = "shutdown" }
    }
    if (presenting == computer.id) {
        Text(stringResource(R.string.presenter_note),
            style = MaterialTheme.typography.bodyMedium, color = palette.secondary, modifier = Modifier.padding(top = 8.dp))
    }
    if (mixer) {
        LaunchedEffect(computer.id) {
            // The computer tells its apps again now and then while the list is open.
            while (true) {
                delay(4000)
                Sync.askMixer(computer.id)
            }
        }
        val apps = mixers[computer.id]
        Column(Modifier.padding(top = 8.dp)) {
            when {
                apps == null -> Text(stringResource(R.string.mixer_asking), color = palette.secondary)
                apps.isEmpty() -> Text(stringResource(R.string.mixer_none), color = palette.secondary)
                else -> apps.forEach { app -> MixerRow(app) { level, muted ->
                    if (muted != null) send("mixer", mapOf("action" to "mute", "id" to app.id, "muted" to muted))
                    else send("mixer", mapOf("action" to "set", "id" to app.id, "level" to level))
                } }
            }
        }
    }
    power?.let { action ->
        AlertDialog(
            onDismissRequest = { power = null },
            title = { Text(stringResource(if (action == "sleep") R.string.power_sleep_title else R.string.power_off_title, computer.name)) },
            text = { Text(stringResource(if (action == "sleep") R.string.power_sleep_text else R.string.power_off_text)) },
            confirmButton = {
                TextButton({
                    power = null
                    send("power", mapOf("action" to action))
                }) { Text(stringResource(if (action == "sleep") R.string.power_sleep else R.string.power_off), color = if (action == "sleep") palette.accent else palette.danger) }
            },
            dismissButton = { TextButton({ power = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun MixerRow(app: Sync.Sound, change: (Int, Boolean?) -> Unit) {
    val palette = LocalPalette.current
    var level by remember(app.id) { mutableFloatStateOf(app.level.toFloat()) }
    var moving by remember { mutableStateOf(false) }
    LaunchedEffect(app.level) { if (!moving) level = app.level.toFloat() }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(18.dp)).springPress({ change(level.toInt(), !app.muted) }),
            contentAlignment = Alignment.Center) {
            Icon(if (app.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, null,
                tint = if (app.muted) palette.danger else palette.secondary, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(app.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Slider(
                level, { level = it; moving = true },
                valueRange = 0f..100f,
                onValueChangeFinished = { moving = false; change(level.toInt(), null) },
                modifier = Modifier.height(28.dp),
            )
        }
        Text("${level.toInt()}", style = MaterialTheme.typography.labelLarge, color = palette.secondary,
            modifier = Modifier.width(34.dp).padding(start = 6.dp))
    }
}

// The update from the person's own server

@Composable
fun UpdateCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val available by Updates.available.collectAsStateWithLifecycle()
    val step by Updates.step.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(Updates.allowed(context)) }
    var looked by remember { mutableStateOf(false) }
    var unreachable by remember { mutableStateOf(false) }
    // A cloud hub serves no builds of the app: nothing to look for there.
    val configured = Hub.configured(context)
    val fromHub = configured && Updates.fromHub(context)
    // Looked at again each time the card shows: the service's own look may be hours old.
    LaunchedEffect(Unit) {
        if (!fromHub) return@LaunchedEffect
        unreachable = !Updates.look(context)
        looked = true
    }
    LifecycleResumeEffect(Unit) {
        allowed = Updates.allowed(context)
        onPauseOrDispose { }
    }
    val installed = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    // Debug builds: a long press on the version opens the cloud URL for testing.
    var debugCloud by remember { mutableStateOf(false) }
    if (debugCloud) CloudDebugDialog { debugCloud = false }
    GlassCard(modifier, rows = true) {
        GlassRow(
            available?.let { stringResource(R.string.update_available, it.name) } ?: stringResource(R.string.update_installed, installed.orEmpty()),
            when (step) {
                Updates.Step.Downloading -> stringResource(R.string.update_downloading)
                Updates.Step.Installing -> stringResource(R.string.update_installing)
                Updates.Step.Failed -> stringResource(R.string.update_failed)
                Updates.Step.Idle -> when {
                    !configured -> stringResource(R.string.link_offline_version)
                    !fromHub -> stringResource(R.string.update_not_from_cloud)
                    available != null -> stringResource(R.string.update_current, installed.orEmpty())
                    unreachable -> stringResource(R.string.update_unreachable)
                    looked -> stringResource(R.string.update_latest)
                    else -> stringResource(R.string.update_checking)
                }
            },
            leading = { IconTile(Icons.Rounded.SystemUpdate, if (available != null) palette.good else palette.secondary) },
            onLongClick = if (BuildConfig.DEBUG) ({ debugCloud = true }) else null,
        )
        if (fromHub) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.rowInset()) {
            if (available != null && !allowed) {
                GlassButton(stringResource(R.string.update_allow), prominent = true) { Updates.allow(context) }
            } else if (available != null) {
                GlassButton(stringResource(R.string.update_install), prominent = true, feel = Feel.Confirm) {
                    scope.launch { Updates.install(context) }
                }
            } else {
                GlassButton(stringResource(R.string.update_check)) {
                    scope.launch {
                        unreachable = !Updates.look(context)
                        looked = true
                    }
                }
            }
        }
    }
}
