// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalLayoutApi::class)

package com.ondaero.android.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.BoardColumns
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.Hub
import com.ondaero.android.TeamWire
import com.ondaero.android.TaskFields
import com.ondaero.android.TaskGestures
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

/** The planner's top bar: the one top bar, with search and settings always in the same two places (and a menu). */
@Composable
fun PlannerTopBar(
    title: String,
    subtitle: String? = null,
    back: (() -> Unit)? = null,
    search: () -> Unit,
    settings: () -> Unit,
    menu: (@Composable () -> Unit)? = null,
) {
    AppTopBar(title, subtitle, back) {
        IconButton(search) { Icon(Icons.Rounded.Search, stringResource(R.string.pl_search)) }
        IconButton(settings) { Icon(Icons.Rounded.Settings, stringResource(R.string.pl_settings)) }
        menu?.invoke()
    }
}

/**
 * A task in a list: the circle completes it at once (Undo follows), the rest opens it. Under the title, where it
 * is, when it is due, its reminder and whether it is in My day.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PlannerTaskRow(
    task: Sync.Task,
    lists: List<Sync.TaskList>,
    words: Words,
    showList: Boolean,
    complete: (Sync.Task) -> Unit,
    open: (Sync.Task) -> Unit,
    delete: (Sync.Task) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val today = LocalDate.now()
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val viewOnly = TeamWire.spaceOf(task, lists, spaces)?.role == "viewer"
    val plans by Sync.personalPlans.collectAsStateWithLifecycle()
    // My day is personal: never read the shared plan_day here.
    val day = Sync.plannerTask(task, plans).planDay
    var revealed by remember(task.id) { mutableStateOf(false) }
    var menu by remember(task.id) { mutableStateOf(false) }
    // The long press's "Move to column": the menu then lists the columns of the task's list.
    var pickingColumn by remember(task.id) { mutableStateOf(false) }
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val board = TaskViews.listOf(task, lists)?.takeIf { BoardColumns.shown(it, capabilities) }
    val haptics = rememberHaptics()
    val threshold = with(LocalDensity.current) { 48.dp.toPx() }
    val openLabel = stringResource(R.string.task_gesture_open)
    val completeLabel = stringResource(if (task.done) R.string.pl_reopen else R.string.pl_complete)
    val deleteLabel = stringResource(R.string.pl_delete)
    // Deleting never asks: the host shows Undo for a few seconds instead.
    val remove = { revealed = false; menu = false; delete(task) }
    Column(modifier.fillMaxWidth()) {
        Box {
            Row(
                Modifier.fillMaxWidth().heightIn(min = Ui.rowHeight).clip(Ui.rowShape)
                    .pointerInput(task.id, threshold) {
                        var travel = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { travel = 0f },
                            onDragEnd = { revealed = TaskGestures.actionsAfterSwipe(revealed, travel, threshold) },
                        ) { change, amount ->
                            change.consume()
                            travel += amount
                        }
                    }
                    .semantics {
                        customActions = buildList {
                            add(CustomAccessibilityAction(openLabel) { open(task); true })
                            if (!viewOnly) {
                                add(CustomAccessibilityAction(completeLabel) { complete(task); true })
                                add(CustomAccessibilityAction(deleteLabel) { remove(); true })
                            }
                        }
                    }
                    .combinedClickable(onClick = { open(task) }, onLongClick = {
                        haptics(Feel.Tick)
                        menu = true
                    }).padding(end = Ui.rowInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton({ complete(task) }, enabled = !viewOnly) {
                    Icon(
                        if (task.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        stringResource(if (task.done) R.string.pl_reopen else R.string.pl_complete),
                        tint = if (viewOnly) palette.secondary else palette.accent,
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
                    if (extra || list != null || due != null || task.remindAtMs != null || day == today.toString()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                            if (list != null) Text(list, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            if (due != null) Meta(Icons.Rounded.Event, due, if (late) palette.danger else palette.secondary)
                            task.remindAtMs?.let { Meta(Icons.Rounded.Notifications, words.moment(it), palette.accent) }
                            if (day == today.toString()) Meta(Icons.Rounded.WbSunny, null, palette.accent)
                            if (task.pinned) Meta(Icons.Rounded.PushPin, null, palette.accent)
                            if (task.subtasks.isNotEmpty()) Meta(Icons.Rounded.Checklist, "${task.subtasks.count { it.done }}/${task.subtasks.size}", palette.secondary)
                            if (task.attachments.isNotEmpty()) Meta(Icons.Rounded.AttachFile, "${task.attachments.size}", palette.secondary)
                            val device = task.tags.firstOrNull(::isDeviceTag)
                            if (device != null) Text(stringResource(if (device == PC_TAG) R.string.device_pc else R.string.device_phone),
                                Modifier.background(palette.accent.copy(alpha = 0.13f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelMedium, color = palette.accent)
                            task.tags.filterNot(::isDeviceTag).take(3).forEach { Text("#$it", style = MaterialTheme.typography.labelMedium.copy(color = palette.accent), maxLines = 1) }
                            if (task.assigneeIds.isNotEmpty()) {
                                val people by com.ondaero.android.Sync.members.collectAsStateWithLifecycle()
                                task.assigneeIds.take(3).forEach { id -> Avatar(people.firstOrNull { it.personId == id }?.name ?: "?", id, 18) }
                            }
                        }
                    }
                }
            }
            // The long press: the same three actions as the swipe and the sheet.
            DropdownMenu(menu, { menu = false; pickingColumn = false }) {
                if (pickingColumn && board != null) {
                    val current = BoardColumns.columnOf(task, board.columns)
                    board.columns.forEach { column ->
                        DropdownMenuItem({ Text(column.name) }, onClick = {
                            menu = false
                            pickingColumn = false
                            if (task.columnId != column.id) Sync.moveToColumn(task, column.id)
                        }, trailingIcon = if (column.id == current) ({ Icon(Icons.Rounded.Check, null) }) else null)
                    }
                    return@DropdownMenu
                }
                DropdownMenuItem({ Text(openLabel) }, onClick = { menu = false; open(task) })
                if (!viewOnly && board != null && board.columns.size > 1) {
                    DropdownMenuItem({ Text(stringResource(R.string.pl_move_to_column)) }, onClick = { pickingColumn = true },
                        leadingIcon = { Icon(Icons.Rounded.ViewColumn, null) })
                }
                if (!viewOnly) {
                    DropdownMenuItem({ Text(completeLabel) }, onClick = { menu = false; complete(task) },
                        leadingIcon = { Icon(Icons.Rounded.CheckCircle, null) })
                    DropdownMenuItem({ Text(deleteLabel, color = palette.danger) }, onClick = remove,
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = palette.danger) })
                }
            }
        }
        if (revealed) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { revealed = false; open(task) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(openLabel) }
                if (!viewOnly) {
                    TextButton(onClick = { revealed = false; complete(task) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(completeLabel) }
                    TextButton(onClick = remove, modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp), tint = palette.danger)
                        Spacer(Modifier.width(4.dp))
                        Text(deleteLabel, color = palette.danger)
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
    text: String,
    onText: (String) -> Unit,
    words: Words,
    focus: FocusRequester,
    device: String?,
    retarget: (Target) -> Unit,
    added: (Sync.Task) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    var needsDestination by remember { mutableStateOf(false) }
    var needsTitle by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    // A reminder picked before saving, as a moment on this phone's clock; it is reset after each task.
    var remind by remember { mutableStateOf<Long?>(null) }
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val who by Sync.person.collectAsStateWithLifecycle()
    val standalone = !Hub.configured(LocalContext.current) && who == null
    val candidates = lists.filter { TeamWire.writableList(it, spaces, standalone) }
    val destination = TeamWire.captureDestination(target.listId, lists, spaces, standalone)
    val listName = if (destination == null) stringResource(R.string.pl_capture_destination)
        else candidates.firstOrNull { it.id == destination }?.name ?: stringResource(R.string.pl_default_list)
    val capture = captureTask(text, LocalDate.now(), device)
    var literal by remember { mutableStateOf(false) }
    val send = {
        if (text.isBlank()) needsTitle = true
        else {
            val parsed = if (literal) Capture(text.trim(), null, null, listOfNotNull(device)) else capture
            val task = Sync.quickAddTask(parsed.title, target.listId, (parsed.date ?: target.dueDate)?.toString(),
                LocalDate.now().toString().takeIf { target.myDay }, remind, parsed.time, parsed.tags)
            if (task == null) needsDestination = true
            else {
                onText("")
                literal = false
                remind = null
                needsTitle = false
                needsDestination = false
                added(task)
            }
        }
    }
    Column(modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Text(
                    stringResource(R.string.pl_quick_in, listName), style = MaterialTheme.typography.labelMedium,
                    color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(CircleShape).clickable { choosing = true }
                        .background(palette.accent.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 6.dp)
                        .widthIn(max = 170.dp),
                )
                DropdownMenu(choosing, { choosing = false }) {
                    val choices = candidates.ifEmpty {
                        if (standalone) listOf(Sync.TaskList("", stringResource(R.string.pl_default_list), 0, true, 0))
                        else emptyList()
                    }
                    if (choices.isEmpty()) {
                        DropdownMenuItem({ Text(stringResource(R.string.pl_capture_no_access)) }, onClick = {}, enabled = false)
                    }
                    choices.forEach { list ->
                        DropdownMenuItem({ Text(list.name) }, onClick = {
                            choosing = false
                            needsDestination = false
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
            if (device != null) Text(stringResource(if (device == PC_TAG) R.string.device_pc else R.string.device_phone),
                Modifier.padding(start = 8.dp), color = palette.accent, style = MaterialTheme.typography.labelMedium)
            if (target.myDay) {
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Rounded.WbSunny, stringResource(R.string.pl_my_day), tint = palette.accent, modifier = Modifier.size(18.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                text, { onText(it); if (it.isNotBlank()) needsTitle = false else literal = false },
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
            IconButton(send, modifier = Modifier.background(palette.accent.copy(alpha = 0.14f), CircleShape)) {
                Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.pl_add), tint = palette.accent)
            }
        }
        // The reminder, chosen right here while typing: later today, this evening, tomorrow morning.
        if (text.isNotBlank() || remind != null) {
            val now = java.time.LocalDateTime.now()
            val later = now.plusHours(3).withMinute(0).withSecond(0).withNano(0).takeIf { it.hour in 8..22 && it.toLocalDate() == now.toLocalDate() }
            val evening = TaskViews.thisEvening(now, prefs.eveningHour)
            val morning = TaskViews.tomorrow(now, TaskPrefs.MORNING_HOUR)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (capture.title != text.trim()) {
                    val preview = listOfNotNull(capture.date?.let { words.day(it) }, capture.time) + capture.tags.map {
                        when (it) {
                            PC_TAG -> stringResource(R.string.device_pc)
                            PHONE_TAG -> stringResource(R.string.device_phone)
                            else -> "#$it"
                        }
                    }
                    androidx.compose.material3.FilterChip(!literal, { literal = !literal },
                        { Text(if (literal) stringResource(R.string.task_detect) else preview.joinToString(" · ", limit = 4)) },
                        trailingIcon = if (literal) null else ({ Icon(Icons.Rounded.Close, stringResource(R.string.task_plain), Modifier.size(16.dp)) }))
                }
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
        if (needsDestination) {
            Text(stringResource(R.string.pl_capture_no_access), color = palette.danger)
        }
        if (needsTitle) {
            Text(stringResource(R.string.pl_quick_needs_title), color = palette.danger,
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
        }
    }
}
