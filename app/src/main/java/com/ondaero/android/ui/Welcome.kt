// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.ondaero.android.Hub
import com.ondaero.android.HubEndpoint
import com.ondaero.android.Joining
import com.ondaero.android.LinkService
import com.ondaero.android.Onboarding
import com.ondaero.android.Onboarding.Stage
import com.ondaero.android.R
import com.ondaero.android.Sync
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val HUB_README = "https://github.com/ondaero/ondaero-hub#readme"
private const val START_COMMAND = "docker compose up -d"

/**
 * Getting started, full screen (onboarding spec C1–C5): Welcome's three choices, how to run a new hub, finding the
 * hub, setting it up or signing in, then the question about this phone's own tasks. [close] leaves it (back to the
 * planner); [useHere] is "Use on this device only".
 */
@Composable
fun OnboardingFlow(start: Stage, padding: PaddingValues, close: () -> Unit, useHere: () -> Unit, startCode: String = "",
    firstRun: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stage by remember(start) { mutableStateOf(start) }
    var fromNewHub by remember { mutableStateOf(false) }
    // A join or setup on its way: its step (null: none), and what went wrong last.
    var step by remember { mutableStateOf<Joining.Step?>(null) }
    var problem by remember { mutableStateOf<Joining.Problem?>(null) }
    // Pairing secrets stay in memory only, never in the saved state.
    var code by remember(start) { mutableStateOf(startCode) }

    fun go(next: Stage) {
        if (next is Stage.Find && next.fromNewHub) fromNewHub = true
        if (next == Stage.Welcome) fromNewHub = false
        problem = null
        step = null
        stage = next
    }

    fun back() {
        if (step != null && step !is Joining.Step.Failed) return
        val previous = Onboarding.back(stage, fromNewHub)
        if (previous == null) close() else go(previous)
    }

    fun joined() {
        LinkService.start(context)
        Sync.restart(context)
        stage = Stage.Done(Hub.name(context), Sync.localAsk.value)
        step = null
    }

    fun run(work: ((Joining.Step) -> Unit) -> Unit) {
        if (step != null && step !is Joining.Step.Failed) return
        problem = null
        step = Joining.Step.Connecting
        scope.launch(Dispatchers.IO) {
            work { next -> step = next; if (next is Joining.Step.Failed) problem = next.problem }
            if (step == Joining.Step.Done) withContext(Dispatchers.Main) { joined() }
        }
    }

    fun join(ticket: Joining.Ticket) = run { tell -> Joining.join(context, ticket, tell) }

    // On the first run, Back at Welcome leaves the app (no choice made yet); opened later, it goes back to the planner.
    BackHandler(stage !is Stage.Done && !(firstRun && stage == Stage.Welcome)) { back() }

    val busy = step != null && step !is Joining.Step.Failed
    val titleBack: (() -> Unit)? = if (stage == Stage.Welcome || stage is Stage.Done || busy) null else ({ back() })
    val state = rememberLazyListState()
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize().hazeSource(LocalHaze.current, zIndex = 1f),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(Ui.gap),
    ) {
        when (val now = stage) {
            Stage.Welcome -> welcome(go = ::go, useHere = useHere)
            Stage.NewHub -> newHub(back = titleBack) { go(Stage.Find(fromNewHub = true)) }
            is Stage.Find -> item(key = "find") {
                FindHub(titleBack, chosen = { go(Onboarding.afterFind(it)) }, scanned = { ticket ->
                    val hub = Onboarding.Target(ticket.name, ticket.hosts, ticket.port, ticket.fingerprint, false, false)
                    code = ticket.code
                    go(Stage.Code(hub))
                    join(ticket)
                })
            }
            is Stage.Setup -> item(key = "setup") {
                SetupHub(now.hub, titleBack, step, problem, signIn = { go(Stage.SignIn(now.hub.copy(setup = false))) }) { form ->
                    run { tell -> Joining.setup(context, now.hub, form, tell) }
                }
            }
            is Stage.SignIn -> signIn(now.hub, titleBack) { choice ->
                go(when (choice) {
                    Onboarding.Choice.DeviceCode -> Stage.Code(now.hub)
                    Onboarding.Choice.Invited -> Stage.Code(now.hub, invited = true)
                    Onboarding.Choice.Email -> Stage.Email(now.hub)
                })
            }
            is Stage.Code -> item(key = "code") {
                CodeEntry(now.hub, now.invited, titleBack, code, { code = it }, step, problem) { ticket -> join(ticket) }
            }
            is Stage.Email -> item(key = "email") {
                EmailSignIn(now, titleBack, step, problem, sent = { stage = now.copy(sentTo = it) }) { ticket -> join(ticket) }
            }
            is Stage.Done -> item(key = "done") { Joined(now, close) }
        }
    }
}

