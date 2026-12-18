// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.ondaero.android.ui

import androidx.compose.foundation.selection.selectable
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.runtime.key
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.BoardColumn
import com.ondaero.android.BoardColumns
import com.ondaero.android.Onboarding
import com.ondaero.android.Hub
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskFields
import com.ondaero.android.TaskListOps
import com.ondaero.android.TaskPrefs
import com.ondaero.android.TaskViews
import com.ondaero.android.TeamWire
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What every planner screen is given: the task actions, which the host answers with Undo. */
class PlannerActions(
    val open: (Sync.Task) -> Unit,
    val complete: (Sync.Task) -> Unit,
    val delete: (Sync.Task) -> Unit,
    val search: () -> Unit,
    val settings: () -> Unit,
    /** The quick entry pointed at a day (its date shown on it before saving), and focused. */
    val addOn: (LocalDate) -> Unit,
    /** A word over the tabs for a few seconds, with Undo when `back` is given. */
    val offer: (String, (() -> Unit)?) -> Unit,
)

@Composable
private fun PlannerList(state: LazyListState, padding: PaddingValues, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(Ui.gap), content = content)
}

@Composable
private fun TaskCard(tasks: List<Sync.Task>, lists: List<Sync.TaskList>, words: Words, showList: Boolean, act: PlannerActions) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        tasks.forEach { task ->
            // Keyed: a row deleted takes its own state (its swipe, its menu) with it.
            key(task.id) {
                PlannerTaskRow(task, lists, words, showList, act.complete, act.open, act.delete,
                    Modifier.glass(RoundedCornerShape(14.dp)).padding(vertical = 3.dp))
            }
        }
    }
}

// Today

/**
 * Today: the date, what the person chose for today (My day), and the way to add more from the lists. Nothing gets
 * into My day by itself. The next seven days are one tap away.
 */
@Composable
fun TodayScreen(state: LazyListState, padding: PaddingValues, act: PlannerActions,
    next7: () -> Unit) {
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val words = rememberWords()
    val today = LocalDate.now()
    val plans by Sync.personalPlans.collectAsStateWithLifecycle()
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val person by Sync.person.collectAsStateWithLifecycle()
    val paired = Hub.configured(LocalContext.current)
    val plannedTasks = remember(tasks, plans, capabilities, person, lists) { tasks.map { Sync.plannerTask(it, plans) } }
    val mine = TaskViews.myDay(plannedTasks, today, prefs.showDone)
    val all = TaskViews.myDay(plannedTasks, today, true)
    var picking by rememberSaveable { mutableStateOf(false) }
    val typing = WindowInsets.isImeVisible
    PlannerList(state, padding) {
        item(key = "top") {
            PlannerTopBar(stringResource(R.string.pl_my_day), words.longDay(today), search = act.search, settings = act.settings)
        }
        // Paired, and the hub has not said yet whether My day is private there: choices wait for it.
        if (capabilities == null && paired) {
            item(key = "plan_unavailable") {
                Text(stringResource(R.string.pl_plan_waiting), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (all.isNotEmpty()) item(key = "progress") {
            val palette = LocalPalette.current
            val done = all.count { it.done }
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.pl_my_day_count, done, all.size),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("${100 * done / all.size}%", color = palette.accent, style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(12.dp))
                androidx.compose.material3.LinearProgressIndicator(progress = { done.toFloat() / all.size },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = palette.accent, trackColor = palette.rim)
            }
        }
        if (mine.isEmpty()) {
            item(key = "empty") {
                EmptyNote(stringResource(R.string.pl_my_day_empty), stringResource(R.string.pl_my_day_empty_hint))
            }
        } else {
            items(mine, key = { "today:${it.id}" }) { TaskCard(listOf(it), lists, words, true, act) }
        }
        if (!typing) item(key = "more") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(stringResource(R.string.pl_add_from_lists), Icons.Rounded.Add, Modifier.fillMaxWidth(),
                    prominent = mine.isEmpty()) { picking = true }
                GlassButton(stringResource(R.string.pl_next7), Icons.Rounded.DateRange, Modifier.fillMaxWidth(), onClick = next7)
            }
        }
    }
    if (picking) AddFromLists(plannedTasks, lists, words, today) { picking = false }
}

/** Open tasks to take into My day, one by one: the likely ones first. None is added until the person taps it. */
@Composable
private fun AddFromLists(tasks: List<Sync.Task>, lists: List<Sync.TaskList>, words: Words, today: LocalDate, close: () -> Unit) {
    val palette = LocalPalette.current
    val suggested = TaskViews.suggestions(tasks, today)
    val others = tasks.filter { !it.done && it.planDay != today.toString() && it !in suggested }
    ModalBottomSheet(onDismissRequest = close) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Text(stringResource(R.string.pl_add_from_lists), style = MaterialTheme.typography.titleLarge) }
            item { SectionTitle(stringResource(R.string.pl_suggested)) }
            if (suggested.isEmpty()) item {
                Text(stringResource(R.string.pl_suggested_none), color = palette.secondary, modifier = Modifier.padding(6.dp))
            }
            items(suggested, key = { "s" + it.id }) { task -> PickRow(task, lists, words, today) }
            if (others.isNotEmpty()) item { SectionTitle(stringResource(R.string.pl_all_open)) }
            items(others, key = { "o" + it.id }) { task -> PickRow(task, lists, words, today) }
        }
    }
}

