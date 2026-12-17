// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.content.Intent
import android.text.format.DateUtils
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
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
import com.ondaero.android.Account
import com.ondaero.android.CloudSettings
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val HUB_README = "https://github.com/ondaero/ondaero-hub#readme"
private const val START_COMMAND = "docker compose up -d"

/**
 * Getting started, its own full screen with no planner chrome (onboarding spec C1–C5, Welcome v2), one step at a time:
 * Welcome's three choices (this device, an Ondaero account, one's own server), the account's "soon" screen, one's own
 * server (connect or install), how to run a new hub, finding the hub, setting it up or signing in, waiting for the other device,
 * then the question about this phone's own tasks. Every step after Welcome has a top bar (Back and the step's
 * title), its content, and its main button pinned at the bottom. [close] leaves it; [useHere] is "Use on this device
 * only".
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
    val busy = step != null && step !is Joining.Step.Failed

    fun go(next: Stage) {
        if (next is Stage.Find && next.fromNewHub) fromNewHub = true
        if (next == Stage.Welcome || next == Stage.SelfHost) fromNewHub = false
        problem = null
        step = null
        stage = next
    }

    fun back() {
        when (val action = Onboarding.onBack(stage, fromNewHub, busy, firstRun)) {
            Onboarding.BackAction.Stay, Onboarding.BackAction.Leave -> Unit
            Onboarding.BackAction.Close -> close()
            is Onboarding.BackAction.Go -> go(action.stage)
        }
    }

    fun joined() {
        LinkService.start(context)
        Sync.restart(context)
        stage = Stage.Done(Hub.name(context), Sync.localAsk.value)
        step = null
    }

    fun run(work: ((Joining.Step) -> Unit) -> Unit) {
        if (busy) return
        problem = null
        step = Joining.Step.Connecting
        scope.launch(Dispatchers.IO) {
            work { next -> step = next; if (next is Joining.Step.Failed) problem = next.problem }
            if (step == Joining.Step.Done) withContext(Dispatchers.Main) { joined() }
        }
    }

    fun join(ticket: Joining.Ticket) = run { tell -> Joining.join(context, ticket, tell) }

    // System Back goes one step back; on the first run, at Welcome it leaves the app (no choice made yet).
    BackHandler(Onboarding.onBack(stage, fromNewHub, busy, firstRun) != Onboarding.BackAction.Leave) { back() }

    val titleBack: (() -> Unit)? = if (Onboarding.showsBack(stage, busy)) ({ back() }) else null
    AnimatedContent(stage, Modifier.fillMaxSize(), transitionSpec = { fadeIn().togetherWith(fadeOut()) },
        contentKey = { it::class }, label = "onboarding") { now ->
        when (now) {
            Stage.Welcome -> Welcome(padding, go = ::go, useHere = useHere)
            Stage.Cloud -> CloudSoon(padding, titleBack, selfHost = { go(Stage.SelfHost) }, useHere = useHere)
            Stage.SelfHost -> SelfHost(padding, titleBack, connect = { go(Stage.Find()) }, install = { go(Stage.NewHub) })
            Stage.NewHub -> NewHub(padding, titleBack) { go(Stage.Find(fromNewHub = true)) }
            is Stage.Find -> FindHub(padding, titleBack, chosen = { go(Onboarding.afterFind(it)) }, scanned = { ticket ->
                val hub = Onboarding.Target(ticket.name, ticket.hosts, ticket.port, ticket.fingerprint, false, false)
                code = ticket.code
                go(Stage.Code(hub))
                join(ticket)
            })
            is Stage.Setup -> SetupHub(padding, now.hub, titleBack, step, problem,
                signIn = { go(Stage.SignIn(now.hub.copy(setup = false))) }) { form ->
                run { tell -> Joining.setup(context, now.hub, form, tell) }
            }
            is Stage.SignIn -> SignIn(padding, now.hub, titleBack) { choice ->
                go(when (choice) {
                    Onboarding.Choice.DeviceCode -> Stage.Code(now.hub)
                    Onboarding.Choice.Invited -> Stage.Code(now.hub, invited = true)
                    Onboarding.Choice.Email -> Stage.Email(now.hub)
                })
            }
            is Stage.Code -> CodeEntry(padding, now.hub, now.invited, titleBack, code, { code = it }, step, problem) { join(it) }
            is Stage.Email -> {
                // The stage changes as the code is mailed (sentTo); the one shown is always the latest.
                val email = stage as? Stage.Email ?: now
                EmailSignIn(padding, email, titleBack, step, problem, sent = { stage = email.copy(sentTo = it) }) { join(it) }
            }
            is Stage.AccountEmail -> {
                // The stage changes as the code is mailed (sentTo); the one shown is always the latest.
                val account = stage as? Stage.AccountEmail ?: now
                AccountSignIn(padding, account, titleBack, sent = { stage = account.copy(sentTo = it) },
                    waiting = { go(it) }, joined = { joined() })
            }
            is Stage.AccountWait -> {
                val wait = stage as? Stage.AccountWait ?: now
                AccountWaiting(padding, wait, titleBack, ended = { stage = wait.copy(ended = it) }, joined = { joined() },
                    again = { go(Stage.AccountEmail(typed = wait.email)) },
                    recover = { go(Stage.AccountEmail(typed = wait.email, recover = true)) })
            }
            is Stage.Done -> Joined(padding, now, close)
        }
    }
}

/**
 * One step of getting started, full screen: the top bar (Back and the step's title; none on Welcome and Done), the
 * content scrolling between, and the step's main button(s) pinned at the bottom, over the keyboard.
 */
