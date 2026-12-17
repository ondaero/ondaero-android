// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsRemote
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.ui.Backdrop
import com.ondaero.android.ui.GlassTabBar
import com.ondaero.android.ui.HomeScreen
import com.ondaero.android.ui.IsleTheme
import com.ondaero.android.ui.LocalLook
import com.ondaero.android.ui.LookStore
import com.ondaero.android.ui.Motion
import com.ondaero.android.ui.RemoteScreen
import com.ondaero.android.ui.SettingsScreen
import com.ondaero.android.ui.TasksScreen
import androidx.compose.ui.platform.LocalContext
import com.ondaero.android.ui.ConnectScreen
import com.ondaero.android.ui.JoinPrompt
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Ondaero's screens on glass: Home (the timer, what plays where, the devices), Tasks, Remote (the computers),
 * Settings. Until the phone is connected, it opens on Connect (scan the computer's code).
 */
class MainActivity : ComponentActivity() {
    /** A tab asked for from outside (a launcher shortcut): its index, and whether to type a new task. */
    private val asked = MutableStateFlow<Pair<Int, Boolean>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        LookStore.load(this)
        Transfers.load(this)
        super.onCreate(savedInstanceState)
        // Edge to edge, the bars clear over the glass; their icons follow the theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        takeShortcut(intent)
        // Ondaero was Isle Phone: its settings are taken over on the first start, and it may go.
        val moved = Move.needed(this) && Move.fromIsle(this)
        if (Hub.configured(this) && Hub.on(this)) LinkService.start(this)
        if (moved) Move.offerRemoval(this)
        setContent { IsleTheme { App(asked) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShortcut(intent)
    }

    /** The presentation clicker: the volume buttons turn the computer's slides while the Remote is open. */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val target = com.ondaero.android.ui.Presenter.target.value
        if (target == null || !volume(keyCode)) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) {
            val key = if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) "next" else "previous"
            Sync.command(target, "key", mapOf("key" to key))
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean =
        if (com.ondaero.android.ui.Presenter.target.value != null && volume(keyCode)) true else super.onKeyUp(keyCode, event)

    private fun volume(keyCode: Int) =
        keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN

    private fun takeShortcut(intent: Intent?) {
        when (intent?.action) {
            ACTION_NEW_TASK -> asked.value = 1 to true
            ACTION_REMOTE -> asked.value = 2 to false
        }
    }

    companion object {
        const val ACTION_NEW_TASK = "com.ondaero.android.NEW_TASK"
        const val ACTION_REMOTE = "com.ondaero.android.REMOTE"
    }
}

@Composable
private fun App(asked: MutableStateFlow<Pair<Int, Boolean>?>) {
    val look = LocalLook.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val lists = List(4) { rememberLazyListState() }
    val focus = remember { FocusRequester() }
    var typeTask by remember { mutableStateOf(false) }
    val request by asked.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        request?.let { (index, type) ->
            tab = index
            typeTask = type
            asked.value = null
        }
    }
    val tabs = listOf(
        Icons.Rounded.Home to "Главная",
        Icons.Rounded.CheckCircle to "Задачи",
        Icons.Rounded.SettingsRemote to "Пульт",
        Icons.Rounded.Settings to "Настройки",
    )
    // Clear of the status bar, the camera's cut-out and the navigation (gestures or buttons), and of the tab bar.
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val padding = PaddingValues(
        start = safe.calculateStartPadding(LayoutDirection.Ltr) + 16.dp,
        end = safe.calculateEndPadding(LayoutDirection.Ltr) + 16.dp,
        top = safe.calculateTopPadding() + 12.dp,
        bottom = safe.calculateBottomPadding() + 104.dp,
    )
    val context = LocalContext.current
    var welcomed by rememberSaveable { mutableStateOf(Hub.configured(context)) }
    if (!welcomed) {
        Box(Modifier.fillMaxSize()) {
            Backdrop(depth = 0f, lift = { 0f })
            ConnectScreen(lists[3], padding.let {
                PaddingValues(start = it.calculateStartPadding(LayoutDirection.Ltr),
                    end = it.calculateEndPadding(LayoutDirection.Ltr), top = it.calculateTopPadding(),
                    bottom = safe.calculateBottomPadding() + 24.dp)
            }, done = { welcomed = true }, later = { welcomed = true })
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        // The backdrop drifts as the page changes and the list scrolls (drawn again, not composed again).
        Backdrop(depth = tab.toFloat(), lift = {
            val list = lists[tab]
            list.firstVisibleItemIndex * 600f + list.firstVisibleItemScrollOffset
        })
        AnimatedContent(
            tab,
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally(Motion.spring(look)) { width -> if (forward) width / 5 else -width / 5 } +
                    fadeIn(Motion.spring(look)) + scaleIn(Motion.spring(look), initialScale = 0.97f))
                    .togetherWith(
                        slideOutHorizontally(Motion.spring(look)) { width -> if (forward) -width / 5 else width / 5 } +
                            fadeOut(Motion.spring(look)) + scaleOut(Motion.spring(look), targetScale = 0.97f),
                    )
            },
            label = "tab",
        ) { shown ->
            when (shown) {
                0 -> HomeScreen(lists[0], padding)
                1 -> {
                    TasksScreen(lists[1], padding, focus)
                    LaunchedEffect(typeTask) {
                        if (typeTask) {
                            runCatching { focus.requestFocus() }
                            typeTask = false
                        }
                    }
                }
                2 -> RemoteScreen(lists[2], padding)
                else -> SettingsScreen(lists[3], padding)
            }
        }
        JoinPrompt()
        GlassTabBar(
            tabs, tab, { index -> tab = index },
            Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}
