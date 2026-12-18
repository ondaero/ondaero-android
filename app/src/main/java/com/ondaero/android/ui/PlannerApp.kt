// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalLayoutApi::class)

package com.ondaero.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.height
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Hub
import com.ondaero.android.Onboarding
import androidx.compose.material3.MaterialTheme
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskPrefs
import com.ondaero.android.UndoQueue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate

object PlannerTabs {
    const val TODAY = 0
    const val LISTS = 1
    const val CALENDAR = 2
    const val DEVICES = 3
}

/** A change just made, and how to take it back (none: only a word, as when the hub kept a list). */
private class Undo(val text: String, val captureId: String? = null, val captureList: String? = null, val back: (() -> Unit)?)

/**
 * The phone's planner: Today, Lists, Calendar and Devices along the bottom, under the thumb. On the planner's
 * tabs the quick entry sits right above them and rises with the keyboard; it shows where the task will go before
 * it is saved. Search and settings are at the top of every planner screen, always in the same place. A task
 * opens in a sheet over the list it is in; the list stays where it was.
 */
@Composable
fun PlannerApp(asked: MutableStateFlow<Pair<Int, Boolean>?>, openTask: MutableStateFlow<String?>,
    joinLink: MutableStateFlow<String?> = MutableStateFlow(null)) {
    // Icons and words on the glass take the theme's ink, not Material's default black.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides LocalPalette.current.text) {
        Planner(asked, openTask, joinLink)
    }
}

