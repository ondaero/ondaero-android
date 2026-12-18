// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ondaero.android.BuildConfig
import com.ondaero.android.CloudSettings
import com.ondaero.android.R

/**
 * Debug builds only (a long press on the version in Settings): the cloud hub's URL for testing, e.g. a hub on this
 * computer reached from the emulator (`http://10.0.2.2:8080`) or, with the LAN switch, from a phone on the same
 * network. Empty: Ondaero's own. A release build never shows it, and never reads what was saved.
 */
@Composable
fun CloudDebugDialog(close: () -> Unit) {
    if (!BuildConfig.DEBUG) return
    val context = LocalContext.current
    val palette = LocalPalette.current
    var url by remember { mutableStateOf(CloudSettings.override(context).orEmpty()) }
    var lan by remember { mutableStateOf(CloudSettings.allowLan(context)) }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton(onClick = { if (CloudSettings.save(context, url, lan)) close() else wrong = true }) {
                Text(stringResource(R.string.devices_save))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.cloud_debug_title)) },
        text = {
            Column {
                Field(stringResource(R.string.cloud_debug_url), url, { url = it; wrong = false }, keyboard = KeyboardType.Uri)
                Text(stringResource(R.string.cloud_debug_url_about, CloudSettings.origin(context)),
                    style = MaterialTheme.typography.bodySmall, color = palette.secondary)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.cloud_debug_lan), Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Switch(lan, { lan = it; wrong = false })
                }
                if (wrong) Text(stringResource(R.string.cloud_debug_wrong), color = palette.danger)
            }
        },
    )
}
