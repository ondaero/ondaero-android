// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.TaskViews
import java.time.LocalDate

internal fun Sync.TaskList.taskPath(lists: List<Sync.TaskList>, spaces: List<Sync.Space>): String {
    if (spaceId == null || spaceId == lists.firstOrNull { it.default }?.spaceId) return name
    val team = spaces.firstOrNull { it.id == spaceId }?.name ?: return name
    return "$team › $name"
}

internal const val PC_TAG = "ondaero-pc"
internal const val PHONE_TAG = "ondaero-phone"
internal fun isDeviceTag(tag: String) = tag == PC_TAG || tag == PHONE_TAG

internal enum class TaskGroup(val label: Int) {
    Late(R.string.pl_filter_late), Today(R.string.pl_today), Tomorrow(R.string.pl_tomorrow),
    Later(R.string.task_upcoming), Undated(R.string.pl_filter_undated), Done(R.string.task_finished),
}

internal fun taskGroups(tasks: List<Sync.Task>, device: String?, today: LocalDate): Map<TaskGroup, List<Sync.Task>> {
    val filtered = if (device == null) tasks else tasks.filter { device in it.tags }
    val sorted = TaskViews.arrange(filtered, today, TaskViews.Sort.Due, TaskViews.Filter.All, true, "")
    return sorted.groupBy {
        val due = TaskViews.due(it)
        when {
            it.done -> TaskGroup.Done
            due == null -> TaskGroup.Undated
            due < today -> TaskGroup.Late
            due == today -> TaskGroup.Today
            due == today.plusDays(1) -> TaskGroup.Tomorrow
            else -> TaskGroup.Later
        }
    }.toSortedMap()
}

internal data class Capture(val title: String, val date: LocalDate?, val time: String?, val tags: List<String>)

private val schedule = Regex("""\s+(today|tomorrow|сегодня|завтра|сьогодні)(?:\s+([01]?\d|2[0-3]):([0-5]\d))?$""", RegexOption.IGNORE_CASE)
private val marker = Regex("""\s+(@(?:pc|пк|phone|телефон)|#[\p{L}\p{N}_-]{1,32})$""", RegexOption.IGNORE_CASE)

/** Only interpret trailing qualifiers. A date in the middle of a title is ordinary text. */
internal fun captureTask(input: String, today: LocalDate, fallbackDevice: String? = null): Capture {
    var title = input.trim()
    var device: String? = null
    val tags = mutableListOf<String>()
    while (tags.size < 19) {
        val match = marker.find(title) ?: break
        val token = match.groupValues[1]
        when (token.lowercase()) {
            "@pc", "@пк", "#ondaero-pc" -> if (device == null) device = PC_TAG
            "@phone", "@телефон", "#ondaero-phone" -> if (device == null) device = PHONE_TAG
            else -> if (tags.none { it.equals(token.drop(1), true) }) tags.add(0, token.drop(1))
        }
        title = title.take(match.range.first).trimEnd()
    }
    (device ?: fallbackDevice)?.let { tags.add(0, it) }
    val match = schedule.find(title) ?: return Capture(title, null, null, tags)
    val (word, hour, minute) = match.destructured
    val date = if (word.lowercase() in listOf("tomorrow", "завтра")) today.plusDays(1) else today
    val time = if (hour.isEmpty()) null else hour.padStart(2, '0') + ":" + minute
    return Capture(title.take(match.range.first).trimEnd(), date, time, tags)
}

// null includes every list. The empty key selects personal lists (space ids are nonempty).
internal fun workspaceLists(lists: List<Sync.TaskList>, scope: String?): List<Sync.TaskList> {
    val personal = lists.firstOrNull { it.default }?.spaceId
    return when (scope) {
        null -> lists
        "" -> lists.filter { it.spaceId == null || it.spaceId == personal }
        else -> lists.filter { it.spaceId == scope }
    }
}

internal fun workspaceTasks(tasks: List<Sync.Task>, lists: List<Sync.TaskList>, scope: String?): List<Sync.Task> {
    if (scope == null) return tasks
    val ids = workspaceLists(lists, scope).mapTo(mutableSetOf()) { it.id }
    return tasks.filter { if (it.listId.isNullOrEmpty()) scope.isEmpty() else it.listId in ids }
}

internal fun boardMembers(members: List<Sync.Member>, space: String, board: String): List<Sync.Member> =
    members.filter { it.spaceId == space || it.spaceId == "board:$board" }
        .sortedBy { it.spaceId.startsWith("board:") }
        .distinctBy { it.personId }
