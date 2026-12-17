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
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Hub
import androidx.compose.material3.MaterialTheme
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate

object PlannerTabs {
    const val TODAY = 0
    const val LISTS = 1
    const val CALENDAR = 2
    const val DEVICES = 3
}

/** A change just made, and how to take it back. */
private class Undo(val text: String, val back: () -> Unit)

/**
 * The phone's planner: Today, Lists, Calendar and Devices along the bottom, under the thumb. On the planner's
 * tabs the quick entry sits right above them and rises with the keyboard; it shows where the task will go before
 * it is saved. Search and settings are at the top of every planner screen, always in the same place. A task
 * opens in a sheet over the list it is in; the list stays where it was.
 */
@Composable
fun PlannerApp(asked: MutableStateFlow<Pair<Int, Boolean>?>, openTask: MutableStateFlow<String?>) {
    // Icons and words on the glass take the theme's ink, not Material's default black.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides LocalPalette.current.text) {
        Planner(asked, openTask)
    }
}

@Composable
private fun Planner(asked: MutableStateFlow<Pair<Int, Boolean>?>, openTask: MutableStateFlow<String?>) {
    val context = LocalContext.current
    val prefs by TaskPrefs.prefs.collectAsStateWithLifecycle()
    val tasks by Sync.tasks.collectAsStateWithLifecycle()
    val lists by Sync.lists.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(prefs.start.ordinal) }
    // Over the tabs: search, settings (and Ondaero's other settings), or the next seven days.
    var over by rememberSaveable { mutableStateOf<String?>(null) }
    var openList by rememberSaveable { mutableStateOf<String?>(null) }
    var calendarDay by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var devicesPage by rememberSaveable { mutableIntStateOf(0) }
    var target by remember { mutableStateOf(Target(null)) }
    var undo by remember { mutableStateOf<Undo?>(null) }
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
    LaunchedEffect(undo) {
        if (undo != null) {
            delay(5000)
            undo = null
        }
    }

    // Where a quick entry goes, from where the person is: Today puts it in My day, an open list keeps it there,
    // the calendar dates it for the day shown; otherwise the default list from the settings.
    val defaultList = prefs.defaultList?.takeIf { id -> lists.any { it.id == id } }
    LaunchedEffect(tab, openList, calendarDay, defaultList, over) {
        target = when {
            over == "next7" -> Target(defaultList)
            tab == PlannerTabs.TODAY -> Target(defaultList, myDay = true)
            tab == PlannerTabs.LISTS && openList != null -> Target(openList!!.ifEmpty { null })
            tab == PlannerTabs.CALENDAR -> Target(defaultList, dueDate = LocalDate.parse(calendarDay))
            else -> Target(defaultList)
        }
    }

    val act = PlannerActions(
        open = { opened = it.id },
        complete = { task ->
            val done = !task.done
            Sync.setDone(task, done)
            if (done) undo = Undo(context.getString(R.string.pl_done_snack, task.title)) {
                Sync.tasks.value.firstOrNull { it.id == task.id }?.let { Sync.setDone(it, false) }
            }
        },
        search = { over = "search" },
        settings = { over = "settings" },
        addOn = { day ->
            target = target.copy(dueDate = day, myDay = false)
            runCatching { focus.requestFocus() }
        },
    )

    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val ime = WindowInsets.isImeVisible
    val planner = tab != PlannerTabs.DEVICES && over != "settings" && over != "more" && over != "search"
    val padding = PaddingValues(
        start = safe.calculateStartPadding(LayoutDirection.Ltr) + 16.dp,
        end = safe.calculateEndPadding(LayoutDirection.Ltr) + 16.dp,
        top = safe.calculateTopPadding() + 8.dp,
        bottom = safe.calculateBottomPadding() + if (planner) 214.dp else 104.dp,
    )

    BackHandler(over != null) { over = null }
    BackHandler(over == null && tab != prefs.start.ordinal && openList == null) { tab = prefs.start.ordinal }

    Box(Modifier.fillMaxSize()) {
        Backdrop(depth = tab.toFloat(), lift = {
            val list = states[tab]
            list.firstVisibleItemIndex * 600f + list.firstVisibleItemScrollOffset
        })
        AnimatedContent(over to tab, transitionSpec = { fadeIn().togetherWith(fadeOut()) }, label = "page") { (page, shown) ->
            when (page) {
                "search" -> SearchScreen(padding, act, openList = { id ->
                    over = null; tab = PlannerTabs.LISTS; openList = id
                }) { over = null }
                "settings" -> PlannerSettings(padding, back = { over = null }, more = { over = "more" })
                "more" -> {
                    BackHandler { over = "settings" }
                    SettingsScreen(extra, padding)
                }
                "next7" -> {
                    BackHandler { over = null }
                    Next7Screen(extra, padding, act) { over = null }
                }
                else -> when (shown) {
                    PlannerTabs.TODAY -> TodayScreen(states[0], padding, act) { over = "next7" }
                    PlannerTabs.LISTS -> ListsScreen(states[1], padding, act, openList) { openList = it }
                    PlannerTabs.CALENDAR -> CalendarScreen(states[2], padding, act, LocalDate.parse(calendarDay)) {
                        calendarDay = it.toString()
                    }
                    else -> DevicesTab(states[3], padding, devicesPage, { devicesPage = it }) { over = "settings" }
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

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding()
            .windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 14.dp, vertical = 10.dp)) {
            AnimatedVisibility(undo != null, enter = slideInVertically { it } + fadeIn(), exit = fadeOut()) {
                val shown = undo
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).glass(RoundedCornerShape(18.dp))
                    .padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(shown?.text.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton({ shown?.back?.invoke(); undo = null }) { Text(stringResource(R.string.pl_undo)) }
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
                QuickAdd(target, lists, words, focus, retarget = { target = it }, added = { task ->
                    val name = lists.firstOrNull { it.id == task.listId }?.name ?: lists.firstOrNull { it.default }?.name
                        ?: context.getString(R.string.pl_default_list)
                    undo = Undo(context.getString(R.string.pl_added, name)) {
                        Sync.tasks.value.firstOrNull { it.id == task.id }?.let { Sync.deleteTask(it) }
                    }
                }, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (!ime) {
                GlassTabBar(
                    listOf(
                        Icons.Rounded.WbSunny to stringResource(R.string.pl_tab_today),
                        Icons.AutoMirrored.Rounded.List to stringResource(R.string.pl_tab_lists),
                        Icons.Rounded.CalendarMonth to stringResource(R.string.pl_tab_calendar),
                        Icons.Rounded.Devices to stringResource(R.string.pl_tab_devices),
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
            TaskSheet(task, lists, close = { opened = null }, completed = act.complete, deleted = { gone ->
                val stamp = Sync.deleteTask(gone)
                undo = Undo(context.getString(R.string.pl_deleted_snack, gone.title)) { Sync.restoreTask(gone, stamp) }
            })
        } else if (opened != null && tasks.isNotEmpty()) {
            LaunchedEffect(opened) { opened = null }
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
    settings: () -> Unit,
) {
    val context = LocalContext.current
    val inner = PaddingValues(
        start = padding.calculateStartPadding(LayoutDirection.Ltr),
        end = padding.calculateEndPadding(LayoutDirection.Ltr),
        top = padding.calculateTopPadding() + 64.dp,
        bottom = padding.calculateBottomPadding(),
    )
    val pairing = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        when (page) {
            0 -> HomeScreen(state, inner)
            1 -> RemoteScreen(state, inner)
            else -> if (Hub.configured(context)) DevicesPage(pairing, inner) { choose(0) }
                else ConnectScreen(pairing, inner, done = { choose(0) })
        }
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Segmented(listOf(stringResource(R.string.pl_overview), stringResource(R.string.pl_remote),
                    stringResource(R.string.pl_set_pairing)), page, choose)
            }
            IconButton(settings) { Icon(Icons.Rounded.Settings, stringResource(R.string.pl_settings)) }
        }
    }
}
