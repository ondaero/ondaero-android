// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Task reminders rung by this phone itself, so they come with no hub and no network: one alarm for each open task
 * with a reminder (or, with none, a due time), set again whenever the tasks change. The hub rings the same
 * reminder too; the one that comes second is dropped (by task and moment).
 */
object Alarms {
    private const val PREFS = "task-alarms"
    private const val EXTRA_ID = "task"
    private const val EXTRA_AT = "at"
    const val CHANNEL = "task-reminders"
    const val QUIET_CHANNEL = "task-reminders-quiet"

    /** When a task rings: its reminder, or its due time when it has no reminder, as the hub does. */
    fun moment(task: Sync.Task, offsetMs: Long): Long? {
        if (task.done) return null
        task.remindAtMs?.let { return it - offsetMs }
        if (task.dueTime == null) return null
        return TaskFields.moment(task.dueDate, task.dueTime)
    }

    /** Every task's alarm set (or moved, or taken away) as the tasks are now. */
    fun sync(context: Context, tasks: List<Sync.Task>, offsetMs: Long) {
        val app = context.applicationContext
        val manager = app.getSystemService(AlarmManager::class.java) ?: return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val before = prefs.getStringSet("set", emptySet()).orEmpty()
        val now = System.currentTimeMillis()
        val wanted = tasks.mapNotNull { task -> moment(task, offsetMs)?.takeIf { it > now }?.let { task to it } }
        val keys = HashSet<String>()
        for ((task, at) in wanted) {
            val key = "${task.id}@$at"
            keys += key
            if (key in before) continue
            val pending = pendingFor(app, task.id, at, task.title)
            val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
            if (exact) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
        // Alarms no longer wanted (done, deleted, moved): taken away.
        for (key in before - keys) {
            val id = key.substringBeforeLast('@')
            if (wanted.none { it.first.id == id }) {
                manager.cancel(pendingFor(app, id, 0, ""))
            }
        }
        prefs.edit().putStringSet("set", keys).apply()
    }

    /** Whether this phone rings reminders at the minute: exact alarms allowed (Android 12 and later asks). */
    fun exact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    private fun pendingFor(context: Context, id: String, at: Long, title: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction("com.ondaero.android.REMIND.$id")
            .putExtra(EXTRA_ID, id).putExtra(EXTRA_AT, at).putExtra("title", title)
        return PendingIntent.getBroadcast(context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Whether this task's reminder was shown in the last ten minutes (by this phone or the hub's note). */
    fun shownLately(context: Context, id: String): Boolean {
        val at = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("shown:$id", 0)
        return System.currentTimeMillis() - at < 10 * 60_000L
    }

    private fun markShown(context: Context, id: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("shown:$id", System.currentTimeMillis()).apply()
    }

    fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL,
            context.getString(R.string.pl_channel_reminders), NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(NotificationChannel(QUIET_CHANNEL,
            context.getString(R.string.pl_channel_quiet), NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
            enableVibration(false)
        })
    }

    /** A task's reminder shown now, once; false when it was already shown. */
    fun show(context: Context, id: String, title: String, text: String, unlock: Boolean = false): Boolean {
        if (!unlock) {
            if (shownLately(context, id)) return false
            markShown(context, id)
        }
        channels(context)
        TaskPrefs.load(context)
        val channel = if (TaskPrefs.prefs.value.sound) CHANNEL else QUIET_CHANNEL
        val open = PendingIntent.getActivity(context, id.hashCode(),
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_TASK).putExtra("task", id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val done = PendingIntent.getBroadcast(context, id.hashCode() + 1,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.DONE).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.pl_mark_done), done).build())
            .build()
        return runCatching {
            context.getSystemService(NotificationManager::class.java)?.notify(if (unlock) "unlock" else null, id.hashCode(), notification)
        }.isSuccess
    }

    fun dismiss(context: Context, id: String) {
        context.getSystemService(NotificationManager::class.java)?.cancel("unlock", id.hashCode())
        context.getSystemService(NotificationManager::class.java)?.cancel(id.hashCode())
    }

    internal fun idOf(intent: Intent) = intent.getStringExtra(EXTRA_ID)
}

/** An alarm of [Alarms] rings, or its notification's "Done" is tapped. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = Alarms.idOf(intent) ?: return
        Sync.warm(context)
        if (intent.action == DONE) {
            Sync.tasks.value.firstOrNull { it.id == id }?.let { Sync.setDone(it, true) }
            Alarms.dismiss(context, id)
            return
        }
        val task = Sync.tasks.value.firstOrNull { it.id == id }
        if (task == null || task.done) return
        Alarms.show(context, id, context.getString(R.string.note_reminder), task.title)
        // A repeating reminder moves on by itself, as the hub moves it: the same next time from the same reminder.
        val at = task.remindAtMs ?: return
        val next = TaskFields.nextReminder(at - Sync.offsetMs, task.remindRepeat, System.currentTimeMillis()) ?: return
        Sync.change(task) { it.copy(remindAtMs = next + Sync.offsetMs) }
    }

    companion object {
        const val DONE = "com.ondaero.android.REMINDER_DONE"
    }
}
