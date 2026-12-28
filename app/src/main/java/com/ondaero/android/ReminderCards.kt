// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.DatePickerDialog
import android.app.Dialog
import android.app.KeyguardManager
import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.view.ContextThemeWrapper
import android.widget.Toast
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import java.time.LocalDate
import java.time.ZonedDateTime

/** Timed reminders use a restricted activity while locked and a floating window after unlock. */
internal object ReminderCards : BroadcastReceiver() {
    private data class Card(val id: String, val title: String, val text: String,
                            var expanded: Boolean = true, val routine: Occurrence? = null)
    private val main = Handler(Looper.getMainLooper())
    private val queue = linkedMapOf<String, Card>()
    private var registered = false
    private var visible: View? = null
    private var picker: Dialog? = null
    private lateinit var app: Context
    private var locked: LockReminderActivity? = null

    private fun isLocked() = !app.getSystemService(PowerManager::class.java).isInteractive ||
        app.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun canWake(card: Card): Boolean {
        val manager = app.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(if (card.routine != null) Routines.CHANNEL else Alarms.CHANNEL) ?: return false
        val prefs = TaskPrefs.prefs.value
        return prefs.wake && prefs.popup && prefs.sound && Settings.canDrawOverlays(app) &&
            manager.areNotificationsEnabled() && channel.importance >= NotificationManager.IMPORTANCE_HIGH &&
            manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL &&
            channel.lockscreenVisibility != android.app.Notification.VISIBILITY_SECRET
    }

    fun attach(activity: LockReminderActivity, id: String): View? {
        val card = queue[id] ?: return null
        if (!canWake(card) || !isLocked()) return null
        locked = activity
        return cardView(Language.wrap(activity), card, restricted = true)
    }

    fun detach(activity: LockReminderActivity) {
        if (locked === activity) {
            picker?.dismiss()
            locked = null
        }
    }

    fun offer(context: Context, id: String, title: String, text: String) =
        offerCard(context, Card(id, title, text))

    fun offerRoutine(context: Context, item: Occurrence) =
        offerCard(context, Card("routine:"+item.key, context.getString(R.string.rt_title), item.title, routine=item))

