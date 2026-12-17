// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * A task's fields as the hub (0.8.0, docs tasks-protocol) says them, read onto what the phone already had: a key
 * the hub leaves out keeps the phone's value, so a hub that does not know a field yet (0.7.0) does not clear it.
 *
 * The due date (`due_date`, `due_time`), the day of My day (`plan_day`) and the reminder (`remind_at_ms`) are three
 * fields. A date is a calendar date and does not move with a time zone; `due_ms` is only for older devices.
 */
object TaskFields {
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")
    val REPEATS = listOf("daily", "weekly", "monthly", "yearly")

    /**
     * A repeating reminder's next time after `at`, on the wall clock here, as the hub moves it: 10:00 stays 10:00
     * across a clock change, and the 31st falls to a shorter month's last day. The next one still to come after `now`.
     */
    fun nextReminder(at: Long, repeat: String?, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (repeat !in REPEATS) return null
        val first = Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime()
        var n = 1L
        while (true) {
            val next = when (repeat) {
                "daily" -> first.plusDays(n)
                "weekly" -> first.plusWeeks(n)
                "monthly" -> first.plusMonths(n)
                else -> first.plusYears(n)
            }.atZone(zone).toInstant().toEpochMilli()
            if (next > now) return next
            n++
        }
    }

    fun read(json: JSONObject, old: Sync.Task?): Sync.Task {
        fun text(key: String, was: String?): String? =
            if (!json.has(key)) was else if (json.isNull(key)) null else json.optString(key).ifEmpty { null }
        fun long(key: String, was: Long?): Long? =
            if (!json.has(key)) was else if (json.isNull(key)) null else json.optLong(key).takeIf { it > 0 }
        val dueMs = long("due_ms", old?.dueMs)
        var dueDate = text("due_date", old?.dueDate)
        var dueTime = text("due_time", old?.dueTime)
        // A hub of protocol 2 says the due as a moment only: its date and time here.
        if (!json.has("due_date") && json.has("due_ms") && dueMs != old?.dueMs) {
            val (date, time) = split(dueMs)
            dueDate = date
            dueTime = time
        }
        return Sync.Task(
            id = json.getString("id"),
            title = if (json.has("title")) json.optString("title") else old?.title.orEmpty(),
            done = if (json.has("done")) json.optBoolean("done") else old?.done ?: false,
            createdMs = if (json.has("created_ms")) json.optLong("created_ms") else old?.createdMs ?: 0,
            updatedMs = if (json.has("updated_ms")) json.optLong("updated_ms") else old?.updatedMs ?: 0,
            dueMs = dueMs,
            listId = text("list_id", old?.listId),
            columnId = text("column_id", old?.columnId),
            note = text("note", old?.note).orEmpty(),
            dueDate = dueDate,
            dueTime = dueTime,
            planDay = text("plan_day", old?.planDay),
            remindAtMs = long("remind_at_ms", old?.remindAtMs),
            remindRepeat = text("remind_repeat", old?.remindRepeat)?.takeIf { it in REPEATS },
            pinned = if (json.has("pinned")) json.optBoolean("pinned") else old?.pinned ?: false,
            tags = if (json.has("tags")) strings(json.optJSONArray("tags")) else old?.tags.orEmpty(),
            subtasks = if (json.has("subtasks")) subtasksOf(json.optJSONArray("subtasks")) else old?.subtasks.orEmpty(),
            assigneeIds = if (json.has("assignee_ids")) strings(json.optJSONArray("assignee_ids")) else old?.assigneeIds.orEmpty(),
            attachments = if (json.has("attachments")) attachmentsOf(json.optJSONArray("attachments")) else old?.attachments.orEmpty(),
        )
    }

    /**
     * The task as the phone says it: every field, the new ones too (a hub of protocol 2 passes them over). Its
     * column only with [column] (the phone's cache, or a hub that keeps columns): without the key the hub keeps it.
     */
    fun write(task: Sync.Task, column: Boolean = true): JSONObject = JSONObject()
        .put("id", task.id).put("title", task.title).put("done", task.done)
        .put("done_at_ms", if (task.done) task.updatedMs else JSONObject.NULL)
        .put("created_ms", task.createdMs).put("updated_ms", task.updatedMs)
        .put("due_ms", task.dueMs ?: JSONObject.NULL)
        .put("list_id", task.listId ?: JSONObject.NULL)
        .put("note", task.note)
        .put("due_date", task.dueDate ?: JSONObject.NULL)
        .put("due_time", task.dueTime ?: JSONObject.NULL)
        .put("plan_day", task.planDay ?: JSONObject.NULL)
        .put("remind_at_ms", task.remindAtMs ?: JSONObject.NULL)
        .put("remind_repeat", task.remindRepeat ?: JSONObject.NULL)
        .put("pinned", task.pinned)
        .put("tags", JSONArray(task.tags))
        .put("subtasks", JSONArray(task.subtasks.map {
            JSONObject().put("id", it.id).put("title", it.title).put("done", it.done).put("position", it.position)
        }))
        .put("assignee_ids", JSONArray(task.assigneeIds))
        .apply { if (column) put("column_id", task.columnId ?: JSONObject.NULL) }

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optString(it).ifEmpty { null } }

    private fun subtasksOf(array: JSONArray?): List<Sync.Subtask> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optJSONObject(it) }.mapIndexed { i, s ->
            Sync.Subtask(s.optString("id"), s.optString("title"), s.optBoolean("done"), s.optInt("position", i))
        }.filter { it.id.isNotEmpty() }.sortedBy { it.position }

    private fun attachmentsOf(array: JSONArray?): List<Sync.Attachment> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map {
            Sync.Attachment(it.optString("id"), it.optString("name"), it.optLong("size"), it.optString("mime"),
                it.optLong("created_ms"), it.optString("by"))
        }.filter { it.id.isNotEmpty() }

    /** Attachments as kept in the phone's cache (never in a put). */
    fun attachmentsJson(task: Sync.Task) = JSONArray(task.attachments.map {
        JSONObject().put("id", it.id).put("name", it.name).put("size", it.size).put("mime", it.mime)
            .put("created_ms", it.createdMs).put("by", it.by)
    })

    /** A moment's date and time of day here, as the hub writes them. */
    fun split(ms: Long?, zone: ZoneId = ZoneId.systemDefault()): Pair<String?, String?> {
        if (ms == null) return null to null
        val at = Instant.ofEpochMilli(ms).atZone(zone)
        return at.toLocalDate().toString() to at.toLocalTime().format(TIME)
    }

    /**
     * The moment of a due date for older devices: its time here, or none for a date alone (an older hub would ring
     * a reminder at midnight).
     */
    fun moment(date: String?, time: String?, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val day = date?.let(::dateOf) ?: return null
        val at = time?.let(::timeOf) ?: return null
        return day.atTime(at).atZone(zone).toInstant().toEpochMilli()
    }

    fun dateOf(text: String): LocalDate? = runCatching { LocalDate.parse(text) }.getOrNull()

    fun timeOf(text: String): LocalTime? = runCatching { LocalTime.parse(text, TIME) }.getOrNull()

    fun timeText(time: LocalTime): String = time.format(TIME)
}
