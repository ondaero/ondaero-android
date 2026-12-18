// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ondaero.android.Account
import com.ondaero.android.Onboarding
import com.ondaero.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * An Ondaero account's e-mail, changed in two steps (hub docs/api.md, "Changing the e-mail"): the new address, which
 * gets a code, then that code. The account keeps the old address until the code is confirmed.
 */
@Composable
fun ChangeEmailDialog(current: String?, close: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var sentTo by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var done by remember { mutableStateOf<String?>(null) }

    fun ask(work: () -> Account.EmailChange) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val answer = withContext(Dispatchers.IO) { work() }
            busy = false
            when (answer) {
                Account.EmailChange.Pending -> { sentTo = Onboarding.email(email); code = "" }
                is Account.EmailChange.Changed -> done = answer.email
                is Account.EmailChange.Failed -> error = emailChangeError(answer.field, sentTo != null)
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        confirmButton = {
            when {
                done != null -> TextButton(onClick = close) { Text(stringResource(R.string.done)) }
                sentTo == null -> TextButton(enabled = !busy && Onboarding.email(email) != null, onClick = {
                    ask { Account.changeEmail(context, email) }
                }) { Text(stringResource(if (busy) R.string.ob_checking else R.string.ob_email_send)) }
                else -> TextButton(enabled = !busy && Onboarding.accountCodeReady(code), onClick = {
                    ask { Account.confirmEmail(context, code) }
                }) { Text(stringResource(if (busy) R.string.ob_checking else R.string.account_email_confirm)) }
            }
        },
        dismissButton = {
            if (done == null) TextButton(onClick = close, enabled = !busy) { Text(stringResource(R.string.cancel)) }
        },
        title = { Text(stringResource(R.string.account_email_change)) },
        text = {
            Column {
                val shown = done
                val to = sentTo
                when {
                    shown != null -> Text(stringResource(R.string.account_email_changed, shown))
                    to == null -> {
                        current?.let { Text(stringResource(R.string.account_signed_in_as, it), color = palette.secondary) }
                        Spacer(Modifier.height(8.dp))
                        Field(stringResource(R.string.account_email_new), email, { email = it; error = null },
                            keyboard = KeyboardType.Email)
                    }
                    else -> {
                        Text(stringResource(R.string.account_code_sent, to))
                        Spacer(Modifier.height(8.dp))
                        Field(stringResource(R.string.account_code_label), code,
                            { typed -> code = typed.filter { it.isDigit() || it == ' ' || it == '-' }.take(8); error = null },
                            keyboard = KeyboardType.Number)
                    }
                }
                error?.let { Text(stringResource(it), color = palette.danger) }
            }
        },
    )
}

/** What a refused e-mail change says, by the hub's `field`. */
private fun emailChangeError(field: String, confirming: Boolean): Int = when (field) {
    "email" -> if (confirming) R.string.account_email_taken else R.string.ob_email_invalid
    "email_code" -> R.string.account_problem_wrong_code
    "mail_rate_limit" -> R.string.account_email_too_many
    "mail_failed" -> R.string.account_problem_busy
    else -> R.string.account_problem_not_reached
}

/**
 * Deleting the Ondaero account: what goes, then a code to the account's address, then the deletion. The hub is then
 * forgotten here with the account's tasks ([Account.forgetDeleted]); [deleted] leaves the page.
 */
@Composable
fun DeleteAccountDialog(email: String?, close: () -> Unit, deleted: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var sent by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun ask(work: () -> Account.Deletion) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val answer = withContext(Dispatchers.IO) { work() }
            busy = false
            when (answer) {
                Account.Deletion.Sent -> { sent = true; code = "" }
                Account.Deletion.Deleted -> {
                    Account.forgetDeleted(context)
                    deleted()
                }
                Account.Deletion.WrongCode -> { error = R.string.account_problem_wrong_code; code = "" }
                Account.Deletion.NoEmail -> error = R.string.account_delete_no_email
                Account.Deletion.TooMany -> error = R.string.account_email_too_many
                Account.Deletion.Busy -> error = R.string.account_problem_busy
                Account.Deletion.Failed -> error = R.string.account_problem_not_reached
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        confirmButton = {
            if (!sent) {
                TextButton(enabled = !busy, onClick = { ask { Account.deletionCode(context) } }) {
                    Text(stringResource(if (busy) R.string.ob_checking else R.string.account_delete_send), color = palette.danger)
                }
            } else {
                TextButton(enabled = !busy && Onboarding.accountCodeReady(code), onClick = { ask { Account.delete(context, code) } }) {
                    Text(stringResource(if (busy) R.string.ob_checking else R.string.account_delete_confirm), color = palette.danger)
                }
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.account_delete)) },
        text = {
            Column {
                if (!sent) {
                    Text(stringResource(R.string.account_delete_about))
                } else {
                    Text(stringResource(R.string.account_code_sent, email.orEmpty()))
                    Spacer(Modifier.height(8.dp))
                    Field(stringResource(R.string.account_code_label), code,
                        { typed -> code = typed.filter { it.isDigit() || it == ' ' || it == '-' }.take(8); error = null },
                        keyboard = KeyboardType.Number)
                }
                error?.let { Text(stringResource(it), color = palette.danger) }
            }
        },
    )
}
