// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.*
import org.junit.Test

class TaskGesturesTest {
    @Test fun dirtyHideNeedsDecisionUntilSaveOrDiscardExplicitlyFinishes() {
        assertFalse(TaskGestures.needsDismissDecision(false, false))
        assertTrue(TaskGestures.needsDismissDecision(true, false))
        assertFalse(TaskGestures.needsDismissDecision(true, true))
    }

    @Test fun swipeNeedsEnoughTravelAndPermissionInItsDirection() {
        assertNull(TaskGestures.swipe(71f, 72f, true, true))
        assertNull(TaskGestures.swipe(-71f, 72f, true, true))
        assertNull(TaskGestures.swipe(80f, 72f, false, true))
        assertNull(TaskGestures.swipe(-80f, 72f, true, false))
        assertNull(TaskGestures.swipe(80f, 0f, true, true))
        assertEquals(TaskGestures.Swipe.Complete, TaskGestures.swipe(72f, 72f, true, false))
        assertEquals(TaskGestures.Swipe.MyDay, TaskGestures.swipe(-72f, 72f, false, true))
    }
}
