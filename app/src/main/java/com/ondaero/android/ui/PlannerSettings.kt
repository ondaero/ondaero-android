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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Alarms
import com.ondaero.android.Hub
import com.ondaero.android.Language
import com.ondaero.android.Onboarding
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskPrefs

private enum class Section(val title: Int) {
    Routine(R.string.rt_title), Main(R.string.pl_settings), Tasks(R.string.pl_set_tasks), Calendar(R.string.pl_set_calendar),
    Alerts(R.string.pl_set_notifications), Syncing(R.string.link_sync), Devices(R.string.devices_title),
    Access(R.string.link_access), Look(R.string.look_title), Version(R.string.link_about),
}

@Composable
internal fun SettingsPage(
    title: String, state: LazyListState, padding: PaddingValues, back: () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val start = padding.calculateStartPadding(direction)
    val end = padding.calculateEndPadding(direction)
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        Box(Modifier.padding(start = start, end = end)) { AppTopBar(title, back = back) }
        LazyColumn(Modifier.fillMaxSize(), state,
            contentPadding = PaddingValues(start = start, end = end, top = 8.dp, bottom = padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(Ui.gap), content = content)
    }
}

@Composable
private fun Category(title: Int, icon: ImageVector, summary: String?, open: () -> Unit) {
    val palette = LocalPalette.current
    GlassRow(stringResource(title), summary, leading = { IconTile(icon, palette.accent) }, onClick = open) {
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
    }
}

@Composable
fun PlannerSettings(padding: PaddingValues, back: () -> Unit, connect: (Onboarding.Stage) -> Unit) {
    val context = LocalContext.current
    val status by Sync.status.collectAsStateWithLifecycle()
    val configured = Hub.configured(context)
    var section by rememberSaveable { mutableStateOf(Section.Main) }
    val current = when {
        !configured && section in listOf(Section.Access, Section.Devices) -> Section.Syncing
        else -> section
    }
    fun up() {
        when (current) {
            Section.Main -> back()
            Section.Devices -> section = Section.Syncing
            else -> section = Section.Main
        }
    }
    BackHandler { up() }
    val menu = rememberLazyListState()
    PlannerTheme(current != Section.Look) {
        val background = if (current == Section.Look) Color.Transparent else LocalPalette.current.ground
        Box(Modifier.fillMaxSize().background(background)) {
            key(current) {
                val state = if (current == Section.Main) menu else rememberLazyListState()
                when (current) {
                    Section.Routine -> RoutineScreen(padding, ::up)
                    Section.Look -> LookScreen(state, padding, ::up)
                    Section.Devices -> DevicesPage(state, padding, ::up)
                    Section.Access -> AccessSettings(state, padding, ::up)
                    else -> PreferencePage(current, state, padding, configured, status, ::up, connect) { section = it }
                }
            }
        }
    }
}

