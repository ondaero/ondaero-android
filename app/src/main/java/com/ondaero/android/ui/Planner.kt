// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.ondaero.android.ui

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.border
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import kotlinx.coroutines.launch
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
import androidx.compose.material.icons.rounded.AccountCircle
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val workspace: String?,
    val chooseWorkspace: (String?) -> Unit,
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
                PlannerTaskRow(task, lists, words, showList, act.complete, act.open, act.delete, act.offer,
                    Modifier.fillMaxWidth())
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
    paired: Boolean, signIn: () -> Unit, next7: () -> Unit) {
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val words = rememberWords()
    val today = LocalDate.now()
    val plans by Sync.personalPlans.collectAsStateWithLifecycle()
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val person by Sync.person.collectAsStateWithLifecycle()
    val plannedTasks = remember(tasks, plans, capabilities, person, lists) { tasks.map { Sync.plannerTask(it, plans) } }
    val mine = TaskViews.myDay(plannedTasks, today, prefs.showDone)
    val all = TaskViews.myDay(plannedTasks, today, true)
    val typing = WindowInsets.isImeVisible
    PlannerList(state, padding) {
        item(key = "top") {
            PlannerTopBar(stringResource(R.string.pl_my_day), words.longDay(today), search = act.search, settings = act.settings)
        }
        if (!paired && !typing) item(key = "sign-in") {
            val palette = LocalPalette.current
            GlassCard(rows = true) {
                GlassRow(stringResource(R.string.link_sign_in), stringResource(R.string.link_sign_in_hint),
                    leading = { IconTile(Icons.Rounded.AccountCircle, palette.accent) }, onClick = signIn) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
                }
            }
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(next7) {
                    Icon(Icons.Rounded.DateRange, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.pl_next7), Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

/** Keep the selection across searches. Only the final button changes the plan. */
@Composable
internal fun AddFromLists(tasks: List<Sync.Task>, lists: List<Sync.TaskList>, words: Words, today: LocalDate, close: () -> Unit) {
    val palette = LocalPalette.current
    var query by rememberSaveable { mutableStateOf("") }
    var listId by rememberSaveable { mutableStateOf<String?>(null) }
    var chosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    var onlyChosen by rememberSaveable { mutableStateOf(false) }
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val person by Sync.person.collectAsStateWithLifecycle()
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val open = remember(tasks, today, capabilities, person, spaces, lists) {
        TaskViews.availableForToday(tasks, today).filter { Sync.canSetPlan(it) }
    }
    val choices = remember(open, lists) {
        val present = open.mapNotNullTo(hashSetOf()) { TaskViews.listOf(it, lists)?.id }
        lists.filter { it.id in present }
    }
    val selected = remember(chosen, open) { val ids = chosen.toSet(); open.filter { it.id in ids } }
    val current = listId?.takeIf { id -> choices.any { it.id == id } }
    val showingChosen = onlyChosen && selected.isNotEmpty()
    val filtered = remember(open, lists, query, current) { TaskViews.filterForToday(open, lists, query, current) }
    val visible = if (showingChosen) selected else filtered
    val suggested = remember(visible, today) { if (showingChosen) emptyList() else TaskViews.suggestions(visible, today) }
    val others = remember(visible, suggested) {
        val first = suggested.mapTo(hashSetOf()) { it.id }
        visible.filterNot { it.id in first }
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(query, current, showingChosen) { scroll.scrollToItem(0) }
    fun toggle(id: String) {
        chosen = if (id in chosen) chosen - id else chosen + id
        if (chosen.isEmpty()) onlyChosen = false
    }
    ModalBottomSheet(onDismissRequest = close, containerColor = LocalPalette.current.ground, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.pl_add_from_lists), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = close) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
            }
            if (open.isEmpty()) {
                Text(stringResource(if (tasks.any { !it.done } && capabilities == null && Hub.configured(LocalContext.current))
                    R.string.pl_plan_waiting else R.string.pick_empty), Modifier.padding(vertical = 22.dp), color = palette.secondary)
                return@Column
            }
            if (!showingChosen) {
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text(stringResource(R.string.pick_search)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.pick_reset))
                    } }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            }
            if (choices.size > 1 || selected.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!showingChosen && current == null, { listId = null; onlyChosen = false },
                        label = { Text(stringResource(R.string.pick_all)) })
                    if (selected.isNotEmpty()) FilterChip(showingChosen, { onlyChosen = !showingChosen },
                        label = { Text(stringResource(R.string.pick_selected, selected.size)) })
                    if (choices.size > 1) choices.forEach { list ->
                        FilterChip(!showingChosen && current == list.id, {
                            listId = if (current == list.id && !showingChosen) null else list.id
                            onlyChosen = false
                        }, label = { Text(list.name, maxLines = 1) })
                    }
                }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = scroll,
                contentPadding = PaddingValues(vertical = 6.dp)) {
                if (visible.isEmpty()) item {
                    Text(stringResource(R.string.pick_none), modifier = Modifier.padding(top = 16.dp))
                    TextButton({ query = ""; listId = null }) { Text(stringResource(R.string.pick_reset)) }
                }
                if (suggested.isNotEmpty()) item { SectionTitle(stringResource(R.string.pl_suggested)) }
                items(suggested, key = { it.id }) { task -> PickRow(task, lists, words, today, task.id in chosen) { toggle(task.id) } }
                if (others.isNotEmpty() && suggested.isNotEmpty()) item { SectionTitle(stringResource(R.string.pl_all_open)) }
                items(others, key = { it.id }) { task -> PickRow(task, lists, words, today, task.id in chosen) { toggle(task.id) } }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (selected.isNotEmpty()) IconButton({ chosen = emptyList(); onlyChosen = false }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.pick_clear))
                }
                Button(onClick = {
                    selected.filter { Sync.canSetPlan(it) }.forEach { Sync.setPlan(it, today.toString()) }
                    close()
                }, enabled = selected.isNotEmpty(), modifier = Modifier.weight(1f).heightIn(min = 50.dp)) {
                    Text(if (selected.isEmpty()) stringResource(R.string.pick_today)
                        else stringResource(R.string.pick_add, selected.size))
                }
            }
        }
    }
}