private fun LazyListScope.welcome(go: (Stage) -> Unit, useHere: () -> Unit) {
    item(key = "welcome-title") {
        Column(Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 16.dp, start = 8.dp, end = 8.dp)) {
            Text(stringResource(R.string.ob_welcome_title), style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.ob_welcome_lead), style = MaterialTheme.typography.titleMedium,
                color = LocalPalette.current.secondary)
        }
    }
    item(key = "choice-local") {
        BigChoice(Icons.Rounded.PhoneAndroid, stringResource(R.string.ob_local), stringResource(R.string.ob_local_about),
            onClick = useHere)
    }
    item(key = "choice-join") {
        BigChoice(Icons.AutoMirrored.Rounded.Login, stringResource(R.string.ob_join), stringResource(R.string.ob_join_about),
            prominent = true) { go(Stage.Find()) }
    }
    item(key = "choice-new") {
        BigChoice(Icons.Rounded.Dns, stringResource(R.string.ob_new), stringResource(R.string.ob_new_about)) {
            go(Stage.NewHub)
        }
    }
}

/** One of Welcome's three large choices. */
@Composable
private fun BigChoice(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, about: String,
    prominent: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    GlassCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, if (prominent) palette.accent else palette.good, 48.dp)
            Spacer(Modifier.padding(start = 14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(2.dp))
                Text(about, style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
        }
    }
}

private fun LazyListScope.newHub(back: (() -> Unit)?, next: () -> Unit) {
    item(key = "new-title") { AppTopBar(stringResource(R.string.ob_new), back = back) }
    item(key = "new-steps") {
        val context = LocalContext.current
        val palette = LocalPalette.current
        val clipboard = LocalClipboardManager.current
        var copied by remember { mutableStateOf(false) }
        GlassCard {
            Text("1. " + stringResource(R.string.ob_new_step1), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(12.dp))
            Text("2. " + stringResource(R.string.ob_new_step2), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(6.dp))
            Text(START_COMMAND, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.padding(start = 4.dp))
            GlassButton(stringResource(if (copied) R.string.ob_copied else R.string.ob_copy_command), Icons.Rounded.ContentCopy,
                Modifier.padding(top = 8.dp)) {
                clipboard.setText(AnnotatedString(START_COMMAND))
                copied = true
            }
            Spacer(Modifier.height(12.dp))
            Text("3. " + stringResource(R.string.ob_new_step3), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.ob_setup_code_where), style = MaterialTheme.typography.bodySmall, color = palette.secondary,
                modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(HUB_README))) }
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ob_readme)) }
        }
    }
    item(key = "new-next") {
        GlassButton(stringResource(R.string.ob_next), modifier = Modifier.fillMaxWidth(), prominent = true, onClick = next)
    }
}

