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

    @Test fun onlyDeliberateHorizontalTravelTogglesActionVisibility() {
        assertFalse(TaskGestures.actionsAfterSwipe(false, 47f, 48f))
        assertTrue(TaskGestures.actionsAfterSwipe(false, 48f, 48f))
        assertTrue(TaskGestures.actionsAfterSwipe(false, -49f, 48f))
        assertFalse(TaskGestures.actionsAfterSwipe(true, -49f, 48f))
        assertTrue(TaskGestures.actionsAfterSwipe(true, 2f, 48f))
    }
}
