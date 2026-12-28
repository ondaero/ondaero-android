// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalLayoutApi::class)

package com.ondaero.android.ui

import android.net.Uri
import androidx.compose.ui.focus.onFocusChanged
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.PushPin
import com.ondaero.android.NoteParts
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Hub
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** A person's initials on a coloured circle, its colour from their id, so the same person looks the same everywhere. */
@Composable
fun Avatar(name: String, id: String, size: Int = 28) {
    val colors = listOf(0xFF5E5CE6, 0xFFBF5AF2, 0xFFFF9F0A, 0xFF30B0C7, 0xFF34C759, 0xFFFF375F)
    val color = Color(colors[(id.hashCode() and 0x7fffffff) % colors.size])
    val letters = name.split(' ', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }
        .ifEmpty { "?" }
    Box(Modifier.size(size.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Text(letters, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

/** Who the task is given to: anyone in its space who may change tasks. Shown only in a space of more than one. */
@Composable
fun AssigneeRow(task: Sync.Task, chosen: List<String>, compact: Boolean = false, change: (List<String>) -> Unit) {
    val members by Sync.members.collectAsStateWithLifecycle()
    val me by Sync.person.collectAsStateWithLifecycle()
    val people = remember(members, task.listId) { Sync.assignable(task) }
    if (people.isEmpty() || (!compact && people.size < 2)) return
    var open by remember { mutableStateOf(false) }
    val palette = LocalPalette.current
    Row(if (compact) Modifier else Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { open = true }, verticalAlignment = Alignment.CenterVertically) {
        if (compact) {
            IconButton({ open = true }) {
                Icon(Icons.Rounded.Person, stringResource(R.string.pl_assign),
                    tint = if (chosen.isEmpty()) palette.secondary else palette.accent)
            }
        } else {
            Icon(Icons.Rounded.Person, null, tint = palette.secondary)
            Spacer(Modifier.width(14.dp))
            if (chosen.isEmpty()) {
                Text(stringResource(R.string.pl_assign), style = MaterialTheme.typography.bodyLarge, color = palette.secondary,
                    modifier = Modifier.weight(1f))
            } else {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    chosen.forEach { id ->
                        val person = people.firstOrNull { it.personId == id }
                        Avatar(person?.name ?: "?", id)
                    }
                    if (chosen.size == 1) {
                        val one = people.firstOrNull { it.personId == chosen[0] }
                        Text(if (chosen[0] == me?.id) stringResource(R.string.pl_assigned_me) else one?.name.orEmpty(),
                            style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Box {
            DropdownMenu(open, { open = false }) {
                people.distinctBy { it.personId }.forEach { person ->
                    val on = person.personId in chosen
                    DropdownMenuItem(
                        { Text(if (person.personId == me?.id) "${person.name} (${stringResource(R.string.pl_assigned_me)})" else person.name) },
                        leadingIcon = { Avatar(person.name, person.personId, 24) },
                        trailingIcon = { if (on) Icon(Icons.Rounded.CheckCircle, null, tint = palette.accent) },
                        onClick = { change(if (on) chosen - person.personId else chosen + person.personId) },
                    )
                }
            }
        }
    }
}

/** Tags: removable chips, and a field that adds one on Enter (# not needed). */
@Composable
fun TagsRow(tags: List<String>, text: String, onText: (String) -> Unit, change: (List<String>) -> Unit) {
    val palette = LocalPalette.current
    val add = {
        change(withTag(tags, text))
        onText("")
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Tag, null, tint = palette.secondary)
        Spacer(Modifier.width(14.dp))
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tags.filterNot(::isDeviceTag).forEach { tag ->
                val removeTag = stringResource(R.string.pl_remove_tag, tag)
                InputChip(true, { change(tags - tag) }, { Text("#$tag") },
                    trailingIcon = { Icon(Icons.Rounded.Close, removeTag, Modifier.size(18.dp)) },
                    modifier = Modifier.semantics { contentDescription = removeTag })
            }
            androidx.compose.foundation.text.BasicTextField(
                text, { onText(it.replace("\n", "")) },
                modifier = Modifier.padding(vertical = 12.dp).width(160.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.text),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(palette.accent),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                decorationBox = { inner ->
                    if (text.isEmpty()) Text(stringResource(R.string.pl_add_tag), color = palette.secondary,
                        style = MaterialTheme.typography.bodyLarge)
                    inner()
                },
            )
        }
    }
}

/** Subtasks: tick off, remove, add on Enter; kept with the task and saved with it. */
@Composable
internal fun TaskSection(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    val palette = LocalPalette.current
    androidx.compose.material3.HorizontalDivider(color = palette.secondary.copy(alpha = 0.25f))
    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = palette.accent)
        Text(title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall, color = palette.text)
    }
}

@Composable
fun SubtasksBlock(taskId: String, items: List<Sync.Subtask>, viewOnly: Boolean, text: String, onText: (String) -> Unit, change: (List<Sync.Subtask>) -> Unit) {
    val palette = LocalPalette.current
    val add = {
        change(withSubtask(items, text))
        onText("")
    }
    Column {
        val done = items.count { it.done }
        var expanded by androidx.compose.runtime.saveable.rememberSaveable(taskId) { mutableStateOf(true) }
        if (items.isEmpty()) {
            TaskSection(Icons.Rounded.CheckCircle, stringResource(R.string.pl_subtasks))
        } else {
            androidx.compose.material3.HorizontalDivider(color = palette.secondary.copy(alpha = 0.25f))
            val label = stringResource(if (expanded) R.string.pl_hide_steps else R.string.pl_show_steps)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = label) {
                expanded = !expanded
            }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = palette.accent)
                Text(stringResource(R.string.pl_subtasks_count, done, items.size),
                    Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.titleSmall, color = palette.text)
                Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    null, tint = palette.secondary)
            }
            if (!expanded) return@Column
        }
        if (items.isNotEmpty()) androidx.compose.material3.LinearProgressIndicator(
            progress = { done.toFloat() / items.size }, modifier = Modifier.fillMaxWidth(), color = palette.accent)
        items.forEach { item -> androidx.compose.runtime.key(item.id) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ change(items.map { if (it.id == item.id) it.copy(done = !it.done) else it }) }) {
                    Icon(if (item.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        stringResource(R.string.pl_complete), tint = if (item.done) palette.accent else palette.secondary)
                }
                var label by remember { mutableStateOf(item.title) }
                LaunchedEffect(item.title) {
                    if (label.trim() != item.title) label = item.title
                }
                androidx.compose.foundation.text.BasicTextField(
                    label, { input ->
                        label = input
                        if (input.isNotBlank()) change(items.map { if (it.id == item.id) it.copy(title = input.trim()) else it })
                    },
                    Modifier.weight(1f).onFocusChanged { if (!it.isFocused) label = item.title }.padding(vertical = 12.dp),
                    readOnly = viewOnly, singleLine = true,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(palette.accent),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = if (item.done) palette.secondary else palette.text,
                        textDecoration = if (item.done) TextDecoration.LineThrough else null),
                )
                IconButton({ change(items.filter { it.id != item.id }) }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.pl_remove_subtask, item.title), tint = palette.secondary)
                }
            }
        } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.RadioButtonUnchecked, null, tint = palette.secondary.copy(alpha = 0.5f),
                modifier = Modifier.padding(start = 12.dp, end = 12.dp))
            androidx.compose.foundation.text.BasicTextField(
                text, { onText(it.replace("\n", "")) },
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.text),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(palette.accent),
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                decorationBox = { inner ->
                    if (text.isEmpty()) Text(stringResource(R.string.pl_add_subtask), color = palette.secondary,
                        style = MaterialTheme.typography.bodyLarge)
                    inner()
                },
            )
        }
    }
}