@Composable
private fun StepScreen(
    padding: PaddingValues,
    title: String?,
    back: (() -> Unit)?,
    subtitle: String? = null,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().hazeSource(LocalHaze.current, zIndex = 1f).padding(padding)) {
        if (title != null) AppTopBar(title, subtitle, back = back)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Ui.gap),
            content = content,
        )
        if (bottom != null) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                content = bottom)
        }
    }
}

/** The step's main button, pinned at the bottom: filled once what it needs is there. */
@Composable
private fun PrimaryButton(text: String, ready: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    GlassButton(text, icon, Modifier.fillMaxWidth().heightIn(min = 52.dp), prominent = ready, onClick = onClick)
}

/** A short error, inline where it happened. */
@Composable
private fun InlineError(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalPalette.current.danger,
        modifier = Modifier.padding(horizontal = 4.dp))
}

// Step 1: Welcome

@Composable
private fun Welcome(padding: PaddingValues, go: (Stage) -> Unit, useHere: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val cloudReady = remember { CloudSettings.ready(context) }
    StepScreen(padding, title = null, back = null) {
        Column(Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AppLogo()
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.ob_welcome_title), style = MaterialTheme.typography.displaySmall,
                textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.ob_welcome_lead), style = MaterialTheme.typography.titleMedium,
                color = palette.secondary, textAlign = TextAlign.Center)
        }
        ChoiceCard(Icons.Rounded.PhoneAndroid, stringResource(R.string.ob_local), stringResource(R.string.ob_local_about),
            onClick = useHere)
        ChoiceCard(Icons.Rounded.Cloud, stringResource(R.string.ob_cloud), stringResource(R.string.ob_cloud_about),
            badge = if (cloudReady) null else stringResource(R.string.ob_badge_soon), soon = true) {
            go(Onboarding.cloudCard(cloudReady))
        }
        ChoiceCard(Icons.Rounded.Dns, stringResource(R.string.ob_self), stringResource(R.string.ob_self_about),
            prominent = true, badge = stringResource(R.string.ob_badge_self)) { go(Stage.SelfHost) }
    }
}

// Ondaero account, while the cloud is not open yet

@Composable
private fun CloudSoon(padding: PaddingValues, back: (() -> Unit)?, selfHost: () -> Unit, useHere: () -> Unit) {
    StepScreen(padding, stringResource(R.string.ob_cloud), back, bottom = {
        GlassButton(stringResource(R.string.ob_self), Icons.Rounded.Dns, Modifier.fillMaxWidth().heightIn(min = 52.dp),
            onClick = selfHost)
        PrimaryButton(stringResource(R.string.ob_use_here), icon = Icons.Rounded.PhoneAndroid, onClick = useHere)
    }) {
        Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconTile(Icons.Rounded.Cloud, LocalPalette.current.accent, 72.dp)
        }
        GlassCard { Text(stringResource(R.string.ob_cloud_soon), style = MaterialTheme.typography.bodyLarge) }
    }
}

