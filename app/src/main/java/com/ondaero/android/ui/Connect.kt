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
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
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
import com.ondaero.android.Onboarding
import com.ondaero.android.LinkService
import com.ondaero.android.R
import com.ondaero.android.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ClearPreviousDialog(dismiss: () -> Unit, cleared: () -> Unit) {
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

    val spaces by Sync.spaces.collectAsStateWithLifecycle()
    val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
    val status by Sync.status.collectAsStateWithLifecycle()
    val ownSpaces = spaces.filter { it.role == "owner" }
    var inviting by remember { mutableStateOf(false) }
    // An Ondaero account: no hub to own or address to change; a new device signs in with the account's e-mail.
    val cloud = Hub.isCloud(context) || capabilities?.account == true

    Page(stringResource(R.string.devices_title), state, padding, back = back) {
        item(key = "profile-title") { SectionTitle(stringResource(R.string.profile_title)) }
        item(key = "profile") { ProfileCard(signOut = { leaving = true }, deleted = back) }
        item(key = "devices-title") { SectionTitle(stringResource(R.string.devices_title)) }
        item(key = "list") {
            GlassCard(rows = true) {
                devices.filter { !it.legacy }.sortedWith(compareBy({ it.id != Sync.me }, { !it.online }, { it.name }))
                    .forEach { device -> DeviceRow(device, owner, { renaming = device }, { removing = device }) }
                said?.let { Text(it, color = palette.danger, modifier = Modifier.rowInset()) }
            }
        }
        if (cloud) {
            item(key = "account-add") { Text(stringResource(R.string.account_add_device), color = palette.secondary) }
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
        // Hub owners, and owners of a workspace (for that workspace), invite people; only a hub with workspaces.
        if ((owner || ownSpaces.isNotEmpty()) && capabilities?.personInvites == true && status == Sync.Status.Online) {
            item(key = "invite-person") {
                GlassButton(stringResource(R.string.invite_person), Icons.Rounded.PersonAdd, Modifier.fillMaxWidth()) {
                    inviting = true
                }
            }
        }
        if (!cloud) item(key = "hub-title") { SectionTitle(Hub.name(context)) }
        if (!cloud) item(key = "hub") {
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
    }
    if (inviting) InvitePersonDialog(ownSpaces) { inviting = false }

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
                }) { Text(stringResource(R.string.profile_sign_out_short), color = palette.danger) }
            },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text(stringResource(R.string.cancel)) } },
            text = {
                Text(if (cloud) stringResource(R.string.account_sign_out_confirm)
                    else stringResource(R.string.profile_sign_out_confirm, Hub.name(context)))
            },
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
internal fun QrCode(text: String, description: String) {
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
        confirmButton = {
            TextButton(enabled = owner != NEW_PERSON || Onboarding.name(newName) != null, onClick = { answer(true) }) {
                Text(stringResource(R.string.join_allow))
            }
        },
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
                // On a cloud hub the device is always the account's own: nobody to choose.
                val capabilities by Sync.capabilities.collectAsStateWithLifecycle()
                if (request.people.isNotEmpty() && !Hub.isCloud(context) && capabilities?.account != true) {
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
