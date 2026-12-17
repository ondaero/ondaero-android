// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * The app's own language: the phone's (the default), or one chosen in Settings → Language. On Android 13+ it is
 * the system's per-app language (also under the system's App languages), kept by the system and applied at once;
 * before that it is kept here and every screen and service of Ondaero takes it as it starts.
 */
object Language {
    enum class Choice(val tag: String) { System(""), English("en"), Russian("ru"), Ukrainian("uk") }

    private const val PREFS = "language"
    private const val KEY = "tag"

    /** The choice a list of language tags (as the system keeps them, "ru-RU,en") stands for. */
    fun choiceOf(tags: String?): Choice {
        val first = tags.orEmpty().split(',').firstOrNull()?.trim().orEmpty()
        if (first.isEmpty()) return Choice.System
        val language = first.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)
        return Choice.entries.firstOrNull { it != Choice.System && it.tag == language } ?: Choice.System
    }

    /** The tags to hand the system for a choice: none for the phone's own language. */
    fun tagsOf(choice: Choice): String = choice.tag

    fun current(context: Context): Choice =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            choiceOf(context.getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags())
        } else {
            choiceOf(prefs(context).getString(KEY, null))
        }

    /** The language changed: at once on Android 13+ (the system restarts the screens), by a restart of the screen before. */
    fun set(activity: Activity, choice: Choice) {
        prefs(activity).edit().putString(KEY, tagsOf(choice)).apply()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.getSystemService(LocaleManager::class.java)?.applicationLocales =
                LocaleList.forLanguageTags(tagsOf(choice))
        } else {
            activity.recreate()
        }
    }

    /**
     * A context in the chosen language, for an activity's or a service's `attachBaseContext` before Android 13 (the
     * system does it itself after).
     */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = prefs(base).getString(KEY, null).orEmpty()
        if (tag.isEmpty()) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
        return base.createConfigurationContext(config)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
