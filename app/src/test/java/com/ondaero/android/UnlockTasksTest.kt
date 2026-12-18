package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Test

class UnlockTasksTest {
    @Test fun unlockOnlyShowsOpenPhoneTasksForThisPerson() {
        val t = Sync.Task("id", "test", false, 1, 1, tags = listOf("ondaero-phone"))
        val mine = t.copy(id = "mine", assigneeIds = listOf("me"))
        val tasks = listOf(t, mine, t.copy(done = true), t.copy(tags = listOf("ondaero-pc")),
            t.copy(assigneeIds = listOf("other")), t.copy(tags = emptyList()))
        assertEquals(listOf(t, mine), phoneTasks(tasks, "me"))
        assertEquals(listOf(t), phoneTasks(tasks, null))
    }
}