@Composable
private fun PickRow(task: Sync.Task, lists: List<Sync.TaskList>, words: Words, today: LocalDate) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val where = listOfNotNull(TaskViews.listOf(task, lists)?.name, words.due(task)).joinToString(" · ")
            if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.labelMedium)
        }
        val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
        val person by Sync.person.collectAsStateWithLifecycle()
        val enabled = remember(task, capabilities, person) { Sync.canSetPlan(task) }
        IconButton({ Sync.setPlan(task, today.toString()) }, enabled = enabled) {
            Icon(Icons.Rounded.Add, stringResource(R.string.pl_add_from_lists), tint = palette.accent)
        }
    }
}

/** The next seven days, each with its tasks and its own "add" that dates the quick entry for that day. */
@Composable
fun Next7Screen(state: LazyListState, padding: PaddingValues, act: PlannerActions, back: () -> Unit) {
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val words = rememberWords()
    val today = LocalDate.now()
    PlannerList(state, padding) {
        item(key = "top") { PlannerTopBar(stringResource(R.string.pl_next7), back = back, search = act.search, settings = act.settings) }
        TaskViews.week(tasks, today).forEach { (day, due) ->
            item(key = "d$day") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(words.day(day, today), Modifier.weight(1f))
                    TextButton({ act.addOn(day) }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.pl_add))
                    }
                }
            }
            if (due.isNotEmpty()) item(key = "t$day") { TaskCard(due, lists, words, true, act) }
        }
    }
}

// Lists