/** Hubs on this network (a new one marked), an address typed, or a QR code; tasks kept from an earlier hub first. */
@Composable
private fun FindHub(back: (() -> Unit)?, chosen: (Onboarding.Target) -> Unit, scanned: (Joining.Ticket) -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<List<Joining.Found>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Int?>(null) }
    var prior by remember { mutableStateOf(Hub.hasPreviousIdentity(context)) }
    var clearing by remember { mutableStateOf(false) }

    fun search() {
        if (searching) return
        searching = true
        scope.launch {
            found = withContext(Dispatchers.IO) { Joining.discover() }
            searching = false
        }
    }
    LaunchedEffect(Unit) { search() }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        val text = result.contents ?: return@rememberLauncherForActivityResult
        val ticket = Joining.parse(text)
        if (ticket != null) scanned(ticket) else note = R.string.ob_scan_wrong
    }
    val scanPrompt = stringResource(R.string.ob_scan_prompt)

    Column(verticalArrangement = Arrangement.spacedBy(Ui.gap)) {
        AppTopBar(stringResource(R.string.ob_find_title), back = back)
        if (prior) {
            GlassCard {
                Text(stringResource(R.string.own_hub_retained), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { clearing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.own_hub_clear_previous), color = palette.danger)
                }
            }
        }
        GlassCard(rows = true) {
            if (searching) Text(stringResource(R.string.ob_find_searching), color = palette.secondary, modifier = Modifier.rowInset())
            found?.let { list ->
                if (list.isEmpty() && !searching) {
                    Text(stringResource(R.string.ob_find_none), color = palette.secondary, modifier = Modifier.rowInset())
                }
                list.forEach { hub ->
                    GlassRow(hub.name, hub.host, leading = { IconTile(Icons.Rounded.Computer, if (hub.setup) palette.accent else palette.good) },
                        onClick = { chosen(Onboarding.target(hub)) }) {
                        if (hub.setup) StatusPill(stringResource(R.string.ob_badge_setup), palette.accent)
                    }
                }
            }
            GlassRow(stringResource(R.string.ob_find_again), leading = { IconTile(Icons.Rounded.Refresh, palette.secondary) },
                onClick = if (searching) null else ({ search() }))
        }
        GlassCard(rows = true) {
            GlassRow(stringResource(R.string.ob_scan), leading = { IconTile(Icons.Rounded.QrCodeScanner, palette.accent) }, onClick = {
                note = null
                scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(scanPrompt)
                    .setBeepEnabled(false).setOrientationLocked(false))
            })
            GlassRow(stringResource(R.string.ob_address), leading = { IconTile(Icons.Rounded.Edit, palette.accent) },
                onClick = { manual = !manual })
            if (manual) CardBlock {
                Field(stringResource(R.string.ob_address_hint), address, { address = it; note = null }, keyboard = KeyboardType.Uri)
                TextButton(onClick = { advanced = !advanced }) { Text(stringResource(R.string.ob_advanced), color = palette.secondary) }
                if (advanced) {
                    Field(stringResource(R.string.ob_advanced_check), fingerprint, { fingerprint = it; note = null })
                }
                val endpoint = HubEndpoint.parse(address)
                val pin = HubEndpoint.pin(fingerprint)
                GlassButton(stringResource(if (checking) R.string.ob_checking else R.string.ob_continue), modifier = Modifier.fillMaxWidth(),
                    prominent = true) {
                    if (checking) return@GlassButton
                    when {
                        endpoint == null -> note = R.string.ob_address_invalid
                        fingerprint.isNotBlank() && pin == null -> note = R.string.ob_advanced_invalid
                        else -> {
                            checking = true
                            scope.launch {
                                val hub = withContext(Dispatchers.IO) { Joining.info(endpoint.host, endpoint.port, pin) }
                                checking = false
                                if (hub == null) note = R.string.ob_address_not_reached else chosen(hub)
                            }
                        }
                    }
                }
            }
            note?.let { Text(stringResource(it), color = palette.danger, modifier = Modifier.rowInset()) }
        }
    }
    if (clearing) ClearPreviousDialog(dismiss = { clearing = false }) {
        clearing = false
        prior = false
    }
}

