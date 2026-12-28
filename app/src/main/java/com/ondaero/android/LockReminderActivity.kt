// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.Activity
import android.content.Intent
import android.view.WindowInsets
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout

/** Only the reminder is visible until the owner authenticates to open or complete a task. */
class LockReminderActivity : Activity() {
    var taskKey: String? = null
        private set
    private val timeout = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showCard(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showCard(intent)
    }

    private fun showCard(intent: Intent) {
        val id = intent.getStringExtra("task") ?: return finish()
        val card = ReminderCards.attach(this, id) ?: return finish()
        finishingChecklist = false
        taskKey = id
        val frame = FrameLayout(this).apply {
            addView(card, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
            if (android.os.Build.VERSION.SDK_INT >= 35) setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(frame)
        resetTimeout()
    }

    private var finishingChecklist = false

    fun finishChecklist() {
        if (finishingChecklist) return
        resetTimeout(12_000)
        finishingChecklist = true
    }

    fun resetTimeout(delay: Long = 30_000) {
        if (finishingChecklist) return
        window.decorView.removeCallbacks(timeout)
        window.decorView.postDelayed(timeout, delay)
    }

    // Android may stop and resume this activity as it wakes. The timeout and the screen-off
    // receiver close the card, so the initial stop must not dismiss it before the first draw.
    override fun onDestroy() {
        window.decorView.removeCallbacks(timeout)
        ReminderCards.detach(this)
        super.onDestroy()
    }
}
