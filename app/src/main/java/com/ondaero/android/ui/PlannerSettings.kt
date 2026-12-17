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
import androidx.compose.material3.Button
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Alarms
import com.ondaero.android.Language
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Language
import com.ondaero.android.Hub
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskPrefs
import kotlinx.coroutines.delay
import java.time.DayOfWeek

/**
 * The app's settings: appearance and language first, then notifications, calendar, tasks, account and sync. Each
 * one changes what the app does and is kept across restarts. Pairing and the remote are in Devices; `more` opens
 * Ondaero's other settings. [atTasks] opens it on the Tasks section (the planner's gear), once: [arrived] says so,
 * and the list keeps its own place after that (a language change recreates the screen).
 */
@Composable
fun PlannerSettings(padding: PaddingValues, back: () -> Unit, more: () -> Unit, ownHub: () -> Unit, atTasks: Boolean = false,
    arrived: () -> Unit = {}) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val status by Sync.status.collectAsStateWithLifecycle()
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val look = LocalLook.current
    var showAssistant by remember { mutableStateOf(false) }
    if (showAssistant && capabilities?.assistantChat == true) AssistantChatSheet { showAssistant = false }
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { resumed++ }
    BackHandler(onBack = back)
    val change = { how: (TaskPrefs.Prefs) -> TaskPrefs.Prefs -> TaskPrefs.change(context, how) }
    val state = rememberLazyListState()
    // The Tasks title's place: the top bar, Appearance (title, card), the assistant's button if any, Notifications
    // and Calendar (title, card each).
    val tasksAt = 3 + (if (capabilities?.assistantChat == true) 1 else 0) + 4
    LaunchedEffect(atTasks) {
        if (atTasks) {
            state.scrollToItem(tasksAt)
            arrived()
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(Ui.gap)) {
        item { AppTopBar(stringResource(R.string.pl_settings), back = back) }

        // The window's look and its language, together and first.
        item { SectionTitle(stringResource(R.string.pl_set_look)) }
        item {
            GlassCard(rows = true) {
              CardBlock {
                Label(stringResource(R.string.look_theme))
                Segmented(listOf(stringResource(R.string.pl_theme_system), stringResource(R.string.pl_theme_light), stringResource(R.string.pl_theme_dark)), look.theme.ordinal) { i ->
                    LookStore.update(context) { it.copy(theme = ThemeMode.entries[i]) }
                }
              }
                LanguageRow()
            }
        }

        // Only a hub that says it has the chat: an older one drops the requests without a word.
        if (capabilities?.assistantChat == true) item {
            GlassButton(stringResource(R.string.assistant_chat_title), modifier = Modifier.fillMaxWidth()) { showAssistant = true }
        }
        item { SectionTitle(stringResource(R.string.pl_set_notifications)) }
        item {
            val manager = remember(resumed) { context.getSystemService(NotificationManager::class.java) }
            val allowed = remember(resumed) { manager?.areNotificationsEnabled() == true }
            val exact = remember(resumed) { Alarms.exact(context) }
            var testResult by remember(allowed) { mutableStateOf<Int?>(null) }
            GlassCard(rows = true) {
                Line(if (allowed) stringResource(R.string.pl_set_notif_on) else stringResource(R.string.pl_set_notif_off)) {}
                if (!allowed) CardBlock {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (Build.VERSION.SDK_INT >= 33) {
                            Button(modifier = Modifier.fillMaxWidth(), onClick = {
                                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }) { Text(stringResource(R.string.pl_set_notif_allow)) }
                        }
                        TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }) { Text(stringResource(R.string.pl_a11y_open_app_notifications)) }
                    }
                }
                Line(stringResource(R.string.pl_set_sound), { change { it.copy(sound = !prefs.sound) } }) {
                    Switch(prefs.sound, { on -> change { it.copy(sound = on) } })
                }
                if (!exact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) CardBlock {
                    Text(stringResource(R.string.pl_set_exact_off), color = palette.secondary,
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton({
                        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                            .setData(android.net.Uri.parse("package:" + context.packageName)))
                    }) { Text(stringResource(R.string.pl_a11y_open_exact_alarms)) }
                }
                CardBlock {
                TextButton(modifier = Modifier.fillMaxWidth(), enabled = allowed, onClick = {
                    val submitted = Alarms.show(context, "test-" + System.currentTimeMillis(),
                        context.getString(R.string.pl_test_title), context.getString(R.string.pl_test_text))
                    testResult = if (submitted) R.string.pl_a11y_test_submitted else R.string.pl_a11y_test_failed
                }) { Text(stringResource(R.string.pl_set_test)) }
                if (!allowed) {
                    Text(stringResource(R.string.pl_a11y_enable_notifications_for_test),
                        style = MaterialTheme.typography.bodySmall, color = palette.secondary)
                }
                testResult?.let { result ->
                    Text(stringResource(result), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = palette.secondary)
                }
                }
            }
        }

        item { SectionTitle(stringResource(R.string.pl_set_calendar)) }
        item {
            GlassCard(rows = true) {
              CardBlock {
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
        }

        item(key = "tasks") { SectionTitle(stringResource(R.string.pl_set_tasks)) }
        item {
            GlassCard(rows = true) {
              CardBlock {
                Label(stringResource(R.string.pl_set_start))
                Segmented(listOf(stringResource(R.string.pl_tab_today), stringResource(R.string.pl_tab_lists),
                    stringResource(R.string.pl_tab_calendar)), prefs.start.ordinal) { i ->
                    change { it.copy(start = TaskPrefs.Start.entries[i]) }
                }
                Spacer(Modifier.height(12.dp))
                var open by remember { mutableStateOf(false) }
                val name = lists.firstOrNull { it.id == prefs.defaultList }?.name ?: lists.firstOrNull { it.default }?.name
                    ?: stringResource(R.string.pl_default_list)
                Column(Modifier.fillMaxWidth()) {
                    Label(stringResource(R.string.pl_set_default_list))
                    Box(Modifier.fillMaxWidth()) {
                        TextButton(modifier = Modifier.fillMaxWidth(), onClick = { open = true }, enabled = lists.isNotEmpty()) {
                            Text(if (lists.isEmpty()) stringResource(R.string.pl_a11y_no_lists) else name)
                        }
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
              }
                Line(stringResource(R.string.pl_set_show_done), { change { it.copy(showDone = !prefs.showDone) } }) {
                    Switch(prefs.showDone, { on -> change { it.copy(showDone = on) } })
                }
                Line(stringResource(R.string.pl_set_morning)) {
                    Hours(prefs.morningHour, 6..11) { h -> change { it.copy(morningHour = h) } }
                }
                Line(stringResource(R.string.pl_set_evening)) {
                    Hours(prefs.eveningHour, 17..22) { h -> change { it.copy(eveningHour = h) } }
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
            GlassCard(rows = true) {
              CardBlock {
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
                    GlassButton(stringResource(R.string.own_hub_connect), modifier = Modifier.fillMaxWidth(),
                        prominent = true, onClick = ownHub)
                } else if (status != Sync.Status.Online) {
                    if (waiting > 0) Text(stringResource(R.string.pl_sync_waiting, waiting), color = palette.secondary)
                    TextButton({ Sync.restart(context) }) { Text(stringResource(R.string.pl_sync_retry)) }
                }
            }
              }
        }

        item {
            GlassCard(rows = true) {
                GlassRow(stringResource(R.string.pl_more_settings), onClick = more) {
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
private fun Line(label: String, onClick: (() -> Unit)? = null, value: @Composable () -> Unit) {
    GlassRow(label, onClick = onClick) { value() }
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

/**
 * The app's language: the phone's, or one of those Ondaero speaks (each named in itself). Applied at once; on
 * Android 13+ it is the same choice as the system's App languages.
 */
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    val palette = LocalPalette.current
    var chosen by remember { mutableStateOf(Language.current(context)) }
    var open by remember { mutableStateOf(false) }
    val names = mapOf(
        Language.Choice.System to stringResource(R.string.language_system),
        Language.Choice.English to stringResource(R.string.language_en),
        Language.Choice.Russian to stringResource(R.string.language_ru),
        Language.Choice.Ukrainian to stringResource(R.string.language_uk),
    )
    Box {
        GlassRow(stringResource(R.string.set_language), names[chosen], onClick = { open = true },
            leading = { IconTile(Icons.Rounded.Language, palette.accent) }) {
            Icon(Icons.Rounded.ArrowDropDown, null, tint = palette.secondary)
        }
        DropdownMenu(open, { open = false }) {
            Language.Choice.entries.forEach { choice ->
                DropdownMenuItem({ Text(names.getValue(choice)) }, onClick = {
                    open = false
                    if (choice != chosen) {
                        chosen = choice
                        context.findActivity()?.let { Language.set(it, choice) }
                    }
                }, trailingIcon = if (choice == chosen) ({ Icon(Icons.Rounded.Check, null) }) else null)
            }
        }
    }
}

/** The activity under a (possibly wrapped) context. */
tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
