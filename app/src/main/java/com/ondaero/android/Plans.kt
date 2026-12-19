// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONObject

/**
 * What the hub says it can do in `welcome.team_capabilities`. A hub without the field is the older one: it drops
 * `t:"team"` and `t:"assistant_chat"` without a word, so nothing that needs them is offered.
 */
data class TeamCapabilities(
    val team: Boolean = false,
    val personalPlan: Boolean = false,
    val inviteEmail: Boolean = false,
    val assistantChat: Boolean = false,
    /** The hub deletes a whole list, with its tasks, when asked (`{"t":"list","op":"delete"}`). */
    val listDelete: Boolean = false,
    /** The hub keeps lists' board columns and tasks' `column_id` (see [BoardColumns]). */
    val boardColumns: Boolean = false,
    val boardInvites: Boolean = false,
    /** The hub takes the `profile` op (name and e-mail of this person). */
    val profile: Boolean = false,
    /** The hub makes person invites (`person_invite_create`). */
    val personInvites: Boolean = false,
    /** An account hub (cloud): a device is its account's, signs in by e-mail; no hub owner. */
    val account: Boolean = false,
    val spaceManage: Boolean = false,
) {
    fun json(): JSONObject = JSONObject().put("team", team).put("personal_plan", personalPlan)
        .put("invite_email", inviteEmail).put("assistant_chat", assistantChat).put("list_delete", listDelete)
        .put("board_invites", boardInvites).put("board_columns", boardColumns).put("profile", profile).put("person_invites", personInvites)
        .put("account", account).put("space_manage", spaceManage)

    companion object {
        val NONE = TeamCapabilities()

        /** The welcome's object, or [NONE] when the hub sent none. */
        fun of(json: JSONObject?): TeamCapabilities = if (json == null) NONE else TeamCapabilities(
            team = json.optBoolean("team"), personalPlan = json.optBoolean("personal_plan"),
            inviteEmail = json.optBoolean("invite_email"), assistantChat = json.optBoolean("assistant_chat"),
            spaceManage = json.optBoolean("space_manage"), listDelete = json.optBoolean("list_delete"), boardColumns = json.optBoolean("board_columns"),
            boardInvites = json.optBoolean("board_invites"),
            profile = json.optBoolean("profile"), personInvites = json.optBoolean("person_invites"),
            account = json.optBoolean("account"),
        )
    }
}

/** Where a task's day in My day lives. */
enum class PlanMode {
    /** No hub: on the task itself, on this phone. */
    Local,
    /** An older hub: the task's shared `plan_day`, as every device of the hub sees it. */
    Shared,
    /** A hub with `personal_plan`: this person's own, never written into the task. */
    Private,
    /** Not settable now: a task kept from a previous hub, with none paired. */
    Unavailable,
}

/** The pure half of My day's plans: which kind applies, and the snapshot with this phone's unconfirmed choices. */
object Plans {
    /**
     * [capabilities] null: the paired hub has not said yet (only between pairing and its first welcome). Choices
     * made then are queued as Private and settled once it says.
     */
    fun mode(configured: Boolean, localTask: Boolean, capabilities: TeamCapabilities?): PlanMode = when {
        !configured -> if (localTask) PlanMode.Local else PlanMode.Unavailable
        capabilities == null || capabilities.personalPlan -> PlanMode.Private
        else -> PlanMode.Shared
    }

    /** What My day shows: the hub's last snapshot, with the choices it has not confirmed yet on top. */
    fun view(snapshot: Map<String, String>, pending: Map<String, String?>): Map<String, String> {
        val out = snapshot.toMutableMap()
        pending.forEach { (task, day) -> if (day == null) out.remove(task) else out[task] = day }
        return out
    }

    /** A confirmation of [day] for [task]: the queued choice goes, unless the person changed it again since. */
    fun settle(pending: Map<String, String?>, task: String, day: String?): Map<String, String?> =
        if (pending.containsKey(task) && pending[task] == day) pending - task else pending

    /**
     * Queued choices once the hub has said what it can: kept and sent after `plan_list` (Private); written into
     * the tasks only if they were made before any hub had said (Shared, as the older hub keeps them); else dropped
     * rather than published to the team.
     */
    enum class Queued { SendAfterList, ApplyShared, Drop }

    fun queued(before: TeamCapabilities?, now: TeamCapabilities): Queued = when {
        now.personalPlan -> Queued.SendAfterList
        before == null -> Queued.ApplyShared
        else -> Queued.Drop
    }

    fun snapshotJson(plans: Map<String, String>): JSONObject = JSONObject().apply { plans.forEach { (k, v) -> put(k, v) } }

    fun snapshotOf(json: JSONObject?): Map<String, String> =
        json?.keys()?.asSequence()?.mapNotNull { key -> json.optString(key).takeIf { it.isNotEmpty() }?.let { key to it } }
            ?.toMap().orEmpty()

    fun pendingJson(pending: Map<String, String?>): JSONObject =
        JSONObject().apply { pending.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }

    fun pendingOf(json: JSONObject?): Map<String, String?> =
        json?.keys()?.asSequence()?.associateWith { key -> if (json.isNull(key)) null else json.optString(key) }.orEmpty()
}
