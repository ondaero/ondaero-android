// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

/** The tab and the launcher shortcut must agree, even with cached devices from the last session. */
internal object RemoteAccess {
    private val commands = setOf("media", "volume", "key", "mixer", "lock", "power")

    fun computers(status: Sync.Status, devices: List<Sync.Device>, me: String?): List<Sync.Device> {
        if (status != Sync.Status.Online) return emptyList()
        return devices.filter { device ->
            device.online && device.computer && !device.legacy && device.id != me &&
                (commands.any(device::runs) || (device.kind == "gnome" && device.runs("dnd")))
        }.distinctBy { it.id }.sortedBy { it.name }
    }

    // A separate ID avoids trying to modify a pinned copy of the former static shortcut.
    private const val ID = "available_remote"

    fun shortcut(context: Context, available: Boolean) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        try {
            if (available) {
                val shortcut = ShortcutInfo.Builder(context, ID)
                    .setShortLabel(context.getString(R.string.shortcut_remote))
                    .setIcon(Icon.createWithResource(context, R.drawable.ic_shortcut_remote))
                    .setIntent(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_REMOTE))
                    .build()
                manager.addDynamicShortcuts(listOf(shortcut))
            } else {
                manager.removeDynamicShortcuts(listOf(ID))
            }
        } catch (_: IllegalStateException) {
            // The launcher is unavailable while the user is locked.
        }
    }
}
