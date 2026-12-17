// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Allow or Deny, tapped in the note of a device asking to join. */
class JoinReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(ID) ?: return
        val allow = intent.action == ALLOW
        val pending = goAsync()
        Thread {
            try {
                if (Hub.answerJoin(context, id, allow)) {
                    Sync.joinDone(id)
                    Shade.cancelJoin(context, id)
                }
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ALLOW = "com.ondaero.android.JOIN_ALLOW"
        const val DENY = "com.ondaero.android.JOIN_DENY"
        const val ID = "join"
    }
}