// Your own server: connect to it or install one

@Composable
private fun SelfHost(padding: PaddingValues, back: (() -> Unit)?, connect: () -> Unit, install: () -> Unit) {
    StepScreen(padding, stringResource(R.string.ob_self), back) {
        Text(stringResource(R.string.ob_self_lead), style = MaterialTheme.typography.bodyLarge,
            color = LocalPalette.current.secondary, modifier = Modifier.padding(horizontal = 4.dp))
        ChoiceCard(Icons.AutoMirrored.Rounded.Login, stringResource(R.string.ob_self_connect),
            stringResource(R.string.ob_self_connect_about), prominent = true, onClick = connect)
        ChoiceCard(Icons.Rounded.AddCircleOutline, stringResource(R.string.ob_self_install),
            stringResource(R.string.ob_self_install_about), onClick = install)
    }
}

/** The app's own mark, as on the launcher. */
@Composable
private fun AppLogo() {
    Box(Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)).background(colorResource(R.color.launcher_background)),
        contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.ic_launcher_foreground), stringResource(R.string.app_name),
            Modifier.requiredSize(144.dp))
    }
}

/** A large tappable choice: its icon, title (with an optional [badge] beside it), one line about it, and a chevron. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoiceCard(icon: ImageVector, title: String, about: String, prominent: Boolean = false, badge: String? = null,
    soon: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    GlassCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, if (prominent) palette.accent else palette.good, 48.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                if (badge == null) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.CenterVertically))
                        Box(Modifier.align(Alignment.CenterVertically)) {
                            StatusPill(badge, if (soon) palette.secondary else palette.accent)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(about, style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
        }
    }
}

// Set up a new hub: the guide

@Composable
private fun NewHub(padding: PaddingValues, back: (() -> Unit)?, next: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    StepScreen(padding, stringResource(R.string.ob_new), back, bottom = {
        PrimaryButton(stringResource(R.string.ob_continue), onClick = next)
    }) {
        GuideStep(1) { Text(stringResource(R.string.ob_new_step1), style = MaterialTheme.typography.bodyLarge) }
        GuideStep(2) {
            Text(stringResource(R.string.ob_new_step2), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            Text(START_COMMAND, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(palette.text.copy(alpha = if (palette.dark) 0.08f else 0.05f))
                    .padding(horizontal = 12.dp, vertical = 10.dp))
            Spacer(Modifier.height(8.dp))
            GlassButton(stringResource(if (copied) R.string.ob_copied else R.string.ob_copy_command), Icons.Rounded.ContentCopy) {
                clipboard.setText(AnnotatedString(START_COMMAND))
                copied = true
            }
        }
        GuideStep(3) {
            Text(stringResource(R.string.ob_new_step3), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.ob_setup_code_where), style = MaterialTheme.typography.bodySmall,
                color = palette.secondary, modifier = Modifier.padding(top = 4.dp))
        }
        GlassButton(stringResource(R.string.ob_readme), Icons.AutoMirrored.Rounded.OpenInNew, Modifier.fillMaxWidth()) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(HUB_README))) }
        }
    }
}

/** One numbered step of the guide. */
@Composable
private fun GuideStep(number: Int, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    GlassCard {
        Row {
            Box(Modifier.size(32.dp).clip(CircleShape).background(palette.accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center) {
                Text(number.toString(), style = MaterialTheme.typography.titleMedium, color = palette.accent)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).padding(top = 4.dp), content = content)
        }
    }
}

// Find your hub