/**
 * The task's files: each opens in the app that reads it, or goes with x; Attach picks any file. Files change at
 * once at the hub (not with Save); they need a hub, and a viewer may only open them.
 */
@Composable
internal fun FilesBlock(task: Sync.Task, parts: NoteParts, toggle: (String) -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val role = Sync.spaceOf(task)?.role
    val canChange = role != "viewer"
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        problem = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { TaskFiles.attach(context, task.id, uri) }
            busy = false
            problem = when (result) {
                TaskFiles.Result.Done -> null
                TaskFiles.Result.TooBig -> R.string.pl_file_too_big
                TaskFiles.Result.NotAllowed -> R.string.pl_file_not_allowed
                TaskFiles.Result.NoHub -> R.string.pl_file_no_hub
                TaskFiles.Result.Failed -> R.string.pl_file_failed
                TaskFiles.Result.Uncertain -> R.string.pl_file_unconfirmed
            }
        }
    }
    if (!Hub.configured(context)) {
        if (task.attachments.isEmpty()) return
    }
    // A file goes from the hub at once, for every device: asked first, as it can't be undone.
    var removing by remember { mutableStateOf<Sync.Attachment?>(null) }
    removing?.let { file ->
        ConfirmDialog(stringResource(R.string.pl_remove_file_title, file.name), stringResource(R.string.pl_remove_file_body),
            stringResource(R.string.pl_remove), dismiss = { removing = null }) {
            removing = null
            scope.launch {
                val ok = withContext(Dispatchers.IO) { TaskFiles.remove(context, task.id, file) }
                if (!ok) problem = R.string.pl_file_failed
                else if (parts.pinned(file.id)) toggle(file.id)
            }
        }
    }
    Column {
        TaskSection(Icons.Rounded.AttachFile, stringResource(R.string.pl_files))
        task.attachments.sortedByDescending { parts.pinned(it.id) }.forEach { file ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                scope.launch {
                    val opened = withContext(Dispatchers.IO) { TaskFiles.open(context, file) }
                    if (!opened) problem = R.string.pl_file_failed
                }
            }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AttachFile, null, tint = palette.secondary, modifier = Modifier.padding(horizontal = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(TaskFiles.sizeText(file.size), style = MaterialTheme.typography.labelMedium, color = palette.secondary)
                }
                val pinned = parts.pinned(file.id)
                if (canChange || pinned) IconButton({ toggle(file.id) }, enabled = canChange) {
                    Icon(Icons.Rounded.PushPin, stringResource(if (pinned) R.string.pl_unpin else R.string.pl_pin),
                        tint = if (pinned) palette.accent else palette.secondary)
                }
                if (canChange) IconButton({ removing = file }) {
                    Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.pl_remove_file, file.name), tint = palette.secondary)
                }
            }
        }
        if (canChange && Hub.configured(context)) {
            TextButton({ pick.launch(arrayOf("*/*")) }, enabled = !busy) {
                Icon(Icons.Rounded.AttachFile, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (busy) R.string.pl_file_sending else R.string.pl_attach))
            }
        }
        problem?.let { Text(stringResource(it), color = palette.danger, style = MaterialTheme.typography.labelMedium) }
    }
}

