// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Due
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskLists
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/** What a task's row asks. */
private enum class TaskAct { Complete, Reopen, Delete, Edit, Due }

/**
 * The shared tasks: one field to add (Enter adds and keeps the keyboard), then Today, Later, No date and Done. A swipe
 * right completes, left deletes, each with Undo; a tap opens the task to change its title and due time.
 */
@Composable
fun TasksScreen(state: LazyListState, padding: PaddingValues, focus: FocusRequester) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val minute = rememberMinute()
    val sections = TaskLists.sections(tasks, minute, Sync.offsetMs)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var editing by remember { mutableStateOf<Sync.Task?>(null) }
    var dueFor by remember { mutableStateOf<Sync.Task?>(null) }
    var doneOpen by rememberSaveable { mutableStateOf(false) }

    fun tell(message: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, context.getString(R.string.undo), duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }

    fun delete(task: Sync.Task) {
        haptics(Feel.Reject)
        val at = Sync.deleteTask(task)
        tell(context.getString(R.string.snack_deleted, task.title)) { Sync.restoreTask(task, at) }
    }

    val act = { task: Sync.Task, what: TaskAct ->
        when (what) {
            TaskAct.Complete -> {
                haptics(Feel.Confirm)
                Sync.setDone(task, true)
                tell(context.getString(R.string.snack_done, task.title)) {
                    Sync.tasks.value.firstOrNull { it.id == task.id }?.let { Sync.setDone(it, false) }
                }
            }
            TaskAct.Reopen -> {
                haptics(Feel.Tap)
                Sync.setDone(task, false)
            }
            TaskAct.Delete -> delete(task)
            TaskAct.Edit -> editing = task
            TaskAct.Due -> dueFor = task
        }
    }

    Box(Modifier.fillMaxSize()) {
        Page(stringResource(R.string.tasks_title), state, padding) {
            item(key = "new") { AddRow(focus) }
            val open = sections.today.size + sections.later.size + sections.undated.size
            if (open + sections.done.size == 0) {
                item(key = "empty") {
                    Text(stringResource(R.string.tasks_empty), color = palette.secondary,
                        modifier = Modifier.padding(6.dp).animateItem())
                }
            }
            // A list of undated tasks alone needs no heading.
            val headed = sections.today.isNotEmpty() || sections.later.isNotEmpty()
            section("today", if (headed) R.string.tasks_today else null, sections.today, act)
            section("later", if (headed) R.string.tasks_later else null, sections.later, act)
            section("undated", if (headed) R.string.tasks_no_date else null, sections.undated, act)
            if (sections.done.isNotEmpty()) {
                item(key = "done-title") {
                    DoneHeader(sections.done.size, doneOpen, Modifier.animateItem(), { doneOpen = !doneOpen }) {
                        val gone = sections.done.map { it to Sync.deleteTask(it) }
                        haptics(Feel.Reject)
                        tell(context.getString(R.string.snack_cleared, gone.size)) {
                            gone.forEach { (task, at) -> Sync.restoreTask(task, at) }
                        }
                    }
                }
                if (doneOpen) section("done", null, sections.done, act)
            }
            if (open + sections.done.size > 0) {
                item(key = "hint") {
                    Text(stringResource(R.string.tasks_hint), style = MaterialTheme.typography.bodySmall,
                        color = palette.secondary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp).animateItem())
                }
            }
        }
        val direction = LocalLayoutDirection.current
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).padding(
                start = padding.calculateStartPadding(direction), end = padding.calculateEndPadding(direction),
                bottom = padding.calculateBottomPadding() - 16.dp,
            ),
        ) { data ->
            Snackbar(data, shape = RoundedCornerShape(18.dp), actionColor = palette.accent)
        }
    }

    editing?.let { shown ->
        // Changed elsewhere meanwhile: the latest; deleted elsewhere: closed.
        val task = tasks.firstOrNull { it.id == shown.id }
        if (task == null) editing = null else EditDialog(task, close = { editing = null }, delete = {
            editing = null
            delete(task)
        })
    }
    dueFor?.let { task ->
        DueMenu(task.dueMs?.let { it - Sync.offsetMs }, close = { dueFor = null }) { due ->
            Sync.tasks.value.firstOrNull { it.id == task.id }?.let { Sync.setDue(it, due?.plus(Sync.offsetMs)) }
        }
    }
}

private fun LazyListScope.section(
    key: String, title: Int?, tasks: List<Sync.Task>, act: (Sync.Task, TaskAct) -> Unit,
) {
    if (tasks.isEmpty()) return
    if (title != null) item(key = "$key-title") { SectionTitle(stringResource(title), Modifier.animateItem()) }
    items(tasks, key = { "task:" + it.id }) { task -> TaskRow(task, Modifier.animateItem(), act) }
}

