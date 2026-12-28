// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.ondaero.android.ui

import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.BoardColumn
import com.ondaero.android.BoardColumns
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.NoteParts
import androidx.compose.material.icons.rounded.Link
import com.ondaero.android.TaskFields
import com.ondaero.android.TaskGestures
import com.ondaero.android.TaskPrefs
import com.ondaero.android.TaskViews
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** What the sheet edits; saved as one change, or not at all. */
internal data class Draft(
    val title: String,
    val listId: String?,
    val columnId: String?,
    val dueDate: String?,
    val dueTime: String?,
    val remindAtMs: Long?,
    val remindRepeat: String?,
    val pinned: Boolean,
    val tags: List<String>,
    val subtasks: List<Sync.Subtask>,
    val assigneeIds: List<String>,
    val myDay: Boolean,
    val note: String,
)

// Reapply only local edits to the latest snapshot. A remote deletion wins over a stale row.
internal fun Draft.rebase(base: Draft, latest: Draft): Draft {
    if (this == base) return latest
    if (latest == base) return this
    val old = base.subtasks.associateBy { it.id }
    val local = subtasks.associateBy { it.id }
    val remote = latest.subtasks.mapTo(mutableSetOf()) { it.id }
    val rows = latest.subtasks.mapNotNull { step ->
        val prior = old[step.id] ?: return@mapNotNull step
        val edited = local[step.id] ?: return@mapNotNull null
        step.copy(
            title = if (edited.title != prior.title) edited.title else step.title,
            done = if (edited.done != prior.done) edited.done else step.done,
        )
    } + subtasks.filter { it.id !in old && it.id !in remote }
    val moved = listId != base.listId || columnId != base.columnId
    val scheduled = dueDate != base.dueDate || dueTime != base.dueTime
    val reminder = remindAtMs != base.remindAtMs || remindRepeat != base.remindRepeat
    return latest.copy(
        title = if (title != base.title) title else latest.title,
        note = NoteParts.rebase(base.note, note, latest.note),
        listId = if (moved) listId else latest.listId,
        columnId = if (moved) columnId else latest.columnId,
        dueDate = if (scheduled) dueDate else latest.dueDate,
        dueTime = if (scheduled) dueTime else latest.dueTime,
        remindAtMs = if (reminder) remindAtMs else latest.remindAtMs,
        remindRepeat = if (reminder) remindRepeat else latest.remindRepeat,
        pinned = if (pinned != base.pinned) pinned else latest.pinned,
        tags = if (tags != base.tags) tags else latest.tags,
        assigneeIds = if (assigneeIds != base.assigneeIds) assigneeIds else latest.assigneeIds,
        myDay = if (myDay != base.myDay) myDay else latest.myDay,
        subtasks = rows,
    )
}

internal fun draftOf(task: Sync.Task, today: LocalDate) = Draft(
    task.title, task.listId, task.columnId, task.dueDate, task.dueTime, task.remindAtMs?.minus(Sync.offsetMs), task.remindRepeat,
    task.pinned, task.tags, task.subtasks, task.assigneeIds,
    task.planDay == today.toString(), task.note,
)

/**
 * A task opened over the list it is in: a sheet from below that rises as the keyboard opens. The title first, then
 * its list, due date and reminder (apart), My day; notes below. Save is always at the top; closing with changes
 * not saved asks first. The system Back closes a date or time picker before the sheet.
 */
