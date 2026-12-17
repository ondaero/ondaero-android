// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UndoQueueTest {
    @Test
    fun theLatestIsShownAndEachExpiresOnItsOwn() {
        var queue = UndoQueue<String>().push("a", 0).push("b", 1000)
        assertEquals("b", queue.current?.item)
        assertEquals(UndoQueue.HOLD_MS, queue.nextDeadline)
        queue = queue.expire(UndoQueue.HOLD_MS)
        assertEquals(listOf("b"), queue.entries.map { it.item })
        queue = queue.expire(1000 + UndoQueue.HOLD_MS)
        assertNull(queue.current)
        assertNull(queue.nextDeadline)
    }

    @Test
    fun undoTakesThatOneAndLeavesTheOthers() {
        val queue = UndoQueue<String>().push("a", 0).push("b", 0)
        val first = queue.entries.first().id
        val (item, left) = queue.undo(first)
        assertEquals("a", item)
        assertEquals(listOf("b"), left.entries.map { it.item })
        val (again, same) = left.undo(first)
        assertNull(again)
        assertEquals(left, same)
    }

    @Test
    fun dismissDropsWithoutUndoing() {
        val queue = UndoQueue<String>().push("a", 0)
        assertNull(queue.dismiss(queue.current!!.id).current)
    }

    @Test
    fun onlyTheLastFewAreKept() {
        var queue = UndoQueue<Int>()
        repeat(UndoQueue.MAX + 3) { queue = queue.push(it, 0) }
        assertEquals((3 until UndoQueue.MAX + 3).toList(), queue.entries.map { it.item })
        // Ids stay distinct even after older ones were dropped.
        assertEquals(queue.entries.size, queue.entries.map { it.id }.toSet().size)
    }
}
