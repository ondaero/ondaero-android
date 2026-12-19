// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.LinkService
import com.ondaero.android.MediaWatcher
import com.ondaero.android.R
import com.ondaero.android.Sync
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay

/** A page: its big title and status, then its cards, scrolling under the tab bar. */
@Composable
fun Page(
    title: String,
    state: LazyListState,
    padding: PaddingValues,
    back: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val status by Sync.status.collectAsStateWithLifecycle()
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize().hazeSource(LocalHaze.current, zIndex = 1f),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(Ui.gap),
    ) {
        item(key = "title") {
            AppTopBar(title, back = back) {
                ConnectionStatus(status)
            }
        }
        content()
    }
}

@Composable
internal fun ConnectionStatus(status: Sync.Status) {
    val palette = LocalPalette.current
    val (word, color) = when (status) {
        Sync.Status.Online -> stringResource(R.string.status_online) to palette.good
        Sync.Status.Connecting -> stringResource(R.string.status_connecting) to MaterialTheme.colorScheme.tertiary
        Sync.Status.NoServer -> stringResource(R.string.status_no_server) to palette.secondary
        Sync.Status.Refused -> stringResource(R.string.status_refused) to palette.danger
        Sync.Status.Removed -> stringResource(R.string.status_removed) to palette.danger
        Sync.Status.Off -> stringResource(R.string.status_off) to palette.secondary
    }
    StatusPill(word, color)
}

// Home

@Composable
internal fun HomeScreen(
    state: LazyListState, padding: PaddingValues, configured: Boolean, status: Sync.Status,
    devices: List<Sync.Device>, panel: @Composable () -> Unit,
) {
    val online = status == Sync.Status.Online
    val focus by Sync.focusLog.collectAsStateWithLifecycle()
    val media by Sync.media.collectAsStateWithLifecycle()
    val own by MediaWatcher.now.collectAsStateWithLifecycle()
    val timer by Sync.timer.collectAsStateWithLifecycle()
    val transfers by com.ondaero.android.Transfers.list.collectAsStateWithLifecycle()
    val names = devices.associate { it.id to it.name }
    val playing = (listOfNotNull(own?.let { "me" to it }) + media.entries
        .filter { (id, _) -> online && id != Sync.me && devices.any { it.id == id && it.online } }
        .sortedByDescending { it.value.atMs }.map { it.key to it.value })
        .distinctBy { it.first }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(Ui.gap)) {
        item(key = "connection") { panel() }
        if (configured && devices.isNotEmpty()) {
            item(key = "devices-title") { SectionTitle(stringResource(R.string.devices_title), Modifier.animateItem()) }
            item(key = "devices") {
                GlassCard(Modifier.animateItem(), rows = true) {
                    val sorted = devices.distinctBy { it.id }.sortedWith(compareBy({ !it.online }, { it.name }))
                    sorted.forEach { DeviceRow(it, online) }
                }
            }
        }
        if (playing.isNotEmpty()) {
            item(key = "playing-title") { SectionTitle(stringResource(R.string.home_playing), Modifier.animateItem()) }
            items(playing, key = { "media:" + it.first }) { (device, item) ->
                MusicCard(if (device == "me") stringResource(R.string.devices_this) else names[device] ?: stringResource(R.string.kind_other), item,
                    Modifier.animateItem()) { action ->
                    if (device == "me") LinkService.instance?.controlOwnMedia(action)
                    else Sync.command(device, "media", mapOf("action" to action))
                }
            }
        }
        if (transfers.isNotEmpty()) {
            item(key = "transfers-title") { TransfersTitle(transfers, Modifier.animateItem()) }
            item(key = "transfers") { TransfersCard(transfers, Modifier.animateItem()) }
        }
        if (timer != null) item(key = "timer") { TimerCard(timer, Modifier.animateItem()) }
        if (timer != null || focus.isNotEmpty()) item(key = "focus") { FocusCard(Modifier.animateItem()) }
        item(key = "calendar") { CalendarCard(Modifier.animateItem()) }
    }
}