@Composable
fun TaskSheet(
    task: Sync.Task,
    lists: List<Sync.TaskList>,
    close: () -> Unit,
    openProject: (String) -> Unit,
    completed: (Sync.Task) -> Unit,
    deleted: (Sync.Task) -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val words = rememberWords()
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val plans by Sync.personalPlans.collectAsStateWithLifecycle()
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val person by Sync.person.collectAsStateWithLifecycle()
    val plannedDay = Sync.plannerTask(task, plans).planDay
    val incoming = remember(task, plannedDay, today) { draftOf(task.copy(planDay = plannedDay), today) }
    var original by remember(task.id) { mutableStateOf(incoming) }
    var draft by remember(task.id) { mutableStateOf(incoming) }
    LaunchedEffect(task.id, incoming) {
        draft = draft.rebase(original, incoming)
        original = incoming
    }
    // A tag or subtask typed and not yet entered: Save takes it too.
    var tagText by remember(task.id) { mutableStateOf("") }
    var subtaskText by remember(task.id) { mutableStateOf("") }
    var asking by rememberSaveable { mutableStateOf(false) }
    var titleMissing by remember { mutableStateOf(false) }
    var planUnavailable by remember(task.id) { mutableStateOf(false) }
    // Set once Save, Discard or Cancel has decided: the sheet then hides without asking again or saving twice.
    var finishing by remember(task.id) { mutableStateOf(false) }
    // A space this person only views: the task is shown, nothing in it changes (the hub would drop it anyway).
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val viewOnly = spaces.any { it.id == Sync.spaceOf(task)?.id && it.role == "viewer" }
    val canPlan = remember(task, capabilities, person, spaces) { Sync.canSetPlan(task) }
    val dirty = !viewOnly && (draft != original || tagText.isNotBlank() || subtaskText.isNotBlank())
    val currentDirty by rememberUpdatedState(dirty)
    val sheet = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { value ->
            if (value == SheetValue.Hidden && TaskGestures.needsDismissDecision(currentDirty, finishing)) {
                asking = true
                false
            } else true
        },
    )
    val scope = rememberCoroutineScope()
    val ime = WindowInsets.isImeVisible
    LaunchedEffect(ime) { if (ime) sheet.expand() }

    var destination by remember(task.id) { mutableStateOf<String?>(null) }
    fun finish() {
        if (finishing) return
        finishing = true
        asking = false
        scope.launch { sheet.hide(); close(); destination?.let(openProject) }
    }

    fun cancel() {
        if (finishing) return
        if (TaskGestures.needsDismissDecision(currentDirty, finishing)) asking = true else finish()
    }

    fun save(thenComplete: Boolean = false) {
        if (finishing || viewOnly) return
        if (draft.myDay != original.myDay && !canPlan) {
            planUnavailable = true
            return
        }
        if (draft.title.isBlank()) {
            titleMissing = true
            return
        }
        val pending = draft.copy(tags = withTag(draft.tags, tagText), subtasks = withSubtask(draft.subtasks, subtaskText))
        Sync.change(task) {
            val d = pending.rebase(original, draftOf(it, today))
            it.copy(
                title = d.title, listId = d.listId, columnId = d.columnId, dueDate = d.dueDate, dueTime = d.dueTime, note = d.note,
                remindAtMs = d.remindAtMs?.plus(Sync.offsetMs),
                remindRepeat = d.remindRepeat.takeIf { d.remindAtMs != null },
                pinned = d.pinned, tags = d.tags, subtasks = d.subtasks, assigneeIds = d.assigneeIds,
             )
        }
        if (pending.myDay != original.myDay) Sync.setPlan(task, today.toString().takeIf { pending.myDay })
        if (thenComplete) completed(task.copy(title = pending.title))
        finish()
    }

    ModalBottomSheet(
        onDismissRequest = ::cancel,
        sheetState = sheet,
        containerColor = palette.ground,
        contentColor = palette.text,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
    ) {
        Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
            // Cancel and Save stay at the top, above whatever the keyboard covers.
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(::cancel) { Text(stringResource(R.string.pl_cancel)) }
                Spacer(Modifier.weight(1f))
                if (viewOnly) {
                    Text(stringResource(R.string.pl_view_only), color = palette.secondary, style = MaterialTheme.typography.labelLarge)
                } else {
                    IconButton({ draft = draft.copy(pinned = !draft.pinned) }) {
                    Icon(Icons.Rounded.PushPin, stringResource(if (draft.pinned) R.string.pl_unpin else R.string.pl_pin),
                        tint = if (draft.pinned) palette.accent else palette.secondary)
                }
                    Button({ save() }, enabled = !finishing) { Text(stringResource(R.string.pl_save)) }
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                // Where it is, then the task in large type: the card reads as the task, not as a form.
                val where = lists.firstOrNull { it.id == draft.listId }?.taskPath(lists, spaces) ?: lists.firstOrNull { it.default }?.name
                    ?: stringResource(R.string.pl_default_list)
                Text(where, style = MaterialTheme.typography.labelLarge, color = palette.secondary)
                androidx.compose.foundation.text.BasicTextField(
                    draft.title, { draft = draft.copy(title = it); if (it.isNotBlank()) titleMissing = false },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    readOnly = viewOnly,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.text),
                    visualTransformation = androidx.compose.ui.text.input.VisualTransformation { original ->
                        val styled = androidx.compose.ui.text.AnnotatedString.Builder(original).apply {
                            addStyle(androidx.compose.ui.text.SpanStyle(
                                fontSize = androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp),
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            ), 0, original.text.substringBefore('\n').length)
                        }
                        androidx.compose.ui.text.input.TransformedText(styled.toAnnotatedString(), androidx.compose.ui.text.input.OffsetMapping.Identity)
                    },
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    decorationBox = { inner ->
                        if (draft.title.isEmpty()) Text(stringResource(R.string.pl_title_hint),
                            style = MaterialTheme.typography.headlineMedium, color = palette.secondary)
                        inner()
                    },
                )
                if (titleMissing) Text(stringResource(R.string.pl_quick_needs_title), color = palette.danger,
                    style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(10.dp))
                // The two things done most with an open task, as two large buttons under the thumb's reach.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!viewOnly) {
                        GlassButton(stringResource(if (task.done) R.string.pl_reopen else R.string.pl_complete),
                            Icons.Rounded.CheckCircle, Modifier.weight(1f)) { save(thenComplete = true) }
                    }
                    if (canPlan) {
                        val selected = if (viewOnly) plannedDay == today.toString() else draft.myDay
                        GlassButton(stringResource(R.string.pl_my_day), Icons.Rounded.WbSunny, Modifier.weight(1f),
                            prominent = selected) {
                            planUnavailable = false
                            if (viewOnly) Sync.setPlan(task, today.toString().takeUnless { selected })
                            else draft = draft.copy(myDay = !selected)
                        }
                    } else {
                        TextButton({}, enabled = false, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.pl_my_day))
                        }
                    }
                }
                if (!canPlan || planUnavailable) {
                    Text(stringResource(R.string.pl_private_plan_unavailable), color = palette.secondary,
                        style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.height(10.dp))
                Box {
                Column {
                // Another list: the task starts in that list's first column, as the hub does.
                ListRow(draft.listId, lists) {
                    draft = draft.copy(listId = it, columnId = if (it == draft.listId) draft.columnId else null)
                }
                val board = lists.firstOrNull { it.id == draft.listId } ?: lists.firstOrNull { it.default }
                if (BoardColumns.shown(board, capabilities) && board != null) {
                    ColumnRow(draft.columnId, board.columns) { draft = draft.copy(columnId = it) }
                }
                DueRow(draft, words, today) { date, time -> draft = draft.copy(dueDate = date, dueTime = time) }
                RemindRow(draft.remindAtMs, words, prefs) { draft = draft.copy(remindAtMs = it, remindRepeat = draft.remindRepeat.takeIf { _ -> it != null }) }
                if (draft.remindAtMs != null) RepeatRow(draft.remindRepeat) { draft = draft.copy(remindRepeat = it) }
                AssigneeRow(task, draft.assigneeIds) { draft = draft.copy(assigneeIds = it) }
                SubtasksBlock(task.id, draft.subtasks, viewOnly, subtaskText, { subtaskText = it }) { draft = draft.copy(subtasks = it) }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.device_hint), style = MaterialTheme.typography.labelMedium, color = palette.secondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val other = draft.tags.filterNot(::isDeviceTag)
                    for ((tag, label) in listOf("ondaero-phone" to R.string.device_phone, "ondaero-pc" to R.string.device_pc)) {
                        val selected = tag in draft.tags
                        FilterChip(selected, {
                            draft = draft.copy(tags = if (selected) other else other + tag)
                        }, { Text(stringResource(label)) }, enabled = other.size < 20)
                    }
                }
                if ("ondaero-phone" in draft.tags) {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    if (!android.provider.Settings.canDrawOverlays(ctx)) {
                        androidx.compose.material3.TextButton(onClick = {
                            val intent = android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + ctx.packageName))
                            runCatching { ctx.startActivity(intent) }
                        }) { Text(stringResource(R.string.device_island)) }
                    }
                }
                TagsRow(draft.tags, tagText, { tagText = it }) { draft = draft.copy(tags = it) }
                }
                // Viewing only: the fields above show, taps on them go nowhere.
                if (viewOnly) Box(Modifier.matchParentSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {})
                }
                Spacer(Modifier.height(8.dp))
                val parts = remember(draft.note) { NoteParts.parse(draft.note) }
                val tooLong = stringResource(R.string.note_too_long)
                fun changeNote(next: NoteParts) {
                    if (next.fits()) draft = draft.copy(note = next.encode())
                    else android.widget.Toast.makeText(context, tooLong, android.widget.Toast.LENGTH_SHORT).show()
                }
                TaskSection(Icons.AutoMirrored.Rounded.List, stringResource(R.string.pl_note))
                val web = remember(parts.text) { com.ondaero.android.webNote(parts.text) }
                var editNote by remember(task.id) { mutableStateOf(false) }
                if (web.spans.isNotEmpty() && !editNote) {
                    LinkedNote(web)
                    if (!viewOnly) TextButton({ editNote = true }) {
                        Text(stringResource(R.string.note_edit_text))
                    }
                } else OutlinedTextField(
                    parts.text, { editNote = true; changeNote(parts.copy(text = it)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 112.dp),
                    readOnly = viewOnly,
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text(stringResource(R.string.pl_note_hint)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                val projects = lists.filter { it.id.isNotBlank() && it.id != draft.listId &&
                    (draft.listId != null || !it.default) && it.id !in parts.boards }
                if (!viewOnly) {
                    var picking by remember(task.id) { mutableStateOf(false) }
                    Box {
                        TextButton({ picking = true }, enabled = projects.isNotEmpty()) {
                            Icon(Icons.Rounded.Link, null)
                            Text(stringResource(R.string.note_project))
                        }
                        DropdownMenu(picking, { picking = false }) {
                            projects.forEach { list ->
                                DropdownMenuItem({ Text(list.taskPath(lists, spaces)) }, onClick = {
                                    picking = false
                                    changeNote(parts.toggle(NoteParts.project(list.id)))
                                })
                            }
                        }
                    }
                }
                parts.boards.forEach { id ->
                    val target = lists.firstOrNull { it.id == id }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({
                            destination = id
                            cancel()
                        }, Modifier.weight(1f), enabled = target != null) {
                            Text("↗ " + (target?.taskPath(lists, spaces) ?: stringResource(R.string.note_unavailable)))
                        }
                        if (!viewOnly) IconButton({ changeNote(parts.toggle(NoteParts.project(id))) }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.note_unlink))
                        }
                    }
                }
                FilesBlock(task, parts) { fileId ->
                    val current = NoteParts.parse(draft.note)
                    changeNote(current.toggle(NoteParts.pin(fileId)))
                }
                CommentsBlock(task)
                Spacer(Modifier.height(12.dp))
                androidx.compose.material3.HorizontalDivider(color = palette.secondary.copy(alpha = 0.25f))
                Spacer(Modifier.height(12.dp))
                // Deleted at once and the sheet closes; Undo shows over the list for a few seconds.
                if (!viewOnly) GlassButton(stringResource(R.string.pl_delete_task), Icons.Rounded.DeleteOutline, Modifier.fillMaxWidth(),
                    danger = true, feel = Feel.Reject) {
                    if (!finishing) { deleted(task); finish() }
                }
                Spacer(Modifier.height(24.dp))
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { destination = null; asking = false },
            title = { Text(stringResource(R.string.pl_discard_title)) },
            text = { Text(stringResource(R.string.pl_discard_body)) },
            confirmButton = {
                TextButton({ asking = false; save() }) { Text(stringResource(R.string.pl_save)) }
            },
            dismissButton = {
                Row {
                    TextButton(::finish) { Text(stringResource(R.string.pl_discard), color = palette.danger) }
                    TextButton({ destination = null; asking = false }) { Text(stringResource(R.string.pl_keep_editing)) }
                }
            },
        )
    }
}

