// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log

/**
 * Ondaero was Isle Phone (app.isle.phone), a package of its own: on Ondaero's first start, Isle Phone (0.5.1 and
 * newer, signed with the same key) hands over what it kept — the server's addresses, this phone's token, the
 * settings — and goes quiet; then Android offers to remove it. The phone stays the same device to the server.
 */
object Move {
    private const val TAG = "Ondaero"
    private const val ISLE = "app.isle.phone"
    private val PROVIDER: Uri = Uri.parse("content://$ISLE.move")

    /** Whether there is anything to take: nothing set here yet, and Isle Phone is on the phone. */
    fun needed(context: Context) = !Hub.configured(context) && installed(context) && trusted(context)

    private fun installed(context: Context) = try {
        context.packageManager.getPackageInfo(ISLE, 0)
        true
    } catch (_: Exception) {
        false
    }

    /** Only the real Isle Phone: signed with Ondaero's own key, not some app that took its name. */
    private fun trusted(context: Context) =
        context.packageManager.checkSignatures(ISLE, context.packageName) == PackageManager.SIGNATURE_MATCH

    /** Isle Phone's settings taken over; whether they were. */
    fun fromIsle(context: Context): Boolean {
        val settings = try {
            context.contentResolver.call(PROVIDER, "settings", null, null)
        } catch (error: Exception) {
            Log.w(TAG, "move: ${error.message}")
            null
        } ?: return false
        val edit = Hub.prefs(context).edit()
        for (key in settings.keySet()) {
            @Suppress("DEPRECATION")
            when (val value = settings.get(key)) {
                is String -> edit.putString(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is ArrayList<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        edit.putBoolean("on", true).commit()
        try {
            context.contentResolver.call(PROVIDER, "retire", null, null)
        } catch (error: Exception) {
            Log.w(TAG, "retire: ${error.message}")
        }
        return true
    }

    /** Android's own "remove Isle Phone?", once its settings are here. */
    fun offerRemoval(context: Context) {
        if (!installed(context)) return
        try {
            context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$ISLE")))
        } catch (error: Exception) {
            Log.w(TAG, "remove: ${error.message}")
        }
    }
}
