// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.ondaero.android.Hub
import com.ondaero.android.HubEndpoint
import com.ondaero.android.Joining
import com.ondaero.android.LinkService
import com.ondaero.android.R
import com.ondaero.android.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Connecting this phone to Ondaero: scan the code the computer shows (the main way), or find the hub on this network
 * and type the code; an address only for a VPN or away from home. The person then compares a number on both screens.
 */
@Composable
fun ConnectScreen(state: LazyListState, padding: PaddingValues, done: () -> Unit, later: (() -> Unit)? = null, preferAddress: Boolean = false,
    back: (() -> Unit)? = null) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Joining.Step?>(null) }
    var found by remember { mutableStateOf<List<Joining.Found>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<Joining.Found?>(null) }
    var manual by rememberSaveable { mutableStateOf(preferAddress) }
    var address by rememberSaveable { mutableStateOf("") }
    // Pairing secrets and trust hints are not persisted into activity state.
    var code by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }

    // Tasks kept from a hub left behind: that hub may be joined again; another only after they are cleared.
    var prior by remember { mutableStateOf(Hub.hasPreviousIdentity(context)) }
    var clearing by remember { mutableStateOf(false) }

    fun start(ticket: Joining.Ticket) {
        if (step != null && step !is Joining.Step.Failed) return
        val rejoin = Joining.rejoin(Hub.configured(context), Hub.previousFingerprint(context),
            Hub.unknownPrevious(context), ticket.fingerprint)
        if (rejoin == Joining.Rejoin.Paired) return
        if (rejoin == Joining.Rejoin.ClearFirst) {
            step = Joining.Step.Failed(Joining.Problem.OtherHub)
            return
        }
        step = Joining.Step.Connecting
        scope.launch(Dispatchers.IO) {
            Joining.join(context, ticket) { next -> step = next }
            if (step == Joining.Step.Done) {
                withContext(Dispatchers.Main) {
                    LinkService.start(context)
                    Sync.restart(context)
                }
                delay(900)
                withContext(Dispatchers.Main) { done() }
            }
        }
    }

    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        val ticket = result.contents?.let { Joining.parse(it) }
        if (ticket != null) start(ticket)
        else if (result.contents != null) step = Joining.Step.Failed(Joining.Problem.WrongCode)
    }
    val scanPrompt = stringResource(R.string.connect_scan_prompt)

    val title = stringResource(if (preferAddress) R.string.own_hub_connect else R.string.connect_title)
    val scanItem: LazyListScope.() -> Unit = {
        item(key = "scan") {
            GlassButton(stringResource(R.string.connect_scan), Icons.Rounded.QrCodeScanner,
                Modifier.fillMaxWidth(), prominent = !preferAddress) {
                step = null
                scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(scanPrompt)
                    .setBeepEnabled(false).setOrientationLocked(false))
            }
        }
    }
    Page(title, state, padding, back = back) {
        val current = step
        if (prior && (current == null || current is Joining.Step.Failed)) {
            item(key = "retained-data") {
                GlassCard {
                    Text(stringResource(R.string.own_hub_retained), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { clearing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.own_hub_clear_previous), color = palette.danger)
                    }
                }
            }
        }
        if (current != null && current !is Joining.Step.Failed) {
            item(key = "progress") { Progress(current) }
            return@Page
        }
        item(key = "lead") {
            Text(stringResource(if (preferAddress) R.string.own_hub_explain else R.string.connect_lead), color = palette.secondary,
                modifier = Modifier.padding(horizontal = 4.dp))
        }
        if (current is Joining.Step.Failed) {
            item(key = "problem") {
                GlassCard {
                    Text(problem(current.problem), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (!preferAddress) {
            scanItem()
            item(key = "find-title") { SectionTitle(stringResource(R.string.connect_or)) }
        }
        item(key = "find") {
            GlassCard(rows = true) {
                val hub = chosen
                if (hub == null && !manual) {
                    val find: (() -> Unit)? = if (searching) null else {
                        {
                            searching = true
                            scope.launch {
                                found = withContext(Dispatchers.IO) { Joining.discover() }
                                searching = false
                                if (!manual) found?.singleOrNull()?.let { chosen = it }
                            }
                        }
                    }
                    GlassRow(stringResource(R.string.connect_find), leading = { IconTile(Icons.Rounded.Wifi, palette.accent) },
                        onClick = find)
                    if (searching) Text(stringResource(R.string.connect_searching), color = palette.secondary, modifier = Modifier.rowInset())
                    found?.let { list ->
                        if (list.isEmpty()) Text(stringResource(R.string.connect_none_found), color = palette.secondary, modifier = Modifier.rowInset())
                        list.forEach { item ->
                            GlassRow(item.name, item.host, leading = { IconTile(Icons.Rounded.Computer, palette.good) },
                                onClick = { chosen = item })
                        }
                    }
                    GlassRow(stringResource(R.string.connect_manual), onClick = { manual = true })
                } else {
                    if (hub != null) GlassRow(hub.name, hub.host, leading = { IconTile(Icons.Rounded.Computer, palette.good) })
                    else CardBlock {
                        Field(stringResource(R.string.own_hub_address), address, { address = it }, keyboard = KeyboardType.Uri)
                        Text(stringResource(R.string.own_hub_address_hint), color = palette.secondary, style = MaterialTheme.typography.bodySmall)
                        Field(stringResource(R.string.own_hub_pin_optional), fingerprint, { fingerprint = it })
                        if (address.isNotBlank() && HubEndpoint.parse(address) == null) {
                            Text(stringResource(R.string.devices_addresses_invalid), color = palette.danger)
                        }
                    }
                    CardBlock {
                    Field(stringResource(R.string.connect_code_label), code, { code = it.uppercase() })
                    Spacer(Modifier.height(8.dp))
                    val endpoint = HubEndpoint.parse(address)
                    val pin = HubEndpoint.pin(fingerprint)
                    val ready = Joining.normal(code).length >= 12 &&
                        (hub != null || (endpoint != null && (fingerprint.isBlank() || pin != null)))
                    Button(
                        enabled = ready,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        onClick = {
                            val ticket = if (hub != null) {
                                Joining.Ticket(code, hub.fingerprint, listOf(hub.host), hub.port, hub.name)
                            } else {
                                val chosenEndpoint = endpoint ?: return@Button
                                Joining.Ticket(code, pin, listOf(chosenEndpoint.host), chosenEndpoint.port, "Ondaero Hub")
                            }
                            start(ticket)
                        },
                    ) { Text(stringResource(R.string.connect_join)) }
                    }
                }
            }
        }
        if (preferAddress) scanItem()
        if (later != null) {
            item(key = "later") {
                TextButton(onClick = later, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.own_hub_offline), color = palette.secondary)
                }
            }
        }
    }
    if (clearing) ClearPreviousDialog(dismiss = { clearing = false }) {
        clearing = false
        prior = false
        step = null
    }
}

