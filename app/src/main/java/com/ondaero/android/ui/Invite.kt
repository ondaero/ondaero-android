// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Hub
import com.ondaero.android.Onboarding
import com.ondaero.android.R
import com.ondaero.android.Sync
import kotlinx.coroutines.delay

/**
 * Invite a person (onboarding spec C8): their name, an optional e-mail and workspace, then the invite's code, QR
 * code and link to hand over (or "Sent to <e-mail>" when the hub mailed it). [spaces] are the workspaces this person
 * owns; [preset] one of them chosen already (from a workspace's own "Invite").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InvitePersonDialog(spaces: List<Sync.Space>, preset: String? = null, initialViewer: Boolean = false, dismiss: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val clipboard = LocalClipboardManager.current
    val me by Sync.person.collectAsStateWithLifecycle()
    val reply by Sync.personInviteReply.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var space by remember { mutableStateOf(preset) }
    var viewer by remember { mutableStateOf(initialViewer) }
    var pending by remember { mutableStateOf<String?>(null) }
    var made by remember { mutableStateOf<Onboarding.PersonInvite?>(null) }
    var sentTo by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(reply) {
        val answer = reply ?: return@LaunchedEffect
        if (answer.optString("request_id") != pending) return@LaunchedEffect
        pending = null
        val invite = if (answer.optBoolean("ok")) Onboarding.personInvite(answer.optJSONObject("result")) else null
        if (invite != null) {
            made = invite.copy(link = Onboarding.withHosts(invite.link, Hub.hosts(context)))
            sentTo = Onboarding.email(email).takeIf { invite.emailed }
        } else {
            problem = when (answer.optString("error")) {
                "forbidden" -> R.string.invite_forbidden
                "email_taken" -> R.string.profile_email_taken
                "unknown_op", "unsupported" -> R.string.invite_older_hub
                else -> R.string.invite_failed
            }
        }
    }
    // An older hub may not answer an op it doesn't know: say so instead of waiting.
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        delay(10_000)
        if (pending != null) { pending = null; problem = R.string.invite_older_hub }
    }

    val shown = made
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.invite_person)) },
        confirmButton = {
            if (shown != null) {
                TextButton(onClick = dismiss) { Text(stringResource(R.string.done)) }
            } else {
                val ready = Onboarding.name(name) != null && Onboarding.optionalEmailOk(email) && pending == null
                TextButton(enabled = ready, onClick = {
                    problem = null
                    pending = Sync.teamRequestJson("person_invite_create", mapOf(
                        "name" to Onboarding.name(name),
                        "email" to Onboarding.email(email),
                        "space_id" to space,
                        "role" to if (space != null) (if (viewer) "viewer" else "editor") else null,
                    ))
                }) { Text(stringResource(if (pending != null) R.string.ob_checking else R.string.invite_create)) }
            }
        },
        dismissButton = if (shown == null) ({ TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } }) else null,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (shown == null) {
                    Field(stringResource(R.string.invite_name), name, { name = it })
                    Field(stringResource(R.string.ob_email_optional), email, { email = it }, keyboard = KeyboardType.Email)
                    if (!Onboarding.optionalEmailOk(email)) Text(stringResource(R.string.ob_email_invalid), color = palette.danger)
                    if (spaces.isNotEmpty()) {
                        Text(stringResource(R.string.invite_workspace), style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(space == null, { space = null }, label = { Text(stringResource(R.string.invite_workspace_none)) })
                            spaces.forEach { s -> FilterChip(space == s.id, { space = s.id }, label = { Text(s.name) }) }
                        }
                        if (space != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!viewer, { viewer = false }, label = { Text(stringResource(R.string.invite_role_editor)) })
                            FilterChip(viewer, { viewer = true }, label = { Text(stringResource(R.string.invite_role_viewer)) })
                        }
                    }
                    problem?.let { Text(stringResource(it), color = palette.danger, modifier = Modifier.fillMaxWidth()) }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        sentTo?.let {
                            Text(stringResource(R.string.invite_sent, it), color = palette.good, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                        }
                        Text(stringResource(R.string.invite_lead), style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        if (shown.link.isNotEmpty()) QrCode(shown.link, stringResource(R.string.invite_person))
                        Spacer(Modifier.height(12.dp))
                        Text(shown.code, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace))
                        Text(stringResource(R.string.invite_expires), color = palette.secondary,
                            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                        if (shown.link.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(R.string.invite_link), style = MaterialTheme.typography.labelMedium)
                            Text(shown.link, style = MaterialTheme.typography.bodySmall, color = palette.secondary, maxLines = 3)
                            Spacer(Modifier.height(8.dp))
                            Row {
                                GlassButton(stringResource(R.string.invite_copy), Icons.Rounded.ContentCopy) {
                                    clipboard.setText(AnnotatedString(shown.link))
                                }
                                Spacer(Modifier.width(8.dp))
                                GlassButton(stringResource(R.string.invite_share), Icons.Rounded.Share) {
                                    val text = context.getString(R.string.invite_share_text, me?.name ?: "Ondaero", shown.code, shown.link)
                                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                                    runCatching { context.startActivity(Intent.createChooser(send, null)) }
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}