@Composable
private fun PreferencePage(
    section: Section, state: LazyListState, padding: PaddingValues, configured: Boolean, status: Sync.Status,
    back: () -> Unit, connect: (Onboarding.Stage) -> Unit, openSection: (Section) -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val pending by Sync.pendingTaskIds.collectAsStateWithLifecycle()
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val look = LocalLook.current
    var showAssistant by remember { mutableStateOf(false) }
    val assistant = configured && status == Sync.Status.Online && capabilities?.assistantChat == true
    if (showAssistant && assistant) AssistantChatSheet { showAssistant = false }
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { resumed++ }
    val allowed = remember(resumed) { context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true }
    val change = { how: (TaskPrefs.Prefs) -> TaskPrefs.Prefs -> TaskPrefs.change(context, how) }
    val calendars = listOf(stringResource(R.string.pl_cal_schedule), stringResource(R.string.pl_cal_day),
        stringResource(R.string.pl_cal_3days), stringResource(R.string.pl_cal_week))
    val starts = listOf(stringResource(R.string.pl_tab_today), stringResource(R.string.pl_tab_lists),
        stringResource(R.string.pl_tab_calendar))
    val syncSummary = when {
        !configured -> stringResource(R.string.ob_local)
        status == Sync.Status.Off -> stringResource(R.string.link_stopped)
        status != Sync.Status.Online -> stringResource(if (status == Sync.Status.Refused) R.string.shade_refused else R.string.shade_connecting)
        pending.isNotEmpty() -> stringResource(R.string.pl_sync_waiting, pending.size)
        else -> stringResource(R.string.pl_sync_done)
    }
    SettingsPage(stringResource(section.title), state, padding, back) {
        if (section == Section.Main && configured && Hub.isCloud(context) && Hub.role(context) == "owner") {
            item(key = "scan-pc") { PcLoginButton() }
        }
        if (section == Section.Main) {
            item {
                GlassCard(rows = true) {
                    Category(R.string.pl_set_sync, Icons.Rounded.Cloud, syncSummary) { openSection(Section.Syncing) }
                    if (configured) Category(R.string.link_access, Icons.Rounded.Devices, Hub.name(context)) {
                        openSection(Section.Access)
                    }
                }
            }
            item {
                GlassCard(rows = true) {
                    Category(R.string.rt_title, Icons.Rounded.CalendarMonth, null) { openSection(Section.Routine) }
                    Category(R.string.pl_set_tasks, Icons.Rounded.CheckCircleOutline,
                        stringResource(R.string.link_start, starts[prefs.start.ordinal])) { openSection(Section.Tasks) }
                    Category(R.string.pl_set_calendar, Icons.Rounded.CalendarMonth, calendars[prefs.calendarMode.ordinal]) {
                        openSection(Section.Calendar)
                    }
                    Category(R.string.pl_set_notifications, Icons.Rounded.Notifications,
                        stringResource(if (allowed) R.string.pl_set_notif_on else R.string.pl_set_notif_off)) {
                        openSection(Section.Alerts)
                    }
                }
            }
            item {
                GlassCard(rows = true) {
                    Category(R.string.look_title, Icons.Rounded.Palette, stringResource(look.theme.label)) { openSection(Section.Look) }
                    LanguageRow()
                    Category(R.string.link_about, Icons.Rounded.Info, Hub.appVersion(context)) { openSection(Section.Version) }
                }
            }
            if (assistant) item {
                GlassButton(stringResource(R.string.assistant_chat_title), modifier = Modifier.fillMaxWidth()) { showAssistant = true }
            }
        }
        if (section == Section.Version) item { UpdateCard() }
        if (section == Section.Syncing) {
            item { LinkPanel(configured, status, connect, manage = { openSection(Section.Devices) }) }
            if (configured && (pending.isNotEmpty() || status == Sync.Status.Online)) item {
                val text = if (pending.isNotEmpty()) stringResource(R.string.pl_sync_waiting, pending.size) else syncSummary
                Text(text, modifier = Modifier.rowInset(), style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
            }
        }
        if (section == Section.Alerts) item {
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
                if (allowed) Line(stringResource(R.string.pl_set_sound), { change { it.copy(sound = !prefs.sound) } }) {
                    Switch(prefs.sound, { on -> change { it.copy(sound = on) } })
                }
                if (allowed) {
                    val overlay = remember(resumed) { Settings.canDrawOverlays(context) }
                    fun popup(on: Boolean) {
                        change { it.copy(popup = on) }
                        if (on && !overlay) runCatching {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + context.packageName)))
                        }
                    }
                    Line(stringResource(R.string.pl_popup), { popup(!(prefs.popup && overlay)) }) {
                        Switch(prefs.popup && overlay, ::popup)
                    }
                    if (prefs.popup && overlay && prefs.sound) {
                        Line(stringResource(R.string.pl_wake), { change { it.copy(wake = !prefs.wake) } }) {
                            Switch(prefs.wake, { on -> change { it.copy(wake = on) } })
                        }
                        if (prefs.wake) Line(stringResource(R.string.pl_lock_title),
                            { change { it.copy(lockTitle = !prefs.lockTitle) } }) {
                            Switch(prefs.lockTitle, { on -> change { it.copy(lockTitle = on) } })
                        }
                        if (prefs.wake && prefs.lockTitle) {
                            Line(stringResource(R.string.pl_lock_steps),
                                { change { it.copy(lockSteps = !prefs.lockSteps) } }) {
                                Switch(prefs.lockSteps, { on -> change { it.copy(lockSteps = on) } })
                            }
                            if (prefs.lockSteps) CardBlock {
                                Text(stringResource(R.string.pl_lock_steps_hint), color = palette.secondary,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, if (prefs.sound) Alarms.CHANNEL else Alarms.QUIET_CHANNEL))
                    }) { Text(stringResource(R.string.pl_lock_channel)) }
                }
                if (allowed && !exact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) CardBlock {
                    Text(stringResource(R.string.pl_set_exact_off), color = palette.secondary,
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton({
                        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                            .setData(android.net.Uri.parse("package:" + context.packageName)))
                    }) { Text(stringResource(R.string.pl_a11y_open_exact_alarms)) }
                }
                if (allowed) CardBlock {
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        val submitted = Alarms.show(context, Alarms.PREVIEW,
                            context.getString(R.string.pl_test_title), context.getString(R.string.pl_test_text))
                        testResult = if (submitted) R.string.pl_a11y_test_submitted else R.string.pl_a11y_test_failed
                    }) { Text(stringResource(R.string.pl_set_test)) }
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        testResult = if (Alarms.preview(context)) R.string.pl_test_wait else R.string.pl_a11y_test_failed
                    }) { Text(stringResource(R.string.pl_test_delay)) }
                    testResult?.let { result ->
                        Text(stringResource(result), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodySmall, color = palette.secondary)
                    }
                }
            }
        }

        if (section == Section.Calendar) item {
            GlassCard(rows = true) {
                CardBlock {
                    Label(stringResource(R.string.pl_set_clock))
                    PlannerSegments(listOf(stringResource(R.string.pl_clock_system), "24 h", "12 h"), prefs.clock.ordinal) { i ->
                        change { it.copy(clock = TaskPrefs.Clock.entries[i]) }
                    }
                    Spacer(Modifier.height(12.dp))
                    Label(stringResource(R.string.pl_set_cal_mode))
                    CalendarModes(prefs.calendarMode) { mode -> change { it.copy(calendarMode = mode) } }
                }
            }
        }

        if (section == Section.Tasks) item {
            GlassCard(rows = true) {
                CardBlock {
                    Label(stringResource(R.string.pl_set_start))
                    PlannerSegments(starts, prefs.start.ordinal) { i ->
                        change { it.copy(start = TaskPrefs.Start.entries[i]) }
                    }
                    Spacer(Modifier.height(12.dp))
                    var open by remember { mutableStateOf(false) }
                    val name = lists.firstOrNull { it.id == prefs.defaultList }?.name ?: lists.firstOrNull { it.default }?.name
                        ?: stringResource(R.string.pl_default_list)
                    if (lists.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
                        Label(stringResource(R.string.pl_set_default_list))
                        Box(Modifier.fillMaxWidth()) {
                            TextButton(modifier = Modifier.fillMaxWidth(), onClick = { open = true }) {
                                Text(name)
                                Icon(Icons.Rounded.ArrowDropDown, null)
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
                Line(stringResource(R.string.pl_set_evening)) {
                    Hours(prefs.eveningHour, 17..22) { h -> change { it.copy(eveningHour = h) } }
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
