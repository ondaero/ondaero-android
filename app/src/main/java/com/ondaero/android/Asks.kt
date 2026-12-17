// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.telecom.TelecomManager
import android.util.Log
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * What the computers ask of the phone beyond declining a call and ringing: answer or quieten a call, reply to a
 * message, take a link, text or file; and the phone keeping quiet while the shared timer is on a focus.
 */
object Asks {
    private const val TAG = "Ondaero"

    /** The ringer the phone quietened for a call, put back once it ends. */
    private var muted = false

    /** The interruption filter as it was before a focus, put back after it (only if the phone set it). */
    private var quietFrom: Int? = null

    fun asked(context: Context, name: String, args: JSONObject, ringing: Boolean): Boolean {
        when (name) {
            "answer" -> answer(context, ringing)
            "silence" -> silence(context)
            "reply" -> NoteListener.reply(args.optString("key"), args.optString("text"))
            "open" -> took(context, "Ссылка от «${from(args)}»", args.optString("url"), open = args.optString("url"))
            "clip" -> clip(context, args.optString("text"), from(args))
            "file" -> download(context, args.optString("id"), args.optString("name"), from(args))
            else -> return false
        }
        return true
    }

    /** The call ringing answered: the phone's own (Android lets an app do that), or a messenger's by its button. */
    private fun answer(context: Context, ringing: Boolean) {
        if (ringing && context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            try {
                @Suppress("DEPRECATION")
                context.getSystemService(TelecomManager::class.java).acceptRingingCall()
                return
            } catch (error: Exception) {
                Log.w(TAG, "accept: ${error.message}")
            }
        }
        NoteListener.answerCall()
    }

    /** The ringing quietened, the call still ringing on: the ringer muted until the call ends. */
    private fun silence(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java)
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_MUTE, 0)
            muted = true
        } catch (error: SecurityException) {
            Log.w(TAG, "silence: ${error.message}")
        }
    }

    /** A call ended: the ringer as it was. */
    fun callEnded(context: Context) {
        if (!muted) return
        muted = false
        try {
            context.getSystemService(AudioManager::class.java)
                .adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_UNMUTE, 0)
        } catch (error: SecurityException) {
            Log.w(TAG, "unmute: ${error.message}")
        }
    }

    /** Text from a computer: on the clipboard at once (Android lets an app write it, not read it, from behind). */
    private fun from(args: JSONObject) = args.optString("_from").ifEmpty { "компьютера" }

    private fun clip(context: Context, text: String, from: String) {
        if (text.isEmpty()) return
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Ondaero", text))
        took(context, "Текст от «$from» — в буфере обмена", text.take(200), open = text.takeIf { link(it) })
    }

    /** A note of what came; a link opens from it (an app behind can't open one by itself). */
    private fun took(context: Context, title: String, text: String, open: String? = null) {
        val tap = open?.let {
            PendingIntent.getActivity(context, it.hashCode(), Intent(Intent.ACTION_VIEW, Uri.parse(it))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        }
        Shade.note(context, title, text, Shade.SHARE_CHANNEL, tap)
    }

    /**
     * A file from a computer, into Downloads. Fetched here, not by Android's downloader: only this app checks that
     * the hub is the paired one (its pinned certificate).
     */
    private fun download(context: Context, id: String, name: String, from: String) {
        val client = Hub.http(context) ?: return
        if (id.isEmpty()) return
        val shown = name.ifEmpty { "Файл" }
        took(context, "Файл от «$from»", "$shown · принимаю в «Загрузки»")
        Thread {
            val saved = Hub.ordered(context).firstNotNullOfOrNull { address -> fetch(context, client, address, id, name) }
            if (saved != null) {
                val open = PendingIntent.getActivity(context, saved.hashCode(),
                    Intent(Intent.ACTION_VIEW, saved).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
                Shade.note(context, "Файл от «$from» сохранён", "$shown · в «Загрузках»", Shade.SHARE_CHANNEL, open)
            } else {
                Shade.note(context, "Файл от «$from» не принят", "$shown · попробуйте отправить ещё раз",
                    Shade.SHARE_CHANNEL)
            }
        }.start()
    }

    private fun fetch(context: Context, client: OkHttpClient, address: String, id: String, name: String): Uri? {
        val resolver = context.contentResolver
        var made: Uri? = null
        return try {
            val request = Request.Builder().url("$address/v1/files/${Uri.encode(id)}")
                .header("Authorization", "Bearer ${Hub.deviceToken(context)}").build()
            client.newBuilder().readTimeout(60, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName(name))
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                made = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(made!!)?.use { out -> response.body?.byteStream()?.copyTo(out) }
                resolver.update(made!!, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                made
            }
        } catch (error: Exception) {
            Log.w(TAG, "download: ${error.message}")
            made?.let { runCatching { resolver.delete(it, null, null) } }
            null
        }
    }

    fun safeName(name: String) = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().ifEmpty { "file" }
        .take(120)

    fun link(text: String) = Regex("^https?://\\S+$").matches(text.trim())

    /** Whether the phone may switch Do Not Disturb (the person allowed it once, in the settings). */
    fun canQuiet(context: Context) =
        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    /** The shared timer's focus began or ended: Do Not Disturb on or back, if the person wants it so. */
    fun focus(context: Context, on: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.isNotificationPolicyAccessGranted) return
        try {
            if (on && quietFrom == null) {
                val now = manager.currentInterruptionFilter
                // Already quiet by the person's own wish: left as it is, and not put back later.
                if (now != NotificationManager.INTERRUPTION_FILTER_ALL) return
                quietFrom = now
                manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            } else if (!on) {
                quietFrom?.let { manager.setInterruptionFilter(it) }
                quietFrom = null
            }
        } catch (error: SecurityException) {
            Log.w(TAG, "quiet: ${error.message}")
        }
    }
}
