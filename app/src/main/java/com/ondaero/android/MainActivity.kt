// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ondaero.android.ui.IsleTheme
import com.ondaero.android.ui.LookStore
import com.ondaero.android.ui.PlannerApp
import com.ondaero.android.ui.PlannerTabs
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Ondaero on the phone: a planner first (Today, Lists, Calendar), with the computers under Devices. It works with no
 * hub; pairing waits in Devices.
 */
class MainActivity : ComponentActivity() {
    /** A tab asked for from outside (a launcher shortcut): its index, and whether to type a new task. */
    private val asked = MutableStateFlow<Pair<Int, Boolean>?>(null)

    /** An ondaero://join link opened on the phone (an invite, a QR code read by another app). */
    private val joinLink = MutableStateFlow<String?>(null)

    /** A task to open, from its reminder's notification. */
    private val openTask = MutableStateFlow<String?>(null)

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Language.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        LookStore.load(this)
        TaskPrefs.load(this)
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
        // The tasks and the rest as last kept: the phone works on its own, with or without a hub.
        Sync.warm(this)
        if (Hub.configured(this) && Hub.on(this)) LinkService.start(this)
        if (moved) Move.offerRemoval(this)
        // The notification channels carry names in the app's language: renamed as it changes (Settings → Language).
        Shade.channels(this)
        Alarms.channels(this)
        LinkService.instance?.refresh()
        setContent { IsleTheme { PlannerApp(asked, openTask, joinLink) } }
    }

    override fun onResume() {
        super.onResume()
        Routines.update(this,"open")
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
            "com.ondaero.android.ROUTINE" -> asked.value = -6 to false
            ACTION_NEW_TASK -> asked.value = PlannerTabs.TODAY to true
            ACTION_REMOTE -> asked.value = PlannerTabs.DEVICES to false
            ACTION_OPEN_TASK -> intent.getStringExtra("task")?.let {
                ReminderCards.remove(it)
                openTask.value = it
            }
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { it.startsWith("ondaero://join", ignoreCase = true) }
                ?.let { joinLink.value = it }
        }
    }

    companion object {
        const val ACTION_NEW_TASK = "com.ondaero.android.NEW_TASK"
        const val ACTION_REMOTE = "com.ondaero.android.REMOTE"
        const val ACTION_OPEN_TASK = "com.ondaero.android.OPEN_TASK"
    }
}