@Composable
private fun Planner(asked: MutableStateFlow<Pair<Int, Boolean>?>, openTask: MutableStateFlow<String?>,
    joinLink: MutableStateFlow<String?>) {
    val context = LocalContext.current
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(prefs.start.ordinal) }
    // Over the tabs: search, settings (and Ondaero's other settings), or the next seven days.
    var over by rememberSaveable { mutableStateOf<String?>(null) }
    // The planner's gear opens the settings on Tasks; Devices' opens them at the top.
    var settingsAtTasks by rememberSaveable { mutableStateOf(false) }
    val onboarding = remember(context) { context.getSharedPreferences("onboarding-ui", android.content.Context.MODE_PRIVATE) }
    // Getting started, full screen over the planner: Welcome on the first run (no hub, no earlier choice), or
    // reopened from Settings and Devices, or a join link opened on the phone.
    var welcome by remember {
        mutableStateOf<Onboarding.Stage?>(Onboarding.Stage.Welcome.takeIf {
            Onboarding.showWelcome(Hub.configured(context), onboarding.getBoolean("offline_selected", false),
                Hub.hasPreviousIdentity(context))
        })
    }
    var welcomeCode by remember { mutableStateOf("") }
    fun chose() { onboarding.edit().putBoolean("offline_selected", true).apply() }
    fun continueOffline() {
        tab = PlannerTabs.TODAY
        chose()
        welcome = null
        over = null
    }
    fun connect() {
        over = null
        welcomeCode = ""
        welcome = Onboarding.Stage.Welcome
    }
    val link by joinLink.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        val text = link ?: return@LaunchedEffect
        joinLink.value = null
        val ticket = Onboarding.parseLink(text) ?: return@LaunchedEffect
        if (Hub.configured(context)) {
            tab = PlannerTabs.DEVICES
            return@LaunchedEffect
        }
        welcomeCode = text
        welcome = Onboarding.Stage.Code(Onboarding.Target(ticket.name, ticket.hosts, ticket.port, ticket.fingerprint,
            setup = false, emailSignin = false, cloud = ticket.cloud), invited = true)
    }
    var deviceFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var openList by rememberSaveable { mutableStateOf<String?>(null) }
    var calendarDay by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var devicesPage by rememberSaveable { mutableIntStateOf(0) }
    var captureDraft by rememberSaveable { mutableStateOf("") }
    val pendingTasks by Sync.pendingTaskIds.collectAsStateWithLifecycle()
    var target by remember { mutableStateOf(Target(null)) }
    var undos by remember { mutableStateOf(UndoQueue<Undo>()) }
    fun offer(undo: Undo) { undos = undos.push(undo, System.currentTimeMillis()) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val states = List(4) { rememberLazyListState() }
    val extra = rememberLazyListState()
    val words = rememberWords()

    val request by asked.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        request?.let { (index, type) ->
            over = null
            tab = index
            if (index == PlannerTabs.DEVICES) devicesPage = 1
            asked.value = null
            if (type) {
                delay(250)
                runCatching { focus.requestFocus() }
            }
        }
    }
    val toOpen by openTask.collectAsStateWithLifecycle()
    LaunchedEffect(toOpen, tasks) {
        val id = toOpen ?: return@LaunchedEffect
        if (tasks.any { it.id == id }) {
            opened = id
            openTask.value = null
        }
    }
    // Each Undo holds for a few seconds; the newest shows, and the one before it as it goes.
    LaunchedEffect(undos) {
        val next = undos.nextDeadline ?: return@LaunchedEffect
        delay((next - System.currentTimeMillis()).coerceAtLeast(0))
        undos = undos.expire(System.currentTimeMillis())
    }
    // The hub kept a list deleted here (its puts bring it back): say why.
    val refused by Sync.listRefused.collectAsStateWithLifecycle()
    LaunchedEffect(refused) {
        val why = refused?.why ?: return@LaunchedEffect
        offer(Undo(context.getString(when (why) {
            com.ondaero.android.TaskListOps.Refusal.DefaultList -> R.string.pl_list_kept_default
            com.ondaero.android.TaskListOps.Refusal.Forbidden -> R.string.pl_list_kept_forbidden
            com.ondaero.android.TaskListOps.Refusal.Failed -> R.string.pl_list_kept_failed
        }), back = null))
        Sync.listRefusalShown()
    }

    // A device let in at once (an e-mailed code or a person invite): a short word to the hub's owners.
    val signedIn by Sync.signedIn.collectAsStateWithLifecycle()
    LaunchedEffect(signedIn) {
        val news = signedIn ?: return@LaunchedEffect
        offer(Undo(if (news.person.isNotEmpty()) context.getString(R.string.device_signed_in, news.device, news.person)
            else context.getString(R.string.device_signed_in_alone, news.device), back = null))
        Sync.signedInShown()
    }

    // Where a quick entry goes, from where the person is: Today puts it in My day, an open list keeps it there,
    // the calendar dates it for the day shown; otherwise the default list from the settings.
    val defaultList = prefs.defaultList?.takeIf { id -> lists.any { it.id == id } }
    LaunchedEffect(tab, openList, calendarDay, defaultList, over) {
        target = when {
            over == "next7" -> Target(defaultList)
            tab == PlannerTabs.TODAY -> Target(defaultList, myDay = true)
            tab == PlannerTabs.LISTS && openList != null && openList != "all-tasks" -> Target(openList!!.ifEmpty { null })
            tab == PlannerTabs.CALENDAR -> Target(defaultList, dueDate = LocalDate.parse(calendarDay))
            else -> Target(defaultList)
        }
    }

    val act = PlannerActions(
        open = { opened = it.id },
        complete = { task ->
            val done = !task.done
            Sync.setDone(task, done)
            if (done) offer(Undo(context.getString(R.string.pl_done_snack, task.title)) {
                Sync.tasks.value.firstOrNull { it.id == task.id }?.let { Sync.setDone(it, false) }
            })
        },
        delete = { task ->
            val stamp = Sync.deleteTask(task)
            offer(Undo(context.getString(R.string.pl_deleted_snack, task.title)) { Sync.restoreTask(task, stamp) })
        },
        search = { over = "search" },
        settings = { settingsAtTasks = true; over = "settings" },
        offer = { text, back -> offer(Undo(text, back = back)) },
        addOn = { day ->
            target = target.copy(dueDate = day, myDay = false)
            runCatching { focus.requestFocus() }
        },
    )

    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val ime = WindowInsets.isImeVisible
    val planner = tab != PlannerTabs.DEVICES && over != "settings" && over != "more" && over != "search"
    var dockHeight by remember { mutableIntStateOf(0) }
    val dockInset = with(LocalDensity.current) { dockHeight.toDp() }
    val padding = PaddingValues(
        start = safe.calculateStartPadding(LayoutDirection.Ltr) + 16.dp,
        end = safe.calculateEndPadding(LayoutDirection.Ltr) + 16.dp,
        top = safe.calculateTopPadding() + 8.dp,
        bottom = if (dockHeight > 0) dockInset + 12.dp else safe.calculateBottomPadding() + if (planner) 214.dp else 104.dp,
    )

    BackHandler(over != null) { over = null }
    BackHandler(over == null && tab != prefs.start.ordinal && openList == null) { tab = prefs.start.ordinal }

    welcome?.let { stage ->
        // Getting started is its own screen: no tab bar or quick entry. The keyboard lifts the whole step (its
        // pinned button with it), so the padding here leaves the keyboard out.
        val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
        val full = PaddingValues(
            start = bars.calculateStartPadding(LayoutDirection.Ltr) + 16.dp,
            end = bars.calculateEndPadding(LayoutDirection.Ltr) + 16.dp,
            top = bars.calculateTopPadding() + 8.dp,
            bottom = if (ime) 12.dp else bars.calculateBottomPadding() + 16.dp,
        )
        Box(Modifier.fillMaxSize().imePadding()) {
            Backdrop(depth = 0f, lift = { 0f })
            OnboardingFlow(stage, full, startCode = welcomeCode, firstRun = !onboarding.getBoolean("offline_selected", false),
                close = {
                    chose()
                    welcome = null
                    welcomeCode = ""
                    if (Hub.configured(context)) tab = PlannerTabs.TODAY
                },
                useHere = { continueOffline() })
        }
        return
    }

    PlannerTheme(planner || over == "search" || opened != null) {
    Box(Modifier.fillMaxSize()) {
        if (LocalTaskSurface.current) Box(Modifier.fillMaxSize().background(LocalPalette.current.ground))
        else Backdrop(depth = tab.toFloat(), lift = {
            val list = states[tab]
            list.firstVisibleItemIndex * 600f + list.firstVisibleItemScrollOffset
        })
        AnimatedContent(over to tab, transitionSpec = { fadeIn().togetherWith(fadeOut()) }, label = "page") { (page, shown) ->
            when (page) {
                "search" -> SearchScreen(padding, act, openList = { id ->
                    over = null; tab = PlannerTabs.LISTS; openList = id
                }) { over = null }
                "settings" -> PlannerSettings(padding, back = { over = null }, more = { over = "more" },
                    ownHub = { connect() }, atTasks = settingsAtTasks) { settingsAtTasks = false }
                "more" -> {
                    BackHandler { over = "settings" }
                    SettingsScreen(extra, padding, connect = { connect() }) { over = "settings" }
                }
                "next7" -> {
                    BackHandler { over = null }
                    Next7Screen(extra, padding, act) { over = null }
                }
                else -> when (shown) {
                    PlannerTabs.TODAY -> TodayScreen(states[0], padding, act) { over = "next7" }
                    PlannerTabs.LISTS -> ListsScreen(states[1], padding, act, openList, deviceFilter, { deviceFilter = it }, { connect() }) { openList = it }
                    PlannerTabs.CALENDAR -> CalendarScreen(states[2], padding, act, LocalDate.parse(calendarDay)) {
                        calendarDay = it.toString()
                    }
                    else -> DevicesTab(states[3], padding, devicesPage, { devicesPage = it }, connect = { connect() }) {
                        settingsAtTasks = false; over = "settings"
                    }
                }
            }
        }
        // Under the clock and icons: what scrolls up fades out there instead of running into them.
        val shade = LocalPalette.current.ground
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(shade, shade.copy(alpha = 0.85f)))))
        Box(Modifier.fillMaxWidth().padding(top = safe.calculateTopPadding()).height(20.dp)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(shade.copy(alpha = 0.85f), androidx.compose.ui.graphics.Color.Transparent))))

        JoinPrompt()

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { dockHeight = it.height }.imePadding()
            .windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 8.dp)) {
            val entry = undos.current
            AnimatedVisibility(entry != null, enter = slideInVertically { it } + fadeIn(), exit = fadeOut()) {
                val shown = entry?.item
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(bottom = 8.dp).glass(RoundedCornerShape(18.dp))
                    .padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val synced = shown?.captureId?.let { id -> id !in pendingTasks && tasks.any { it.id == id } } == true
                    val note = if (synced && shown?.captureList != null) stringResource(R.string.pl_capture_synced, shown.captureList) else shown?.text.orEmpty()
                    Text(note, Modifier.weight(1f).padding(vertical = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (entry != null && shown?.back != null) TextButton({
                        val (taken, rest) = undos.undo(entry.id)
                        undos = rest
                        taken?.back?.invoke()
                    }) { Text(stringResource(R.string.pl_undo)) }
                }
            }
            // Without the hub the lists show only what the phone already has: say so rather than leave them looking empty.
            // An unreachable hub keeps the line "connecting": say so only after it has tried for a while.
            val link by Sync.status.collectAsStateWithLifecycle()
            var away by remember { mutableStateOf(false) }
            LaunchedEffect(link) {
                away = false
                if (link != Sync.Status.Online && link != Sync.Status.Off) { delay(12_000); away = true }
            }
            val refused = link == Sync.Status.Refused || link == Sync.Status.Removed
            if (planner && Hub.configured(context) && (refused || away)) {
                Text(stringResource(if (refused) R.string.pl_hub_refused else R.string.pl_hub_away),
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).glass(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.labelLarge, color = LocalPalette.current.secondary)
            }
            if (planner) {
                QuickAdd(target, lists, captureDraft, { captureDraft = it }, words, focus,
                    device = deviceFilter.takeIf { tab == PlannerTabs.LISTS && openList == "all-tasks" && over == null }, retarget = { target = it }, added = { task ->
                    val name = lists.firstOrNull { it.id == task.listId }?.name ?: lists.firstOrNull { it.default }?.name
                        ?: context.getString(R.string.pl_default_list)
                    val standalone = Sync.standalonePlan(task)
                    offer(Undo(context.getString(if (standalone) R.string.pl_capture_local else R.string.pl_capture_pending, name),
                        task.id.takeUnless { standalone }, name) {
                        Sync.tasks.value.firstOrNull { it.id == task.id }?.let { Sync.deleteTask(it) }
                    })
                }, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (!ime) {
                GlassTabBar(
                    listOf(
                        Icons.Rounded.WbSunny to stringResource(R.string.pl_tab_today),
                        Icons.AutoMirrored.Rounded.List to stringResource(R.string.pl_tab_lists),
                        Icons.Rounded.CalendarMonth to stringResource(R.string.pl_tab_calendar),
                        Icons.Rounded.Devices to stringResource(if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 400) R.string.task_link_short else R.string.pl_tab_devices),
                    ),
                    tab,
                    { index ->
                        over = null
                        focusManager.clearFocus()
                        if (index == tab && index == PlannerTabs.LISTS) openList = null
                        tab = index
                    },
                )
            }
        }

        val task = tasks.firstOrNull { it.id == opened }
        if (task != null) {
            TaskSheet(task, lists, close = { opened = null }, completed = act.complete, deleted = act.delete)
        } else if (opened != null && tasks.isNotEmpty()) {
            LaunchedEffect(opened) { opened = null }
        }
    }
    }
}