/** This phone's clock, moved on each minute: the sections follow the day, and late times turn red. */
@Composable
private fun rememberMinute(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
private fun AddRow(focus: FocusRequester) {
    val palette = LocalPalette.current
    val haptics = rememberHaptics()
    var title by rememberSaveable { mutableStateOf("") }
    /** The new task's due time (this phone's clock), chosen before it is added. */
    var due by rememberSaveable { mutableStateOf<Long?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val add = {
        if (title.isNotBlank()) {
            Sync.addTask(title, due?.plus(Sync.offsetMs))
            haptics(Feel.Confirm)
            due = null
        }
        title = ""
    }
    Row(
        Modifier.fillMaxWidth().glass(glassShape()).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (title.isEmpty()) {
                Text(stringResource(R.string.tasks_new), color = palette.secondary, style = MaterialTheme.typography.bodyLarge)
            }
            BasicTextField(
                title, { title = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                textStyle = MaterialTheme.typography.bodyLarge,
                cursorBrush = SolidColor(palette.accent),
                singleLine = true,
                // Enter adds and keeps the keyboard up for the next one.
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
            )
        }
        Spacer(Modifier.width(6.dp))
        DueChip(due, late = false) { choosing = true }
        Spacer(Modifier.width(6.dp))
        val addLabel = stringResource(R.string.tasks_add)
        GlassButton(null, Icons.Rounded.Add, prominent = title.isNotBlank(), onClick = add,
            modifier = Modifier.semantics { contentDescription = addLabel })
    }
    if (choosing) DueMenu(due, close = { choosing = false }) { due = it }
}

@Composable
private fun DoneHeader(count: Int, open: Boolean, modifier: Modifier, toggle: () -> Unit, clear: () -> Unit) {
    val palette = LocalPalette.current
    val look = LocalLook.current
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.spring(look), label = "chevron")
    Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).springPress(toggle, Feel.Tick)
                .padding(start = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.tasks_done_count, count).uppercase(), style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Rounded.ExpandMore, null, tint = palette.secondary, modifier = Modifier.size(18.dp).rotate(turn))
        }
        TextButton(clear) { Text(stringResource(R.string.tasks_clear_done), color = palette.danger) }
    }
}

@Composable
private fun TaskRow(task: Sync.Task, modifier: Modifier, act: (Sync.Task, TaskAct) -> Unit) {
    val palette = LocalPalette.current
    val look = LocalLook.current
    val current by rememberUpdatedState(task)
    val acting by rememberUpdatedState(act)
    // The swipe may be told of the same end twice: one act a moment.
    val last = remember { longArrayOf(0) }
    val swipe = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            val now = System.currentTimeMillis()
            if (value == SwipeToDismissBoxValue.Settled || now - last[0] < 600) return@rememberSwipeToDismissBoxState false
            last[0] = now
            if (value == SwipeToDismissBoxValue.EndToStart) {
                acting(current, TaskAct.Delete)
                true
            } else {
                // Completed, the row moves to Done: it springs back rather than stay swiped away.
                acting(current, if (current.done) TaskAct.Reopen else TaskAct.Complete)
                false
            }
        },
        positionalThreshold = { it * 0.35f },
    )
    SwipeToDismissBox(
        swipe,
        modifier = modifier,
        backgroundContent = {
            val toStart = swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart
            val settled = swipe.dismissDirection == SwipeToDismissBoxValue.Settled
            val color = when {
                settled -> Color.Transparent
                toStart -> palette.danger.copy(alpha = 0.85f)
                else -> palette.good.copy(alpha = 0.85f)
            }
            Box(
                Modifier.fillMaxSize().clip(glassShape()).background(color).padding(horizontal = 24.dp),
                contentAlignment = if (toStart) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                if (!settled) {
                    Icon(
                        when {
                            toStart -> Icons.Rounded.DeleteOutline
                            task.done -> Icons.AutoMirrored.Rounded.Undo
                            else -> Icons.Rounded.Check
                        },
                        stringResource(if (toStart) R.string.tasks_delete else R.string.tasks_complete),
                        tint = Color.White,
                    )
                }
            }
        },
    ) {
        Row(
            Modifier.fillMaxWidth().glass(glassShape()).springPress({ act(task, TaskAct.Edit) })
                .padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val checkLabel = stringResource(R.string.tasks_complete)
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .springPress({ act(task, if (task.done) TaskAct.Reopen else TaskAct.Complete) }, Feel.Confirm)
                    .semantics { contentDescription = checkLabel },
                contentAlignment = Alignment.Center,
            ) {
                val fill by animateColorAsState(if (task.done) palette.accent else Color.Transparent,
                    Motion.spring(look), label = "check")
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(fill)
                        .border(1.6.dp, if (task.done) palette.accent else palette.secondary.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.animation.AnimatedVisibility(task.done, enter = scaleIn(Motion.spring(look, bouncy = true)) + fadeIn(),
                        exit = scaleOut() + fadeOut()) {
                        Icon(Icons.Rounded.Check, null, tint = palette.onAccent, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                task.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = if (task.done) palette.secondary else palette.text,
                    textDecoration = if (task.done) TextDecoration.LineThrough else null,
                ),
                maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(vertical = 11.dp),
            )
            if (!task.done || task.dueMs != null) {
                Spacer(Modifier.width(8.dp))
                val due = task.dueMs?.let { it - Sync.offsetMs }
                DueChip(due, late = due != null && !task.done && Due.late(due, System.currentTimeMillis())) {
                    act(task, TaskAct.Due)
                }
            }
        }
    }
}