@Composable
private fun ClearPreviousDialog(dismiss: () -> Unit, cleared: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val unsent = remember { Sync.unsentCount() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.own_hub_clear_previous)) },
        text = {
            Column {
                Text(stringResource(R.string.own_hub_clear_body))
                if (unsent > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(context.resources.getQuantityString(R.plurals.own_hub_clear_unsent, unsent, unsent), color = palette.danger)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                Sync.clearPrevious(context)
                cleared()
            }) { Text(stringResource(R.string.own_hub_clear_confirm), color = palette.danger) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Progress(step: Joining.Step) {
    val palette = LocalPalette.current
    GlassCard {
        when (step) {
            is Joining.Step.Confirm -> {
                Text(stringResource(R.string.connect_confirm_title), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.connect_confirm_text), color = palette.secondary)
                Spacer(Modifier.height(16.dp))
                Text(
                    step.check.chunked(3).joinToString(" "),
                    style = MaterialTheme.typography.displayMedium.copy(fontFamily = FontFamily.Monospace),
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
            }
            Joining.Step.Done -> Text(stringResource(R.string.connect_done), style = MaterialTheme.typography.titleLarge)
            else -> Text(stringResource(R.string.connect_checking), style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun problem(problem: Joining.Problem): String = stringResource(
    when (problem) {
        Joining.Problem.NotReached -> R.string.connect_problem_not_reached
        Joining.Problem.WrongCode -> R.string.connect_problem_wrong_code
        Joining.Problem.TooManyTries -> R.string.connect_problem_too_many
        Joining.Problem.Denied -> R.string.connect_problem_denied
        Joining.Problem.Expired -> R.string.connect_problem_expired
        Joining.Problem.NotSameHub -> R.string.connect_problem_not_same
        Joining.Problem.OtherHub -> R.string.connect_problem_other_hub
    }
)

/** My Devices: every device with what it is and how it is, adding one, renaming, removing; the hub's addresses. */
@Composable
fun DevicesPage(state: LazyListState, padding: PaddingValues, back: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val devices by Sync.devices.collectAsStateWithLifecycle()
    val owner = Hub.role(context) == "owner"
    var invite by remember { mutableStateOf<Hub.Invite?>(null) }
    var renaming by remember { mutableStateOf<Sync.Device?>(null) }
    var removing by remember { mutableStateOf<Sync.Device?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    var hosts by remember { mutableStateOf(Hub.addresses(context).joinToString("\n")) }
    var checkingAddress by remember { mutableStateOf(false) }
    var addressFeedback by remember { mutableStateOf<Int?>(null) }
    val failed = stringResource(R.string.devices_failed)

    fun act(work: () -> Boolean) {
        said = null
        scope.launch {
            val ok = withContext(Dispatchers.IO) { work() }
            if (!ok) said = failed
        }
    }

    Page(stringResource(R.string.devices_title), state, padding, back = back) {
        item(key = "list") {
            GlassCard(rows = true) {
                devices.filter { !it.legacy }.sortedWith(compareBy({ it.id != Sync.me }, { !it.online }, { it.name }))
                    .forEach { device -> DeviceRow(device, owner, { renaming = device }, { removing = device }) }
                said?.let { Text(it, color = palette.danger, modifier = Modifier.rowInset()) }
            }
        }
        if (owner) {
            item(key = "add") {
                GlassButton(stringResource(R.string.devices_add), Icons.Rounded.Add, Modifier.fillMaxWidth(),
                    prominent = true) {
                    act { Hub.invite(context)?.also { invite = it } != null }
                }
            }
        } else {
            item(key = "member") { Text(stringResource(R.string.devices_member_note), color = palette.secondary) }
        }
        item(key = "hub-title") { SectionTitle(Hub.name(context)) }
        item(key = "hub") {
            GlassCard {
                Field(stringResource(R.string.devices_hub_addresses), hosts, { if (!checkingAddress) { hosts = it; addressFeedback = null } }, lines = 2,
                    keyboard = KeyboardType.Uri)
                Text(stringResource(R.string.own_hub_same_identity), color = palette.secondary,
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Button(enabled = !checkingAddress, onClick = {
                    val entered = hosts.lines().filter { it.isNotBlank() }.map(HubEndpoint::parse)
                    if (entered.isEmpty() || entered.size > 8 || entered.any { it == null } ||
                        entered.filterNotNull().map { it.port }.distinct().size != 1) {
                        addressFeedback = R.string.devices_addresses_invalid
                        return@Button
                    }
                    checkingAddress = true
                    addressFeedback = null
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) { Hub.saveVerifiedAddresses(context, entered.filterNotNull()) }
                        checkingAddress = false
                        addressFeedback = if (saved) R.string.devices_addresses_saved else R.string.own_hub_kept_old
                        if (saved) {
                            hosts = Hub.addresses(context).joinToString("\n")
                            Sync.restart(context)
                        }
                    }
                }) { Text(stringResource(if (checkingAddress) R.string.own_hub_checking else R.string.own_hub_check_save)) }
                addressFeedback?.let { message ->
                    Text(stringResource(message), color = if (message == R.string.devices_addresses_saved)
                        palette.secondary else palette.danger, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        item(key = "leave") {
            GlassCard(rows = true) {
                GlassRow(stringResource(R.string.devices_disconnect),
                    leading = { IconTile(Icons.Rounded.LinkOff, palette.danger) }, onClick = { leaving = true })
            }
        }
    }

    invite?.let { shown ->
        AlertDialog(
            onDismissRequest = { invite = null },
            confirmButton = { TextButton(onClick = { invite = null }) { Text(stringResource(R.string.done)) } },
            title = { Text(stringResource(R.string.devices_add)) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.devices_add_lead))
                    Spacer(Modifier.height(12.dp))
                    QrCode(shown.link, stringResource(R.string.devices_add))
                    Spacer(Modifier.height(12.dp))
                    Text(shown.code, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace))
                    Text(stringResource(R.string.devices_add_expires), color = palette.secondary,
                        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
            },
        )
    }
    renaming?.let { device ->
        var name by remember(device.id) { mutableStateOf(device.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            confirmButton = {
                TextButton(onClick = {
                    renaming = null
                    act { Hub.rename(context, device.id, name.trim()) }
                }) { Text(stringResource(R.string.devices_save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.devices_rename)) },
            text = { Field(stringResource(R.string.devices_name), name, { name = it }) },
        )
    }
    removing?.let { device ->
        AlertDialog(
            onDismissRequest = { removing = null },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    act { Hub.remove(context, device.id) }
                }) { Text(stringResource(R.string.devices_remove), color = palette.danger) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
            text = { Text(stringResource(R.string.devices_remove_confirm, device.name)) },
        )
    }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            confirmButton = {
                TextButton(onClick = {
                    leaving = false
                    scope.launch {
                        val me = Sync.me
                        withContext(Dispatchers.IO) { if (me != null) Hub.remove(context, me) }
                        Sync.stop()
                        LinkService.stop(context)
                        Sync.leave(context)
                        back()
                    }
                }) { Text(stringResource(R.string.devices_disconnect_short), color = palette.danger) }
            },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text(stringResource(R.string.cancel)) } },
            text = { Text(stringResource(R.string.devices_disconnect_confirm, Hub.name(context))) },
        )
    }
}

@Composable
private fun DeviceRow(device: Sync.Device, owner: Boolean, rename: () -> Unit, remove: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val mine = device.id == Sync.me
    val status = when {
        mine -> stringResource(R.string.devices_this)
        device.online -> stringResource(R.string.devices_online)
        device.lastSeenMs > 0 -> stringResource(R.string.devices_seen,
            DateUtils.getRelativeTimeSpanString(device.lastSeenMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
        else -> stringResource(R.string.devices_offline)
    }
    val details = listOfNotNull(
        status,
        device.battery?.let { "$it%" },
        device.platform.ifEmpty { null } ?: kindName(context, device.kind),
        device.appVersion.ifEmpty { null }?.let { "Ondaero $it" },
    ).joinToString(" · ")
    GlassRow(device.name, details, leading = {
        Box {
            IconTile(kindIcon(device.kind), if (device.online || mine) palette.good else palette.secondary)
        }
    }) {
        if (owner || mine) {
            GlassButton(null, Icons.Rounded.Edit, onClick = rename)
            if (!mine) {
                Spacer(Modifier.width(6.dp))
                GlassButton(null, Icons.Rounded.DeleteOutline, danger = true, onClick = remove)
            }
        }
    }
}

private fun kindIcon(kind: String): ImageVector = when (kind) {
    "phone" -> Icons.Rounded.PhoneAndroid
    "gnome" -> Icons.Rounded.Laptop
    else -> Icons.Rounded.Computer
}

fun kindName(context: Context, kind: String): String = context.getString(
    when (kind) {
        "phone" -> R.string.kind_phone
        "windows" -> R.string.kind_windows
        "gnome" -> R.string.kind_gnome
        else -> R.string.kind_other
    }
)

@Composable
private fun QrCode(text: String, description: String) {
    val bitmap = remember(text) {
        runCatching { BarcodeEncoder().encodeBitmap(text, BarcodeFormat.QR_CODE, 640, 640) }.getOrNull()
    }
    bitmap?.let { image: Bitmap ->
        Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp)) {
            Image(image.asImageBitmap(), null, Modifier.size(220.dp).semantics { contentDescription = description })
        }
    }
}

/** A device asking to join, shown over any screen of an owner's phone: Allow only if the numbers match. */
@Composable
fun JoinPrompt() {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val joins by Sync.joins.collectAsStateWithLifecycle()
    val request = joins.firstOrNull() ?: return
    val me by Sync.person.collectAsStateWithLifecycle()
    // Whose device: mine (null), someone on the hub, or a new person by name.
    var owner by remember(request.id) { mutableStateOf<String?>(null) }
    var newName by remember(request.id) { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    fun answer(allow: Boolean) {
        scope.launch {
            val person = owner?.takeIf { it != NEW_PERSON }
            val fresh = newName.takeIf { owner == NEW_PERSON }
            if (withContext(Dispatchers.IO) { Hub.answerJoin(context, request.id, allow, person, fresh) }) Sync.joinDone(request.id)
        }
    }
    AlertDialog(
        onDismissRequest = {},
        confirmButton = { TextButton(onClick = { answer(true) }) { Text(stringResource(R.string.join_allow)) } },
        dismissButton = {
            TextButton(onClick = { answer(false) }) { Text(stringResource(R.string.join_deny), color = palette.danger) }
        },
        title = { Text(stringResource(R.string.join_title, request.name)) },
        text = {
            Column {
                Text(request.platform.ifEmpty { kindName(context, request.kind) }, color = palette.secondary)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.join_check), color = palette.secondary)
                Text(request.check.chunked(3).joinToString(" "),
                    style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 40.sp),
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                if (request.people.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.join_whose), color = palette.secondary)
                    val label = when (owner) {
                        null -> stringResource(R.string.join_whose_me)
                        NEW_PERSON -> stringResource(R.string.join_whose_new)
                        else -> request.people.firstOrNull { it.id == owner }?.name.orEmpty()
                    }
                    Box {
                        TextButton({ choosing = true }) { Text(label) }
                        DropdownMenu(choosing, { choosing = false }) {
                            DropdownMenuItem({ Text(stringResource(R.string.join_whose_me)) }, onClick = { owner = null; choosing = false })
                            request.people.filter { it.id != me?.id }.forEach { person ->
                                DropdownMenuItem({ Text(person.name) }, onClick = { owner = person.id; choosing = false })
                            }
                            DropdownMenuItem({ Text(stringResource(R.string.join_whose_new)) }, onClick = { owner = NEW_PERSON; choosing = false })
                        }
                    }
                    if (owner == NEW_PERSON) {
                        androidx.compose.material3.OutlinedTextField(newName, { newName = it }, singleLine = true,
                            label = { Text(stringResource(R.string.join_whose_name)) })
                    }
                }
            }
        },
    )
}

private const val NEW_PERSON = "\u0000new"
