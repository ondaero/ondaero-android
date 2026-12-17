// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context

/**
 * Where the "Ondaero account" card signs in: [Onboarding.CLOUD_HUB], or in a debug build a URL of one's own (the
 * hidden debug setting, a long press on the version in Settings), with plain http to a hub on the LAN only when
 * the debug switch says so. A release build never reads either setting.
 */
object CloudSettings {
    private const val URL = "debug_cloud_url"
    private const val LAN = "debug_cloud_lan"

    /** The debug build's own cloud URL, as typed; null in a release build or with none. */
    fun override(context: Context): String? =
        if (!BuildConfig.DEBUG) null else Hub.prefs(context).getString(URL, null)?.trim()?.ifEmpty { null }

    /** A debug build may reach a hub on the LAN over plain http. */
    fun allowLan(context: Context): Boolean = BuildConfig.DEBUG && Hub.prefs(context).getBoolean(LAN, false)

    /** The cloud hub's origin to sign in at: the debug URL when it is one, else Ondaero's own. */
    fun origin(context: Context): String =
        override(context)?.let { Cloud.origin(it, BuildConfig.DEBUG, allowLan(context)) } ?: Onboarding.CLOUD_ORIGIN

    /** Whether the "Ondaero account" card signs in (see [Cloud.ready]). */
    fun ready(context: Context): Boolean = Cloud.ready(Onboarding.CLOUD_READY, BuildConfig.DEBUG, override(context))

    /** Saves the debug settings; false when the URL is not one the debug build may use. */
    fun save(context: Context, url: String, lan: Boolean): Boolean {
        if (!BuildConfig.DEBUG) return false
        val text = url.trim()
        if (text.isNotEmpty() && Cloud.origin(text, true, lan) == null) return false
        Hub.prefs(context).edit().putString(URL, text).putBoolean(LAN, lan).apply()
        return true
    }
}
