// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** On again after the phone restarts, or after Ondaero is updated. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val exactGranted = intent.action == "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        if (!exactGranted && intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // Alarms do not outlive a restart: the task reminders set again from what is kept.
        Sync.warm(context)
        Alarms.sync(context, Sync.tasks.value, Sync.offsetMs, force = true)
        Routines.update(context, if (intent.action == Intent.ACTION_BOOT_COMPLETED) "boot" else "tick")
        if (exactGranted) return
        if (Hub.configured(context) && Hub.prefs(context).getBoolean("on", true)) LinkService.start(context)
    }
}