/** The certificate for those who check it: only here, behind "Advanced". */
@Composable
private fun AdvancedLine(hub: Onboarding.Target) {
    val fingerprint = hub.fingerprint ?: return
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Column {
        TextButton(onClick = { open = !open }) { Text(stringResource(R.string.ob_advanced), color = palette.secondary) }
        if (open) Text(stringResource(R.string.ob_advanced_fingerprint, fingerprint.chunked(4).joinToString(" ")),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = palette.secondary,
            modifier = Modifier.padding(horizontal = 12.dp))
    }
}

@Composable
private fun SetupHub(hub: Onboarding.Target, back: (() -> Unit)?, step: Joining.Step?, problem: Joining.Problem?, signIn: () -> Unit,
    setUp: (Joining.SetupForm) -> Unit) {
    val palette = LocalPalette.current
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var hubName by remember(hub) { mutableStateOf(hub.name) }
    Column(verticalArrangement = Arrangement.spacedBy(Ui.gap)) {
        AppTopBar(stringResource(R.string.ob_setup_title, hub.name), back = back)
        if (step != null && step !is Joining.Step.Failed) { Progress(step); return@Column }
        problem?.let { ProblemCard(it) }
        if (problem == Joining.Problem.AlreadySetUp) {
            GlassButton(stringResource(R.string.ob_join), modifier = Modifier.fillMaxWidth(), prominent = true, onClick = signIn)
        }
        GlassCard {
            Field(stringResource(R.string.ob_setup_code), code, { code = it.uppercase() })
            Text(stringResource(R.string.ob_setup_code_where), style = MaterialTheme.typography.bodySmall, color = palette.secondary,
                modifier = Modifier.padding(start = 4.dp))
            Field(stringResource(R.string.ob_your_name), name, { name = it })
            if (name.isNotBlank() && Onboarding.name(name) == null) Text(stringResource(R.string.ob_name_invalid), color = palette.danger)
            Field(stringResource(R.string.ob_email_optional), email, { email = it }, keyboard = KeyboardType.Email)
            if (!Onboarding.optionalEmailOk(email)) Text(stringResource(R.string.ob_email_invalid), color = palette.danger)
            Field(stringResource(R.string.ob_hub_name), hubName, { hubName = it })
            Spacer(Modifier.height(8.dp))
            val ready = Onboarding.setupReady(code, name, email, hubName)
            GlassButton(stringResource(R.string.ob_setup_go), modifier = Modifier.fillMaxWidth(), prominent = ready) {
                if (ready) setUp(Joining.SetupForm(code, name, email, hubName))
            }
            AdvancedLine(hub)
        }
    }
}

