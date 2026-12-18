// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Files sent to and received from the other devices: each one's way, its progress while it goes (a bar in the shade
 * and on Home), and the last ones kept in transfers.json. As the computers' transfers.
 */
object Transfers {
    const val KEPT = 30
    private const val FILE = "transfers.json"
    /** The shade's bar is redrawn at most this often. */
    private const val TICK_MS = 300L

    enum class Way { Out, In }
    enum class State { Going, Done, Failed }

    data class Transfer(
        val key: Long,
        val way: Way,
        val name: String,
        val peer: String,
        val size: Long,
        val done: Long = 0,
        val state: State = State.Going,
        /** Where a received file was saved (a content URI). */
        val uri: String = "",
        /** When it started, in ms since 1970. */
        val at: Long = System.currentTimeMillis(),
        /** Bytes a second, while it goes. */
        val rate: Double = 0.0,
    ) {
        val fraction: Float
            get() = when {
                state == State.Done -> 1f
                size <= 0 -> 0f
                else -> (done.toFloat() / size).coerceIn(0f, 1f)
            }
        val percent: Int get() = (fraction * 100).toInt()
    }

    private val _list = MutableStateFlow<List<Transfer>>(emptyList())
    val list: StateFlow<List<Transfer>> = _list
    private var loaded = false
    private val next = AtomicLong(System.currentTimeMillis())

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val text = runCatching { File(context.filesDir, FILE).readText() }.getOrNull() ?: return
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return
        _list.value = (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                Transfer(
                    key = o.getLong("key"),
                    way = if (o.optString("way") == "in") Way.In else Way.Out,
                    name = o.optString("name"),
                    peer = o.optString("peer"),
                    size = o.optLong("size"),
                    done = o.optLong("done"),
                    // One still going when the app stopped did not finish.
                    state = when (o.optString("state")) {
                        "done" -> State.Done
                        else -> State.Failed
                    },
                    uri = o.optString("uri"),
                    at = o.optLong("at"),
                )
            }.getOrNull()
        }.take(KEPT)
    }

    private fun save(context: Context) {
        val array = JSONArray()
        _list.value.forEach { t ->
            array.put(JSONObject().put("key", t.key).put("way", if (t.way == Way.In) "in" else "out")
                .put("name", t.name).put("peer", t.peer).put("size", t.size).put("done", t.done)
                .put("state", t.state.name.lowercase()).put("uri", t.uri).put("at", t.at))
        }
        runCatching { File(context.filesDir, FILE).writeText(array.toString()) }
    }

    @Synchronized
    private fun put(transfer: Transfer) {
        val rest = _list.value.filter { it.key != transfer.key }
        val at = _list.value.indexOfFirst { it.key == transfer.key }
        _list.value = if (at < 0) (listOf(transfer) + rest).take(KEPT)
        else _list.value.map { if (it.key == transfer.key) transfer else it }
    }

    /** A new transfer; it goes. Shown in the shade with its bar. */
    fun start(context: Context, way: Way, name: String, peer: String, size: Long): Transfer {
        load(context)
        val transfer = Transfer(next.getAndIncrement(), way, name, peer, size)
        put(transfer)
        shade(context, transfer)
        return transfer
    }

    /**
     * What tells how far `transfer` is: `(done, size)` as bytes go, at most every TICK_MS (the shade's bar and
     * Home's card).
     */
    fun reporter(context: Context, transfer: Transfer): (Long, Long) -> Unit {
        val started = System.currentTimeMillis()
        var told = 0L
        return { done, size ->
            val now = System.currentTimeMillis()
            if (now - told >= TICK_MS || done >= size && size > 0) {
                told = now
                val seconds = (now - started) / 1000.0
                val current = _list.value.firstOrNull { it.key == transfer.key } ?: transfer
                val updated = current.copy(done = done, size = maxOf(size, done),
                    rate = if (seconds > 0.3) done / seconds else 0.0)
                put(updated)
                shade(context, updated)
            }
        }
    }

    /** `transfer` ended: `ok`, and where a received file was saved. */
    fun finish(context: Context, transfer: Transfer, ok: Boolean, uri: Uri? = null, size: Long? = null) {
        val current = _list.value.firstOrNull { it.key == transfer.key } ?: transfer
        val ended = current.copy(
            state = if (ok) State.Done else State.Failed,
            size = size ?: current.size,
            done = if (ok) size ?: current.size else current.done,
            uri = uri?.toString() ?: "",
            rate = 0.0,
        )
        put(ended)
        save(context)
        shade(context, ended)
    }

    /** Only those still going stay. */
    fun clear(context: Context) {
        _list.value = _list.value.filter { it.state == State.Going }
        save(context)
    }

    /** A received file opened in the app that takes its type. */
    fun open(context: Context, transfer: Transfer) {
        if (transfer.uri.isEmpty()) return
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(transfer.uri))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Its note in the shade: a bar while it goes (not dismissable), then how it ended (tapped, a received file opens). */
    private fun shade(context: Context, transfer: Transfer) {
        val out = transfer.way == Way.Out
        val builder = Notification.Builder(context, Shade.SHARE_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setOnlyAlertOnce(true)
        when (transfer.state) {
            State.Going -> builder
                .setContentTitle(context.getString(if (out) R.string.transfer_sending else R.string.transfer_receiving,
                    transfer.peer))
                .setContentText("${transfer.name} · ${progressText(context, transfer)}")
                .setProgress(100, transfer.percent, transfer.size <= 0)
                .setOngoing(true)
            State.Done -> builder
                .setContentTitle(context.getString(if (out) R.string.transfer_sent else R.string.transfer_received,
                    transfer.peer))
                .setContentText("${transfer.name} · ${sizeText(transfer.size)}")
                .setAutoCancel(true)
            State.Failed -> builder
                .setContentTitle(context.getString(if (out) R.string.transfer_not_sent else R.string.transfer_not_received,
                    transfer.peer))
                .setContentText(transfer.name)
                .setAutoCancel(true)
        }
        val tap = if (!out && transfer.state == State.Done && transfer.uri.isNotEmpty()) {
            Intent(Intent.ACTION_VIEW, Uri.parse(transfer.uri))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(context, MainActivity::class.java)
        }
        builder.setContentIntent(PendingIntent.getActivity(context, transfer.key.toInt(), tap,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        try {
            context.getSystemService(NotificationManager::class.java)
                .notify(5000 + (transfer.key and 0xFFFF).toInt(), builder.build())
        } catch (error: SecurityException) {
            // Notifications not allowed.
        }
    }

    /** A size as people read it: "512 B", "3.4 KB", "12 MB", "1.2 GB". */
    fun sizeText(bytes: Long): String {
        if (bytes < 1000) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes / 1000.0
        var unit = 0
        while (value >= 1000 && unit < units.size - 1) {
            value /= 1000
            unit++
        }
        return if (value < 10) "%.1f %s".format(java.util.Locale.ROOT, value, units[unit])
        else "%.0f %s".format(java.util.Locale.ROOT, value, units[unit])
    }

    /** "3.4 MB of 12 MB · 2.1 MB/s", while it goes. */
    fun progressText(context: Context, transfer: Transfer): String {
        val of = context.getString(R.string.transfer_of, sizeText(transfer.done), sizeText(transfer.size))
        return if (transfer.rate >= 1) "$of · ${sizeText(transfer.rate.toLong())}/s" else of
    }
}