@Composable
private fun PickRow(task: Sync.Task, lists: List<Sync.TaskList>, words: Words, today: LocalDate, checked: Boolean, toggle: () -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(14.dp))
        .background(if (checked) palette.accent.copy(alpha = 0.12f) else Color.Transparent)
        .toggleable(checked, role = Role.Checkbox, onValueChange = { toggle() })
        .heightIn(min = 62.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(Modifier.weight(1f)) {
            Text(task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val where = listOfNotNull(TaskViews.listOf(task, lists)?.name, words.due(task)).filter { it.isNotBlank() }.joinToString(" · ")
            if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.labelMedium, color = palette.secondary)
            val from = task.planDay?.let(TaskFields::dateOf)
            if (from != null && from > today) Text(stringResource(R.string.pick_move, words.longDay(from)),
                style = MaterialTheme.typography.labelMedium, color = palette.accent)
        }
    }
}

/** The next seven days, each with its tasks and its own "add" that dates the quick entry for that day. */
@Composable
private fun WorkspacePicker(lists: List<Sync.TaskList>, act: PlannerActions) {
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val teams = TeamWire.sharedSpaces(spaces, lists)
    if (teams.isEmpty()) return
    val options = listOf(null to stringResource(R.string.pl_filter_all), "" to stringResource(R.string.scope_personal)) +
        teams.map { it.id to it.name }
    val palette = LocalPalette.current
    val scroll = rememberScrollState()
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        options.forEach { (id, name) ->
            val selected = act.workspace == id
            FilterChip(selected, { act.chooseWorkspace(id) }, {
                Text(name, Modifier.widthIn(max = 142.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (selected) palette.accent else palette.text)
            }, shape = CircleShape)
        }
    }
}

