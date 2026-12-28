// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

/** A cached roster cannot tell us who has joined while the phone was offline.
 * Named guests may have access to the list without joining the entire space. */
internal fun personalRoutineList(
    online: Boolean, person: String?, lists: List<Sync.TaskList>, spaces: List<Sync.Space>,
    members: List<Sync.Member>, held: Set<String>,
): String? {
    if (!online || person.isNullOrBlank()) return null
    val own = spaces.filter { it.role == "owner" }.map { it.id }.toSet()
    return lists.singleOrNull { list ->
        val space = list.spaceId
        list.default && list.id.isNotBlank() && list.id !in held &&
            !space.isNullOrBlank() && space in own &&
            members.any { it.spaceId == space && it.personId == person && it.role == "owner" } &&
            members.none { (it.spaceId == space || it.spaceId == "board:${list.id}") && it.personId != person }
    }?.id
}
