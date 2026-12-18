// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

internal fun phoneTasks(tasks: List<Sync.Task>, me: String?) = tasks.filter {
    !it.done && "ondaero-phone" in it.tags && "ondaero-pc" !in it.tags &&
        (it.assigneeIds.isEmpty() || (me != null && me in it.assigneeIds))
}

/** Lives only while the user has enabled the foreground link service. */
internal class UnlockTasks(private val context: Context) : BroadcastReceiver() {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val ids = mutableSetOf<String>()
    private var pill: TextView? = null
    private val queue = mutableListOf<Sync.Task>()

    override fun onReceive(context: Context, intent: Intent) {
        clear()
        if (intent.action != Intent.ACTION_USER_PRESENT) return
        queue.addAll(phoneTasks(Sync.tasks.value, Sync.person.value?.id))
        showNext()
    }

    private fun showNext() {
        hide()
        if (context.getSystemService(KeyguardManager::class.java).isDeviceLocked) return
        while (queue.isNotEmpty()) {
            val task = queue.first()
            if (Settings.canDrawOverlays(context) && runCatching { showPill(task) }.isSuccess) return
            Alarms.show(context, task.id, context.getString(R.string.note_reminder), task.title, unlock = true)
            ids.add(task.id)
            queue.removeAt(0)
        }
    }

    private fun showPill(task: Sync.Task) {
        val scale = context.resources.displayMetrics.density
        fun dp(n: Int) = (scale * n).toInt()
        val view = TextView(context).apply {
            text = "✓   " + task.title + if (queue.size > 1) "   +${queue.size - 1}" else ""
            setTextColor(android.graphics.Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = (context.resources.displayMetrics.widthPixels - dp(32)).coerceAtLeast(dp(120))
            setPadding(dp(22), dp(14), dp(22), dp(14))
            background = GradientDrawable().apply {
                setColor(0xff15161c.toInt())
                cornerRadius = dp(32).toFloat()
                setStroke(dp(1), 0xff898fff.toInt())
            }
            setOnClickListener {
                clear()
                context.startActivity(Intent(context, MainActivity::class.java)
                    .setAction(MainActivity.ACTION_OPEN_TASK).putExtra("task", task.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }
        val params = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(10) }
        wm.addView(view, params)
        pill = view
        handler.postDelayed({ queue.removeAt(0); showNext() }, 8000)
    }

    fun prune(active: List<Sync.Task>) {
        val byId = active.associateBy { it.id }
        val head = queue.firstOrNull()
        val remaining = queue.mapNotNull { byId[it.id] }
        queue.clear()
        queue.addAll(remaining)
        if (head != queue.firstOrNull()) showNext()
        ids.filterNot { it in byId }.forEach { notifications.cancel("unlock", it.hashCode()); ids.remove(it) }
    }

    private fun hide() {
        handler.removeCallbacksAndMessages(null)
        pill?.let { runCatching { wm.removeViewImmediate(it) } }
        pill = null
    }

    fun clear() {
        hide()
        queue.clear()
        ids.forEach { notifications.cancel("unlock", it.hashCode()) }
        ids.clear()
    }
}