    private fun offerCard(context: Context, card: Card) {
        val id = card.id
        main.post {
            if (!TaskPrefs.prefs.value.popup || !Settings.canDrawOverlays(context)) return@post
            app = context.applicationContext
            if (!registered) {
                app.registerReceiver(this, IntentFilter(Intent.ACTION_USER_PRESENT).apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                })
                registered = true
            }
            if (card.routine != null && !Routines.current(context,card.routine)) return@post
            queue[id] = card
            if (isLocked() && canWake(card)) {
                // The system notification is already posted, even if Android declines this launch.
                runCatching {
                    app.startActivity(Intent(app, LockReminderActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra("task", id))
                }
            } else if (queue.keys.first() == id) display()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        locked?.finish()
        if (intent.action == Intent.ACTION_SCREEN_OFF) hide() else display()
    }

    fun remove(id: String, completed: Boolean = false) {
        main.post {
            locked?.takeIf { it.taskKey == id }?.let { activity ->
                // Only an already visible checklist can stay for corrections. Never wake
                // the device again or carry a completed card over to the unlocked overlay.
                if (completed && TaskPrefs.prefs.value.showChecklist(true) && isLocked()) {
                    activity.finishChecklist()
                } else activity.finish()
            }
            val first = queue.keys.firstOrNull() == id
            queue.remove(id)
            if (first) display()
        }
    }

    private val timeout = Runnable { queue.keys.firstOrNull()?.let(::remove) }

    private fun hide() {
        main.removeCallbacks(timeout)
        picker?.dismiss()
        visible?.let { runCatching { app.getSystemService(WindowManager::class.java).removeViewImmediate(it) } }
        visible = null
    }

    private fun display() {
        hide()
        if (!TaskPrefs.prefs.value.popup || !Settings.canDrawOverlays(app)) queue.clear()
        val card = queue.values.firstOrNull()
        if (card == null) {
            if (registered) app.unregisterReceiver(this)
            registered = false
            return
        }
        if (isLocked()) return
        val context = Language.wrap(app)
        val column = cardView(context, card, restricted = false)
        val dm = context.resources.displayMetrics
        fun dp(n: Int) = (n * dm.density).toInt()
        val params = WindowManager.LayoutParams(minOf(dm.widthPixels, dp(500)), -2,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
        try {
            app.getSystemService(WindowManager::class.java).addView(column, params)
            visible = column
            main.postDelayed(timeout, 30_000)
        } catch (_: RuntimeException) {
            // Overlay access may have been revoked. The notification remains actionable.
            remove(card.id)
        }
    }

    private fun cardView(context: Context, card: Card, restricted: Boolean): View {
        val item = card.routine
        val task = if (item == null) Alarms.active(card.id) else null
        val title = if (restricted && !TaskPrefs.prefs.value.lockTitle && (task != null || item != null))
            context.getString(R.string.pl_unlock_title) else task?.title ?: card.text
        val activity = if (restricted) locked else null
        fun interact() {
            if (activity != null) activity.resetTimeout() else {
                main.removeCallbacks(timeout)
                main.postDelayed(timeout, 30_000)
            }
        }
        fun unlocked(action: () -> Unit) {
            val keyguard = app.getSystemService(KeyguardManager::class.java)
            if (!keyguard.isKeyguardLocked) action()
            else if (activity != null) {
                keyguard.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        if (!keyguard.isDeviceLocked) action()
                    }
                })
            }
        }
        if (item != null) {
            // Never turn a reminder into a task or ask the task snooze picker
            // to write a different clock. Use the exact same cycle key as the notification.
            fun apply(op: String) {
                if (Routines.current(app,item)) Routines.update(app,op,item.key)
                else remove(card.id)
            }
            val allowDelay = Routines.read(app).canDelay(item,System.currentTimeMillis())
            return ReminderSheet(context,title,checklist=null,restricted=restricted,
                initiallyExpanded=false,onExpansion={},
                onOpen={ unlocked {
                    app.startActivity(Intent(app,MainActivity::class.java)
                        .setAction("com.ondaero.android.ROUTINE")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    remove(card.id)
                } },
                onDismiss={ remove(card.id) },
                onDone={ apply("done") }, onSnooze={}, onInteraction=::interact, routine=true,
                delayRoutine=if (allowDelay) ({ apply("later") }) else null)
        }
        val done: (() -> Unit)? = when {
            card.id == Alarms.PREVIEW -> ({ Alarms.dismiss(app, card.id) })
            task != null && Alarms.editable(task) -> ({
                unlocked { Alarms.handle(app, card.id, ReminderReceiver.DONE) }
            })
            else -> null
        }
        return ReminderSheet(context, title,
            checklist = task?.takeIf { TaskPrefs.prefs.value.showChecklist(restricted) },
            restricted = restricted,
            initiallyExpanded = card.expanded,
            onExpansion = { card.expanded = it },
            onOpen = {
                if (task != null) unlocked {
                    app.startActivity(Intent(app, MainActivity::class.java)
                        .setAction(MainActivity.ACTION_OPEN_TASK).putExtra("task", task.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    Alarms.dismiss(app, task.id)
                } else Alarms.dismiss(app, card.id)
            },
            onDismiss = { Alarms.dismiss(app, card.id) },
            onDone = done,
            onSnooze = { choice ->
                val at = snoozeTime(choice, ZonedDateTime.now())
                if (at != null) Alarms.later(app, card.id, at.toInstant().toEpochMilli())
                else pickMoment(context, card.id, activity, ::interact)
            },
            onInteraction = ::interact,
        )
    }

    private fun pickMoment(context: Context, id: String, activity: LockReminderActivity?, resume: () -> Unit) {
        val look = com.ondaero.android.ui.LookStore.load(context)
        val dark = com.ondaero.android.ui.reminderPalette(context, look).dark
        val themed = ContextThemeWrapper(context, if (dark) android.R.style.Theme_Material_Dialog_Alert
            else android.R.style.Theme_Material_Light_Dialog_Alert)
        val now = ZonedDateTime.now()
        val suggested = now.plusMinutes(15)
        fun present(dialog: Dialog) {
            if (activity == null) dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            dialog.setOnDismissListener {
                if (picker === dialog) {
                    picker = null
                    if (id in queue && (visible != null || activity === locked && activity != null)) resume()
                }
            }
            picker = dialog
            if (activity == null) main.removeCallbacks(timeout) else activity.resetTimeout(90_000)
            try {
                dialog.show()
            } catch (_: WindowManager.BadTokenException) {
                picker = null
                resume()
            } catch (_: SecurityException) {
                picker = null
                resume()
            }
        }
        val date = DatePickerDialog(themed, { _, year, month, day ->
            val selected = LocalDate.of(year, month + 1, day)
            present(TimePickerDialog(themed, { _, hour, minute ->
                val at = selected.atTime(hour, minute).atZone(now.zone).toInstant().toEpochMilli()
                if (at <= System.currentTimeMillis()) {
                    Toast.makeText(context, R.string.pl_sheet_future, Toast.LENGTH_SHORT).show()
                } else if (id in queue && (id == Alarms.PREVIEW || Alarms.active(id) != null)) {
                    Alarms.later(app, id, at)
                }
            }, suggested.hour, suggested.minute, DateFormat.is24HourFormat(context)))
        }, suggested.year, suggested.monthValue - 1, suggested.dayOfMonth)
        date.datePicker.minDate = now.toInstant().toEpochMilli()
        present(date)
    }
}

internal fun snoozeTime(option: ReminderSheet.Snooze, now: ZonedDateTime): ZonedDateTime? = when (option) {
    ReminderSheet.Snooze.Quarter -> now.plusMinutes(15)
    ReminderSheet.Snooze.Hour -> now.plusHours(1)
    ReminderSheet.Snooze.ThreeHours -> now.plusHours(3)
    ReminderSheet.Snooze.Tomorrow -> now.toLocalDate().plusDays(1)
        .atTime(TaskPrefs.MORNING_HOUR, 0).atZone(now.zone)
    ReminderSheet.Snooze.Custom -> null
}
