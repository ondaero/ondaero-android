// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.ondaero.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.AssistantChatWire
import com.ondaero.android.AssistantChatWire.Operation
import com.ondaero.android.R
import com.ondaero.android.Sync
import kotlinx.coroutines.delay

private data class PendingChat(
    val operation: Operation,
    val id: String,
    val prompt: String?,
    val explicitRefresh: Boolean,
)

/** Deliberately ephemeral UI; no message or draft is written to Android storage. */
@Composable
internal fun AssistantChatSheet(close: () -> Unit) {
    val status by Sync.status.collectAsStateWithLifecycle()
    val person by Sync.person.collectAsStateWithLifecycle()
    val reply by Sync.assistantChatReply.collectAsStateWithLifecycle()
    val online = status == Sync.Status.Online && person != null
    var draft by remember(person?.id) { mutableStateOf("") }
    var lines by remember(person?.id) { mutableStateOf<List<AssistantChatWire.Line>>(emptyList()) }
    var pending by remember(person?.id) { mutableStateOf<PendingChat?>(null) }
    var retry by remember(person?.id) { mutableStateOf(AssistantChatWire.RetryGuard()) }
    var configured by remember(person?.id) { mutableStateOf(false) }
    var provider by remember(person?.id) { mutableStateOf<String?>(null) }
    var error by remember(person?.id) { mutableStateOf<Int?>(null) }
    fun ask(operation: Operation, text: String? = null, explicitRefresh: Boolean = false) {
        if (pending != null || (operation == Operation.Send && (text == null || retry.blocks(text)))) return
        val id = Sync.assistantChatRequest(operation, text)
        if (id == null) {
            error = R.string.assistant_chat_local_refused
            return
        }
        pending = PendingChat(operation, id, text, explicitRefresh)
    }
    LaunchedEffect(online, person?.id) {
        pending?.prompt?.let { retry = retry.uncertain(it) }
        pending = null
        configured = false
        lines = emptyList()
        error = null
        if (online) ask(Operation.Capabilities)
    }
    LaunchedEffect(reply) {
        val response = reply ?: return@LaunchedEffect
        val request = pending ?: return@LaunchedEffect
        if (!AssistantChatWire.matches(response, request.id)) return@LaunchedEffect
        pending = null
        if (response.optBoolean("ok")) {
            if (request.operation == Operation.Capabilities) {
                configured = response.optBoolean("configured")
                provider = AssistantChatWire.provider(response)
                if (configured) ask(Operation.History, explicitRefresh = request.explicitRefresh)
            } else if (response.optJSONArray("messages") != null) {
                lines = AssistantChatWire.history(response)
                if (request.operation == Operation.Send) draft = ""
                if (request.operation == Operation.History) retry = retry.historyConfirmed(request.explicitRefresh)
            } else {
                request.prompt?.let { retry = retry.uncertain(it) }
                error = R.string.assistant_chat_error
            }
        } else {
            error = when (response.optString("error")) {
                "not_configured" -> { configured = false; R.string.assistant_chat_not_configured }
                "busy" -> R.string.assistant_chat_busy
                "transport_refused" -> R.string.assistant_chat_local_refused
                else -> R.string.assistant_chat_error
            }
        }
    }
    LaunchedEffect(pending) {
        val request = pending ?: return@LaunchedEffect
        delay(45_000)
        if (pending?.id != request.id) return@LaunchedEffect
        request.prompt?.let { retry = retry.uncertain(it) }
        pending = null
        error = if (request.prompt == null) R.string.assistant_chat_timeout else null
    }

    val sameDraftHeld = retry.blocks(draft)

    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.assistant_chat_title), style = MaterialTheme.typography.titleLarge)
            // Who gets the messages, by name, before anything can be typed.
            val named = provider
            Text(if (named != null) stringResource(R.string.assistant_chat_privacy_named, named)
                else stringResource(R.string.assistant_chat_privacy), style = MaterialTheme.typography.bodySmall)
            if (!online) Text(stringResource(R.string.assistant_chat_offline))
            else if (error != null) Text(stringResource(error!!), color = MaterialTheme.colorScheme.error)
            else if (pending != null) Text(stringResource(R.string.assistant_chat_wait))
            else if (sameDraftHeld) Text(stringResource(R.string.assistant_chat_send_uncertain))
            if (online && (error != null || sameDraftHeld) && pending == null) {
                TextButton(onClick = {
                    error = null
                    ask(if (configured) Operation.History else Operation.Capabilities, explicitRefresh = true)
                }) { Text(stringResource(R.string.assistant_chat_refresh_history)) }
            }
            if (lines.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp), reverseLayout = true) {
                    items(lines.asReversed()) { line ->
                        Text(stringResource(if (line.role == "user") R.string.assistant_chat_you else R.string.assistant_chat_title),
                            style = MaterialTheme.typography.labelMedium)
                        Text(line.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (online && configured && provider != null) {
                OutlinedTextField(draft, { next ->
                    if (next.toByteArray(Charsets.UTF_8).size <= AssistantChatWire.MAX_BYTES) draft = next
                }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.assistant_chat_message)) },
                    enabled = pending == null, maxLines = 3)
                TextButton(enabled = pending == null && draft.isNotBlank() && !sameDraftHeld, onClick = {
                    error = null
                    ask(Operation.Send, draft)
                }) { Text(stringResource(R.string.assistant_chat_send)) }
            }
        }
    }
}