/** Hubs on this network (a new one marked), an address typed, or a QR code; tasks kept from an earlier hub first. */
@Composable
private fun FindHub(padding: PaddingValues, back: (() -> Unit)?, chosen: (Onboarding.Target) -> Unit,
    scanned: (Joining.Ticket) -> Unit) {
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

    fun checkAddress() {
        if (checking) return
        val endpoint = HubEndpoint.parse(address)
        val pin = HubEndpoint.pin(fingerprint)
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

    StepScreen(padding, stringResource(R.string.ob_find_title), back, bottom = {
        if (manual) {
            PrimaryButton(stringResource(if (checking) R.string.ob_checking else R.string.ob_continue),
                ready = address.isNotBlank() && !checking) { checkAddress() }
        } else {
            PrimaryButton(stringResource(if (searching) R.string.ob_find_searching else R.string.ob_find_again),
                ready = !searching, icon = Icons.Rounded.Refresh) { search() }
        }
    }) {
        if (prior) {
            GlassCard {
                Text(stringResource(R.string.own_hub_retained), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { clearing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.own_hub_clear_previous), color = palette.danger)
                }
            }
        }
        SectionTitle(stringResource(R.string.ob_found))
        val list = found.orEmpty()
        if (searching && list.isEmpty()) {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = palette.accent, strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(R.string.ob_find_searching), color = palette.secondary)
                }
            }
        } else if (list.isEmpty()) {
            GlassCard { Text(stringResource(R.string.ob_find_none), color = palette.secondary) }
        }
        list.forEach { hub -> FoundHubCard(hub) { chosen(Onboarding.target(hub)) } }

        SectionTitle(stringResource(R.string.ob_find_other))
        GlassCard(rows = true) {
            GlassRow(stringResource(R.string.ob_scan), leading = { IconTile(Icons.Rounded.QrCodeScanner, palette.accent) }, onClick = {
                note = null
                scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(scanPrompt)
                    .setBeepEnabled(false).setOrientationLocked(false))
            }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary) }
            GlassRow(stringResource(R.string.ob_address), leading = { IconTile(Icons.Rounded.Edit, palette.accent) },
                onClick = { manual = !manual; note = null })
            if (manual) CardBlock {
                Field(stringResource(R.string.ob_address_hint), address, { address = it; note = null }, keyboard = KeyboardType.Uri)
                TextButton(onClick = { advanced = !advanced }) { Text(stringResource(R.string.ob_advanced), color = palette.secondary) }
                if (advanced) {
                    Field(stringResource(R.string.ob_advanced_check), fingerprint, { fingerprint = it; note = null })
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

/** A hub found on this network, as a card: name, address, and the badge when it still needs setting up. */
@Composable
private fun FoundHubCard(hub: Joining.Found, onClick: () -> Unit) {
    val palette = LocalPalette.current
    GlassCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.Computer, if (hub.setup) palette.accent else palette.good, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(hub.name, style = MaterialTheme.typography.titleMedium)
                Text(hub.host, style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
                if (hub.setup) {
                    Spacer(Modifier.height(6.dp))
                    StatusPill(stringResource(R.string.ob_badge_setup), palette.accent)
                }
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
        }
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

// Set up (a hub in setup)

@Composable
private fun SetupHub(padding: PaddingValues, hub: Onboarding.Target, back: (() -> Unit)?, step: Joining.Step?,
    problem: Joining.Problem?, signIn: () -> Unit, setUp: (Joining.SetupForm) -> Unit) {
    val palette = LocalPalette.current
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var hubName by remember(hub) { mutableStateOf(hub.name) }
    val title = stringResource(R.string.ob_setup_title, hub.name)
    if (step != null && step !is Joining.Step.Failed) { Waiting(padding, title, step); return }
    val ready = Onboarding.setupReady(code, name, email, hubName)
    StepScreen(padding, title, back, bottom = {
        PrimaryButton(stringResource(R.string.ob_setup_go), ready) {
            if (ready) setUp(Joining.SetupForm(code, name, email, hubName))
        }
    }) {
        GlassCard {
            Field(stringResource(R.string.ob_setup_code), code, { code = it.uppercase() })
            Text(stringResource(R.string.ob_setup_code_where), style = MaterialTheme.typography.bodySmall, color = palette.secondary,
                modifier = Modifier.padding(start = 4.dp))
            Field(stringResource(R.string.ob_your_name), name, { name = it })
            if (name.isNotBlank() && Onboarding.name(name) == null) InlineError(stringResource(R.string.ob_name_invalid))
            Field(stringResource(R.string.ob_email_optional), email, { email = it }, keyboard = KeyboardType.Email)
            if (!Onboarding.optionalEmailOk(email)) InlineError(stringResource(R.string.ob_email_invalid))
            Field(stringResource(R.string.ob_hub_name), hubName, { hubName = it })
            problem?.let { InlineError(problemText(it)) }
            if (problem == Joining.Problem.AlreadySetUp) {
                Spacer(Modifier.height(8.dp))
                GlassButton(stringResource(R.string.ob_join), Icons.AutoMirrored.Rounded.Login, onClick = signIn)
            }
            AdvancedLine(hub)
        }
    }
}

// Sign in (a hub in use)

@Composable
private fun SignIn(padding: PaddingValues, hub: Onboarding.Target, back: (() -> Unit)?, choose: (Onboarding.Choice) -> Unit) {
    StepScreen(padding, stringResource(R.string.ob_signin_title, hub.name), back) {
        Onboarding.choices(hub).forEach { choice ->
            val (icon, title, about) = when (choice) {
                Onboarding.Choice.DeviceCode -> Triple(Icons.Rounded.Key, R.string.ob_choice_device, R.string.ob_choice_device_about)
                Onboarding.Choice.Email -> Triple(Icons.Rounded.Email, R.string.ob_choice_email, R.string.ob_choice_email_about)
                Onboarding.Choice.Invited -> Triple(Icons.Rounded.AddCircleOutline, R.string.ob_choice_invited, R.string.ob_choice_invited_about)
            }
            ChoiceCard(icon, stringResource(title), stringResource(about), prominent = true) { choose(choice) }
        }
        AdvancedLine(hub)
    }
}

/** A code from another device or an invite: typed, pasted as a link, or scanned. */
@Composable
private fun CodeEntry(padding: PaddingValues, hub: Onboarding.Target, invited: Boolean, back: (() -> Unit)?, code: String,
    change: (String) -> Unit, step: Joining.Step?, problem: Joining.Problem?, join: (Joining.Ticket) -> Unit) {
    val palette = LocalPalette.current
    var wrongScan by remember { mutableStateOf(false) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        val ticket = result.contents?.let { Joining.parse(it) }
        wrongScan = result.contents != null && ticket == null
        if (ticket != null) { change(ticket.code); join(ticket) }
    }
    val scanPrompt = stringResource(R.string.ob_scan_prompt)
    val title = stringResource(if (invited) R.string.ob_choice_invited else R.string.ob_choice_device)
    if (step != null && step !is Joining.Step.Failed) { Waiting(padding, title, step, hub.name); return }
    val typed = Onboarding.typed(code)
    val ready = typed is Onboarding.Typed.Link || (typed is Onboarding.Typed.Code && Onboarding.deviceCodeReady(code))
    StepScreen(padding, title, back, subtitle = hub.name, bottom = {
        PrimaryButton(stringResource(R.string.ob_join_go), ready) {
            when (typed) {
                is Onboarding.Typed.Link -> join(typed.ticket)
                is Onboarding.Typed.Code -> if (ready) join(hub.ticket(typed.code))
                null -> Unit
            }
        }
    }) {
        GlassCard {
            Text(stringResource(if (invited) R.string.ob_choice_invited_about else R.string.ob_choice_device_about),
                style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Field(stringResource(R.string.ob_code_label), code, { change(it); wrongScan = false })
            Text(stringResource(if (invited) R.string.ob_code_invited_hint else R.string.ob_code_device_hint),
                style = MaterialTheme.typography.bodySmall, color = palette.secondary, modifier = Modifier.padding(start = 4.dp))
            if (typed is Onboarding.Typed.Link) {
                Text(stringResource(R.string.ob_link_hub, typed.ticket.name), color = palette.secondary,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            }
            if (wrongScan) InlineError(stringResource(R.string.ob_scan_wrong))
            problem?.let { InlineError(problemText(it)) }
        }
        if (!invited) {
            GlassButton(stringResource(R.string.ob_scan), Icons.Rounded.QrCodeScanner, Modifier.fillMaxWidth()) {
                scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(scanPrompt)
                    .setBeepEnabled(false).setOrientationLocked(false))
            }
        }
    }
}

/** Sign-in by e-mail: the address, then the 8-letter code mailed to it. */
@Composable
private fun EmailSignIn(padding: PaddingValues, stage: Stage.Email, back: (() -> Unit)?, step: Joining.Step?,
    problem: Joining.Problem?, sent: (String) -> Unit, join: (Joining.Ticket) -> Unit) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf(stage.sentTo.orEmpty()) }
    var code by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Int?>(null) }
    val title = stringResource(R.string.ob_choice_email)
    if (step != null && step !is Joining.Step.Failed) { Waiting(padding, title, step, stage.hub.name); return }

    fun send() {
        if (asking) return
        if (Onboarding.email(email) == null) { note = R.string.ob_email_invalid; return }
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

    StepScreen(padding, title, back, subtitle = stage.hub.name, bottom = {
        if (stage.sentTo == null) {
            PrimaryButton(stringResource(if (asking) R.string.ob_checking else R.string.ob_email_send),
                Onboarding.email(email) != null && !asking) { send() }
        } else {
            val ready = Onboarding.emailCodeReady(code)
            PrimaryButton(stringResource(R.string.ob_join_go), ready) { if (ready) join(stage.hub.ticket(code)) }
        }
    }) {
        GlassCard {
            if (stage.sentTo == null) {
                Field(stringResource(R.string.ob_email_label), email, { email = it; note = null }, keyboard = KeyboardType.Email)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.MarkEmailRead, palette.good)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.ob_email_sent), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(4.dp))
                Field(stringResource(R.string.ob_email_code), code, { code = it.uppercase() })
            }
            note?.let { InlineError(stringResource(it)) }
            problem?.let { InlineError(problemText(it)) }
        }
    }
}