@Composable
private fun TeamControls(
    spaces: List<Sync.Space>, connect: () -> Unit, open: (String?) -> Unit,
    rows: @Composable (String) -> Unit,
) {
    val members by Sync.members.collectAsStateWithLifecycle()
    val configured = Hub.configured(LocalContext.current)
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    var newList by rememberSaveable { mutableStateOf<String?>(null) }
    var viewer by rememberSaveable { mutableStateOf(false) }
    var contact by remember { mutableStateOf<String?>(null) }
    val status by Sync.status.collectAsStateWithLifecycle()
    val me by Sync.person.collectAsStateWithLifecycle()
    val reply by Sync.teamReply.collectAsStateWithLifecycle()
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Int?>(null) }
    var invites by remember { mutableStateOf<List<org.json.JSONObject>>(emptyList()) }
    var create by rememberSaveable { mutableStateOf(false) }
    var inviteTo by rememberSaveable { mutableStateOf<String?>(null) }
    var emailTo by rememberSaveable { mutableStateOf<String?>(null) }
    // The one-time code from an invite email: never kept in saved state.
    var claiming by remember { mutableStateOf(false) }
    // Only a hub that says it has workspaces: an older one drops t:"team" without a word.
    val online = status == Sync.Status.Online && capabilities?.team == true
    val email = online && capabilities?.inviteEmail == true
    LaunchedEffect(online, me?.id) {
        invites = emptyList()
        if (online) Sync.teamRequest("invites_list") else {
            adding = null
            emailTo = null
            inviteTo = null
            claiming = false
            newList = null
            create = false
            pending = null
        }
    }
    LaunchedEffect(reply) {
        val response = reply ?: return@LaunchedEffect
        val ok = response.optBoolean("ok")
        val operation = response.optString("op")
        if (operation == "invites_list" && ok && online) {
            response.optJSONArray("result")?.let { list ->
                invites = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            }
        }
        if (response.optString("request_id") == pending) {
            pending = null
            failed = !ok
            notice = when {
                ok && operation == "invite_create" -> R.string.ws_sent
                ok && operation == "invite_accept" -> R.string.pl_team_code_joined
                ok && operation == "invite_email" -> R.string.pl_team_email_queued
                ok && operation == "invite_email_claim" -> R.string.pl_team_code_joined
                !ok && response.optString("error") == "mail_rate_limit" -> R.string.pl_team_email_limit
                !ok && response.optString("error").startsWith("mail_") -> R.string.pl_team_email_failed
                else -> null
            }
            if (notice != null) failed = false
            if (ok && (operation == "invite_accept" || operation == "invite_email_claim")) Sync.teamRequest("invites_list")
        }
    }
    LaunchedEffect(pending) {
        if (pending != null) {
            kotlinx.coroutines.delay(8_000)
            pending = null
            failed = true
        }
    }
    fun request(operation: String, fields: Map<String, String>) {
        if (!online || pending != null) return
        failed = false
        notice = null
        pending = Sync.teamRequest(operation, fields)
    }
    if (create && online) NameDialog(stringResource(R.string.pl_team_create), "", stringResource(R.string.pl_create), { create = false },
        label = stringResource(R.string.ws_name)) {
        create = false
        request("space_create", mapOf("name" to it))
    }
    newList?.let { id ->
        if (online && spaces.any { it.id == id && it.role in setOf("editor", "owner") }) {
            NameDialog(stringResource(R.string.pl_new_list), "", stringResource(R.string.pl_create), { newList = null }) {
                newList = null
                open(Sync.putList(it, spaceId = id).id)
            }
        }
    }
    val owners = spaces.filter { it.role == "owner" && online }
    inviteTo?.takeIf { id -> owners.any { it.id == id } }?.let { space ->
        // A person invite (by name, and e-mail if any) into this workspace: no raw person ids to type.
        InvitePersonDialog(owners, preset = space, initialViewer = viewer) { inviteTo = null }
    }
    emailTo?.takeIf { id -> email && owners.any { it.id == id } }?.let { space ->
        val destination = owners.first { it.id == space }.name
        val access = stringResource(if (viewer) R.string.ws_viewer else R.string.ws_editor)
        NameDialog(stringResource(R.string.pl_team_email_title), "", stringResource(R.string.pl_send), { emailTo = null },
            label = stringResource(R.string.pl_team_email_address), keyboard = KeyboardType.Email,
            detail = "$destination · $access") {
            emailTo = null
            request("invite_email", mapOf("space_id" to space, "email" to it.trim(), "role" to if (viewer) "viewer" else "editor"))
        }
    }
    if (claiming && email) {
        NameDialog(stringResource(R.string.pl_team_code_title), "", stringResource(R.string.pl_team_code_join), { claiming = false },
            label = stringResource(R.string.pl_team_code_label), secret = true) {
            claiming = false
            request("invite_email_claim", mapOf("code" to it.trim()))
        }
    }
    owners.find { it.id == adding }?.let { space ->
        val contacts = TeamWire.contacts(members, me?.id, space.id)
        val selected = contacts.find { it.personId == contact }
        ModalBottomSheet(onDismissRequest = { adding = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).padding(horizontal = 20.dp),
                contentPadding = PaddingValues(bottom = 16.dp)) {
                item {
                    Text(stringResource(R.string.ws_add), style = MaterialTheme.typography.titleLarge)
                    Text(space.name, color = LocalPalette.current.secondary)
                    if (email || contacts.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        TaskSegments(listOf(R.string.ws_editor, R.string.ws_viewer), if (viewer) 1 else 0) {
                            viewer = it == 1
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (email) TextButton({
                        adding = null
                        emailTo = space.id
                    }) { Text(stringResource(R.string.pl_team_email_title)) }
                    if (capabilities?.personInvites == true) TextButton({
                        adding = null
                        inviteTo = space.id
                    }) { Text(stringResource(R.string.ws_link)) }
                    if (contacts.isNotEmpty()) SectionTitle(stringResource(R.string.ws_contacts))
                    else if (!email && capabilities?.personInvites != true) Text(stringResource(R.string.ws_no_contacts))
                }
                items(contacts, key = { it.personId }) { person ->
                    GlassRow(person.name, spaces.find { it.id == person.spaceId }?.name,
                        onClick = { contact = person.personId.takeUnless { it == contact } }) {
                        if (selected == person) Icon(Icons.Rounded.Check, null, tint = LocalPalette.current.accent)
                    }
                }
            }
            if (selected != null) {
                Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                    Text(selected.name, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp))
                    GlassButton(stringResource(R.string.ws_send), Icons.Rounded.PersonAdd,
                        Modifier.fillMaxWidth(), prominent = true) {
                        request("invite_create", mapOf("space_id" to space.id, "person_id" to selected.personId,
                            "role" to if (viewer) "viewer" else "editor"))
                        adding = null
                    }
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Ui.gap)) {
        SectionTitle(stringResource(R.string.ws_title))
        GlassCard(rows = true) {
            if (online) {
                GlassRow(stringResource(R.string.pl_team_create),
                    subtitle = if (spaces.isEmpty()) stringResource(R.string.ws_empty) else null,
                    leading = { IconTile(Icons.Rounded.Add, LocalPalette.current.accent) },
                    onClick = if (pending == null) ({ create = true }) else null)
                if (email) TextButton({ claiming = true }, enabled = pending == null) {
                    Text(stringResource(R.string.pl_team_code_title))
                }
                invites.forEach { invitation ->
                    TextButton({ request("invite_accept", mapOf("invite_id" to invitation.optString("id"))) }, enabled = pending == null) {
                        Text(stringResource(R.string.pl_team_accept, invitation.optString("space_name")))
                    }
                }
                if (pending != null) Text(stringResource(R.string.ob_checking), Modifier.padding(12.dp))
                if (failed) Text(stringResource(R.string.pl_team_failed), Modifier.padding(12.dp), color = LocalPalette.current.danger)
                notice?.let { Text(stringResource(it), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
            } else if (!configured && me == null) {
                GlassRow(stringResource(R.string.own_hub_connect), stringResource(R.string.ws_connect),
                    leading = { IconTile(Icons.Rounded.Group, LocalPalette.current.accent) }, onClick = connect)
            } else {
                Text(stringResource(if (status == Sync.Status.Online) R.string.ws_old else R.string.ws_offline), Modifier.padding(12.dp))
            }
        }
        spaces.forEach { space ->
            key(space.id) {
                var expanded by rememberSaveable { mutableStateOf(false) }
                val people = members.filter { it.spaceId == space.id }
                GlassCard(rows = true) {
                    GlassRow(space.name, stringResource(R.string.ws_people, people.size),
                        leading = { IconTile(Icons.Rounded.Group, LocalPalette.current.accent) },
                        onClick = { expanded = !expanded }) {
                        Icon(if (expanded) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            stringResource(R.string.ws_people, people.size))
                    }
                    if (expanded) people.forEach { m ->
                        GlassRow(m.name, stringResource(when (m.role) {
                            "owner" -> R.string.ws_owner
                            "editor" -> R.string.invite_role_editor
                            else -> R.string.invite_role_viewer
                        }), leading = { Spacer(Modifier.width(36.dp)) })
                    }
                    rows(space.id)
                    if (online) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (space.role == "owner") TextButton({
                            adding = space.id
                            viewer = false
                            contact = null
                        }, enabled = pending == null) {
                            Icon(Icons.Rounded.PersonAdd, null, Modifier.size(18.dp))
                            Text(stringResource(R.string.ws_add), Modifier.padding(start = 6.dp))
                        }
                        if (space.role == "owner" || space.role == "editor") TextButton({ newList = space.id }) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                            Text(stringResource(R.string.pl_new_list), Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        }
    }
}

/** The lists, each with how many are open; a list opens in place, its tools over its tasks. */
@Composable
fun ListsScreen(
    state: LazyListState,
    padding: PaddingValues,
    act: PlannerActions,
    opened: String?,
    device: String?,
    selectDevice: (String?) -> Unit,
    connect: () -> Unit,
    open: (String?) -> Unit,
) {
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val palette = LocalPalette.current
    if (opened == "all-tasks") {
        androidx.activity.compose.BackHandler { open(null) }
        val words = rememberWords()
        val today = LocalDate.now()
        val groups = remember(tasks, device, today) { taskGroups(tasks, device, today) }
        val allState = androidx.compose.foundation.lazy.rememberLazyListState()
        var showDone by rememberSaveable { mutableStateOf(TaskPrefs.prefs.value.showDone) }
        PlannerList(allState, padding) {
            item(key = "top") {
                Column {
                    PlannerTopBar(stringResource(R.string.pl_all_tasks), back = { open(null) }, search = act.search, settings = act.settings)
                    TaskSegments(listOf(R.string.pl_filter_all, R.string.device_pc, R.string.device_phone),
                        listOf(null, PC_TAG, PHONE_TAG).indexOf(device)) {
                        selectDevice(listOf(null, PC_TAG, PHONE_TAG)[it])
                    }
                }
            }
            if (groups.isEmpty()) item(key = "empty-all") {
                EmptyNote(stringResource(if (device == null) R.string.pl_list_empty else R.string.pl_nothing_found),
                    stringResource(R.string.pl_list_empty_hint))
            }
            groups.forEach { (group, rows) ->
                item(key = "group:$group") {
                    if (group == TaskGroup.Done) TextButton({ showDone = !showDone }) {
                        Text(stringResource(if (showDone) R.string.pl_hide_done else R.string.pl_show_done) + " · " + rows.size)
                    } else Text(stringResource(group.label) + "  ·  " + rows.size, style = MaterialTheme.typography.labelLarge,
                        color = if (group == TaskGroup.Late) palette.danger else palette.secondary)
                }
                if (group != TaskGroup.Done || showDone) items(rows, key = { "all:${it.id}" }) { TaskCard(listOf(it), lists, words, true, act) }
            }
        }
        return
    }
    if (opened != null) {
        val all = withDefault(lists, stringResource(R.string.pl_default_list))
        ListPage(all.firstOrNull { it.id == opened }, all, padding, act) { open(null) }
        return
    }
    // With no hub (or none yet), tasks with no list are in a list of this phone's own, shown first.
    val shown = withDefault(lists, stringResource(R.string.pl_default_list))
    var naming by rememberSaveable { mutableStateOf(false) }
    if (naming) NameDialog(stringResource(R.string.pl_new_list), "", stringResource(R.string.pl_create), { naming = false }) { name ->
        naming = false
        open(Sync.putList(name).id)
    }
    val shared = TeamWire.sharedSpaces(spaces, shown)
    val sharedIds = shared.map { it.id }.toSet()
    val rows: @Composable (List<Sync.TaskList>) -> Unit = { group ->
        group.forEach { list ->
            key(list.id) {
                val count = TaskViews.inList(tasks, list, shown).count { !it.done }
                var menu by remember { mutableStateOf(false) }
                Box {
                    // A tap opens the list; a long press, its menu (rename, clear completed, delete).
                    GlassRow(list.name, leading = { IconTile(Icons.AutoMirrored.Rounded.List, palette.accent) },
                        onClick = { open(list.id) }, onLongClick = { menu = true }) {
                        Text("$count", style = MaterialTheme.typography.labelLarge, color = palette.secondary)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
                    }
                    ListMenu(list, shown, act, menu, { menu = false })
                }
            }
        }
    }
    PlannerList(state, padding) {
        item(key = "top") { PlannerTopBar(stringResource(R.string.pl_lists_title), search = act.search, settings = act.settings) }
        item(key = "all-tasks-entry") {
            GlassButton(stringResource(R.string.pl_all_tasks), Icons.AutoMirrored.Rounded.List, Modifier.fillMaxWidth()) { open("all-tasks") }
        }
        item(key = "personal") {
            GlassCard(rows = true) { rows(shown.filterNot { it.spaceId in sharedIds }) }
        }
        item(key = "new") {
            GlassButton(stringResource(R.string.pl_new_list), Icons.Rounded.Add, Modifier.fillMaxWidth()) { naming = true }
        }
        item(key = "team") {
            TeamControls(shared, connect, open) { id -> rows(shown.filter { it.spaceId == id }) }
        }
    }
}

/** One list: search, sort, filter (reset in one tap) and completed shown or hidden, right over its tasks. */
@Composable
private fun ListPage(list: Sync.TaskList?, all: List<Sync.TaskList>, padding: PaddingValues, act: PlannerActions, back: () -> Unit) {
    val context = LocalContext.current
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val words = rememberWords()
    val palette = LocalPalette.current
    val key = list?.id ?: ""
    var sort by rememberSaveable(key) { mutableStateOf(TaskViews.Sort.Due) }
    var filter by rememberSaveable(key) { mutableStateOf(TaskViews.Filter.All) }
    var showDone by rememberSaveable(key) { mutableStateOf(prefs.showDone) }
    var query by rememberSaveable(key) { mutableStateOf("") }
    var finding by rememberSaveable(key) { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.activity.compose.BackHandler(onBack = back)
    val inside = TaskViews.inList(tasks, list, all)
    val shown = TaskViews.arrange(inside, LocalDate.now(), sort, filter, showDone, query)
    val name = list?.name ?: stringResource(R.string.pl_default_list)
    var menu by remember { mutableStateOf(false) }
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val board = BoardColumns.shown(list, capabilities)
    var asBoard by rememberSaveable(key) { mutableStateOf(true) }
    PlannerList(state, padding) {
        item(key = "top") {
            PlannerTopBar(name, back = back, search = act.search, settings = act.settings, menu = if (list == null) null else ({
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.pl_list_actions)) }
                    ListMenu(list, all, act, menu, { menu = false }, gone = back)
                }
            }))
        }
        if (board) item(key = "display") {
            TaskSegments(listOf(R.string.pl_list_found, R.string.task_board), if (asBoard) 1 else 0) { asBoard = it == 1 }
        }
        item(key = "tools") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ finding = !finding; if (!finding) query = "" }) {
                        Icon(Icons.Rounded.Search, stringResource(R.string.pl_search), tint = if (finding) palette.accent else palette.text)
                    }
                    Box {
                        IconButton({ sorting = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.pl_sort)) }
                        DropdownMenu(sorting, { sorting = false }) {
                            listOf(TaskViews.Sort.Due to R.string.pl_sort_due, TaskViews.Sort.Added to R.string.pl_sort_added,
                                TaskViews.Sort.Title to R.string.pl_sort_title).forEach { (s, label) ->
                                DropdownMenuItem({ Text(stringResource(label)) }, onClick = { sort = s; sorting = false },
                                    trailingIcon = if (s == sort) ({ Icon(Icons.Rounded.Check, null) }) else null)
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton({ showDone = !showDone }) {
                        Text(stringResource(if (showDone) R.string.pl_hide_done else R.string.pl_show_done))
                    }
                }
                if (finding) {
                    val focus = remember { FocusRequester() }
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                        placeholder = { Text(stringResource(R.string.pl_search)) })
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    listOf(TaskViews.Filter.All to R.string.pl_filter_all, TaskViews.Filter.Dated to R.string.pl_filter_dated,
                        TaskViews.Filter.Undated to R.string.pl_filter_undated, TaskViews.Filter.Late to R.string.pl_filter_late,
                    ).forEach { (f, label) -> FilterChip(filter == f, { filter = f }, { Text(stringResource(label)) }) }
                    if (filter != TaskViews.Filter.All || query.isNotEmpty() || sort != TaskViews.Sort.Due) {
                        TextButton({ filter = TaskViews.Filter.All; query = ""; sort = TaskViews.Sort.Due }) {
                            Text(stringResource(R.string.pl_reset_filter))
                        }
                    }
                }
            }
        }
        when {
            // A board: the tasks under their columns, each column with its own menu (owners and editors).
            board && asBoard && list != null -> {
                val groups = BoardColumns.group(shown, list.columns)
                groups.forEachIndexed { index, (column, inColumn) ->
                    item(key = "column:${column.id}") {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                            .background(palette.rim.copy(alpha = 0.45f)).padding(horizontal = 10.dp).padding(bottom = 10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val dot = when (index % 3) { 0 -> palette.accent; 1 -> Color(0xFFE7A23F); else -> palette.good }
                                Box(Modifier.padding(start = 4.dp).size(9.dp).background(dot, CircleShape))
                                ColumnHeader(list, column, inside)
                            }
                            if (inColumn.isEmpty()) {
                                Text(stringResource(R.string.pl_column_empty), style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondary, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
                            } else TaskCard(inColumn, lists, words, false, act)
                        }
                    }
                }
            }
            inside.isEmpty() -> item(key = "empty") {
                EmptyNote(stringResource(R.string.pl_list_empty), stringResource(R.string.pl_list_empty_hint))
            }
            shown.isEmpty() -> item(key = "none") {
                EmptyNote(stringResource(R.string.pl_nothing_found), context.getString(R.string.pl_reset_filter))
            }
            else -> items(shown, key = { "task:${it.id}" }) { TaskCard(listOf(it), lists, words, false, act) }
        }
    }
}