/** The task's thread: shown in a space shared with others. Comments go at once; only one's own can be removed. */
@Composable
fun CommentsBlock(task: Sync.Task) {
    val all by Sync.comments.collectAsStateWithLifecycle()
    val members by Sync.members.collectAsStateWithLifecycle()
    val me by Sync.person.collectAsStateWithLifecycle()
    val status by Sync.status.collectAsStateWithLifecycle()
    val space = Sync.spaceOf(task) ?: return
    if (members.count { it.spaceId == space.id } < 2) return
    val palette = LocalPalette.current
    val words = rememberWords()
    LaunchedEffect(task.id, status) { if (status == Sync.Status.Online) Sync.askComments(task.id) }
    var text by remember { mutableStateOf("") }
    // Removed at the hub at once, for everyone: asked first, as it can't be undone.
    var removing by remember { mutableStateOf<Sync.Comment?>(null) }
    removing?.let { comment ->
        ConfirmDialog(stringResource(R.string.pl_delete_comment_title), stringResource(R.string.pl_delete_comment_body),
            stringResource(R.string.pl_delete), dismiss = { removing = null }) {
            removing = null
            Sync.deleteComment(comment)
        }
    }
    val comments = all[task.id].orEmpty()
    Column {
        TaskSection(Icons.Rounded.Person, stringResource(R.string.pl_comments))
        comments.forEach { comment ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Avatar(comment.byName, comment.by)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("${comment.byName} · ${words.moment(comment.createdMs - Sync.offsetMs)}",
                        style = MaterialTheme.typography.labelMedium, color = palette.secondary)
                    Text(comment.text, style = MaterialTheme.typography.bodyLarge)
                }
                if (comment.by == me?.id) {
                    IconButton({ removing = comment }) {
                        Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.pl_delete_comment), tint = palette.secondary)
                    }
                }
            }
        }
        if (space.role != "viewer") {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.pl_comment_hint)) },
                enabled = status == Sync.Status.Online,
                trailingIcon = {
                    IconButton({ if (text.isNotBlank()) { Sync.putComment(task.id, text); text = "" } }, enabled = text.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.pl_send), tint = palette.accent)
                    }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            if (status != Sync.Status.Online) Text(stringResource(R.string.pl_comment_offline),
                style = MaterialTheme.typography.labelMedium, color = palette.secondary)
        }
    }
}

/** The tags with one more typed (# not needed), unless it is empty, already there or one too many. */
fun withTag(tags: List<String>, typed: String): List<String> {
    val tag = typed.trim().trimStart('#').trim().take(32)
    return if (tag.isEmpty() || tags.any { it.equals(tag, ignoreCase = true) } || tags.size >= 20) tags else tags + tag
}

/** The subtasks with one more typed at the end, unless it is empty or the list is full. */
fun withSubtask(items: List<Sync.Subtask>, typed: String): List<Sync.Subtask> =
    if (typed.isBlank() || items.size >= 100) items
    else items + Sync.Subtask(UUID.randomUUID().toString(), typed.trim(), false, (items.maxOfOrNull { it.position } ?: -1) + 1)

/** Asked before what can't be undone (a file or comment gone at the hub, a list with its tasks). */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, dismiss: () -> Unit, done: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(done) { Text(confirm, color = LocalPalette.current.danger) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.pl_cancel)) } },
    )
}
