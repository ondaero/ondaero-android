// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Alarms
import com.ondaero.android.Hub
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskPrefs
import kotlinx.coroutines.delay
import java.time.DayOfWeek

/**
 * The planner's settings: tasks, notifications, calendar, appearance, account and sync. Each one changes what the
 * app does and is kept across restarts. Pairing and the remote are in Devices; `more` opens Ondaero's other settings.
 */
@Composable
fun PlannerSettings(padding: PaddingValues, back: () -> Unit, more: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val status by Sync.status.collectAsStateWithLifecycle()
    val look = LocalLook.current
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { resumed++ }
    BackHandler(onBack = back)
    val change = { how: (TaskPrefs.Prefs) -> TaskPrefs.Prefs -> TaskPrefs.change(context, how) }
    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.pl_back)) }
                Text(stringResource(R.string.pl_settings), style = MaterialTheme.typography.headlineLarge)
            }
        }

        item { SectionTitle(stringResource(R.string.pl_set_tasks)) }
        item {
            GlassCard {
                Label(stringResource(R.string.pl_set_start))
                Segmented(listOf(stringResource(R.string.pl_tab_today), stringResource(R.string.pl_tab_lists),
                    stringResource(R.string.pl_tab_calendar)), prefs.start.ordinal) { i ->
                    change { it.copy(start = TaskPrefs.Start.entries[i]) }
                }
                Spacer(Modifier.height(12.dp))
                var open by remember { mutableStateOf(false) }
                val name = lists.firstOrNull { it.id == prefs.defaultList }?.name ?: lists.firstOrNull { it.default }?.name
                    ?: stringResource(R.string.pl_default_list)
                Line(stringResource(R.string.pl_set_default_list)) {
                    Box {
                        TextButton({ open = lists.isNotEmpty() }) { Text(name) }
                        DropdownMenu(open, { open = false }) {
                            lists.forEach { list ->
                                DropdownMenuItem({ Text(list.name) }, onClick = {
                                    open = false
                                    change { it.copy(defaultList = if (list.default) null else list.id) }
                                })
                            }
                        }
                    }
                }
                Line(stringResource(R.string.pl_set_show_done)) {
                    Switch(prefs.showDone, { on -> change { it.copy(showDone = on) } })
                }
            }
        }

        item { SectionTitle(stringResource(R.string.pl_set_notifications)) }
        item {
            val manager = remember(resumed) { context.getSystemService(NotificationManager::class.java) }
            val allowed = remember(resumed) { manager?.areNotificationsEnabled() == true }
            val exact = remember(resumed) { Alarms.exact(context) }
            GlassCard {
                Line(if (allowed) stringResource(R.string.pl_set_notif_on) else stringResource(R.string.pl_set_notif_off)) {}
                if (!allowed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (Build.VERSION.SDK_INT >= 33) {
                            GlassButton(stringResource(R.string.pl_set_notif_allow), prominent = true) {
                                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        GlassButton(stringResource(R.string.pl_set_notif_open)) {
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }
                    }
                }
                Line(stringResource(R.string.pl_set_sound)) {
                    Switch(prefs.sound, { on -> change { it.copy(sound = on) } })
                }
                if (!exact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Text(stringResource(R.string.pl_set_exact_off), color = palette.secondary,
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton({
                        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                            .setData(android.net.Uri.parse("package:" + context.packageName)))
                    }) { Text(stringResource(R.string.pl_set_notif_open)) }
                }
                Line(stringResource(R.string.pl_set_morning)) {
                    Hours(prefs.morningHour, 6..11) { h -> change { it.copy(morningHour = h) } }
                }
                Line(stringResource(R.string.pl_set_evening)) {
                    Hours(prefs.eveningHour, 17..22) { h -> change { it.copy(eveningHour = h) } }
                }
                GlassButton(stringResource(R.string.pl_set_test), prominent = allowed) {
                    Alarms.show(context, "test-" + System.currentTimeMillis(),
                        context.getString(R.string.pl_test_title), context.getString(R.string.pl_test_text))
                }
            }
        }

        item { SectionTitle(stringResource(R.string.pl_set_calendar)) }
        item {
            GlassCard {
                Label(stringResource(R.string.pl_set_week_start))
                Segmented(listOf(stringResource(R.string.pl_monday_short), stringResource(R.string.pl_sunday_short)),
                    if (prefs.weekStart == DayOfWeek.MONDAY) 0 else 1) { i ->
                    change { it.copy(weekStart = if (i == 0) DayOfWeek.MONDAY else DayOfWeek.SUNDAY) }
                }
                Spacer(Modifier.height(12.dp))
                Label(stringResource(R.string.pl_set_clock))
                Segmented(listOf(stringResource(R.string.pl_clock_system), "24 h", "12 h"), prefs.clock.ordinal) { i ->
                    change { it.copy(clock = TaskPrefs.Clock.entries[i]) }
                }
                Spacer(Modifier.height(12.dp))
                Label(stringResource(R.string.pl_set_cal_mode))
                Segmented(listOf(stringResource(R.string.pl_cal_schedule), stringResource(R.string.pl_cal_day),
                    stringResource(R.string.pl_cal_3days), stringResource(R.string.pl_cal_week)), prefs.calendarMode.ordinal) { i ->
                    change { it.copy(calendarMode = TaskPrefs.CalendarMode.entries[i]) }
                }
            }
        }

        item { SectionTitle(stringResource(R.string.pl_set_look)) }
        item {
            GlassCard {
                Segmented(listOf(stringResource(R.string.pl_theme_system), stringResource(R.string.pl_theme_light), stringResource(R.string.pl_theme_dark)), look.theme.ordinal) { i ->
                    LookStore.update(context) { it.copy(theme = ThemeMode.entries[i]) }
                }
            }
        }

        item { SectionTitle(stringResource(R.string.pl_set_sync)) }
        item {
            var waiting by remember { mutableIntStateOf(Sync.pending()) }
            LaunchedEffect(Unit) {
                while (true) {
                    waiting = Sync.pending()
                    delay(1500)
                }
            }
            GlassCard {
                val configured = Hub.configured(context)
                val (text, color) = when {
                    !configured -> stringResource(R.string.pl_sync_local) to palette.secondary
                    status == Sync.Status.Online && waiting == 0 -> stringResource(R.string.pl_sync_done) to palette.good
                    status == Sync.Status.Online -> stringResource(R.string.pl_sync_waiting, waiting) to palette.secondary
                    else -> stringResource(R.string.pl_sync_error) to palette.danger
                }
                StatusPill(text, color)
                if (!configured) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.pl_set_sync_none), style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondary)
                } else if (status != Sync.Status.Online) {
                    if (waiting > 0) Text(stringResource(R.string.pl_sync_waiting, waiting), color = palette.secondary)
                    TextButton({ Sync.restart(context) }) { Text(stringResource(R.string.pl_sync_retry)) }
                }
            }
        }

        item {
            GlassCard(onClick = more) {
                GlassRow(stringResource(R.string.pl_more_settings)) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, modifier = androidx.compose.ui.Modifier.heightIn(min = 28.dp))
}

@Composable
private fun Line(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        value()
    }
}

@Composable
private fun Hours(hour: Int, range: IntRange, chosen: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val words = rememberWords()
    Box {
        TextButton({ open = true }) { Text(words.time(java.time.LocalTime.of(hour, 0))) }
        DropdownMenu(open, { open = false }) {
            range.forEach { h ->
                DropdownMenuItem({ Text(words.time(java.time.LocalTime.of(h, 0))) }, onClick = { open = false; chosen(h) })
            }
        }
    }
}
