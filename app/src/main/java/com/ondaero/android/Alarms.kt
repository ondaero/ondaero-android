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

    private const val LATER = "later:"
    const val PREVIEW = "preview"
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    internal fun eligible(task: Sync.Task, person: String?) =
        !task.done && assigned(task, person)

    internal fun assigned(task: Sync.Task, person: String?) =
        task.assigneeIds.isEmpty() || person in task.assigneeIds

    private var firstSync = true

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Android clears alarms at reboot and when exact access is revoked, but leaves our index intact. */
    @Synchronized
    fun sync(context: Context, tasks: List<Sync.Task>, offsetMs: Long, force: Boolean = false) {
        val app = context.applicationContext
        val manager = app.getSystemService(AlarmManager::class.java) ?: return
        val store = prefs(app)
        val before = store.getStringSet("set", emptySet()).orEmpty()
        val exact = exact(app)
        val reset = force || firstSync || exact != store.getBoolean("exact", false)
        firstSync = false
        val now = System.currentTimeMillis()
        val active = tasks.filter { eligible(it, Sync.person.value?.id) }.associateBy { it.id }
        val keys = mutableSetOf<String>()
        val edit = store.edit()
        for ((id, task) in active) {
            val at = moment(task, offsetMs) ?: continue
            if (at <= now) continue
            val key = "$id@$at"
            keys += key
            if (reset || key !in before) schedule(app, id, at, false)
        }
        for (key in before - keys) {
            val id = key.substringBeforeLast('@')
            val task = active[id]
            // An alarm already due may still be waiting for the receiver (especially in Doze).
            if (task == null || moment(task, offsetMs) == null) manager.cancel(pendingFor(app, id, 0, false))
        }
        for ((key, value) in store.all) {
            if (key.startsWith(LATER)) {
                val id = key.removePrefix(LATER)
                val at = value as? Long ?: continue
                if (id !in active && id != PREVIEW) {
                    manager.cancel(pendingFor(app, id, 0, true))
                    edit.remove(key)
                } else if (reset) schedule(app, id, maxOf(at, now + 1000), true, at)
            } else if (key.startsWith("shown:") && key.removePrefix("shown:") !in active) {
                val id = key.removePrefix("shown:")
                val completed = tasks.any { it.id == id && it.done && it.subtasks.isNotEmpty() &&
                    assigned(it, Sync.person.value?.id) && editable(it) }
                dismiss(app, id, completed)
                edit.remove(key)
            }
        }
        edit.putStringSet("set", keys).putBoolean("exact", exact).apply()
    }

    fun exact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    private fun pendingFor(context: Context, id: String, at: Long, later: Boolean): PendingIntent {
        val kind = if (later) "LATER" else "REMIND"
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction("com.ondaero.android.$kind.$id")
            .putExtra(EXTRA_ID, id).putExtra(EXTRA_AT, at).putExtra("later", later)
        return PendingIntent.getBroadcast(context, id.hashCode(), intent, FLAGS)
    }

    private fun schedule(context: Context, id: String, at: Long, later: Boolean, original: Long = at) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val pending = pendingFor(context, id, original, later)
        if (exact(context)) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                return
            } catch (_: SecurityException) {
                // Special access changed between the check and the call.
            }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    /** A snooze belongs to this device. It never edits a shared deadline or the next repeat. */
    @Synchronized
    fun later(context: Context, id: String, at: Long) {
        schedule(context, id, at, true)
        prefs(context).edit().putLong(LATER + id, at).apply()
        dismiss(context, id)
    }

    fun preview(context: Context): Boolean {
        val channel = if (TaskPrefs.prefs.value.sound) CHANNEL else QUIET_CHANNEL
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        later(context, PREVIEW, System.currentTimeMillis() + 10_000)
        return true
    }

    @Synchronized
    fun receive(context: Context, intent: Intent, id: String) {
        val at = intent.getLongExtra(EXTRA_AT, 0)
        val later = intent.getBooleanExtra("later", false)
        if (later) {
            if (prefs(context).getLong(LATER + id, 0) != at) return
            prefs(context).edit().remove(LATER + id).apply()
            if (id == PREVIEW) {
                show(context, id, context.getString(R.string.pl_test_title), context.getString(R.string.pl_test_text))
                return
            }
        }
        val task = active(id) ?: return
        if (!later) {
            val expected = moment(task, Sync.offsetMs) ?: return
            // Reconnecting can refine the server clock by a few milliseconds while Android delivers the alarm.
            if (kotlin.math.abs(expected - at) > 1000) return
        }
        show(context, id, context.getString(R.string.note_reminder), task.title, snoozed = later)
        if (later || !editable(task)) return
        val current = task.remindAtMs?.minus(Sync.offsetMs) ?: return
        val next = TaskFields.nextReminder(current, task.remindRepeat, System.currentTimeMillis()) ?: return
        Sync.change(task) { if (it.remindAtMs == task.remindAtMs) it.copy(remindAtMs = next + Sync.offsetMs) else it }
    }

    fun active(id: String) = Sync.tasks.value.firstOrNull { it.id == id && eligible(it, Sync.person.value?.id) }

    fun editable(task: Sync.Task) = TeamWire.spaceOf(task, Sync.lists.value, Sync.spaces.value)?.role != "viewer"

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

    @Synchronized
    fun show(context: Context, id: String, title: String, text: String,
             unlock: Boolean = false, snoozed: Boolean = false): Boolean {
        val app = context.applicationContext
        val task = active(id)
        if (id != PREVIEW && task == null) return false
        val manager = app.getSystemService(NotificationManager::class.java)
        channels(context)
        TaskPrefs.load(app)
        val channel = if (TaskPrefs.prefs.value.sound) CHANNEL else QUIET_CHANNEL
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val store = prefs(app)
        val now = System.currentTimeMillis()
        val shown = store.getLong("shown:$id", 0)
        if (!unlock && !snoozed && id != PREVIEW && now - shown in 0 until 60_000L) return false
        val open = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (task != null) open.setAction(MainActivity.ACTION_OPEN_TASK).putExtra(EXTRA_ID, id)
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(app, id.hashCode(), open.setIdentifier(id), FLAGS))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(title).build())
        fun action(label: Int, name: String) {
            val intent = Intent(app, ReminderReceiver::class.java).setAction(name).setIdentifier(id)
                .putExtra(EXTRA_ID, id)
            val pending = PendingIntent.getBroadcast(app, id.hashCode(), intent, FLAGS)
            builder.addAction(Notification.Action.Builder(null, context.getString(label), pending).apply {
                if (Build.VERSION.SDK_INT >= 31 && name == ReminderReceiver.DONE) setAuthenticationRequired(true)
            }.build())
        }
        if (!unlock) {
            val deleted = Intent(app, ReminderReceiver::class.java).setAction(ReminderReceiver.HIDE)
                .setIdentifier(id).putExtra(EXTRA_ID, id)
            builder.setDeleteIntent(PendingIntent.getBroadcast(app, id.hashCode(), deleted, FLAGS))
            action(R.string.pl_in_15, ReminderReceiver.QUARTER)
            action(R.string.pl_in_hour, ReminderReceiver.HOUR)
        }
        if (task != null && editable(task)) action(R.string.pl_mark_done, ReminderReceiver.DONE)
        if (runCatching { manager.notify(if (unlock) "unlock" else null, id.hashCode(), builder.build()) }.isFailure)
            return false
        if (!unlock) {
            if (task != null) store.edit().putLong("shown:$id", now).apply()
            ReminderCards.offer(app, id, title, text)
        }
        return true
    }

    fun dismiss(context: Context, id: String, completed: Boolean = false) {
        context.getSystemService(NotificationManager::class.java)?.cancel("unlock", id.hashCode())
        context.getSystemService(NotificationManager::class.java)?.cancel(id.hashCode())
        ReminderCards.remove(id, completed)
    }

    fun handle(context: Context, id: String, action: String) {
        val task = active(id)
        if (task != null || id == PREVIEW) {
            when (action) {
                ReminderReceiver.DONE -> if (task != null && editable(task)) Sync.setDone(task, true)
                ReminderReceiver.QUARTER -> return later(context, id, System.currentTimeMillis() + 15 * 60_000)
                ReminderReceiver.HOUR -> return later(context, id, System.currentTimeMillis() + 60 * 60_000)
            }
        }
        dismiss(context, id)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("task") ?: return
        Sync.warm(context)
        val local = Language.wrap(context)
        when (val action = intent.action ?: return) {
            HIDE -> ReminderCards.remove(id)
            DONE, QUARTER, HOUR -> Alarms.handle(local, id, action)
            else -> Alarms.receive(local, intent, id)
        }
    }

    companion object {
        const val HIDE = "com.ondaero.android.REMINDER_HIDE"
        const val DONE = "com.ondaero.android.REMINDER_DONE"
        const val QUARTER = "com.ondaero.android.REMINDER_15"
        const val HOUR = "com.ondaero.android.REMINDER_60"
    }
}
