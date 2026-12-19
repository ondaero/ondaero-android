// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.ScanContract
import com.ondaero.android.Account
import com.ondaero.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PcLoginButton() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<Account.PcRequest?>(null) }
    var feedback by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val prompt = stringResource(R.string.pc_scan_prompt)
    fun request(id: String, allow: Boolean? = null) {
        if (busy) return
        val check = preview?.check
        busy = true
        scope.launch {
            val (result, info) = withContext(Dispatchers.IO) { Account.pcLogin(context, id, allow, check) }
            busy = false
            preview = info
            feedback = when (result) {
                Account.PcResult.Ready, Account.PcResult.Denied -> null
                Account.PcResult.Approved -> R.string.pc_approved
                Account.PcResult.Expired -> R.string.pc_expired
                Account.PcResult.Offline -> R.string.pc_offline
                Account.PcResult.Unauthorized -> R.string.pc_unauthorized
                Account.PcResult.Limit -> R.string.pc_limit
            }
        }
    }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        if (result.originalIntent?.getBooleanExtra(Intents.Scan.MISSING_CAMERA_PERMISSION, false) == true) {
            feedback = R.string.pc_camera
        } else result.contents?.let { text ->
            val id = Account.pcId(text)
            if (id == null) feedback = R.string.pc_invalid else request(id)
        }
    }
    GlassButton(stringResource(R.string.pc_scan), Icons.Rounded.QrCodeScanner, Modifier.fillMaxWidth(),
        prominent = true) { if (!busy) scan.launch(joinScan(prompt)) }
    if (busy) {
        AlertDialog(onDismissRequest = {}, confirmButton = {}, text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Text(stringResource(R.string.ob_checking))
            }
        })
    } else preview?.let { pc ->
        AlertDialog(onDismissRequest = { preview = null },
            title = { Text(stringResource(R.string.pc_confirm)) },
            text = {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(pc.name, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Text(pc.check.chunked(3).joinToString(" "), style = MaterialTheme.typography.headlineLarge,
                        letterSpacing = 3.sp, color = LocalPalette.current.accent)
                    Text(stringResource(R.string.pc_notice))
                }
            },
            confirmButton = { Button(onClick = { request(pc.id, true) }) { Text(stringResource(R.string.pc_allow)) } },
            dismissButton = { TextButton(onClick = { request(pc.id, false) }) { Text(stringResource(R.string.pc_deny)) } })
    }
    feedback?.let { message ->
        AlertDialog(onDismissRequest = { feedback = null },
            title = { Text(stringResource(if (message == R.string.pc_approved) R.string.pc_ok else R.string.pc_scan)) },
            text = { Text(stringResource(message)) },
            confirmButton = { TextButton(onClick = { feedback = null }) { Text(stringResource(android.R.string.ok)) } })
    }
}
