// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

internal object TaskGestures {
    fun needsDismissDecision(dirty: Boolean, finishing: Boolean): Boolean = dirty && !finishing

    /** A swipe only toggles the actions strip; it never changes the task. */
    fun actionsAfterSwipe(revealed: Boolean, dragPx: Float, thresholdPx: Float): Boolean =
        if (kotlin.math.abs(dragPx) >= thresholdPx && thresholdPx > 0f) !revealed else revealed
}