/**
 * Devices: the computers and what they play (Overview), the Remote, and pairing; settings in its usual place.
 * Nothing here is needed for the tasks.
 */
@Composable
private fun DevicesTab(
    state: androidx.compose.foundation.lazy.LazyListState,
    padding: PaddingValues,
    page: Int,
    choose: (Int) -> Unit,
    connect: () -> Unit,
    settings: () -> Unit,
) {
    val context = LocalContext.current
    val direction = LocalLayoutDirection.current
    val start = padding.calculateStartPadding(direction)
    val end = padding.calculateEndPadding(direction)
    val inner = PaddingValues(start = start, end = end, top = 8.dp, bottom = padding.calculateBottomPadding())
    val pairing = rememberLazyListState()
    val remote = rememberLazyListState()
    // Measure navigation before the scroll viewport. No guessed height or controls painted over the page.
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        Column(Modifier.fillMaxWidth().padding(start = start, end = end),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = page == 0, onClick = { choose(0) },
                    label = { Text(stringResource(R.string.pl_overview)) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                FilterChip(selected = page == 1, onClick = { choose(1) },
                    label = { Text(stringResource(R.string.pl_remote)) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp))
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val configured = Hub.configured(context)
                FilterChip(selected = page == 2, onClick = { if (configured) choose(2) else connect() },
                    label = {
                        Text(stringResource(if (configured) R.string.pl_manage_pairing else R.string.pl_pair_device))
                    }, modifier = Modifier.heightIn(min = 48.dp))
                TextButton(onClick = settings, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                    Icon(Icons.Rounded.Settings, contentDescription = null)
                    Text(stringResource(R.string.pl_settings), Modifier.padding(start = 6.dp))
                }
            }
        }
        if (page == 2) BackHandler { choose(0) }
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
            when (page) {
                0 -> HomeScreen(state, inner)
                1 -> RemoteScreen(remote, inner)
                else -> if (Hub.configured(context)) DevicesPage(pairing, inner) { choose(0) }
                    else LaunchedEffect(Unit) { choose(0); connect() }
            }
        }
    }
}
