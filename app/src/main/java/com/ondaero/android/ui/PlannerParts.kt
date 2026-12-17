// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalLayoutApi::class)

package com.ondaero.android.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskFields
import com.ondaero.android.TaskPrefs
import com.ondaero.android.TaskViews
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Dates and times as the planner says them: Today, Tomorrow, or a short date; the clock as the person chose. */
class Words(private val context: Context, private val clock: TaskPrefs.Clock) {
    private val locale: Locale = context.resources.configuration.locales[0]
    private val short = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale)
    private val long = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
    private val month = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "LLLLyyyy"), locale)
    private val h24 = when (clock) {
        TaskPrefs.Clock.System -> DateFormat.is24HourFormat(context)
        TaskPrefs.Clock.H24 -> true
        TaskPrefs.Clock.H12 -> false
    }
    private val time = DateTimeFormatter.ofPattern(if (h24) "H:mm" else "h:mm a", locale)

    val twentyFour get() = h24

    fun day(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
        today -> context.getString(R.string.pl_today)
        today.plusDays(1) -> context.getString(R.string.pl_tomorrow)
        today.minusDays(1) -> context.getString(R.string.pl_yesterday)
        else -> short.format(date)
    }

    fun longDay(date: LocalDate): String = long.format(date).replaceFirstChar { it.titlecase(locale) }

    fun month(date: LocalDate): String = month.format(date).replaceFirstChar { it.titlecase(locale) }

    fun time(at: LocalTime): String = time.format(at)

    /** A task's due, as its chip says it: the day, and its time when it has one. */
    fun due(task: Sync.Task): String? {
        val date = task.dueDate?.let(TaskFields::dateOf) ?: return null
        val at = task.dueTime?.let(TaskFields::timeOf)
        return if (at == null) day(date) else "${day(date)}, ${time(at)}"
    }

    /** A moment in full, so the person sees exactly when before saving. */
    fun moment(ms: Long): String {
        val at = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDateTime()
        return "${day(at.toLocalDate())}, ${time(at.toLocalTime())}"
    }

    fun moment(at: LocalDateTime): String = "${day(at.toLocalDate())}, ${time(at.toLocalTime())}"
}

@Composable
fun rememberWords(): Words {
    val context = LocalContext.current
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    return remember(context, prefs.clock) { Words(context, prefs.clock) }
}

/** The planner's top bar: a title, and search and settings always in the same two places. */
@Composable
fun PlannerTopBar(
    title: String,
    subtitle: String? = null,
    back: (() -> Unit)? = null,
    search: () -> Unit,
    settings: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) {
            IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.pl_back)) }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = if (back == null) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        IconButton(search) { Icon(Icons.Rounded.Search, stringResource(R.string.pl_search)) }
        IconButton(settings) { Icon(Icons.Rounded.Settings, stringResource(R.string.pl_settings)) }
    }
}

/**
 * A task in a list: the circle completes it at once (Undo follows), the rest opens it. Under the title, where it
 * is, when it is due, its reminder and whether it is in My day.
 */