// Search

/** Tasks and lists by their words; each task says which list it is in. */
@Composable
fun SearchScreen(padding: PaddingValues, act: PlannerActions, openList: (String) -> Unit, back: () -> Unit) {
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val words = rememberWords()
    val palette = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    androidx.activity.compose.BackHandler(onBack = back)
    val found = TaskViews.search(tasks, lists, query)
    PlannerList(androidx.compose.foundation.lazy.rememberLazyListState(), padding) {
        item(key = "field") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.pl_back)) }
                OutlinedTextField(query, { query = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    placeholder = { Text(stringResource(R.string.pl_search_hint)) })
            }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        }
        if (query.isNotBlank() && found.isEmpty()) item(key = "none") {
            EmptyNote(stringResource(R.string.pl_nothing_found), "")
        }
        items(found, key = { (it.task?.id ?: "") + "/" + (it.list?.id ?: "") }) { hit ->
            GlassCard(rows = true) {
                if (hit.task != null) {
                    PlannerTaskRow(hit.task, lists, words, true, act.complete, act.open, act.delete)
                } else if (hit.list != null) {
                    GlassRow(hit.list.name, stringResource(R.string.pl_list_found),
                        leading = { IconTile(Icons.AutoMirrored.Rounded.List, palette.accent) }, onClick = { openList(hit.list.id) })
                }
            }
        }
    }
}

