// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import com.ondaero.android.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode(@StringRes val label: Int) {
    Auto(R.string.pl_theme_system), Light(R.string.pl_theme_light), Dark(R.string.pl_theme_dark)
}

/** The accent: the wallpaper's (Android 12+), or one of Isle's own. */
enum class Accent(@StringRes val label: Int, val argb: Long) {
    Wallpaper(R.string.accent_wallpaper, 0xFF0A84FF),
    Blue(R.string.accent_blue, 0xFF0A84FF),
    Green(R.string.accent_green, 0xFF30D158),
    Indigo(R.string.accent_indigo, 0xFF5E5CE6),
    Orange(R.string.accent_orange, 0xFFFF9F0A),
    Pink(R.string.accent_pink, 0xFFFF375F),
    Graphite(R.string.accent_graphite, 0xFF8E8E93),
}

/** What the notification, the tiles and the long-press menu offer. */
enum class QuickAction(val key: String, @StringRes val label: Int) {
    Timer("timer", R.string.action_timer),
    Skip("skip", R.string.action_skip),
    Music("music", R.string.action_music),
    Next("next", R.string.action_next),
    Task("task", R.string.action_task),
}

/** How Ondaero looks and behaves, each part the person's to set (Settings → Appearance). */
data class Look(
    val theme: ThemeMode = ThemeMode.Auto,
    val accent: Accent = Accent.Wallpaper,
    /** How much of what is behind shows through the glass: 0 (frosted) to 1 (clear). */
    val transparency: Float = 0.45f,
    /** The blur's strength, 0 to 1 (0 to 40 dp). */
    val blur: Float = 0.6f,
    /** The size of everything: 0.85 to 1.2. */
    val scale: Float = 1f,
    /** Corner radius of cards, in dp. */
    val radius: Float = 26f,
    /** Animation speed: 0.5 (slow) to 2 (quick). */
    val speed: Float = 1f,
    val haptics: Boolean = true,
    /** Blur and the moving backdrop off: for slower phones. */
    val simple: Boolean = false,
    val actions: Set<QuickAction> = setOf(QuickAction.Timer, QuickAction.Music, QuickAction.Task),
    /** The ongoing notification shows the timer, and what plays. */
    val notifyTimer: Boolean = true,
    val notifyMusic: Boolean = true,
    /** A notification as a phase of the timer ends. */
    val phaseAlerts: Boolean = true,
) {
    val blurDp get() = blur * 40f
}

object LookStore {
    private const val PREFS = "look"
    private val _look = MutableStateFlow(Look())
    val look: StateFlow<Look> = _look
    private var loaded = false

    fun load(context: Context): Look {
        if (loaded) return _look.value
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val base = Look(simple = weak(context))
        _look.value = Look(
            theme = enumOr(prefs.getString("theme", null), base.theme),
            accent = enumOr(prefs.getString("accent", null), base.accent),
            transparency = prefs.getFloat("transparency", base.transparency),
            blur = prefs.getFloat("blur", base.blur),
            scale = prefs.getFloat("scale", base.scale),
            radius = prefs.getFloat("radius", base.radius),
            speed = prefs.getFloat("speed", base.speed),
            haptics = prefs.getBoolean("haptics", base.haptics),
            simple = prefs.getBoolean("simple", base.simple),
            actions = prefs.getStringSet("actions", null)
                ?.mapNotNull { key -> QuickAction.entries.firstOrNull { it.key == key } }?.toSet()
                ?: base.actions,
            notifyTimer = prefs.getBoolean("notify_timer", base.notifyTimer),
            notifyMusic = prefs.getBoolean("notify_music", base.notifyMusic),
            phaseAlerts = prefs.getBoolean("phase_alerts", base.phaseAlerts),
        )
        loaded = true
        return _look.value
    }

    /** The look as the shared settings carry it (the same on each of the person's phones). */
    fun json(look: Look): String = org.json.JSONObject()
        .put("theme", look.theme.name).put("accent", look.accent.name)
        .put("transparency", look.transparency.toDouble()).put("blur", look.blur.toDouble())
        .put("scale", look.scale.toDouble()).put("radius", look.radius.toDouble()).put("speed", look.speed.toDouble())
        .put("haptics", look.haptics).put("actions", org.json.JSONArray(look.actions.map { it.key }.sorted()))
        .toString()

    /** Another phone's look, taken (its own "simple effects" and notifications stay this phone's). */
    fun take(context: Context, text: String) {
        val json = try { org.json.JSONObject(text) } catch (error: Exception) { return }
        load(context)
        if (json(_look.value) == text) return
        val actions = json.optJSONArray("actions")
        update(context, tell = false) { look ->
            look.copy(
                theme = enumOr(json.optString("theme"), look.theme),
                accent = enumOr(json.optString("accent"), look.accent),
                transparency = json.optDouble("transparency", look.transparency.toDouble()).toFloat(),
                blur = json.optDouble("blur", look.blur.toDouble()).toFloat(),
                scale = json.optDouble("scale", look.scale.toDouble()).toFloat(),
                radius = json.optDouble("radius", look.radius.toDouble()).toFloat(),
                speed = json.optDouble("speed", look.speed.toDouble()).toFloat(),
                haptics = json.optBoolean("haptics", look.haptics),
                actions = actions?.let { array ->
                    (0 until array.length()).mapNotNull { index ->
                        QuickAction.entries.firstOrNull { it.key == array.optString(index) }
                    }.toSet()
                } ?: look.actions,
            )
        }
    }

    /** Told as the look changes here (the shared settings carry it to the person's other phones). */
    @Volatile var onChange: ((String) -> Unit)? = null

    fun update(context: Context, tell: Boolean = true, change: (Look) -> Look) {
        load(context)
        val before = json(_look.value)
        val look = change(_look.value)
        _look.value = look
        if (tell && json(look) != before) onChange?.invoke(json(look))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("theme", look.theme.name)
            .putString("accent", look.accent.name)
            .putFloat("transparency", look.transparency)
            .putFloat("blur", look.blur)
            .putFloat("scale", look.scale)
            .putFloat("radius", look.radius)
            .putFloat("speed", look.speed)
            .putBoolean("haptics", look.haptics)
            .putBoolean("simple", look.simple)
            .putStringSet("actions", look.actions.map { it.key }.toSet())
            .putBoolean("notify_timer", look.notifyTimer)
            .putBoolean("notify_music", look.notifyMusic)
            .putBoolean("phase_alerts", look.phaseAlerts)
            .apply()
    }

    /** Back to how Ondaero comes. */
    fun reset(context: Context) = update(context) { Look(simple = weak(context)) }

    /** A phone better spared blur: little memory, or before Android 12 (no RenderEffect). */
    fun weak(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(ActivityManager::class.java).isLowRamDevice

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback
}