private fun LazyListScope.signIn(hub: Onboarding.Target, back: (() -> Unit)?, choose: (Onboarding.Choice) -> Unit) {
    item(key = "signin-title") { AppTopBar(stringResource(R.string.ob_signin_title, hub.name), back = back) }
    item(key = "signin-choices") {
        val palette = LocalPalette.current
        GlassCard(rows = true) {
            Onboarding.choices(hub).forEach { choice ->
                val (icon, title, about) = when (choice) {
                    Onboarding.Choice.DeviceCode -> Triple(Icons.Rounded.Key, R.string.ob_choice_device, R.string.ob_choice_device_about)
                    Onboarding.Choice.Email -> Triple(Icons.Rounded.Email, R.string.ob_choice_email, R.string.ob_choice_email_about)
                    Onboarding.Choice.Invited -> Triple(Icons.Rounded.AddCircleOutline, R.string.ob_choice_invited, R.string.ob_choice_invited_about)
                }
                GlassRow(stringResource(title), stringResource(about), leading = { IconTile(icon, palette.accent) },
                    onClick = { choose(choice) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
                }
            }
            AdvancedLine(hub)
        }
    }
}

/** A code from another device or an invite: typed, pasted as a link, or scanned. */
@Composable
private fun CodeEntry(hub: Onboarding.Target, invited: Boolean, back: (() -> Unit)?, code: String, change: (String) -> Unit,
    step: Joining.Step?, problem: Joining.Problem?, join: (Joining.Ticket) -> Unit) {
    val palette = LocalPalette.current
    var wrongScan by remember { mutableStateOf(false) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        val ticket = result.contents?.let { Joining.parse(it) }
        wrongScan = result.contents != null && ticket == null
        if (ticket != null) { change(ticket.code); join(ticket) }
    }
    val scanPrompt = stringResource(R.string.ob_scan_prompt)
    Column(verticalArrangement = Arrangement.spacedBy(Ui.gap)) {
        AppTopBar(stringResource(if (invited) R.string.ob_choice_invited else R.string.ob_choice_device), hub.name, back = back)
        if (step != null && step !is Joining.Step.Failed) { Progress(step); return@Column }
        problem?.let { ProblemCard(it) }
        GlassCard {
            Text(stringResource(if (invited) R.string.ob_choice_invited_about else R.string.ob_choice_device_about),
                style = MaterialTheme.typography.bodyMedium)
            Field(stringResource(R.string.ob_code_label), code, { change(it); wrongScan = false })
            Text(stringResource(if (invited) R.string.ob_code_invited_hint else R.string.ob_code_device_hint),
                style = MaterialTheme.typography.bodySmall, color = palette.secondary, modifier = Modifier.padding(start = 4.dp))
            val typed = Onboarding.typed(code)
            if (typed is Onboarding.Typed.Link) {
                Text(stringResource(R.string.ob_link_hub, typed.ticket.name), color = palette.secondary,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            }
            if (wrongScan) Text(stringResource(R.string.ob_scan_wrong), color = palette.danger)
            Spacer(Modifier.height(8.dp))
            val ready = typed is Onboarding.Typed.Link || (typed is Onboarding.Typed.Code && Onboarding.deviceCodeReady(code))
            GlassButton(stringResource(R.string.ob_join_go), modifier = Modifier.fillMaxWidth(), prominent = ready) {
                when (typed) {
                    is Onboarding.Typed.Link -> join(typed.ticket)
                    is Onboarding.Typed.Code -> if (ready) join(hub.ticket(typed.code))
                    null -> Unit
                }
            }
            if (!invited) {
                GlassButton(stringResource(R.string.ob_scan), Icons.Rounded.QrCodeScanner, Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(scanPrompt)
                        .setBeepEnabled(false).setOrientationLocked(false))
                }
            }
        }
    }
}

/** Sign-in by e-mail: the address, then the 8-letter code mailed to it. */
@Composable
private fun EmailSignIn(stage: Stage.Email, back: (() -> Unit)?, step: Joining.Step?, problem: Joining.Problem?,
    sent: (String) -> Unit, join: (Joining.Ticket) -> Unit) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf(stage.sentTo.orEmpty()) }
    var code by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(Ui.gap)) {
        AppTopBar(stringResource(R.string.ob_choice_email), stage.hub.name, back = back)
        if (step != null && step !is Joining.Step.Failed) { Progress(step); return@Column }
        problem?.let { ProblemCard(it) }
        GlassCard {
            if (stage.sentTo == null) {
                Field(stringResource(R.string.ob_email_label), email, { email = it; note = null }, keyboard = KeyboardType.Email)
                Spacer(Modifier.height(8.dp))
                val ready = Onboarding.email(email) != null && !asking
                GlassButton(stringResource(if (asking) R.string.ob_checking else R.string.ob_email_send), modifier = Modifier.fillMaxWidth(),
                    prominent = ready) {
                    if (!ready) { if (!asking) note = R.string.ob_email_invalid; return@GlassButton }
                    asking = true
                    scope.launch {
                        val answer = withContext(Dispatchers.IO) { Joining.emailCode(stage.hub, email) }
                        asking = false
                        when (answer) {
                            Joining.Mailed.Sent -> sent(Onboarding.email(email) ?: email)
                            Joining.Mailed.TooMany -> note = R.string.ob_email_too_many
                            Joining.Mailed.NotOffered -> note = R.string.ob_email_not_offered
                            Joining.Mailed.NotReached -> note = R.string.ob_email_not_reached
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.MarkEmailRead, palette.good)
                    Spacer(Modifier.padding(start = 12.dp))
                    Text(stringResource(R.string.ob_email_sent), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
                Field(stringResource(R.string.ob_email_code), code, { code = it.uppercase() })
                Spacer(Modifier.height(8.dp))
                val ready = Onboarding.emailCodeReady(code)
                GlassButton(stringResource(R.string.ob_join_go), modifier = Modifier.fillMaxWidth(), prominent = ready) {
                    if (ready) join(stage.hub.ticket(code))
                }
            }
            note?.let { Text(stringResource(it), color = palette.danger, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
}

/** Joined: "Connected to <hub>.", and once, whether this phone's own tasks move there. */
@Composable
private fun Joined(stage: Stage.Done, close: () -> Unit) {
    val palette = LocalPalette.current
    val listName = stringResource(R.string.ob_local_list)
    val ask by Sync.localAsk.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(Ui.gap), modifier = Modifier.padding(top = 40.dp)) {
        GlassCard {
            Text(stringResource(R.string.ob_connected, stage.hubName), style = MaterialTheme.typography.headlineSmall)
            if (ask > 0) {
                Spacer(Modifier.height(16.dp))
                Text(pluralStringResource(R.plurals.ob_move_question, ask, ask), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(R.string.ob_move_about), style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
                Spacer(Modifier.height(12.dp))
                GlassButton(stringResource(R.string.ob_move), modifier = Modifier.fillMaxWidth(), prominent = true) {
                    Sync.moveLocal()
                    close()
                }
                Spacer(Modifier.height(8.dp))
                GlassButton(stringResource(R.string.ob_keep), modifier = Modifier.fillMaxWidth()) {
                    Sync.keepLocal(listName)
                    close()
                }
            } else {
                Spacer(Modifier.height(16.dp))
                GlassButton(stringResource(R.string.ob_done), modifier = Modifier.fillMaxWidth(), prominent = true, onClick = close)
            }
        }
    }
}

@Composable
private fun ProblemCard(problem: Joining.Problem) {
    GlassCard { Text(problemText(problem), style = MaterialTheme.typography.bodyLarge, color = LocalPalette.current.danger) }
}

@Composable
private fun Progress(step: Joining.Step) {
    val palette = LocalPalette.current
    GlassCard {
        when (step) {
            is Joining.Step.Confirm -> {
                Text(stringResource(R.string.ob_confirm), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                Text(Onboarding.check(step.check),
                    style = MaterialTheme.typography.displayMedium.copy(fontFamily = FontFamily.Monospace),
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.ob_confirm_hint), color = palette.secondary)
            }
            Joining.Step.Done -> Text(stringResource(R.string.connect_done), style = MaterialTheme.typography.titleLarge)
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.Wifi, palette.accent)
                Spacer(Modifier.padding(start = 12.dp))
                Text(stringResource(R.string.connect_checking), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

@Composable
private fun problemText(problem: Joining.Problem): String = stringResource(
    when (problem) {
        Joining.Problem.NotReached -> R.string.connect_problem_not_reached
        Joining.Problem.WrongCode -> R.string.connect_problem_wrong_code
        Joining.Problem.TooManyTries -> R.string.connect_problem_too_many
        Joining.Problem.Denied -> R.string.connect_problem_denied
        Joining.Problem.Expired -> R.string.connect_problem_expired
        Joining.Problem.NotSameHub -> R.string.connect_problem_not_same
        Joining.Problem.OtherHub -> R.string.connect_problem_other_hub
        Joining.Problem.AlreadySetUp -> R.string.ob_problem_set_up
        Joining.Problem.EmailTaken -> R.string.profile_email_taken
        Joining.Problem.BadField -> R.string.ob_problem_bad_field
    }
)
