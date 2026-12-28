// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReminderStepSyncTest {
    private val edit = ReminderSteps.Edit("owner", "task", "phone", true)
    private fun snapshot() = JSONObject("""{"id":"task","status":"open","version":4,"subtasks":[
        {"id":"pc","done":false,"title":"One","position":0},
        {"id":"phone","done":false,"title":"Two","position":1}]}""")

    @Test fun conflictPreservesAnotherCheckAndRenameWithoutChangingReminder() {
        val server = snapshot()
        var writes = 0
        val result = ReminderSteps.update(edit) { patch ->
            when {
                patch == null -> 200 to JSONObject(server.toString())
                ++writes == 1 -> {
                    server.put("version", 5)
                    server.getJSONArray("subtasks").getJSONObject(0).put("done", true).put("title", "New")
                    409 to JSONObject()
                }
                else -> {
                    assertEquals(setOf("version", "subtasks"), patch.keySet())
                    assertEquals(5, patch.getInt("version"))
                    val steps = patch.getJSONArray("subtasks")
                    assertTrue(steps.getJSONObject(0).getBoolean("done"))
                    assertTrue(steps.getJSONObject(1).getBoolean("done"))
                    assertEquals("New", steps.getJSONObject(0).getString("title"))
                    200 to JSONObject().put("task", server.put("subtasks", steps))
                }
            }
        }
        assertEquals(ReminderSteps.Result.Saved, result)
        assertEquals(2, writes)
    }

    @Test fun uncheckSurvivesCompletionDuringWriteWithoutReopeningParent() {
        val undo = edit.copy(checked = false)
        fun checked() = snapshot().apply { getJSONArray("subtasks").getJSONObject(1).put("done", true) }
        var calls = 0
        val result = ReminderSteps.update(undo, checked()) { patch ->
            when (++calls) {
                1 -> {
                    assertEquals(4, patch!!.getInt("version"))
                    assertFalse(patch.getJSONArray("subtasks").getJSONObject(1).getBoolean("done"))
                    409 to JSONObject()
                }
                2 -> {
                    assertNull(patch)
                    200 to checked().put("version", 5).put("status", "done")
                }
                else -> {
                    assertEquals(5, patch!!.getInt("version"))
                    assertEquals(setOf("version", "subtasks"), patch.keySet())
                    200 to JSONObject().put("task", snapshot().put("status", "done"))
                }
            }
        }
        assertEquals(3, calls)
        assertEquals(ReminderSteps.Result.Saved, result)
    }

    @Test fun cachedUncheckedIsNotProofThatAQuickUndoWasSaved() {
        var calls = 0
        val undo = edit.copy(checked = false)
        assertEquals(ReminderSteps.Result.Saved, ReminderSteps.update(undo, snapshot()) { patch ->
            calls++
            if (patch == null) 200 to snapshot().apply {
                getJSONArray("subtasks").getJSONObject(1).put("done", true)
            } else 200 to JSONObject().put("task", snapshot())
        })
        assertEquals(2, calls)
    }

    @Test fun noWriteWhenDeletedOrAlreadyApplied() {
        val done = snapshot().put("status", "deleted")
        val removed = snapshot().apply { getJSONArray("subtasks").remove(1) }
        for (task in listOf(done, removed)) {
            assertEquals(ReminderSteps.Result.Rejected, ReminderSteps.update(edit) { assertNull(it); 200 to task })
        }
        assertEquals(ReminderSteps.Result.Saved, ReminderSteps.update(edit.copy(checked = false)) {
            assertNull(it)
            200 to snapshot()
        })
        assertEquals(ReminderSteps.Result.Retry, ReminderSteps.update(edit) { 503 to JSONObject() })
        assertEquals(ReminderSteps.Result.Rejected, ReminderSteps.update(edit) { 403 to JSONObject() })
    }
}