@Composable
fun Next7Screen(state: LazyListState, padding: PaddingValues, act: PlannerActions, back: () -> Unit) {
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    val words = rememberWords()
    val today = LocalDate.now()
    PlannerList(state, padding) {
        item(key = "top") {
            Column {
                PlannerTopBar(stringResource(R.string.pl_next7), back = back, search = act.search, settings = act.settings)
                WorkspacePicker(lists, act)
            }
        }
        TaskViews.week(workspaceTasks(tasks, lists, act.workspace), today).forEach { (day, due) ->
            item(key = "d$day") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(words.day(day, today), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton({ act.addOn(day) }) {
                        Icon(Icons.Rounded.Add, stringResource(R.string.pl_add), tint = LocalPalette.current.secondary)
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
    rows: @Composable (String, (() -> Unit)?) -> Unit,
) {
    val members by Sync.members.collectAsStateWithLifecycle()
    val configured = Hub.configured(LocalContext.current)
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    var renameTeam by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<org.json.JSONObject?>(null) }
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
            renameTeam = null
            preview = null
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
            if (ok && operation == "space_preview") preview = response.optJSONObject("result")
            notice = when {
                !ok && operation == "space_delete" -> R.string.team_changed
                ok && operation == "invite_create" -> R.string.ws_sent
                ok && operation == "invite_accept" -> if (response.optJSONObject("result")?.optString("space_id")?.startsWith("board:") == true) R.string.board_joined else R.string.pl_team_code_joined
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
    val managed = spaces.filter { online && capabilities?.spaceManage == true && it.role == "owner" && !it.id.startsWith("board:") }
    managed.firstOrNull { it.id == renameTeam }?.let { space ->
        NameDialog(stringResource(R.string.team_rename), space.name, stringResource(R.string.pl_save),
            { renameTeam = null }, label = stringResource(R.string.ws_name)) { name ->
            renameTeam = null
            request("space_rename", mapOf("space_id" to space.id, "name" to name.trim()))
        }
    }
    preview?.let { result ->
        val id = result.optString("space_id")
        val name = result.optString("name")
        if (managed.any { it.id == id } && name.isNotBlank()) {
            NameDialog(stringResource(R.string.team_delete), "", stringResource(R.string.pl_delete),
                { preview = null }, label = stringResource(R.string.ws_name), requiredName = name,
                detail = stringResource(R.string.team_removal, result.optInt("lists"), result.optInt("tasks"), name)) {
                preview = null
                request("space_delete", mapOf("space_id" to id, "name" to name, "revision" to result.getString("revision")))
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
        ModalBottomSheet(onDismissRequest = { adding = null }, containerColor = LocalPalette.current.ground,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).padding(horizontal = 20.dp),
                contentPadding = PaddingValues(bottom = 16.dp)) {
                item {
                    Text(stringResource(R.string.scope_invite_team), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.scope_all_lists, space.name), color = LocalPalette.current.secondary)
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
        Text(stringResource(R.string.ws_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 10.dp))
        spaces.forEach { space ->
            key(space.id) {
                var expanded by rememberSaveable(space.id) { mutableStateOf(true) }
                var showMembers by rememberSaveable(space.id) { mutableStateOf(false) }
                val people = members.filter { it.spaceId == space.id }
                Column {
                    GlassRow(space.name, if (expanded) null else stringResource(R.string.ws_people, people.size),
                        leading = { IconTile(Icons.Rounded.Group, LocalPalette.current.accent) },
                        onClick = { expanded = !expanded }) {
                        if (space in managed) {
                            var tools by remember { mutableStateOf(false) }
                            Box {
                                IconButton({ tools = true }, enabled = pending == null) {
                                    Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.team_actions, space.name))
                                }
                                DropdownMenu(tools, { tools = false }) {
                                    DropdownMenuItem({ Text(stringResource(R.string.team_rename)) }, onClick = {
                                        tools = false
                                        renameTeam = space.id
                                    }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
                                    DropdownMenuItem({ Text(stringResource(R.string.team_delete), color = LocalPalette.current.danger) }, onClick = {
                                        tools = false
                                        request("space_preview", mapOf("space_id" to space.id))
                                    }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = LocalPalette.current.danger) })
                                }
                            }
                        }
                        Icon(if (expanded) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            stringResource(R.string.ws_people, people.size))
                    }
                    if (!expanded) return@Column
                    if (people.isNotEmpty()) TextButton({ showMembers = !showMembers }) {
                        Icon(Icons.Rounded.Group, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.ws_people, people.size), Modifier.padding(horizontal = 8.dp))
                        Icon(if (showMembers) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                    }
                    if (showMembers) people.forEach { m ->
                        GlassRow(m.name, stringResource(when (m.role) {
                            "owner" -> R.string.ws_owner
                            "editor" -> R.string.invite_role_editor
                            else -> R.string.invite_role_viewer
                        }), leading = { Avatar(m.name, m.personId, 32) })
                    }
                    val createBoard = online && !space.id.startsWith("board:") &&
                        (space.role == "owner" || space.role == "editor")
                    rows(space.id, if (createBoard) ({ newList = space.id }) else null)
                    if (online) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (space.role == "owner") TextButton({
                            adding = space.id
                            viewer = false
                            contact = null
                        }, enabled = pending == null) {
                            Icon(Icons.Rounded.PersonAdd, null, Modifier.size(18.dp))
                            Text(stringResource(R.string.scope_invite_team), Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        }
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
                        val role = stringResource(if (invitation.optString("role") == "editor") R.string.ws_editor else R.string.ws_viewer)
                        val prefix = if (invitation.has("list_id")) stringResource(R.string.task_board) + " · " else ""
                        Text(stringResource(R.string.pl_team_accept, prefix + invitation.optString("space_name") + " · " + role))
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
    }
}

/** The lists, each with how many are open; a list opens in place, its tools over its tasks. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
        val groups = remember(tasks, lists, device, today, act.workspace) {
            taskGroups(workspaceTasks(tasks, lists, act.workspace), device, today)
        }
        val allState = androidx.compose.foundation.lazy.rememberLazyListState()
        var showDone by rememberSaveable { mutableStateOf(TaskPrefs.prefs.value.showDone) }
        PlannerList(allState, padding) {
            item(key = "top") {
                Column {
                    PlannerTopBar(stringResource(R.string.pl_all_tasks), back = { open(null) }, search = act.search, settings = act.settings)
                    WorkspacePicker(lists, act)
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
                    } else Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(group.label) + "  ·  " + rows.size, Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (group == TaskGroup.Late) palette.danger else palette.text)
                        if (group == TaskGroup.Today || group == TaskGroup.Tomorrow) {
                            IconButton({ act.addOn(if (group == TaskGroup.Today) today else today.plusDays(1)) }) {
                                Icon(Icons.Rounded.Add, stringResource(R.string.pl_add), tint = palette.secondary)
                            }
                        }
                    }
                }
                if (group != TaskGroup.Done || showDone) items(rows, key = { "all:${it.id}" }) { TaskCard(listOf(it), lists, words, true, act) }
            }
        }
        return
    }
    if (opened != null) {
        val all = withDefault(lists, stringResource(R.string.pl_default_list))
        val selected = all.firstOrNull { it.id == opened }
        // A revoked or deleted list is never the unfiltered view, even for one frame.
        if (selected == null) {
            LaunchedEffect(opened) { open(null) }
        } else key(opened) {
            ListPage(selected, all, padding, act) { open(null) }
        }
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
    val rows: @Composable (List<Sync.TaskList>, (() -> Unit)?) -> Unit = { group, createList ->
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = (maxWidth.value / (126 * androidx.compose.ui.platform.LocalDensity.current.fontScale)).toInt().coerceIn(1, 5)
            val tiles = group.size + if (createList != null) 1 else 0
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (start in 0 until tiles step columns) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(columns) { col ->
                            val index = start + col
                            val list = group.getOrNull(index)
                            val shape = RoundedCornerShape(14.dp)
                            val tile = Modifier.weight(1f).shadow(3.dp, shape).glass(shape).heightIn(min = 112.dp)
                            if (list != null) key(list.id) {
                                val count = TaskViews.inList(tasks, list, shown).count { !it.done }
                                var menu by remember { mutableStateOf(false) }
                                val display = remember(list.name) { ListLabel.parse(list.name) }
                                Box(tile.combinedClickable(onClick = { open(list.id) }, onLongClick = { menu = true })) {
                                    Text("$count", Modifier.padding(12.dp), style = MaterialTheme.typography.labelMedium, color = palette.secondary)
                                    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 28.dp, bottom = 14.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        ListMark(display, list, tile = false)
                                        Text(display.title,
                                            textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyLarge)
                                    }
                                    Box(Modifier.align(Alignment.TopEnd)) {
                                        IconButton({ menu = true }) {
                                            Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.pl_list_actions), tint = palette.secondary)
                                        }
                                        ListMenu(list, shown, act, menu, { menu = false })
                                    }
                                }
                            } else if (index < tiles && createList != null) {
                                Box(tile.clickable(onClick = createList), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Add, stringResource(R.string.pl_new_list), tint = palette.accent)
                                }
                            } else Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
    PlannerList(state, padding) {
        item(key = "top") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(CircleShape).background(palette.text.copy(alpha = 0.055f))
                    .clickable(onClick = act.search).heightIn(min = 48.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Search, stringResource(R.string.pl_search), tint = palette.secondary)
                    Text(stringResource(R.string.pl_search_hint), color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(act.settings) { Icon(Icons.Rounded.Settings, stringResource(R.string.pl_settings)) }
            }
        }
        item(key = "personal") {
            Text(stringResource(R.string.pl_lists_title), style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
            rows(shown.filterNot { it.spaceId in sharedIds }) { naming = true }
        }
        item(key = "team") {
            TeamControls(shared, connect, open) { id, createList -> rows(shown.filter { it.spaceId == id }, createList) }
        }
    }
}

/** One list: search, sort, filter (reset in one tap) and completed shown or hidden, right over its tasks. */
@Composable
private fun BoardPeople(list: Sync.TaskList, space: Sync.Space, close: () -> Unit) {
    val members by Sync.members.collectAsStateWithLifecycle()
    val status by Sync.status.collectAsStateWithLifecycle()
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val reply by Sync.teamReply.collectAsStateWithLifecycle()
    val people = boardMembers(members, space.id, list.id)
    var email by remember { mutableStateOf("") }
    var viewer by remember { mutableStateOf(true) }
    var pending by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(reply, pending) {
        val result = reply
        if (pending != null && result != null && result.optString("request_id") == pending) {
            pending = null
            notice = if (result.optBoolean("ok") && result.optJSONObject("result")?.optString("status") == "processed") {
                email = ""
                R.string.board_processed
            } else R.string.pl_team_failed
        }
    }
    LaunchedEffect(pending) {
        if (pending != null) {
            kotlinx.coroutines.delay(8000)
            pending = null
            notice = R.string.pl_team_failed
        }
    }
    ModalBottomSheet(onDismissRequest = close, containerColor = LocalPalette.current.ground, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text(list.name, style = MaterialTheme.typography.titleLarge) }
            item { SectionTitle(stringResource(R.string.ws_people, people.size)) }
            items(people, key = { it.personId }) { person ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Avatar(person.name, person.personId, 34)
                    Column(Modifier.weight(1f)) {
                        Text(person.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(if (person.spaceId.startsWith("board:")) R.string.scope_board else R.string.scope_team),
                            style = MaterialTheme.typography.labelMedium, color = LocalPalette.current.secondary)
                    }
                    Text(stringResource(when (person.role) {
                        "owner" -> R.string.ws_owner
                        "editor" -> R.string.ws_editor
                        else -> R.string.ws_viewer
                    }), style = MaterialTheme.typography.labelMedium, color = LocalPalette.current.accent)
                }
            }
            if (space.role == "owner") item {
                if (status != Sync.Status.Online || capabilities?.boardInvites != true) {
                    Text(stringResource(if (status != Sync.Status.Online) R.string.ws_offline else R.string.board_update))
                } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.scope_invite_board), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.board_only), color = LocalPalette.current.secondary)
                    OutlinedTextField(email, { email = it; notice = null }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.pl_team_email_address)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), enabled = pending == null)
                    TaskSegments(listOf(R.string.ws_editor, R.string.ws_viewer), if (viewer) 1 else 0) {
                        if (pending == null) viewer = it == 1
                    }
                    val address = Onboarding.email(email)
                    androidx.compose.material3.Button({
                        pending = Sync.teamRequest("board_invite_create", mapOf("list_id" to list.id,
                            "email" to address.orEmpty(), "role" to if (viewer) "viewer" else "editor"))
                        notice = null
                    }, Modifier.fillMaxWidth(), enabled = pending == null && !address.isNullOrBlank()) {
                        Text(stringResource(R.string.pl_send))
                    }
                    notice?.let { Text(stringResource(it)) }
                }
            }

        }
    }
}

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
    var filtersOpen by remember(key) { mutableStateOf(false) }
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.activity.compose.BackHandler(onBack = back)
    val inside = TaskViews.inList(tasks, list, all)

    val name = list?.name ?: stringResource(R.string.pl_default_list)
    var menu by remember { mutableStateOf(false) }
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val board = BoardColumns.shown(list, capabilities)
    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val shared = TeamWire.sharedSpaces(spaces, all).find { it.id == list?.spaceId }
    val members by Sync.members.collectAsStateWithLifecycle()
    val roster = if (shared != null && list != null) boardMembers(members, shared.id, list.id) else emptyList()
    val assignees = roster.filter { person -> person.role != "viewer" || inside.any { person.personId in it.assigneeIds } }
    var selectedPerson by rememberSaveable(key) { mutableStateOf<String?>(null) }
    val active = assignees.firstOrNull { it.personId == selectedPerson }
    val unassigned = shared != null && selectedPerson == ""
    val subset = when {
        unassigned -> inside.filter { it.assigneeIds.isEmpty() }
        active != null -> inside.filter { active.personId in it.assigneeIds }
        else -> inside
    }
    val shown = TaskViews.arrange(subset, LocalDate.now(), sort, filter, showDone, query)
    val filters = listOf(
        TaskViews.Filter.All to R.string.pl_filter_all,
        TaskViews.Filter.Active to R.string.pl_status_active,
        TaskViews.Filter.Completed to R.string.pl_status_done,
        TaskViews.Filter.MyDay to R.string.pl_my_day,
        TaskViews.Filter.Late to R.string.pl_filter_late,
        TaskViews.Filter.Dated to R.string.pl_filter_dated,
        TaskViews.Filter.Undated to R.string.pl_filter_undated,
    )
    val narrowed = active != null || unassigned || filter != TaskViews.Filter.All ||
        query.isNotBlank() || sort != TaskViews.Sort.Due || showDone != prefs.showDone
    fun resetFilters() {
        selectedPerson = null
        filter = TaskViews.Filter.All
        query = ""
        finding = false
        sort = TaskViews.Sort.Due
        showDone = prefs.showDone
    }
    val writable = list != null && TeamWire.writableList(list, spaces, false)
    var addTo by rememberSaveable(key) { mutableStateOf<String?>(null) }
    if (addTo != null && list != null) {
        val column = list.columns.firstOrNull { it.id == addTo }
        val available = writable && board && column != null
        NameDialog(stringResource(R.string.pl_column_add_task), "", stringResource(R.string.pl_add),
            cancel = { addTo = null }, label = stringResource(R.string.pl_quick_hint),
            detail = if (available) name + " › " + column?.name else stringResource(R.string.pl_column_unavailable),
            allowEmoji = false, canConfirm = available) { input ->
            val id = column?.id ?: return@NameDialog
            val parsed = captureTask(input, LocalDate.now())
            val created = Sync.quickAddTask(parsed.title, list.id, parsed.date?.toString(), null, null,
                parsed.time, parsed.tags, columnId = id)
            if (created != null) {
                addTo = null
                resetFilters()
                act.offer(context.getString(R.string.pl_capture_pending, column.name)) {
                    Sync.tasks.value.firstOrNull { it.id == created.id }?.let { Sync.deleteTask(it) }
                }
            }
        }
    }
    var people by remember(key) { mutableStateOf(false) }
    if (people && list != null && shared != null) BoardPeople(list, shared) { people = false }
    val layouts = remember(context) { context.getSharedPreferences("task_layouts", 0) }
    val viewKey = "list:" + (list?.spaceId ?: "local") + ":" + key
    var preferredBoard by rememberSaveable(viewKey) {
        mutableStateOf(if (layouts.contains(viewKey)) layouts.getBoolean(viewKey, false) else null)
    }
    val cloudLayouts by Sync.layouts.collectAsStateWithLifecycle()
    val asBoard = cloudLayouts[key] ?: preferredBoard ?: board
    val canSetUp = list != null && !board && BoardColumns.canAdd(list, capabilities) &&
        TeamWire.writableList(list, spaces, false)
    val layoutTabs = listOf(R.string.pl_list_found, R.string.task_board)
    PlannerList(state, padding) {
        item(key = "top") {
            PlannerTopBar(name, back = back, search = act.search, settings = act.settings, menu = if (list == null) null else ({
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.pl_list_actions)) }
                    ListMenu(list, all, act, menu, { menu = false }, gone = back)
                }
            }))
        }
        item(key = "display") {
            TaskSegments(layoutTabs, if (asBoard) 1 else 0) { index ->
                preferredBoard = index == 1
                if (list != null) Sync.chooseLayout(key, index == 1)
                layouts.edit().putBoolean(viewKey, index == 1).apply()
            }
        }
        item(key = "tools") {
            Column {
                if (shared != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(shared.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall, color = palette.secondary)
                        TextButton({ people = true }) {
                            Icon(Icons.Rounded.Group, null, Modifier.size(18.dp))
                            Text(stringResource(R.string.board_people) + " · " + roster.size,
                                Modifier.padding(start = 6.dp), maxLines = 1)
                        }
                    }
                    LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        item {
                            FilterChip(active == null && !unassigned, { selectedPerson = null },
                                { Text(stringResource(R.string.pl_filter_all)) }, shape = CircleShape)
                        }
                        item {
                            FilterChip(unassigned, { selectedPerson = if (unassigned) null else "" },
                                { Text(stringResource(R.string.scope_unassigned)) }, shape = CircleShape)
                        }
                        items(assignees, key = { it.personId }) { person ->
                            val selected = active?.personId == person.personId
                            FilterChip(selected, { selectedPerson = if (selected) null else person.personId },
                                { Text(person.name, Modifier.widthIn(max = 152.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = { Avatar(person.name, person.personId, 24) }, shape = CircleShape)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        TextButton({ filtersOpen = true }) {
                            Icon(Icons.Rounded.FilterList, null, Modifier.size(18.dp))
                            Text(stringResource(if (filter == TaskViews.Filter.All) R.string.pl_filters
                                else filters.first { it.first == filter }.second), Modifier.padding(start = 6.dp),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        DropdownMenu(filtersOpen, { filtersOpen = false }) {
                            filters.forEach { (value, label) ->
                                DropdownMenuItem({ Text(stringResource(label)) }, onClick = {
                                    filter = value
                                    filtersOpen = false
                                }, trailingIcon = if (filter == value) ({ Icon(Icons.Rounded.Check, null) }) else null)
                            }
                        }
                    }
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
                    val completionFixed = filter == TaskViews.Filter.Completed || filter == TaskViews.Filter.Active ||
                        filter == TaskViews.Filter.MyDay || filter == TaskViews.Filter.Late
                    if (!completionFixed) IconButton({ showDone = !showDone }) {
                        Icon(Icons.Rounded.Check, stringResource(if (showDone) R.string.pl_hide_done else R.string.pl_show_done),
                            tint = if (showDone) palette.accent else palette.secondary)
                    }
                }
                if (finding) {
                    val focus = remember { FocusRequester() }
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                        placeholder = { Text(stringResource(R.string.pl_search)) })
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                }
                if (narrowed) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val who = active?.name ?: if (unassigned) stringResource(R.string.scope_unassigned) else name
                    Text("$who · ${shown.size}/${inside.size}", Modifier.weight(1f), color = palette.accent,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { resetFilters() }) { Text(stringResource(R.string.pl_reset_filter)) }
                }
            }
        }
        when {
            asBoard && !board -> {
                item(key = "preview") {
                    GlassCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.ViewColumn, null, tint = palette.accent)
                                Text(stringResource(R.string.pl_default_list) + " · " + shown.count { !it.done },
                                    Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
                                if (canSetUp && list != null) TextButton(onClick = {
                                    val names = context.getString(R.string.pl_initial_columns).split('|')
                                    Sync.setColumns(list) { current ->
                                        current.ifEmpty { names.map { BoardColumn(java.util.UUID.randomUUID().toString(), it) } }
                                    }
                                }) { Text(stringResource(R.string.pl_setup_columns)) }
                            }
                            if (shown.isEmpty()) Text(stringResource(if (inside.isEmpty()) R.string.pl_column_empty
                                else R.string.pl_nothing_found), color = palette.secondary)
                        }
                    }
                }
                items(shown, key = { "task:${it.id}" }) { TaskCard(listOf(it), lists, words, false, act) }
            }
            board && asBoard && list != null -> {
                item(key = "board:${list.id}") {
                    BoardStrip(list, inside, shown, lists, words, act, Modifier.fillParentMaxHeight(0.86f),
                        add = if (writable) ({ addTo = it }) else null)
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

/** One horizontal row, with independent vertical scrolling inside each column. */
@Composable
private fun BoardStrip(
    list: Sync.TaskList, inside: List<Sync.Task>, shown: List<Sync.Task>,
    lists: List<Sync.TaskList>, words: Words, act: PlannerActions, modifier: Modifier,
    add: ((String) -> Unit)?,
) {
    val palette = LocalPalette.current
    val groups = BoardColumns.group(shown, list.columns)
    var follow by remember(list.id) { mutableStateOf<String?>(null) }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = 12.dp
        val visible = ((maxWidth + gap) / (264.dp + gap)).toInt().coerceIn(1, groups.size.coerceAtLeast(1))
        val width = ((maxWidth + gap) / visible - gap).coerceAtMost(380.dp)
        val last = (groups.size - visible).coerceAtLeast(0)
        fun go(index: Int) { scope.launch { state.animateScrollToItem(index.coerceIn(0, last)) } }
        LaunchedEffect(list.columns, follow) {
            val index = list.columns.indexOfFirst { it.id == follow }
            if (index >= 0) {
                state.scrollToItem(index.coerceAtMost(last))
                follow = null
            }
        }
        Column {
            if (last > 0) {
                val index by remember(state, last) { derivedStateOf {
                    if (!state.canScrollForward) last else state.firstVisibleItemIndex.coerceAtMost(last)
                } }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ go(index - 1) }, enabled = state.canScrollBackward) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.pl_previous))
                    }
                    val thumb = (visible.toFloat() / groups.size).coerceAtLeast(0.08f)
                    BoxWithConstraints(Modifier.weight(1f).height(6.dp)) {
                        val left = (maxWidth * (1f - thumb)) * (index.toFloat() / last)
                        Box(Modifier.fillMaxSize().background(palette.rim, CircleShape))
                        Box(Modifier.padding(start = left).width(maxWidth * thumb).height(6.dp)
                            .background(palette.accent, CircleShape))
                    }
                    IconButton({ go(index + 1) }, enabled = state.canScrollForward) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.pl_next))
                    }
                }
            }
            LazyRow(Modifier.fillMaxSize(), state = state, horizontalArrangement = Arrangement.spacedBy(gap),
                flingBehavior = rememberSnapFlingBehavior(state, snapPosition = SnapPosition.Start)) {
                itemsIndexed(groups, key = { _, group -> group.first.id }) { index, (column, cards) ->
                    val shape = RoundedCornerShape(16.dp)
                    Column(Modifier.width(width).clip(shape).background(palette.glass)
                        .border(1.dp, palette.rim, shape).padding(horizontal = 9.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val dot = when (index % 3) { 0 -> palette.accent; 1 -> Color(0xFFE7A23F); else -> palette.good }
                            Box(Modifier.padding(start = 4.dp).size(9.dp).background(dot, CircleShape))
                            ColumnHeader(list, column, inside, cards.size) { follow = column.id }
                        }
                        if (add != null) TextButton(onClick = { add(column.id) }, modifier = Modifier.fillMaxWidth()
                            .padding(bottom = 8.dp).background(palette.accent.copy(alpha = 0.10f), RoundedCornerShape(12.dp))) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                            Text(stringResource(R.string.pl_column_add_task), Modifier.padding(start = 6.dp))
                        }
                        if (cards.isEmpty()) {
                            val hidden = BoardColumns.tasksIn(inside, list.columns, column.id).isNotEmpty()
                            Text(stringResource(if (hidden) R.string.pl_nothing_found else R.string.pl_column_empty), style = MaterialTheme.typography.bodySmall,
                                color = palette.secondary, modifier = Modifier.padding(start = 16.dp, bottom = 10.dp))
                        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(cards, key = { it.id }) { task ->
                                PlannerTaskRow(task, lists, words, false, act.complete, act.open, act.delete, act.offer,
                                    Modifier.fillMaxWidth(), swipeEnabled = false, boardActions = true)
                            }
                        }
                    }
                }
            }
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
    var onlyDone by rememberSaveable { mutableStateOf(false) }
    var dueToday by rememberSaveable { mutableStateOf(false) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val today = LocalDate.now()
    val tags = remember(tasks) { tasks.flatMap { it.tags }.filterNot(::isDeviceTag).distinct().sorted() }
    val filtered = onlyDone || dueToday || tag != null
    val found = remember(tasks, lists, query, onlyDone, dueToday, tag, today) {
        val matches = if (query.isBlank() && filtered) tasks.map { TaskViews.Found(it, null) }
            else TaskViews.search(tasks, lists, query)
        if (!filtered) matches else matches.filter { hit ->
            val task = hit.task
            task != null && (!onlyDone || task.done) && (!dueToday || TaskViews.due(task) == today) &&
                (tag == null || task.tags.any { it == tag })
        }
    }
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
        item(key = "filters") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(onlyDone, { onlyDone = !onlyDone }, { Text(stringResource(R.string.task_finished)) })
                FilterChip(dueToday, { dueToday = !dueToday }, { Text(stringResource(R.string.pl_today)) })
                tags.forEach { label ->
                    FilterChip(tag == label, { tag = label.takeUnless { tag == label } }, { Text("#$label") })
                }
            }
        }
        if ((query.isNotBlank() || filtered) && found.isEmpty()) item(key = "none") {
            EmptyNote(stringResource(R.string.pl_nothing_found), "")
        }
        items(found, key = { (it.task?.id ?: "") + "/" + (it.list?.id ?: "") }) { hit ->
            GlassCard(rows = true) {
                if (hit.task != null) {
                    PlannerTaskRow(hit.task, lists, words, true, act.complete, act.open, act.delete, act.offer)
                } else if (hit.list != null) {
                    val display = ListLabel.parse(hit.list.name)
                    GlassRow(display.title, stringResource(R.string.pl_list_found),
                        leading = { ListMark(display, hit.list, tile = true) }, onClick = { openList(hit.list.id) })
                }
            }
        }
    }
}