fun clock(ms: Long): String {
    val seconds = (ms + 999) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/** Ticks once a second while `running`, for what shows time. */
@Composable
fun rememberNow(running: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) {
        now = System.currentTimeMillis()
        while (running) {
            delay(1000 - System.currentTimeMillis() % 1000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
private fun MusicCard(where: String, media: Sync.Media, modifier: Modifier, act: (String) -> Unit) {
    val palette = LocalPalette.current
    val now = rememberNow(media.playing)
    GlassCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Rounded.MusicNote, palette.accent, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("$where · ${media.app}", style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(media.title, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (media.artist.isNotEmpty()) {
                    Text(media.artist, style = MaterialTheme.typography.bodyMedium, color = palette.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (media.durationMs > 0) {
            val position = (media.positionMs + if (media.playing) (now + Sync.offsetMs - media.atMs).coerceAtLeast(0) else 0)
                .coerceAtMost(media.durationMs)
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(palette.text.copy(alpha = 0.08f))) {
                Box(Modifier.fillMaxWidth(position.toFloat() / media.durationMs).height(4.dp).clip(CircleShape)
                    .background(palette.text.copy(alpha = 0.6f)))
            }
            Row {
                Text(clock(position), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                Text(clock(media.durationMs), style = MaterialTheme.typography.labelSmall)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically) {
            GlassButton(null, Icons.Rounded.SkipPrevious, controlLabel(R.string.pl_previous)) { act("previous") }
            GlassButton(null, if (media.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, controlLabel(R.string.link_play), prominent = true,
                feel = Feel.Confirm) { act("play_pause") }
            GlassButton(null, Icons.Rounded.SkipNext, controlLabel(R.string.pl_next)) { act("next") }
        }
    }
}

@Composable
private fun DeviceRow(device: Sync.Device, connected: Boolean) {
    val palette = LocalPalette.current
    GlassRow(
        device.name,
        stringResource(if (!connected) R.string.link_unknown else if (device.online) R.string.devices_online else R.string.devices_offline),
        leading = {
            IconTile(if (device.kind == "phone") Icons.Rounded.Smartphone else Icons.Rounded.Laptop,
                if (connected && device.online) palette.accent else palette.secondary)
        },
    ) {
        if (connected) device.battery?.let { level -> Battery(level, device.charging) }
    }
}

/** A battery's level as a small capsule, green while charging, red when low. */
@Composable
fun Battery(level: Int, charging: Boolean) {
    val palette = LocalPalette.current
    val color = when {
        charging -> palette.good
        level <= 20 -> palette.danger
        else -> palette.text
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$level%" + if (charging) " ⚡" else "", style = MaterialTheme.typography.labelLarge.copy(color = color))
        Spacer(Modifier.width(6.dp))
        Box(Modifier.width(24.dp).height(12.dp).clip(RoundedCornerShape(3.dp))
            .border(1.dp, palette.secondary.copy(alpha = 0.6f), RoundedCornerShape(3.dp)).padding(1.5.dp)) {
            Box(Modifier.fillMaxWidth(level / 100f).height(12.dp).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

@Composable
internal fun controlLabel(id: Int): Modifier {
    val label = stringResource(id)
    return Modifier.semantics { contentDescription = label }
}

// Remote

@Composable
internal fun RemoteScreen(
    state: LazyListState, padding: PaddingValues, computers: List<Sync.Device>,
) {
    val palette = LocalPalette.current
    val media by Sync.media.collectAsStateWithLifecycle()
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { Presenter.target.value = null } }
    LaunchedEffect(computers) {
        val target = Presenter.target.value ?: return@LaunchedEffect
        if (computers.none { it.id == target && it.runs("key") }) {
            Presenter.target.value = null
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(Ui.gap)) {
        items(computers, key = { "pc:" + it.id }) { computer ->
            val send = { name: String, args: Map<String, Any> ->
                if (Sync.status.value == Sync.Status.Online) Sync.command(computer.id, name, args)
            }
            GlassCard(Modifier.animateItem()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.Laptop, palette.accent, 44.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(computer.name, style = MaterialTheme.typography.titleLarge)
                        val playing = media[computer.id]
                        Text(
                            when {
                                playing != null -> "${playing.title}${if (playing.artist.isNotEmpty()) " — " + playing.artist else ""}"
                                else -> stringResource(R.string.devices_online)
                            },
                            style = MaterialTheme.typography.bodyMedium, color = palette.secondary, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (computer.runs("media")) {
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        GlassButton(null, Icons.Rounded.SkipPrevious, controlLabel(R.string.pl_previous)) { send("media", mapOf("action" to "previous")) }
                        GlassButton(null, if (media[computer.id]?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, controlLabel(R.string.link_play),
                            prominent = true, feel = Feel.Confirm) { send("media", mapOf("action" to "play_pause")) }
                        GlassButton(null, Icons.Rounded.SkipNext, controlLabel(R.string.pl_next)) { send("media", mapOf("action" to "next")) }
                    }
                }
                if (computer.runs("volume")) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        GlassButton(null, Icons.AutoMirrored.Rounded.VolumeDown, controlLabel(R.string.link_vol_down)) { send("volume", mapOf("step" to -10)) }
                        GlassButton(null, Icons.AutoMirrored.Rounded.VolumeOff, controlLabel(R.string.link_mute)) { send("volume", mapOf("mute" to true)) }
                        GlassButton(null, Icons.AutoMirrored.Rounded.VolumeUp, controlLabel(R.string.link_vol_up)) { send("volume", mapOf("step" to 10)) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Windows lets no program switch Do Not Disturb; GNOME does.
                    if (computer.kind == "gnome" && computer.runs("dnd")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassButton(stringResource(R.string.remote_dnd), Icons.Rounded.DoNotDisturbOn, Modifier.weight(1f)) {
                                send("dnd", mapOf("on" to true))
                            }
                            GlassButton(null, Icons.Rounded.NotificationsActive, controlLabel(R.string.link_dnd_off)) {
                                send("dnd", mapOf("on" to false))
                            }
                        }
                    }
                    if (computer.runs("lock")) GlassButton(stringResource(R.string.remote_lock), Icons.Rounded.Lock, Modifier.fillMaxWidth(), feel = Feel.Confirm) { send("lock", emptyMap()) }
                }
                RemoteExtras(computer)
            }
        }
    }
}