@Composable
fun PlannerTaskRow(
    task: Sync.Task,
    lists: List<Sync.TaskList>,
    words: Words,
    showList: Boolean,
    complete: (Sync.Task) -> Unit,
    open: (Sync.Task) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val today = LocalDate.now()
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).clickable { open(task) }
            .padding(end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val viewOnly = com.ondaero.android.Sync.spaceOf(task)?.role == "viewer"
        IconButton({ complete(task) }, enabled = !viewOnly) {
            Icon(
                if (task.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                stringResource(if (task.done) R.string.pl_reopen else R.string.pl_complete),
                tint = if (task.done) palette.accent else palette.secondary,
            )
        }
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (task.done) palette.secondary else palette.text,
                textDecoration = if (task.done) TextDecoration.LineThrough else null,
            )
            val list = if (showList) TaskViews.listOf(task, lists)?.name ?: stringResource(R.string.pl_default_list) else null
            val due = words.due(task)
            val late = !task.done && task.dueDate?.let(TaskFields::dateOf)?.isBefore(today) == true
            val extra = task.pinned || task.subtasks.isNotEmpty() || task.tags.isNotEmpty() || task.assigneeIds.isNotEmpty() || task.attachments.isNotEmpty()
            if (extra || list != null || due != null || task.remindAtMs != null || task.planDay == today.toString()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                    if (list != null) Text(list, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    if (due != null) Meta(Icons.Rounded.Event, due, if (late) palette.danger else palette.secondary)
                    task.remindAtMs?.let { Meta(Icons.Rounded.Notifications, words.moment(it), palette.accent) }
                    if (task.planDay == today.toString()) Meta(Icons.Rounded.WbSunny, null, palette.accent)
                    if (task.pinned) Meta(Icons.Rounded.PushPin, null, palette.accent)
                    if (task.subtasks.isNotEmpty()) Meta(Icons.Rounded.Checklist, "${task.subtasks.count { it.done }}/${task.subtasks.size}", palette.secondary)
                    if (task.attachments.isNotEmpty()) Meta(Icons.Rounded.AttachFile, "${task.attachments.size}", palette.secondary)
                    task.tags.take(3).forEach { Text("#$it", style = MaterialTheme.typography.labelMedium.copy(color = palette.accent), maxLines = 1) }
                    if (task.assigneeIds.isNotEmpty()) {
                        val people by com.ondaero.android.Sync.members.collectAsStateWithLifecycle()
                        task.assigneeIds.take(3).forEach { id -> Avatar(people.firstOrNull { it.personId == id }?.name ?: "?", id, 18) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Meta(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String?, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(14.dp))
        if (text != null) {
            Spacer(Modifier.width(3.dp))
            Text(text, style = MaterialTheme.typography.labelMedium.copy(color = color), maxLines = 1)
        }
    }
}

/** Where a quick entry goes, shown before it is saved: its list, its due day, and whether it is for My day. */
data class Target(val listId: String?, val dueDate: LocalDate? = null, val myDay: Boolean = false)

/**
 * The quick entry, under the thumb: type and send. The list it goes to is on its left and can be changed; a day
 * it is due shows too. The title is all it needs.
 */
@Composable
fun QuickAdd(
    target: Target,
    lists: List<Sync.TaskList>,
    words: Words,
    focus: FocusRequester,
    retarget: (Target) -> Unit,
    added: (Sync.Task) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    var text by remember { mutableStateOf("") }
    var needsTitle by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    // A reminder picked before saving, as a moment on this phone's clock; it is reset after each task.
    var remind by remember { mutableStateOf<Long?>(null) }
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val listName = lists.firstOrNull { it.id == target.listId }?.name
        ?: lists.firstOrNull { it.default }?.name ?: stringResource(R.string.pl_default_list)
    val send = {
        if (text.isBlank()) needsTitle = true
        else {
            val task = Sync.addTask(
                text, target.listId, dueDate = target.dueDate?.toString(),
                planDay = if (target.myDay) LocalDate.now().toString() else null,
            )
            remind?.let { at -> Sync.change(task) { it.copy(remindAtMs = at + Sync.offsetMs) } }
            text = ""
            remind = null
            needsTitle = false
            added(task)
        }
    }
    Column(modifier.fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                Text(
                    stringResource(R.string.pl_quick_in, listName), style = MaterialTheme.typography.labelMedium,
                    color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(CircleShape).clickable { choosing = true }
                        .background(palette.accent.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 6.dp)
                        .widthIn(max = 170.dp),
                )
                DropdownMenu(choosing, { choosing = false }) {
                    val choices = lists.ifEmpty { listOf(Sync.TaskList("", stringResource(R.string.pl_default_list), 0, true, 0)) }
                    choices.forEach { list ->
                        DropdownMenuItem({ Text(list.name) }, onClick = {
                            choosing = false
                            retarget(target.copy(listId = list.id.ifEmpty { null }))
                        })
                    }
                }
            }
            if (target.dueDate != null) {
                Spacer(Modifier.width(6.dp))
                Row(Modifier.clip(CircleShape).background(palette.text.copy(alpha = 0.08f))
                    .clickable { retarget(target.copy(dueDate = null)) }.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(words.day(target.dueDate), style = MaterialTheme.typography.labelMedium)
                    Icon(Icons.Rounded.Close, stringResource(R.string.pl_due_none), Modifier.size(14.dp), tint = palette.secondary)
                }
            }
            if (target.myDay) {
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.WbSunny, stringResource(R.string.pl_my_day), tint = palette.accent, modifier = Modifier.size(18.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                text, { text = it; if (it.isNotBlank()) needsTitle = false },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 10.dp).focusRequester(focus),
                textStyle = MaterialTheme.typography.bodyLarge,
                cursorBrush = SolidColor(palette.accent),
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                decorationBox = { inner ->
                    if (text.isEmpty()) Text(stringResource(R.string.pl_quick_hint), style = MaterialTheme.typography.bodyLarge,
                        color = palette.secondary)
                    inner()
                },
            )
            IconButton(send) {
                Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.pl_add), tint = palette.accent)
            }
        }
        // The reminder, chosen right here while typing: later today, this evening, tomorrow morning.
        if (text.isNotBlank() || remind != null) {
            val now = java.time.LocalDateTime.now()
            val later = now.plusHours(3).withMinute(0).withSecond(0).withNano(0).takeIf { it.hour in 8..22 && it.toLocalDate() == now.toLocalDate() }
            val evening = TaskViews.thisEvening(now, prefs.eveningHour)
            val morning = TaskViews.tomorrow(now, prefs.morningHour)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOfNotNull(
                    later?.let { R.string.pl_remind_later to it },
                    evening?.let { R.string.pl_remind_evening to it },
                    R.string.pl_remind_tomorrow_morning to morning,
                ).forEach { (label, at) ->
                    val ms = TaskViews.millis(at)
                    androidx.compose.material3.FilterChip(remind == ms, { remind = if (remind == ms) null else ms },
                        { Text("${stringResource(label)} · ${words.time(at.toLocalTime())}") },
                        leadingIcon = { Icon(Icons.Rounded.Notifications, null, Modifier.size(16.dp)) })
                }
            }
        }
        if (needsTitle) {
            Text(stringResource(R.string.pl_quick_needs_title), color = palette.danger,
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
        }
    }
}

/** An empty state: what is (not) here, and what to do. */
@Composable
fun EmptyNote(title: String, hint: String, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Column(modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
        Spacer(Modifier.size(4.dp))
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
    }
}