// Calendar

/** An event of the phone's own calendars, shown beside the tasks once the person allows it. */
data class PhoneEvent(val title: String, val begin: Long, val allDay: Boolean, val day: LocalDate)

internal fun phoneEvents(context: Context, from: LocalDate, days: Long): List<PhoneEvent> {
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
    var threeDayOffset by rememberSaveable(mode) { mutableIntStateOf(0) }
    val days = TaskViews.calendarDays(day, mode, TaskPrefs.weekStart(), threeDayOffset)
    val from = days.first()
    val count = days.size.toLong()
    var events by remember(from, phoneOn, allowed, count) { mutableStateOf<List<PhoneEvent>>(emptyList()) }
    LaunchedEffect(phoneOn, allowed, from, count) {
        if (phoneOn && allowed) events = withContext(Dispatchers.IO) {
            runCatching { phoneEvents(context, from, count) }.getOrDefault(emptyList())
        }
    }
    val today = LocalDate.now()
    val step = if (mode == TaskPrefs.CalendarMode.Schedule) 7L else count
    val dueByDay = remember(tasks, days, prefs.showDone) {
        days.associateWith { TaskViews.on(tasks, it, prefs.showDone) }
    }
    val eventsByDay = events.groupBy { it.day }
    val busy = dueByDay.filterValues { it.isNotEmpty() }.keys + eventsByDay.keys
    val direction = LocalLayoutDirection.current
    val start = padding.calculateStartPadding(direction)
    val end = padding.calculateEndPadding(direction)
    val bodyPadding = PaddingValues(start = start, end = end, top = 6.dp, bottom = padding.calculateBottomPadding())

    BoxWithConstraints(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        // Keep room for the agenda above the quick entry and navigation dock in landscape.
        val compact = maxHeight - padding.calculateBottomPadding() < 400.dp
        fun navigate(date: LocalDate, offset: Int = 0) {
            threeDayOffset = offset
            moveTo(date)
            // The controls (on short screens) and phone switch precede a header and a card per day.
            val index = TaskViews.calendarDays(date, mode, TaskPrefs.weekStart(), offset).indexOf(date)
            state.requestScrollToItem(if (index == 0) 0 else (if (compact) 2 else 1) + 2 * index)
        }
        val controls: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CalendarModes(mode) { next ->
                    TaskPrefs.change(context) { it.copy(calendarMode = next) }
                    state.requestScrollToItem(0)
                }
                if (mode == TaskPrefs.CalendarMode.Week || mode == TaskPrefs.CalendarMode.ThreeDays) {
                    CalendarDays(days, day, today, words, busy) { date ->
                        navigate(date, if (mode == TaskPrefs.CalendarMode.ThreeDays) days.indexOf(date) else 0)
                    }
                }
            }
        }
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(start = start, end = end), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PlannerTopBar(stringResource(R.string.pl_tab_calendar), search = act.search, settings = act.settings)
                CalendarNavigation(day, today, words, step, jump = { navigate(it) }, page = { navigate(it, threeDayOffset) })
                if (!compact) controls()
            }
            PlannerList(state, bodyPadding) {
                if (compact) item(key = "controls") { controls() }
                item(key = "source") {
                    PhoneCalendarSwitch(phoneOn && allowed) { on ->
                        if (!allowed && on) ask.launch(Manifest.permission.READ_CALENDAR) else phoneOn = on
                    }
                }

                days.forEach { d ->
                    val due = dueByDay.getValue(d)
                    val dayEvents = eventsByDay[d].orEmpty()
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
                                    Box(Modifier.weight(1f)) { PlannerTaskRow(task, lists, words, true, act.complete, act.open, act.delete, act.offer) }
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
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp))
        .background(LocalPalette.current.accent.copy(alpha = 0.07f)).heightIn(min = 48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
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
    detail: String? = null, requiredName: String? = null, allowEmoji: Boolean = true, canConfirm: Boolean = true,
    done: (String) -> Unit,
) {
    // A secret (a one-time code) stays in memory only, never in the saved instance state.
    var text by if (secret) remember { mutableStateOf(start) } else rememberSaveable { mutableStateOf(start) }
    val focus = remember { FocusRequester() }
    val invalid = keyboard == KeyboardType.Email && !Onboarding.optionalEmailOk(text)
    val ready = canConfirm && text.isNotBlank() && !invalid && (requiredName == null || text == requiredName)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = cancel,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium,
                    color = if (requiredName == null) LocalPalette.current.secondary else LocalPalette.current.danger)
                if (allowEmoji && !secret && keyboard == KeyboardType.Text && requiredName == null) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        val symbols = ListLabel.symbols
                        symbols.forEach { symbol ->
                            IconButton({
                                text = ListLabel.parse(text).toggle(symbol)
                            }) { Text(symbol, style = MaterialTheme.typography.titleLarge) }
                        }
                    }
                }
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    label = { Text(label ?: stringResource(R.string.pl_list_name)) }, isError = invalid,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboard))
                if (invalid) Text(stringResource(R.string.ob_email_invalid), color = LocalPalette.current.danger)
            }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        },
        confirmButton = { TextButton({ if (ready) done(text) }, enabled = ready) {
            if (requiredName != null && ready) Text(confirm, color = LocalPalette.current.danger) else Text(confirm)
        } },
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
        DropdownMenuItem({ Text(stringResource(R.string.pl_search)) }, onClick = {
            dismiss()
            act.search()
        }, leadingIcon = { Icon(Icons.Rounded.Search, null) })
        DropdownMenuItem({ Text(stringResource(R.string.pl_settings)) }, onClick = {
            dismiss()
            act.settings()
        }, leadingIcon = { Icon(Icons.Rounded.Settings, null) })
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
private fun ColumnHeader(list: Sync.TaskList, column: BoardColumn, listTasks: List<Sync.Task>, visibleCount: Int, moved: () -> Unit) {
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
            Text(column.name, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(visibleCount.toString(), style = MaterialTheme.typography.labelLarge, color = palette.secondary)
            if (writable) {
                IconButton({ menu = true }) {
                    Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.pl_column_actions, column.name))
                }
            } else Spacer(Modifier.width(12.dp))
        }
        DropdownMenu(menu, { menu = false }) {
            val index = list.columns.indexOfFirst { it.id == column.id }
            if (index > 0) DropdownMenuItem({ Text(stringResource(R.string.pl_shift_left)) }, onClick = {
                menu = false
                Sync.shiftColumn(list, column.id, false)
                moved()
            }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null) })
            if (index in 0 until list.columns.lastIndex) DropdownMenuItem({ Text(stringResource(R.string.pl_shift_right)) }, onClick = {
                menu = false
                Sync.shiftColumn(list, column.id, true)
                moved()
            }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) })
            DropdownMenuItem({ Text(stringResource(R.string.pl_rename_column)) }, onClick = {
                menu = false
                renaming = true
            }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
            if (BoardColumns.canDelete(list.columns)) {
                DropdownMenuItem({ Text(stringResource(R.string.pl_delete_column), color = palette.danger) }, onClick = {
                    menu = false
                    deleting = true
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val ink = if (on) palette.accent else palette.secondary
                    if (label == R.string.pl_list_found || label == R.string.task_board) {
                        Icon(if (label == R.string.task_board) Icons.Rounded.ViewColumn else Icons.AutoMirrored.Rounded.List,
                            null, Modifier.size(18.dp), tint = ink)
                    }
                    Text(stringResource(label), color = ink, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ListMark(display: ListLabel, list: Sync.TaskList, tile: Boolean) {
    val accent = LocalPalette.current.accent
    val icon = if (list.columns.isEmpty()) Icons.AutoMirrored.Rounded.List else Icons.Rounded.ViewColumn
    Box(Modifier.size(if (tile) 36.dp else 28.dp), contentAlignment = Alignment.Center) {
        when {
            display.emoji != null -> Text(display.emoji, fontSize = 20.sp, lineHeight = 24.sp, maxLines = 1)
            tile -> IconTile(icon, accent)
            else -> Icon(icon, null, tint = accent)
        }
    }
}
