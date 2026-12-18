// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Hub
import com.ondaero.android.Onboarding
import com.ondaero.android.R
import com.ondaero.android.Sync
import kotlinx.coroutines.delay

/**
 * Profile, at the top of Devices (onboarding spec C6): who this phone is signed in as, the name and e-mail (only
 * with a hub that takes the `profile` op: it tells `welcome.me.email`), tasks kept on this device, and Sign out.
 */
@Composable
fun ProfileCard(signOut: () -> Unit, deleted: () -> Unit = {}) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val me by Sync.person.collectAsStateWithLifecycle()
    val status by Sync.status.collectAsStateWithLifecycle()
    val reply by Sync.profileReply.collectAsStateWithLifecycle()
    val keptHere by Sync.localKept.collectAsStateWithLifecycle()
    // Kept on this device, or still waiting for the question (it was left without an answer).
    val waiting by Sync.localAsk.collectAsStateWithLifecycle()
    val kept = keptHere + waiting
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    // An Ondaero account: its e-mail is the sign-in; changing it takes a code to the new address (not here yet).
    val cloud = Hub.isCloud(context) || capabilities?.account == true
    val account = me?.email ?: Hub.accountEmail(context)
    val person = me
    var name by remember(person?.id, person?.name) { mutableStateOf(person?.name.orEmpty()) }
    var email by remember(person?.id, person?.email) { mutableStateOf(person?.email.orEmpty()) }
    var pending by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var changingEmail by remember { mutableStateOf(false) }
    if (changingEmail) ChangeEmailDialog(account) { changingEmail = false }
    var deleting by remember { mutableStateOf(false) }
    if (deleting) DeleteAccountDialog(account, close = { deleting = false }) { deleting = false; deleted() }

    LaunchedEffect(reply) {
        val answer = reply ?: return@LaunchedEffect
        if (answer.optString("request_id") != pending) return@LaunchedEffect
        pending = null
        note = if (answer.optBoolean("ok")) R.string.profile_saved to false else when (answer.optString("error")) {
            "email_taken" -> R.string.profile_email_taken
            "invalid" -> R.string.profile_invalid
            else -> R.string.profile_failed
        } to true
    }
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        delay(10_000)
        if (pending != null) { pending = null; note = R.string.profile_failed to true }
    }

    GlassCard(rows = true) {
        CardBlock {
            if (cloud) {
                Text(stringResource(R.string.account_signed_in_as, account.orEmpty()), style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = { changingEmail = true }) { Text(stringResource(R.string.account_email_change)) }
            } else {
                Text(stringResource(R.string.profile_signed_in, Hub.name(context), person?.name ?: Hub.deviceName(context)),
                    style = MaterialTheme.typography.bodyLarge)
            }
            when {
                person == null -> Unit
                !person.profile && capabilities?.profile != true -> Text(stringResource(R.string.profile_older_hub), color = palette.secondary,
                    style = MaterialTheme.typography.bodySmall)
                else -> {
                    Field(stringResource(R.string.ob_your_name), name, { name = it; note = null })
                    if (!cloud) {
                        Field(stringResource(R.string.ob_email_optional), email, { email = it; note = null }, keyboard = KeyboardType.Email)
                    }
                    val changed = name.trim() != person.name || (!cloud && email.trim().lowercase() != person.email.orEmpty())
                    val valid = Onboarding.name(name) != null && Onboarding.optionalEmailOk(email)
                    if (status != Sync.Status.Online) {
                        Text(stringResource(R.string.profile_offline), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                    }
                    if (changed) {
                        Spacer(Modifier.height(4.dp))
                        GlassButton(stringResource(if (pending != null) R.string.ob_checking else R.string.profile_save),
                            modifier = Modifier.fillMaxWidth(), prominent = valid) {
                            if (pending != null) return@GlassButton
                            if (!valid) { note = R.string.profile_invalid to true; return@GlassButton }
                            val newName = Onboarding.name(name)?.takeIf { it != person.name }
                            val newEmail = (Onboarding.email(email) ?: "").takeIf { !cloud && it != person.email.orEmpty() }
                            pending = Sync.profile(newName, newEmail)
                            if (pending == null) note = R.string.profile_offline to true
                        }
                    }
                }
            }
            note?.let { (text, bad) -> Text(stringResource(text), color = if (bad) palette.danger else palette.good) }
        }
        if (kept > 0) {
            GlassRow(pluralStringResource(R.plurals.profile_local_kept, kept, kept), stringResource(R.string.profile_move_now),
                leading = { IconTile(Icons.Rounded.CloudUpload, palette.accent) }, onClick = { Sync.moveLocal() })
        }
        GlassRow(stringResource(if (cloud) R.string.account_sign_out else R.string.profile_sign_out), leading = { IconTile(Icons.AutoMirrored.Rounded.Logout, palette.danger) },
            onClick = signOut)
        if (cloud) {
            GlassRow(stringResource(R.string.account_delete), stringResource(R.string.account_delete_short),
                leading = { IconTile(Icons.Rounded.DeleteForever, palette.danger) }, onClick = { deleting = true })
        }
    }
}
