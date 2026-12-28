// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Only the user's intended checkbox value is queued. Never resend a stale task snapshot. */
internal object ReminderSteps {
    data class Edit(val owner: String, val task: String, val step: String, val checked: Boolean)
    enum class Result { Saved, Retry, Rejected }

    val pending = MutableStateFlow<List<Edit>>(emptyList())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serial = Mutex()
    private const val KEY = "reminder_step_changes"

    // A raw versioned server snapshot lets a tap go straight to PATCH. Do not use
    // a local optimistic task or treat a cached value as a server acknowledgement.
    @Volatile private var recent: Pair<String, String>? = null

    fun received(owner: String?, task: JSONObject) {
        if (owner == null || task.optLong("version") < 1) return
        val steps = task.optJSONArray("subtasks") ?: return
        if (steps.length() == 0) return
        recent = owner to JSONObject().put("id", task.optString("id")).put("version", task.optLong("version"))
            .put("status", if (task.optBoolean("done")) "done" else "open").put("subtasks", steps).toString()
    }

    @Synchronized
    fun restore(context: Context) {
        val saved = Hub.prefs(context).getString(KEY, null) ?: return
        pending.value = runCatching {
            val array = JSONArray(saved)
            (0 until array.length()).map { index ->
                val e = array.getJSONObject(index)
                Edit(e.getString("owner"), e.getString("task"), e.getString("step"), e.getBoolean("checked"))
            }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, edits: List<Edit>) {
        pending.value = edits
        val changes = JSONArray(edits.map {
            JSONObject().put("owner", it.owner).put("task", it.task).put("step", it.step).put("checked", it.checked)
        })
        Hub.prefs(context).edit().putString(KEY, changes.toString()).apply()
    }

    @Synchronized
    fun clear(context: Context) {
        recent = null
        save(context, emptyList())
    }

    @Synchronized
    fun enqueue(context: Context, edit: Edit) {
        val rest = pending.value.filterNot { it.task == edit.task && it.step == edit.step }
        save(context, rest + edit)
        resume(context)
    }

    @Synchronized
    private fun finish(context: Context, edit: Edit): Boolean {
        if (pending.value.none { it === edit }) return false
        save(context, pending.value.filterNot { it === edit })
        return true
    }

    // Kept through screen off, activity changes, short network outages and process restarts.
    fun resume(context: Context) {
        if (pending.value.isEmpty()) return
        val app = context.applicationContext
        scope.launch {
            serial.withLock {
                var wait = 1000L
                while (Sync.status.value in setOf(Sync.Status.Online, Sync.Status.Connecting) && Hub.on(app)) {
                    val edits = pending.value
                    if (edits.isEmpty()) break
                    val edit = edits.firstOrNull { it.task !in Sync.pendingTaskIds.value }
                    if (edit == null) {
                        delay(100)
                        continue
                    }
                    val task = Sync.tasks.value.firstOrNull { it.id == edit.task && Alarms.assigned(it, edit.owner) }
                    if (edit.owner != Sync.person.value?.id || task == null || !Alarms.editable(task) ||
                        task.subtasks.none { it.id == edit.step }) {
                        finish(app, edit)
                        continue
                    }
                    val result = runCatching { submit(app, edit) }.getOrDefault(Result.Retry)
                    if (result == Result.Retry) {
                        delay(wait)
                        wait = minOf(4_000L, wait * 2)
                        continue
                    }
                    wait = 1000L
                    Log.i("Ondaero", "reminder step ${edit.task.take(8)} $result")
                    if (finish(app, edit) && result == Result.Rejected) withContext(Dispatchers.Main) {
                        Toast.makeText(Language.wrap(app), R.string.pl_step_failed, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun submit(context: Context, edit: Edit): Result {
        if (!edit.task.matches(Regex("[a-zA-Z0-9_.-]+")) || edit.task in setOf(".", "..")) return Result.Rejected
        val token = Hub.deviceToken(context)
        val client = Hub.http(context, OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(10, TimeUnit.SECONDS)) ?: return Result.Retry
        for (address in Hub.ordered(context)) {
            val url = "$address/api/v1/tasks/${edit.task}"
            val result = try {
                val cached = recent?.takeIf { it.first == edit.owner }?.second?.let { JSONObject(it) }
                update(edit, cached) { patch ->
                    if (token != Hub.deviceToken(context) || edit.owner != Sync.person.value?.id)
                        return@update 403 to JSONObject()
                    val builder = Request.Builder().url(url).header("Authorization", "Bearer $token")
                    if (patch != null) builder.patch(patch.toString().toRequestBody("application/json".toMediaType()))
                    client.newCall(builder.build()).execute().use { response ->
                        response.code to if (response.isSuccessful) JSONObject(response.body!!.string()) else JSONObject()
                    }
                }
            } catch (_: IOException) { Result.Retry }
            if (result != Result.Retry) return result
        }
        return Result.Retry
    }

    private fun failure(status: Int) = when (status) {
        408, 429, in 500..599 -> Result.Retry
        else -> Result.Rejected
    }

    /** Compare and swap. A conflict means the other device got there first, so re-read and reapply by id. */
    internal fun update(edit: Edit, cached: JSONObject? = null, request: (JSONObject?) -> Pair<Int, JSONObject>): Result {
        fun row(task: JSONObject): JSONObject? {
            val steps = task.optJSONArray("subtasks") ?: return null
            return (0 until steps.length()).mapNotNull { steps.optJSONObject(it) }.firstOrNull { it.optString("id") == edit.step }
        }
        val start = cached?.takeIf { it.optString("id") == edit.task && it.optLong("version") > 0 &&
            row(it)?.opt("done") == !edit.checked }
        repeat(4) { attempt ->
            val (status, current) = if (attempt == 0 && start != null) 200 to start else request(null)
            if (status != 200) return failure(status)
            if (current.optString("id") != edit.task || current.optString("status") !in setOf("open", "done") ||
                current.optLong("version") < 1) return Result.Rejected
            val item = row(current) ?: return Result.Rejected
            if (item.optBoolean("done") == edit.checked) return Result.Saved
            item.put("done", edit.checked)
            val patch = JSONObject().put("version", current.getLong("version"))
                .put("subtasks", current.getJSONArray("subtasks"))
            val (code, receipt) = request(patch)
            if (code == 409 || code == 412) return@repeat
            if (code != 200) return failure(code)
            val task = receipt.optJSONObject("task") ?: return Result.Rejected
            return if (task.optString("id") == edit.task && row(task)?.opt("done") == edit.checked)
                Result.Saved else Result.Rejected
        }
        return Result.Retry
    }
}