@Composable
private fun SheetLine(icon: ImageVector, label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = LocalPalette.current.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        value()
    }
}

@Composable
private fun ListRow(listId: String?, lists: List<Sync.TaskList>, chosen: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val name = lists.firstOrNull { it.id == listId }?.taskPath(lists, spaces) ?: lists.firstOrNull { it.default }?.name
        ?: stringResource(R.string.pl_default_list)
    SheetLine(Icons.AutoMirrored.Rounded.List, stringResource(R.string.pl_list)) {
        Box {
            TextButton({ open = lists.isNotEmpty() }) { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            DropdownMenu(open, { open = false }) {
                lists.forEach { list ->
                    DropdownMenuItem({ Text(list.taskPath(lists, spaces)) }, onClick = { open = false; chosen(list.id) })
                }
            }
        }
    }
}

/** "Move to column": the column of its list's board the task is in (null or unknown: the first). */
@Composable
private fun ColumnRow(columnId: String?, columns: List<BoardColumn>, chosen: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = columns.firstOrNull { it.id == columnId } ?: columns.first()
    SheetLine(Icons.Rounded.ViewColumn, stringResource(R.string.pl_column)) {
        Box {
            TextButton({ open = true }) { Text(current.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            DropdownMenu(open, { open = false }) {
                Text(stringResource(R.string.pl_move_to_column), style = MaterialTheme.typography.labelMedium,
                    color = LocalPalette.current.secondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                columns.forEach { column ->
                    DropdownMenuItem({ Text(column.name) }, onClick = { open = false; chosen(column.id) },
                        trailingIcon = if (column.id == current.id) ({ Icon(Icons.Rounded.Check, null) }) else null)
                }
            }
        }
    }
}

@Composable
private fun DueRow(draft: Draft, words: Words, today: LocalDate, chosen: (String?, String?) -> Unit) {
    SheetLine(Icons.Rounded.Event, stringResource(R.string.pl_due)) {
        DueControls(draft, words, today, chosen)
    }
}

@Composable
internal fun DueControls(draft: Draft, words: Words, today: LocalDate, chosen: (String?, String?) -> Unit) {
    val context = LocalContext.current
    val date = draft.dueDate?.let(TaskFields::dateOf)
    val time = draft.dueTime?.let(TaskFields::timeOf)
    TextButton({
        val from = date ?: today
        DatePickerDialog(context, { _, y, m, d -> chosen(LocalDate.of(y, m + 1, d).toString(), draft.dueTime) },
            from.year, from.monthValue - 1, from.dayOfMonth).show()
    }) { Text(date?.let { words.day(it) } ?: stringResource(R.string.pl_due_date)) }
    if (date != null) {
        TextButton({
            val from = time ?: LocalTime.of(9, 0)
            TimePickerDialog(context, { _, h, m -> chosen(draft.dueDate, TaskFields.timeText(LocalTime.of(h, m))) },
                from.hour, from.minute, words.twentyFour).show()
        }) { Text(time?.let(words::time) ?: stringResource(R.string.pl_due_no_time)) }
        IconButton({ chosen(null, null) }) { Icon(Icons.Rounded.Close, stringResource(R.string.pl_due_none)) }
    }
}

/** The reminder, apart from the due date: this evening, tomorrow, a moment picked, or none; the exact moment shown. */
@Composable
private fun RemindRow(at: Long?, words: Words, prefs: TaskPrefs.Prefs, chosen: (Long?) -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val now = LocalDateTime.now()
    val evening = TaskViews.thisEvening(now, prefs.eveningHour)
    val tomorrow = TaskViews.tomorrow(now, TaskPrefs.MORNING_HOUR)
    var expanded by rememberSaveable { mutableStateOf(false) }
    SheetLine(Icons.Rounded.Notifications, stringResource(R.string.pl_remind)) {
        TextButton({ expanded = !expanded }) {
            Text(at?.let(words::moment) ?: stringResource(R.string.pl_remind_none),
                color = if (at != null) palette.accent else palette.secondary, style = MaterialTheme.typography.bodyMedium)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp))
        }
    }
    if (expanded) FlowRow(Modifier.padding(start = 32.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (evening != null) {
            val ms = TaskViews.millis(evening)
            FilterChip(at == ms, { chosen(ms) }, { Text("${stringResource(R.string.pl_remind_evening)} · ${words.time(evening.toLocalTime())}") })
        }
        val morning = TaskViews.millis(tomorrow)
        FilterChip(at == morning, { chosen(morning) }, { Text("${stringResource(R.string.pl_remind_tomorrow)} · ${words.time(tomorrow.toLocalTime())}") })
        FilterChip(false, {
            val from = at?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime() } ?: tomorrow
            DatePickerDialog(context, { _, y, m, d ->
                TimePickerDialog(context, { _, h, min ->
                    chosen(TaskViews.millis(LocalDateTime.of(y, m + 1, d, h, min)))
                }, from.hour, from.minute, words.twentyFour).show()
            }, from.year, from.monthValue - 1, from.dayOfMonth).show()
        }, { Text(stringResource(R.string.pl_remind_pick)) })
        FilterChip(at == null, { chosen(null) }, { Text(stringResource(R.string.pl_remind_none)) })
    }
    if (at != null && context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == false) {
        Text(stringResource(R.string.pl_remind_off_notice), color = palette.danger,
            style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 38.dp, top = 4.dp))
    }
    Spacer(Modifier.size(4.dp))
}

/** The reminder again every day, week, month or year; the hub (0.9.0) and this phone move it on when it rings. */
@Composable
private fun RepeatRow(repeat: String?, chosen: (String?) -> Unit) {
    FlowRow(Modifier.padding(start = 38.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(null to R.string.pl_repeat_none, "daily" to R.string.pl_repeat_daily, "weekly" to R.string.pl_repeat_weekly,
            "monthly" to R.string.pl_repeat_monthly, "yearly" to R.string.pl_repeat_yearly).forEach { (value, label) ->
            FilterChip(repeat == value, { chosen(value) }, { Text(stringResource(label)) },
                leadingIcon = if (value != null && repeat == value) ({ Icon(Icons.Rounded.Repeat, null, Modifier.size(16.dp)) }) else null)
        }
    }
}