// Calendar

/** An event of the phone's own calendars, shown beside the tasks once the person allows it. */
data class PhoneEvent(val title: String, val begin: Long, val allDay: Boolean, val day: LocalDate)

private fun phoneEvents(context: Context, from: LocalDate, days: Long): List<PhoneEvent> {
    val zone = ZoneId.systemDefault()
    val start = from.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = from.plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
        android.content.ContentUris.appendId(it, start)
        android.content.ContentUris.appendId(it, end)
    }.build()
    val events = mutableListOf<PhoneEvent>()
    context.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
        CalendarContract.Instances.ALL_DAY), "${CalendarContract.Instances.VISIBLE} = 1", null,
        "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
        while (c.moveToNext()) {
            val allDay = c.getInt(2) == 1
            val begin = c.getLong(1)
            // An all-day event's day is in UTC.
            val day = Instant.ofEpochMilli(begin).atZone(if (allDay) ZoneId.of("UTC") else zone).toLocalDate()
            events += PhoneEvent(c.getString(0) ?: "—", begin, allDay, day)
        }
    }
    return events
}

/**
 * The tasks by their due date: Today, the mode and the calendars shown, all right above the schedule. The phone's
 * calendars come only when the person turns them on here; without them, the tasks' calendar works as ever.
 */