// Ondaero account: the e-mail, the six digits mailed to it, and in

/**
 * Signing in to an Ondaero account ([CloudSettings.origin]): the e-mail, then the six-digit code mailed to it. A first
 * device is in at once; a new device of an account with devices goes on to wait for a yes ([AccountWaiting]).
 */
@Composable
private fun AccountSignIn(padding: PaddingValues, stage: Stage.AccountEmail, back: (() -> Unit)?, sent: (String) -> Unit,
    waiting: (Stage.AccountWait) -> Unit, joined: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val origin = remember { CloudSettings.origin(context) }
    var info by remember { mutableStateOf<Account.Info?>(null) }
    var email by remember { mutableStateOf(stage.sentTo ?: stage.typed) }
    // The code stays in memory only.
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Account.Problem?>(null) }
    var note by remember { mutableStateOf<Int?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val title = stringResource(R.string.ob_cloud)
    if (busy && stage.sentTo != null) { Waiting(padding, title, Joining.Step.Connecting, stage.sentTo); return }

    suspend fun known(): Account.Info? =
        info ?: withContext(Dispatchers.IO) { Account.info(context, origin) }.also { info = it }

    fun send(to: String) {
        if (busy) return
        val mail = Onboarding.email(to) ?: run { note = R.string.ob_email_invalid; return }
        problem = null
        note = null
        if (Account.rejoin(context, origin, mail) == Account.Rejoin.ClearFirst) { problem = Account.Problem.OtherHub; return }
        busy = true
        scope.launch {
            val hub = known()
            when {
                hub == null -> problem = Account.Problem.NotReached
                !hub.cloud -> problem = Account.Problem.NotCloud
                else -> when (withContext(Dispatchers.IO) { Account.emailCode(context, origin, mail) }) {
                    Account.Mailed.Sent -> { code = ""; sent(mail) }
                    Account.Mailed.TooMany -> note = R.string.account_email_too_many
                    Account.Mailed.Busy -> problem = Account.Problem.Busy
                    Account.Mailed.NotReached -> problem = Account.Problem.NotReached
                }
            }
            busy = false
        }
    }

    fun signIn(to: String) {
        if (busy || !Onboarding.accountCodeReady(code)) return
        problem = null
        note = null
        busy = true
        scope.launch {
            val hub = known()
            val answer = if (hub == null) Account.Answer.Failed(Account.Problem.NotReached)
                else withContext(Dispatchers.IO) { Account.signIn(context, origin, hub, to, code, stage.recover) }
            busy = false
            when (answer) {
                is Account.Answer.In -> {
                    withContext(Dispatchers.IO) { Account.keep(context, origin, to, answer) }
                    joined()
                }
                is Account.Answer.Waiting -> waiting(Stage.AccountWait(to, answer.check, answer.joinId, answer.recoverAfterMs))
                is Account.Answer.Failed -> {
                    problem = answer.problem
                    if (answer.problem == Account.Problem.WrongCode) code = ""
                }
                else -> problem = Account.Problem.NotReached
            }
        }
    }

    val sentTo = stage.sentTo
    StepScreen(padding, title, back, subtitle = sentTo, bottom = {
        if (sentTo == null) {
            PrimaryButton(stringResource(if (busy) R.string.ob_checking else R.string.ob_email_send),
                Onboarding.email(email) != null && !busy) { send(email) }
        } else {
            val ready = Onboarding.accountCodeReady(code)
            PrimaryButton(stringResource(R.string.account_sign_in), ready) { if (ready) signIn(sentTo) }
        }
    }) {
        Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconTile(Icons.Rounded.Cloud, palette.accent, 64.dp)
        }
        GlassCard {
            if (sentTo == null) {
                Text(stringResource(if (stage.recover) R.string.account_recover_lead else R.string.account_lead),
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Field(stringResource(R.string.ob_email_label), email, { email = it; note = null; problem = null },
                    keyboard = KeyboardType.Email)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.MarkEmailRead, palette.good)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.account_code_sent, sentTo), style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(4.dp))
                Field(stringResource(R.string.account_code_label), code,
                    { typed -> code = typed.filter { it.isDigit() || it == ' ' || it == '-' }.take(8); problem = null },
                    keyboard = KeyboardType.Number)
                // Sign-up closed: an address with no account gets no code (the hub says the same for any address).
                if (info?.signup == false) {
                    Text(stringResource(R.string.account_signup_soon), style = MaterialTheme.typography.bodySmall,
                        color = palette.secondary, modifier = Modifier.padding(start = 4.dp))
                }
            }
            note?.let { InlineError(stringResource(it)) }
            problem?.let { InlineError(accountProblemText(it)) }
            if (problem == Account.Problem.OtherHub) {
                TextButton(onClick = { clearing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.own_hub_clear_previous), color = palette.danger)
                }
            }
            if (sentTo != null) {
                TextButton(onClick = { send(sentTo) }, enabled = !busy) { Text(stringResource(R.string.account_code_again)) }
            }
        }
    }
    if (clearing) ClearPreviousDialog(dismiss = { clearing = false }) {
        clearing = false
        problem = null
    }
}