/** A due time (this phone's clock) as a chip, or a calendar to give one. */
@Composable
fun DueChip(due: Long?, late: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val label = stringResource(R.string.due_title)
    Box(
        Modifier.clip(RoundedCornerShape(12.dp))
            .background(when {
                due == null -> Color.Transparent
                late -> palette.danger.copy(alpha = 0.16f)
                else -> palette.accent.copy(alpha = 0.12f)
            })
            .springPress(onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = if (due == null) 9.dp else 10.dp, vertical = if (due == null) 9.dp else 6.dp),
    ) {
        if (due == null) {
            Icon(Icons.Rounded.CalendarMonth, null, tint = palette.secondary, modifier = Modifier.size(20.dp))
        } else {
            Text(Due.short(due, Due.words(context)), style = MaterialTheme.typography.labelLarge,
                color = if (late) palette.danger else palette.accent)
        }
    }
}

/** The quick due times, the system's pickers for any other, or none; `chosen` gets this phone's clock. */
@Composable
fun DueMenu(current: Long?, close: () -> Unit, chosen: (Long?) -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val words = Due.words(context)
    val now = remember { System.currentTimeMillis() }
    val pick = { at: Long? ->
        close()
        chosen(at)
    }
    AlertDialog(
        onDismissRequest = close,
        title = {
            Column {
                Text(stringResource(R.string.due_title))
                if (current != null) {
                    Text(Due.long(current, words), style = MaterialTheme.typography.bodyMedium, color = palette.accent)
                }
            }
        },
        text = {
            Column {
                Due.evening(now)?.let { DueOption(stringResource(R.string.due_evening), Due.short(it, words)) { pick(it) } }
                Due.tomorrow(now).let { DueOption(stringResource(R.string.due_tomorrow_morning), Due.short(it, words)) { pick(it) } }
                Due.nextWeek(now).let { DueOption(stringResource(R.string.due_next_week), Due.short(it, words)) { pick(it) } }
                DueOption(stringResource(R.string.due_pick), null) {
                    close()
                    pickDue(context, current) { chosen(it) }
                }
                if (current != null) DueOption(stringResource(R.string.due_remove), null, danger = true) { pick(null) }
                Text(stringResource(R.string.due_reminder), style = MaterialTheme.typography.bodySmall,
                    color = palette.secondary, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DueOption(label: String, detail: String?, danger: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).springPress(onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = if (danger) palette.danger else palette.text,
            modifier = Modifier.weight(1f))
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
    }
}

/** A task opened: its title and due time changed as one, or it deleted. */
@Composable
private fun EditDialog(task: Sync.Task, close: () -> Unit, delete: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    var title by remember(task.id) { mutableStateOf(task.title) }
    var due by remember(task.id) { mutableStateOf(task.dueMs?.let { it - Sync.offsetMs }) }
    var choosing by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.tasks_edit)) },
        text = {
            Column {
                Field(stringResource(R.string.tasks_title_label), title, { title = it }, lines = 2)
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(14.dp))
                        .background(palette.text.copy(alpha = if (palette.dark) 0.08f else 0.05f))
                        .springPress({ choosing = true }).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CalendarMonth, null, tint = palette.secondary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        due?.let { Due.long(it, Due.words(context)) } ?: stringResource(R.string.due_remove),
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (due == null) palette.secondary else palette.text,
                    )
                }
            }
        },
        confirmButton = {
            TextButton({
                close()
                // Unchanged, the due time stays as the hub has it (not moved by this phone's clock offset).
                val newDue = if (due == task.dueMs?.minus(Sync.offsetMs)) task.dueMs else due?.plus(Sync.offsetMs)
                if (title.trim() != task.title || newDue != task.dueMs) Sync.editTask(task, title, newDue)
            }, enabled = title.isNotBlank()) { Text(stringResource(R.string.devices_save)) }
        },
        dismissButton = {
            Row {
                TextButton(delete) { Text(stringResource(R.string.tasks_delete), color = palette.danger) }
                TextButton(close) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
    if (choosing) DueMenu(due, close = { choosing = false }) { due = it }
}

/** The system's date and then time pickers; `chosen` gets the moment (this phone's clock), or nothing. */
fun pickDue(context: Context, from: Long?, chosen: (Long) -> Unit) {
    val calendar = Calendar.getInstance().apply {
        timeInMillis = from ?: (System.currentTimeMillis() + 3600_000L)
        if (from == null) set(Calendar.MINUTE, 0)
    }
    DatePickerDialog(context, { _, year, month, day ->
        TimePickerDialog(context, { _, hour, minute ->
            calendar.set(year, month, day, hour, minute, 0)
            chosen(calendar.timeInMillis)
        }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), DateFormat.is24HourFormat(context)).show()
    }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()
}