@Composable
fun CalendarScreen(state: LazyListState, padding: PaddingValues, act: PlannerActions, day: LocalDate, moveTo: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val words = rememberWords()
    val palette = LocalPalette.current
    val mode = prefs.calendarMode
    var phoneOn by rememberSaveable { mutableStateOf(false) }
    var allowed by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        allowed = yes
        phoneOn = yes
    }
    val (from, count) = when (mode) {
        TaskPrefs.CalendarMode.Schedule -> day to 14L
        TaskPrefs.CalendarMode.Day -> day to 1L
        TaskPrefs.CalendarMode.ThreeDays -> day to 3L
        TaskPrefs.CalendarMode.Week -> TaskViews.weekStart(day, TaskPrefs.weekStart()) to 7L
    }
    var events by remember { mutableStateOf<List<PhoneEvent>>(emptyList()) }
    LaunchedEffect(phoneOn, allowed, from, count) {
        events = if (phoneOn && allowed) withContext(Dispatchers.IO) {
            runCatching { phoneEvents(context, from, count) }.getOrDefault(emptyList())
        } else emptyList()
    }
    val today = LocalDate.now()
    val step = if (mode == TaskPrefs.CalendarMode.Schedule) 7L else count
    val days = (0 until count).map { from.plusDays(it) }
    val direction = LocalLayoutDirection.current
    val start = padding.calculateStartPadding(direction)
    val end = padding.calculateEndPadding(direction)
    val bodyPadding = PaddingValues(start = start, end = end, top = 6.dp, bottom = padding.calculateBottomPadding())
    val modes = listOf(stringResource(R.string.pl_cal_schedule), stringResource(R.string.pl_cal_day),
        stringResource(R.string.pl_cal_3days), stringResource(R.string.pl_cal_week))
    LaunchedEffect(day, mode) { state.scrollToItem(0) }
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        Column(Modifier.fillMaxWidth().padding(start = start, end = end)) {
            PlannerTopBar(stringResource(R.string.pl_tab_calendar), words.longDay(day), search = act.search, settings = act.settings)
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassButton(stringResource(R.string.pl_cal_today), modifier = Modifier.heightIn(min = 48.dp),
                    prominent = day != today) {
                    if (day == today) state.requestScrollToItem(0) else moveTo(today)
                }
                Spacer(Modifier.weight(1f))
                IconButton({ moveTo(day.minusDays(step)) }) { Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.pl_previous)) }
                IconButton({ moveTo(day.plusDays(step)) }) { Icon(Icons.Rounded.ChevronRight, stringResource(R.string.pl_next)) }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            PlannerList(state, bodyPadding) {
                item(key = "controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            modes.forEachIndexed { i, label ->
                                FilterChip(selected = i == mode.ordinal, onClick = {
                                    TaskPrefs.change(context) { it.copy(calendarMode = TaskPrefs.CalendarMode.entries[i]) }
                                }, label = { Text(label) }, modifier = Modifier.heightIn(min = 48.dp))
                            }
                        }
                        if (mode == TaskPrefs.CalendarMode.Week || mode == TaskPrefs.CalendarMode.ThreeDays) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                days.forEach { date ->
                                    val label = words.longDay(date)
                                    FilterChip(selected = date == day, onClick = { moveTo(date) },
                                        label = { Text(date.dayOfMonth.toString()) },
                                        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label })
                                }
                            }
                        }
                        Text(stringResource(R.string.pl_cal_source), style = MaterialTheme.typography.labelMedium)
                        FilterChip(phoneOn && allowed, {
                            if (!allowed) ask.launch(Manifest.permission.READ_CALENDAR) else phoneOn = !phoneOn
                        }, { Text(stringResource(R.string.pl_phone_calendars)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(16.dp)) })
                    }
                }

                days.forEach { d ->
                    val due = TaskViews.on(tasks, d, prefs.showDone)
                    val dayEvents = events.filter { it.day == d }
                    if (mode == TaskPrefs.CalendarMode.Schedule && !TaskViews.showScheduleDay(d, day, today, due.isNotEmpty() || dayEvents.isNotEmpty())) return@forEach
                    item(key = "h$d") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (d == day) {
                                Text(words.day(d), style = MaterialTheme.typography.titleMedium, color = palette.accent, modifier = Modifier.weight(1f))
                            } else {
                                SectionTitle(words.day(d), Modifier.weight(1f))
                            }
                            TextButton({ act.addOn(d) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(Icons.Rounded.Add, stringResource(R.string.pl_add), Modifier.size(18.dp))
                            }
                        }
                    }
                    item(key = "c$d") {
                        GlassCard(rows = true) {
                            if (due.isEmpty() && dayEvents.isEmpty()) {
                                Text(stringResource(R.string.pl_cal_nothing), color = palette.secondary, modifier = Modifier.padding(10.dp))
                            }
                            // All day: a filled band; at a time: the time first, as in a schedule.
                            due.filter { it.dueTime == null }.forEach { task -> AllDayChip(task, act) }
                            dayEvents.filter { it.allDay }.forEach { EventLine(null, it.title, palette.secondary) }
                            val timed = due.filter { it.dueTime != null }.map { it.dueTime!! to it }
                            val timedEvents = dayEvents.filter { !it.allDay }.map {
                                words.time(Instant.ofEpochMilli(it.begin).atZone(ZoneId.systemDefault()).toLocalTime()) to it
                            }
                            timed.sortedBy { it.first }.forEach { (time, task) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(TaskFields.timeOf(time)?.let(words::time) ?: time, style = MaterialTheme.typography.labelLarge,
                                        color = palette.accent, modifier = Modifier.width(64.dp).padding(start = 8.dp))
                                    Box(Modifier.weight(1f)) { PlannerTaskRow(task, lists, words, true, act.complete, act.open, act.delete) }
                                }
                            }
                            timedEvents.forEach { (time, event) -> EventLine(time, event.title, palette.secondary) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AllDayChip(task: Sync.Task, act: PlannerActions) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(4.dp).clip(RoundedCornerShape(12.dp)).background(palette.accent.copy(alpha = 0.22f))
        .clickable { act.open(task) }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.pl_cal_all_day), style = MaterialTheme.typography.labelMedium.copy(color = palette.accent),
            modifier = Modifier.width(72.dp))
        Text(task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (task.done) palette.secondary else palette.text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun EventLine(time: String?, title: String, color: Color) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(time ?: stringResource(R.string.pl_cal_all_day), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(64.dp))
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A list's name asked for: a new list, or a new name. Nothing happens with an empty name. */
@Composable
private fun NameDialog(
    title: String, start: String, confirm: String, cancel: () -> Unit,
    label: String? = null, keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false,
    detail: String? = null,
    done: (String) -> Unit,
) {
    // A secret (a one-time code) stays in memory only, never in the saved instance state.
    var text by if (secret) remember { mutableStateOf(start) } else rememberSaveable { mutableStateOf(start) }
    val focus = remember { FocusRequester() }
    val invalid = keyboard == KeyboardType.Email && !Onboarding.optionalEmailOk(text)
    val ready = text.isNotBlank() && !invalid
    androidx.compose.material3.AlertDialog(
        onDismissRequest = cancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium,
                    color = LocalPalette.current.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    label = { Text(label ?: stringResource(R.string.pl_list_name)) }, isError = invalid,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboard))
                if (invalid) Text(stringResource(R.string.ob_email_invalid), color = LocalPalette.current.danger)
            }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        },
        confirmButton = { TextButton({ if (ready) done(text) }, enabled = ready) { Text(confirm) } },
        dismissButton = { TextButton(cancel) { Text(stringResource(R.string.pl_cancel)) } },
    )
}

