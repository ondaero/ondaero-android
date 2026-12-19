// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

internal object TaskGestures {
    fun needsDismissDecision(dirty: Boolean, finishing: Boolean): Boolean = dirty && !finishing

    enum class Swipe { Complete, MyDay }

    fun swipe(travel: Float, threshold: Float, editable: Boolean, canPlan: Boolean): Swipe? = when {
        threshold <= 0f -> null
        travel >= threshold && editable -> Swipe.Complete
        travel <= -threshold && canPlan -> Swipe.MyDay
        else -> null
    }
}
