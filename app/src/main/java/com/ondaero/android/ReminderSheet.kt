// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.content.res.ColorStateList
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.ondaero.android.ui.LookStore
import com.ondaero.android.ui.reminderPalette
import java.time.ZonedDateTime
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Shared layout for a reminder over an app and on the lock screen. */
internal class ReminderSheet(
    context: Context,
    title: String,
    private val checklist: Sync.Task?,
    private val restricted: Boolean,
    initiallyExpanded: Boolean,
    private val onExpansion: (Boolean) -> Unit,
    private val onOpen: () -> Unit,
    private val onDismiss: () -> Unit,
    private val onDone: (() -> Unit)?,
    private val onSnooze: (Snooze) -> Unit,
    private val onInteraction: () -> Unit,
    private val routine: Boolean = false,
    private val delayRoutine: (() -> Unit)? = null,
) : LinearLayout(context) {
    enum class Snooze { Quarter, Hour, ThreeHours, Tomorrow, Custom }
    private enum class Icon { Close, Bell, Check, Clock, Chevron }
    private val look = LookStore.load(context)
    private val palette = reminderPalette(context, look)
    private val surface = palette.glass.toArgb()
    private val textColor = palette.text.toArgb()
    private val secondary = palette.secondary.toArgb()
    private val accent = palette.accent.toArgb()
    private val tint = ColorUtils.blendARGB(surface, accent, if (palette.dark) .18f else .11f)
    private val neutral = ColorUtils.blendARGB(surface, textColor, .06f)
    private val accentInk = if (ColorUtils.calculateContrast(accent, tint) >= 4.5) accent else textColor
    private val onAccent = if (ColorUtils.calculateContrast(Color.WHITE, accent) >= 4.5)
        Color.WHITE else Color.BLACK
    private val actions = LinearLayout(context).apply { orientation = VERTICAL }
    private var choosing = false
    private var completed = false
    private val owner = Sync.person.value?.id

    private fun visibleChecklist(task: Sync.Task, person: String?) =
        owner == person && Alarms.assigned(task, person) &&
            (!task.done || restricted && task.subtasks.isNotEmpty() && Alarms.editable(task))
    private var watch: Job? = null
    private val steps = LinearLayout(context).apply { orientation = VERTICAL }
    private var expanded = initiallyExpanded
    private val count = label("", 14f, accentInk)
    private val toggle = LinearLayout(context)
    private val arrow = symbol(Icon.Chevron, accentInk)
    private lateinit var stepList: ScrollView
    private val shortScreen = resources.configuration.screenHeightDp < 540
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()

    private fun rounded(fill: Int, radius: Float = look.radius * .55f) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius * resources.displayMetrics.density
    }

    private fun ripple(fill: Int) = RippleDrawable(
        ColorStateList.valueOf(ColorUtils.setAlphaComponent(textColor, 36)), rounded(fill), null)

    private fun label(value: String, size: Float, ink: Int) = TextView(context).apply {
        text = value
        textSize = size * look.scale
        setTextColor(ink)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = minOf(dp(500), MeasureSpec.getSize(widthMeasureSpec))
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.BOTTOM
        // Only the card and its shadow occupy the overlay. Leave the wallpaper unobscured.
        setPadding(dp(12), dp(12), dp(12), dp(12))
        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            background = rounded(surface, look.radius).apply {
                setStroke(dp(1), palette.rim.toArgb())
            }
            elevation = dp(6).toFloat()
            setPadding(dp(16), dp(4), dp(16), dp(16))
        }
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(symbol(Icon.Bell, accentInk).apply { background = rounded(tint, 12f) }, dp(34), dp(34))
            addView(label(context.getString(if (routine) R.string.rt_title else R.string.pl_sheet_heading), 14f, accentInk).apply {
                setPadding(dp(10), 0, 0, 0)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LayoutParams(0, -2, 1f))
            addView(symbol(Icon.Close, secondary).apply {
                background = ripple(surface)
                contentDescription = context.getString(R.string.pl_sheet_dismiss)
                isFocusable = true
                setOnClickListener { onDismiss() }
            }, dp(48), dp(48))
        }
        body.addView(header, -1, -2)
        body.addView(label(title, 21f, textColor).apply {
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(8))
            minimumHeight = dp(48)
            maxLines = if (shortScreen) 1 else 3
            ellipsize = TextUtils.TruncateAt.END
            background = ripple(surface)
            setOnClickListener { if (choosing) showActions() else onOpen() }
        }, -1, -2)
        if (checklist != null) {
            stepList = object : ScrollView(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val cap = minOf(dp(244), resources.displayMetrics.heightPixels / 3)
                    val max = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED)
                        cap else minOf(cap, MeasureSpec.getSize(heightMeasureSpec))
                    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST))
                }
            }.apply {
                background = rounded(neutral)
                addView(steps, -1, -2)
                setOnScrollChangeListener { _, _, _, _, _ -> onInteraction() }
            }
            toggle.apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                background = ripple(surface)
                isFocusable = true
                accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
                setPadding(dp(2), 0, dp(10), 0)
                addView(count, LayoutParams(0, -2, 1f))
                addView(arrow, dp(24), dp(24))
                setOnClickListener {
                    onInteraction()
                    expanded = !expanded
                    onExpansion(expanded)
                    updateExpansion()
                }
            }
            body.addView(toggle, -1, -2)
            body.addView(stepList, LayoutParams(-1, -2, 1f))
            renderSteps(checklist.subtasks, Alarms.editable(checklist))
        }
        body.addView(actions, -1, -2)
        addView(body, -1, -2)
        showActions()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val task = checklist ?: return
        watch = CoroutineScope(Dispatchers.Main.immediate).launch {
            combine(Sync.tasks, Sync.lists, Sync.spaces, Sync.person, TaskPrefs.prefs) { tasks, lists, spaces, me, prefs ->
                val latest = tasks.firstOrNull { it.id == task.id && visibleChecklist(it, me?.id) }
                if (latest == null || !prefs.showChecklist(restricted)) null
                else latest to (TeamWire.spaceOf(latest, lists, spaces)?.role != "viewer")
            }.combine(ReminderSteps.pending) { state, pending ->
                if (state == null) null else {
                    val edits = pending.filter { it.task == task.id && it.owner == Sync.person.value?.id }
                    val items = state.first.subtasks.map { step ->
                        val edit = edits.firstOrNull { it.step == step.id }
                        if (edit == null) step else step.copy(done = edit.checked)
                    }
                    Triple(items, state.second, state.first.done)
                }
            }.collect { state ->
                if (state == null) {
                    renderSteps(emptyList(), false)
                    if (completed) onDismiss()
                } else {
                    if (completed != state.third) {
                        completed = state.third
                        if (completed) {
                            choosing = false
                            actions.removeAllViews()
                            actions.addView(label(context.getString(R.string.pl_step_completed), 14f, secondary).apply {
                                gravity = Gravity.CENTER
                                minimumHeight = dp(48)
                            }, -1, -2)
                        } else showActions()
                    }
                    renderSteps(state.first, state.second)
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        watch?.cancel()
        watch = null
        super.onDetachedFromWindow()
    }

    private fun updateExpansion() {
        stepList.visibility = if (expanded && toggle.visibility == VISIBLE) VISIBLE else GONE
        arrow.rotation = if (expanded) 180f else 0f
        val label = if (expanded) R.string.pl_hide_steps else R.string.pl_show_steps
        toggle.contentDescription = "${count.text}. ${context.getString(label)}"
    }

    private fun renderSteps(items: List<Sync.Subtask>, editable: Boolean) {
        toggle.visibility = if (items.isEmpty()) GONE else VISIBLE
        count.text = context.getString(R.string.pl_subtasks_count, items.count { it.done }, items.size)
        updateExpansion()
        // Keep the same views when a checkbox changes, preserving scroll and accessibility focus.
        if (steps.childCount != items.size || items.indices.any { steps.getChildAt(it).tag != items[it].id }) {
            steps.removeAllViews()
            items.forEachIndexed { index, step ->
                val box = CheckBox(context).apply {
                    tag = step.id
                    minHeight = dp(48)
                    textSize = 16f * look.scale
                    background = ripple(neutral)
                    buttonTintList = ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                        intArrayOf(accent, secondary))
                    setPadding(dp(8), dp(6), dp(12), dp(6))
                    setOnClickListener {
                        onInteraction()
                        val task = Sync.tasks.value.firstOrNull {
                            it.id == checklist?.id && visibleChecklist(it, Sync.person.value?.id)
                        }
                        if (task == null || !TaskPrefs.prefs.value.showChecklist(restricted) || !Alarms.editable(task)) {
                            renderSteps(emptyList(), false)
                            return@setOnClickListener
                        }
                        if (look.haptics) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        val checked = isChecked
                        android.util.Log.i("Ondaero", "step tap ${task.id.take(8)} row=$index checked=$checked locked=$restricted")
                        Sync.markReminderStep(task, step.id, checked)
                    }
                }
                steps.addView(box, LayoutParams(-1, -2).apply { marginStart = dp(6); marginEnd = dp(6) })
            }
        }
        items.forEachIndexed { index, step ->
            val box = steps.getChildAt(index) as CheckBox
            box.isEnabled = editable
            box.text = step.title
            box.isChecked = step.done
            box.setTextColor(if (step.done) secondary else textColor)
            box.paintFlags = if (step.done) box.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                else box.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
        }
    }

    private fun row() = LinearLayout(context).also {
        actions.addView(it, LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    private fun showActions() {
        choosing = false
        actions.removeAllViews()
        val row = row()
        if (routine) {
            delayRoutine?.let { row.action(R.string.rt_later, tint, accentInk, Icon.Clock, tap = it) }
        } else row.action(R.string.pl_sheet_snooze, tint, accentInk, Icon.Clock) { showSnooze() }
        onDone?.let { row.action(R.string.pl_sheet_done, accent, onAccent, Icon.Check, tap = it) }
    }

    private fun showSnooze() {
        choosing = true
        actions.removeAllViews()
        val now = ZonedDateTime.now()
        val format = DateFormat.getTimeFormat(context)
        fun LinearLayout.choice(res: Int, option: Snooze) {
            val time = snoozeTime(option, now)?.let { format.format(Date.from(it.toInstant())) }
            action(res, tint, accentInk, detail = time) { onSnooze(option) }
        }
        row().apply {
            choice(R.string.pl_sheet_15, Snooze.Quarter)
            choice(R.string.pl_in_hour, Snooze.Hour)
            choice(R.string.pl_in_three, Snooze.ThreeHours)
        }
        row().apply {
            action(R.string.pl_back, neutral, textColor) { showActions() }
            choice(R.string.pl_remind_tomorrow, Snooze.Tomorrow)
            choice(R.string.pl_sheet_custom, Snooze.Custom)
        }
    }

    private fun LinearLayout.action(
        res: Int, fill: Int, ink: Int, icon: Icon? = null, detail: String? = null, tap: () -> Unit,
    ) {
        val name = context.getString(res)
        val item = LinearLayout(context).apply {
            orientation = if (detail == null) HORIZONTAL else VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(52)
            setPadding(dp(4), dp(6), dp(4), dp(6))
            background = ripple(fill)
            contentDescription = if (detail == null) name else "$name, $detail"
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            isFocusable = true
            setOnClickListener {
                onInteraction()
                tap()
            }
            if (icon != null && resources.configuration.screenWidthDp >= 350 &&
                resources.configuration.fontScale * look.scale <= 1.2f) {
                addView(symbol(icon, ink), LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(6) })
            }
            addView(label(name, if (choosing) 14f else 16f, ink).apply {
                gravity = Gravity.CENTER
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            if (detail != null) addView(label(detail, 13f, ink).apply {
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, 0)
            })
        }
        addView(item, LayoutParams(0, -1, 1f).apply { if (childCount > 0) marginStart = dp(8) })
    }

    private fun symbol(icon: Icon, ink: Int) = object : View(context) {
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            strokeWidth = 1.8f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }
        private val bell = Path().apply {
            moveTo(-8f, 5f)
            cubicTo(-3f, 1f, -8f, -8f, 0f, -8f)
            cubicTo(8f, -8f, 3f, 1f, 8f, 5f)
            close()
            moveTo(-1.6f, 8f)
            quadTo(0f, 10f, 1.6f, 8f)
        }
        override fun onDraw(canvas: Canvas) {
            canvas.translate(width / 2f, height / 2f)
            val scale = resources.displayMetrics.density
            canvas.scale(scale, scale)
            fun line(x: Int, y: Int, endX: Int, endY: Int) =
                canvas.drawLine(x.toFloat(), y.toFloat(), endX.toFloat(), endY.toFloat(), pen)
            when (icon) {
                Icon.Bell -> canvas.drawPath(bell, pen)
                Icon.Close -> { line(-5, -5, 5, 5); line(-5, 5, 5, -5) }
                Icon.Check -> { line(-6, 1, -2, 5); line(-2, 5, 7, -4) }
                Icon.Chevron -> {
                    line(-5, -2, 0, 3)
                    line(0, 3, 5, -2)
                }
                Icon.Clock -> {
                    canvas.drawCircle(0f, 0f, 8.5f, pen)
                    line(0, -5, 0, 0)
                    line(0, 0, 4, 2)
                }
            }
        }
    }
}

internal fun TaskPrefs.Prefs.showChecklist(restricted: Boolean) =
    !restricted || (wake && popup && lockTitle && lockSteps)

/** Change only the tapped step in the latest task. The parent and schedule are independent. */
internal fun Sync.Task.markStep(stepId: String, checked: Boolean): Sync.Task {
    if (done || subtasks.none { it.id == stepId && it.done != checked }) return this
    return copy(subtasks = subtasks.map { if (it.id == stepId) it.copy(done = checked) else it })
}