/** The lists, with a default one of this phone's own when the hub has given none: where tasks with no list are. */
fun withDefault(lists: List<Sync.TaskList>, name: String): List<Sync.TaskList> =
    if (lists.any { it.default }) lists else listOf(Sync.TaskList("", name, -1, true, 0)) + lists

/**
 * A list's menu, the same from its row (long press) and its page (⋮): rename, clear completed (with Undo), and
 * delete, which asks first and says how many tasks go with it. Delete is offered only where it can be done: not
 * for the default list or a viewer, and at a hub only when it says it deletes lists.
 */
@Composable
private fun ListMenu(
    list: Sync.TaskList,
    all: List<Sync.TaskList>,
    act: PlannerActions,
    expanded: Boolean,
    dismiss: () -> Unit,
    gone: () -> Unit = {},
) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val person by Sync.person.collectAsStateWithLifecycle()
    val standalone = !Hub.configured(context) && person == null
    var renaming by rememberSaveable(list.id) { mutableStateOf(false) }
    var deleting by rememberSaveable(list.id) { mutableStateOf(false) }
    val canRename = TaskListOps.canRename(list, spaces)
    val canDelete = TaskListOps.canDelete(list, spaces, standalone, capabilities)
    val done = TaskListOps.completed(tasks, list, all)
    val canClear = done.isNotEmpty() && !TaskListOps.viewOnly(list, spaces)
    var addingColumn by rememberSaveable(list.id) { mutableStateOf(false) }
    val canAddColumn = BoardColumns.canAdd(list, capabilities) && TeamWire.writableList(list, spaces, standalone)
    DropdownMenu(expanded, dismiss) {
        if (canAddColumn) DropdownMenuItem({ Text(stringResource(R.string.pl_add_column)) }, onClick = {
            dismiss()
            addingColumn = true
        }, leadingIcon = { Icon(Icons.Rounded.ViewColumn, null) })
        if (canRename) DropdownMenuItem({ Text(stringResource(R.string.pl_rename_list)) }, onClick = {
            dismiss()
            renaming = true
        }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
        DropdownMenuItem({ Text(stringResource(R.string.pl_clear_completed)) }, enabled = canClear, onClick = {
            dismiss()
            val cleared = Sync.clearCompleted(list)
            if (cleared.isNotEmpty()) {
                act.offer(context.resources.getQuantityString(R.plurals.pl_cleared_snack, cleared.size, cleared.size)) {
                    cleared.forEach { (task, stamp) -> Sync.restoreTask(task, stamp) }
                }
            }
        }, leadingIcon = { Icon(Icons.Rounded.DoneAll, null) })
        if (canDelete) DropdownMenuItem({ Text(stringResource(R.string.pl_delete_list), color = palette.danger) }, onClick = {
            dismiss()
            deleting = true
        }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = palette.danger) })
    }
    if (addingColumn) NameDialog(stringResource(R.string.pl_add_column), "", stringResource(R.string.pl_create),
        { addingColumn = false }, label = stringResource(R.string.pl_column_name)) { new ->
        addingColumn = false
        Sync.addColumn(list, new)
    }
    if (renaming) NameDialog(stringResource(R.string.pl_rename_list), list.name, stringResource(R.string.pl_save), { renaming = false }) { new ->
        renaming = false
        Sync.putList(new, list)
    }
    if (deleting) {
        val count = TaskListOps.tasksOf(tasks, list.id).size
        ConfirmDialog(
            stringResource(R.string.pl_delete_list_title, list.name),
            if (count == 0) stringResource(R.string.pl_delete_list_empty)
            else context.resources.getQuantityString(R.plurals.pl_delete_list_tasks, count, count),
            stringResource(R.string.pl_delete_list_confirm),
            dismiss = { deleting = false },
        ) {
            deleting = false
            Sync.deleteList(list)
            act.offer(context.getString(R.string.pl_list_deleted, list.name), null)
            gone()
        }
    }
}