/**
 * A new device of the account, waiting for "Allow" on one of its devices (the same request and number as a self-hosted
 * hub's join). Refused or out of time: try again with a new code. No device to say yes: a day after the first wait, a
 * fresh code lets it in ([Stage.AccountEmail.recover]).
 */
@Composable
private fun AccountWaiting(padding: PaddingValues, stage: Stage.AccountWait, back: (() -> Unit)?,
    ended: (Onboarding.WaitEnd) -> Unit, joined: () -> Unit, again: () -> Unit, recover: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val origin = remember { CloudSettings.origin(context) }
    var problem by remember { mutableStateOf<Account.Problem?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (stage.ended == null) LaunchedEffect(stage.joinId) {
        while (true) {
            val started = System.currentTimeMillis()
            val answer = withContext(Dispatchers.IO) { Account.waitFor(context, origin, stage.joinId) }
            now = System.currentTimeMillis()
            when (answer) {
                is Account.Answer.In -> {
                    withContext(Dispatchers.IO) { Account.keep(context, origin, stage.email, answer) }
                    joined()
                    return@LaunchedEffect
                }
                Account.Answer.Denied -> { ended(Onboarding.WaitEnd.Denied); return@LaunchedEffect }
                Account.Answer.Expired -> { ended(Onboarding.WaitEnd.Expired); return@LaunchedEffect }
                is Account.Answer.Failed -> problem = answer.problem
                else -> problem = null
            }
            // The hub holds each ask up to 25 s; a quick answer (or none) waits a little before the next.
            if (System.currentTimeMillis() - started < 2000) delay(2000)
        }
    }
    StepScreen(padding, stringResource(R.string.ob_cloud), back, subtitle = stage.email, bottom = {
        if (stage.ended != null) PrimaryButton(stringResource(R.string.account_try_again), onClick = again)
    }) {
        Column(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (stage.ended) {
                null -> {
                    Text(stringResource(R.string.account_wait_title), style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.account_wait_hint), color = palette.secondary, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(20.dp))
                    Text(Onboarding.check(stage.check),
                        style = MaterialTheme.typography.displayLarge.copy(fontFamily = FontFamily.Monospace),
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(24.dp))
                    CircularProgressIndicator(Modifier.size(28.dp), color = palette.accent, strokeWidth = 3.dp)
                    problem?.let { Spacer(Modifier.height(12.dp)); InlineError(accountProblemText(it)) }
                }
                else -> {
                    Icon(Icons.Rounded.Refresh, null, tint = palette.secondary, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(if (stage.ended == Onboarding.WaitEnd.Denied) R.string.account_wait_denied
                        else R.string.account_wait_expired), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                }
            }
        }
        if (stage.recoverAfterMs > 0) {
            GlassCard {
                if (Account.recoverable(now, stage.recoverAfterMs)) {
                    Text(stringResource(R.string.account_recover_now), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = recover) { Text(stringResource(R.string.account_recover)) }
                } else {
                    val at = DateUtils.formatDateTime(context, stage.recoverAfterMs,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY)
                    Text(stringResource(R.string.account_recover_later, at), style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondary)
                }
            }
        }
    }
}

@Composable
private fun accountProblemText(problem: Account.Problem): String = stringResource(
    when (problem) {
        Account.Problem.WrongCode -> R.string.account_problem_wrong_code
        Account.Problem.TooManyTries -> R.string.account_problem_too_many
        Account.Problem.SignupClosed -> R.string.account_problem_signup_closed
        Account.Problem.Disabled -> R.string.account_problem_disabled
        Account.Problem.TooManyDevices -> R.string.account_problem_too_many_devices
        Account.Problem.NotReached -> R.string.account_problem_not_reached
        Account.Problem.NotCloud -> R.string.account_problem_not_cloud
        Account.Problem.Busy -> R.string.account_problem_busy
        Account.Problem.OtherHub -> R.string.account_problem_other_hub
    }
)

/** Waiting on the hub, or on the other device: the six digits to compare, large, while it decides. */
@Composable
private fun Waiting(padding: PaddingValues, title: String, step: Joining.Step, subtitle: String? = null) {
    val palette = LocalPalette.current
    StepScreen(padding, title, back = null, subtitle = subtitle) {
        Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (step) {
                is Joining.Step.Confirm -> {
                    Text(stringResource(R.string.ob_confirm), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    Text(Onboarding.check(step.check),
                        style = MaterialTheme.typography.displayLarge.copy(fontFamily = FontFamily.Monospace),
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(R.string.ob_confirm_hint), color = palette.secondary, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(32.dp))
                    CircularProgressIndicator(Modifier.size(28.dp), color = palette.accent, strokeWidth = 3.dp)
                }
                Joining.Step.Done -> {
                    Icon(Icons.Rounded.CheckCircle, null, tint = palette.good, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.connect_done), style = MaterialTheme.typography.titleLarge)
                }
                else -> {
                    CircularProgressIndicator(Modifier.size(48.dp), color = palette.accent, strokeWidth = 4.dp)
                    Spacer(Modifier.height(20.dp))
                    Text(stringResource(R.string.connect_checking), style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

/** Joined: "Connected to <hub>.", and once, whether this phone's own tasks move there. */
@Composable
private fun Joined(padding: PaddingValues, stage: Stage.Done, close: () -> Unit) {
    val palette = LocalPalette.current
    val listName = stringResource(R.string.ob_local_list)
    val ask by Sync.localAsk.collectAsStateWithLifecycle()
    StepScreen(padding, title = null, back = null, bottom = {
        if (ask > 0) {
            PrimaryButton(stringResource(R.string.ob_move)) {
                Sync.moveLocal()
                close()
            }
            GlassButton(stringResource(R.string.ob_keep), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Sync.keepLocal(listName)
                close()
            }
        } else {
            PrimaryButton(stringResource(R.string.ob_done), onClick = close)
        }
    }) {
        Column(Modifier.fillMaxWidth().padding(top = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.CheckCircle, null, tint = palette.good, modifier = Modifier.size(72.dp))
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.ob_connected, stage.hubName), style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center)
            if (ask > 0) {
                Spacer(Modifier.height(32.dp))
                GlassCard {
                    Text(pluralStringResource(R.plurals.ob_move_question, ask, ask), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.ob_move_about), style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
                }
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
