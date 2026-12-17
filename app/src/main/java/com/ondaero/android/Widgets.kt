// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews

/** The home screen's widgets: the shared timer, and the open tasks. Drawn again only when what they show changes. */
object Widgets {
    const val ACTION_TOGGLE_TASK = "com.ondaero.android.TOGGLE_TASK"
    const val EXTRA_TASK = "task"

    fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val timers = manager.getAppWidgetIds(ComponentName(context, TimerWidget::class.java))
        if (timers.isNotEmpty()) manager.updateAppWidget(timers, timer(context))
        fun ids(kind: Class<*>) = manager.getAppWidgetIds(ComponentName(context, kind))
        ids(TasksWidget::class.java).takeIf { it.isNotEmpty() }?.let { manager.updateAppWidget(it, today(context, false)) }
        ids(TasksWidgetLight::class.java).takeIf { it.isNotEmpty() }?.let { manager.updateAppWidget(it, today(context, true)) }
        ids(BarWidget::class.java).takeIf { it.isNotEmpty() }?.let { manager.updateAppWidget(it, bar(context)) }
        ids(AddWidget::class.java).takeIf { it.isNotEmpty() }?.let { manager.updateAppWidget(it, add(context)) }
    }

    private fun broadcast(context: Context, action: String, code: Int, task: String? = null) =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, ShadeReceiver::class.java).setAction(action).apply { task?.let { putExtra(EXTRA_TASK, it) } },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun app(context: Context, action: String? = null) = PendingIntent.getActivity(
        context, (action ?: "").hashCode(),
        Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun timer(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_timer)
        val timer = Sync.timer.value
        val now = System.currentTimeMillis() + Sync.offsetMs
        views.setOnClickPendingIntent(R.id.root, app(context))
        views.setOnClickPendingIntent(R.id.toggle, broadcast(context, Shade.ACTION_TIMER, 30))
        views.setOnClickPendingIntent(R.id.skip, broadcast(context, Shade.ACTION_SKIP, 31))
        val running = timer?.running == true && timer.endsAtMs != null
        views.setTextViewText(R.id.phase, when {
            timer == null || timer.phase == "idle" -> context.getString(R.string.phase_idle)
            running -> Shade.phaseName(context, timer.phase)
            else -> context.getString(R.string.shade_timer_paused, Shade.phaseName(context, timer.phase))
        })
        views.setImageViewResource(R.id.toggle, if (running) R.drawable.ic_pause else R.drawable.ic_play)
        views.setViewVisibility(R.id.skip, if (timer == null || timer.phase == "idle") View.GONE else View.VISIBLE)
        if (running) {
            // The widget counts down by itself, from the phone's boot clock: nothing redrawn each second.
            val left = (timer!!.endsAtMs!! - now).coerceAtLeast(0)
            views.setChronometer(R.id.clock, SystemClock.elapsedRealtime() + left, null, true)
            views.setChronometerCountDown(R.id.clock, true)
            views.setViewVisibility(R.id.clock, View.VISIBLE)
            views.setViewVisibility(R.id.still, View.GONE)
        } else {
            views.setChronometer(R.id.clock, SystemClock.elapsedRealtime(), null, false)
            views.setTextViewText(R.id.still, clock(timer?.left(Sync.offsetMs) ?: (25 * 60_000L)))
            views.setViewVisibility(R.id.clock, View.GONE)
            views.setViewVisibility(R.id.still, View.VISIBLE)
        }
        return views
    }

    /**
     * Today on the home screen: what the person put in My day, then what is late or due today; the circle completes
     * a task, its title opens it in the app, + starts a new one with the keyboard up.
     */
    private fun today(context: Context, light: Boolean): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_today)
        val ink = if (light) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt()
        val soft = if (light) 0x991C1C1E.toInt() else 0x99FFFFFF.toInt()
        views.setInt(R.id.root, "setBackgroundResource", if (light) R.drawable.widget_bg_light else R.drawable.widget_bg)
        views.setTextColor(R.id.heading, ink)
        views.setTextColor(R.id.date, soft)
        views.setTextColor(R.id.empty, soft)
        val date = java.time.LocalDate.now()
        val locale = context.resources.configuration.locales[0]
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
        views.setTextViewText(R.id.date, java.time.format.DateTimeFormatter.ofPattern(pattern, locale).format(date)
            .replaceFirstChar { it.titlecase(locale) })
        views.setOnClickPendingIntent(R.id.head, app(context))
        views.setOnClickPendingIntent(R.id.add, app(context, MainActivity.ACTION_NEW_TASK))
        views.removeAllViews(R.id.rows)
        val shown = todayTasks(date)
        val lists = Sync.lists.value
        for ((index, task) in shown.take(ROWS).withIndex()) {
            val row = RemoteViews(context.packageName, R.layout.widget_today_row)
            row.setTextViewText(R.id.title, task.title)
            row.setTextColor(R.id.title, ink)
            val list = TaskViews.listOf(task, lists)?.name
            val late = task.dueDate?.let(TaskFields::dateOf)?.isBefore(date) == true
            val due = task.dueDate?.let(TaskFields::dateOf)?.let { day ->
                val time = task.dueTime?.let(TaskFields::timeOf)
                val dayWord = when (day) {
                    date -> context.getString(R.string.pl_today)
                    date.minusDays(1) -> context.getString(R.string.pl_yesterday)
                    else -> java.time.format.DateTimeFormatter.ofPattern(
                        android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMM"), locale).format(day)
                }
                if (time == null) dayWord else "$dayWord ${android.text.format.DateFormat.getTimeFormat(context)
                    .format(java.util.Date(TaskFields.moment(task.dueDate, task.dueTime) ?: 0))}"
            }
            val meta = listOfNotNull(due, list).joinToString(" · ")
            row.setTextViewText(R.id.meta, meta)
            row.setTextColor(R.id.meta, if (late) 0xFFFF453A.toInt() else soft)
            row.setViewVisibility(R.id.meta, if (meta.isEmpty()) View.GONE else View.VISIBLE)
            row.setOnClickPendingIntent(R.id.check, broadcast(context, ACTION_TOGGLE_TASK, 40 + index, task.id))
            row.setOnClickPendingIntent(R.id.open, PendingIntent.getActivity(
                context, 60 + index,
                Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_TASK).putExtra("task", task.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ))
            views.addView(R.id.rows, row)
        }
        views.setViewVisibility(R.id.empty, if (shown.isEmpty()) View.VISIBLE else View.GONE)
        val more = shown.size - ROWS
        views.setViewVisibility(R.id.more, if (more > 0) View.VISIBLE else View.GONE)
        if (more > 0) {
            views.setTextViewText(R.id.more, context.getString(R.string.widget_more, more))
            views.setOnClickPendingIntent(R.id.more, app(context))
        }
        return views
    }

    private const val ROWS = 6

    /** My day first (as the person ordered nothing else), then the late and today's, each once. */
    internal fun todayTasks(today: java.time.LocalDate): List<Sync.Task> {
        val tasks = Sync.tasks.value.map { Sync.plannerTask(it) }
        val mine = TaskViews.myDay(tasks, today, false)
        val due = tasks.filter { task ->
            !task.done && task !in mine && task.dueDate?.let(TaskFields::dateOf)?.let { !it.isAfter(today) } == true
        }.sortedWith(compareBy({ it.dueDate }, { it.dueTime ?: "99" }))
        return mine + due
    }

    /** The quick entry: a tap opens Today with the keyboard up; it says how many are for today. */
    private fun bar(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_bar)
        views.setOnClickPendingIntent(R.id.root, app(context, MainActivity.ACTION_NEW_TASK))
        val count = todayTasks(java.time.LocalDate.now()).size
        views.setTextViewText(R.id.count, if (count > 0) context.getString(R.string.widget_today_count, count) else "")
        return views
    }

    private fun add(context: Context): RemoteViews = RemoteViews(context.packageName, R.layout.widget_add).apply {
        setOnClickPendingIntent(R.id.root, app(context, MainActivity.ACTION_NEW_TASK))
    }

    private fun clock(ms: Long): String {
        val seconds = (ms + 999) / 1000
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }
}

/** The shared timer on the home screen. */
class TimerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Sync.warm(context)
        if (Hub.configured(context) && Hub.on(context)) LinkService.start(context)
        Widgets.refresh(context)
    }
}

/** Today on the home screen, on dark glass: a tap on the circle marks one done. */
class TasksWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Sync.warm(context)
        if (Hub.configured(context) && Hub.on(context)) LinkService.start(context)
        Widgets.refresh(context)
    }
}

/** Today on a light card. */
class TasksWidgetLight : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Sync.warm(context)
        Widgets.refresh(context)
    }
}

/** The quick entry bar (4×1). */
class BarWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Sync.warm(context)
        Widgets.refresh(context)
    }
}

/** One button for a new task (1×1). */
class AddWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.refresh(context)
}