/**
 * A column's header on a list's board: its name and how many open tasks it holds, and for owners and editors its
 * menu (⋯, or a long press): rename, and delete while another column is left, which asks first when tasks would
 * move and says where they go.
 */
@Composable
private fun ColumnHeader(list: Sync.TaskList, column: BoardColumn, listTasks: List<Sync.Task>) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val person by Sync.person.collectAsStateWithLifecycle()
    val standalone = !Hub.configured(context) && person == null
    val writable = TeamWire.writableList(list, spaces, standalone)
    var menu by remember(column.id) { mutableStateOf(false) }
    var renaming by rememberSaveable(column.id) { mutableStateOf(false) }
    var deleting by rememberSaveable(column.id) { mutableStateOf(false) }
    val inColumn = BoardColumns.tasksIn(listTasks, list.columns, column.id)
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .then(if (writable) Modifier.combinedClickableLong { menu = true } else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle(column.name, Modifier.weight(1f).padding(bottom = 4.dp))
            Text("${inColumn.count { !it.done }}", style = MaterialTheme.typography.labelLarge, color = palette.secondary)
            if (writable) {
                IconButton({ menu = true }) {
                    Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.pl_column_actions, column.name))
                }
            } else Spacer(Modifier.width(12.dp))
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.pl_rename_column)) }, onClick = {
                menu = false
                renaming = true
            }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
            if (BoardColumns.canDelete(list.columns)) {
                DropdownMenuItem({ Text(stringResource(R.string.pl_delete_column), color = palette.danger) }, onClick = {
                    menu = false
                    if (inColumn.isEmpty()) Sync.deleteColumn(list, column.id) else deleting = true
                }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = palette.danger) })
            }
        }
    }
    if (renaming) NameDialog(stringResource(R.string.pl_rename_column), column.name, stringResource(R.string.pl_save),
        { renaming = false }, label = stringResource(R.string.pl_column_name)) { new ->
        renaming = false
        Sync.renameColumn(list, column.id, new)
    }
    if (deleting) {
        val target = BoardColumns.firstOther(list.columns, column.id)?.name.orEmpty()
        ConfirmDialog(
            stringResource(R.string.pl_delete_column_title, column.name),
            context.resources.getQuantityString(R.plurals.pl_delete_column_tasks, inColumn.size, inColumn.size, target),
            stringResource(R.string.pl_delete_column),
            dismiss = { deleting = false },
        ) {
            deleting = false
            Sync.deleteColumn(list, column.id)
        }
    }
}

/** A long press alone (a tap does nothing): for a header whose menu also has its own button. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableLong(onLong: () -> Unit): Modifier =
    this.then(Modifier.combinedClickable(onClick = {}, onLongClick = onLong))

@Composable
private fun TaskSegments(labels: List<Int>, selected: Int, choose: (Int) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(3.dp)) {
        labels.forEachIndexed { index, label ->
            val on = selected == index
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(13.dp))
                .background(if (on) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                .selectable(on, role = androidx.compose.ui.semantics.Role.Tab, onClick = { choose(index) }),
                contentAlignment = Alignment.Center) {
                Text(stringResource(label), color = if (on) palette.accent else palette.secondary,
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
