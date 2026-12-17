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
    content: LazyListScope.() -> Unit,
) {
    val status by Sync.status.collectAsStateWithLifecycle()
    val palette = LocalPalette.current
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize().hazeSource(LocalHaze.current, zIndex = 1f),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "title") {
            Row(Modifier.padding(start = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                val (word, color) = when (status) {
                    Sync.Status.Online -> stringResource(R.string.status_online) to palette.good
                    Sync.Status.Connecting -> stringResource(R.string.status_connecting) to Color(0xFFFF9F0A)
                    Sync.Status.NoServer -> stringResource(R.string.status_no_server) to palette.secondary
                    Sync.Status.Refused -> stringResource(R.string.status_refused) to palette.danger
                    Sync.Status.Removed -> stringResource(R.string.status_removed) to palette.danger
                    Sync.Status.Off -> stringResource(R.string.status_off) to palette.secondary
                }
                StatusPill(word, color)
            }
        }
        content()
    }
}

// Home

@Composable
fun HomeScreen(state: LazyListState, padding: PaddingValues) {
    val devices by Sync.devices.collectAsStateWithLifecycle()
    val media by Sync.media.collectAsStateWithLifecycle()
    val own by MediaWatcher.now.collectAsStateWithLifecycle()
    val timer by Sync.timer.collectAsStateWithLifecycle()
    val transfers by com.ondaero.android.Transfers.list.collectAsStateWithLifecycle()
    val names = devices.associate { it.id to it.name }
    val playing = (listOfNotNull(own?.let { "me" to it }) + media.entries
        .filter { it.key != Sync.me }.sortedByDescending { it.value.atMs }.map { it.key to it.value })
        .distinctBy { it.first }
    Page("Ondaero", state, padding) {
        item(key = "timer") { TimerCard(timer, Modifier.animateItem()) }
        item(key = "focus") { FocusCard(Modifier.animateItem()) }
        item(key = "calendar") { CalendarCard(Modifier.animateItem()) }
        if (playing.isNotEmpty()) {
            item(key = "playing-title") { SectionTitle("Сейчас играет", Modifier.animateItem()) }
            items(playing, key = { "media:" + it.first }) { (device, item) ->
                MusicCard(if (device == "me") "Этот телефон" else names[device] ?: "Устройство", item,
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
        item(key = "devices-title") { SectionTitle("Устройства", Modifier.animateItem()) }
        item(key = "devices") {
            GlassCard(Modifier.animateItem(), padding = 8.dp) {
                val sorted = devices.distinctBy { it.id }.sortedWith(compareBy({ !it.online }, { it.name }))
                if (sorted.isEmpty()) {
                    Text("Устройства появятся, когда телефон подключится к серверу.",
                        color = LocalPalette.current.secondary, modifier = Modifier.padding(10.dp))
                }
                sorted.forEach { DeviceRow(it) }
            }
        }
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
            GlassButton(null, Icons.Rounded.SkipPrevious) { act("previous") }
            GlassButton(null, if (media.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, prominent = true,
                feel = Feel.Confirm) { act("play_pause") }
            GlassButton(null, Icons.Rounded.SkipNext) { act("next") }
        }
    }
}

@Composable
private fun DeviceRow(device: Sync.Device) {
    val palette = LocalPalette.current
    Box(Modifier.padding(horizontal = 10.dp)) {
        GlassRow(
            device.name,
            if (device.online) "в сети" else "не в сети",
            leading = {
                IconTile(if (device.kind == "phone") Icons.Rounded.Smartphone else Icons.Rounded.Laptop,
                    if (device.online) palette.accent else palette.secondary)
            },
        ) {
            device.battery?.let { level -> Battery(level, device.charging) }
        }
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

// Remote

@Composable
fun RemoteScreen(state: LazyListState, padding: PaddingValues) {
    val palette = LocalPalette.current
    val devices by Sync.devices.collectAsStateWithLifecycle()
    val media by Sync.media.collectAsStateWithLifecycle()
    val computers = devices.filter { it.computer && it.id != Sync.me }.distinctBy { it.id }
        .sortedWith(compareBy({ !it.online }, { it.name }))
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { Presenter.target.value = null } }
    Page("Пульт", state, padding) {
        if (computers.isEmpty()) {
            item(key = "empty") {
                Text("Компьютеры появятся здесь, когда подключатся к серверу.", color = palette.secondary,
                    modifier = Modifier.padding(6.dp))
            }
        }
        items(computers, key = { "pc:" + it.id }) { computer ->
            val send = { name: String, args: Map<String, Any> -> Sync.command(computer.id, name, args) }
            GlassCard(Modifier.animateItem()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Rounded.Laptop, if (computer.online) palette.accent else palette.secondary, 44.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(computer.name, style = MaterialTheme.typography.titleLarge)
                        val playing = media[computer.id]
                        Text(
                            when {
                                !computer.online -> "не в сети"
                                playing != null -> "${playing.title}${if (playing.artist.isNotEmpty()) " — " + playing.artist else ""}"
                                else -> "в сети"
                            },
                            style = MaterialTheme.typography.bodyMedium, color = palette.secondary, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!computer.online) return@GlassCard
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    GlassButton(null, Icons.Rounded.SkipPrevious) { send("media", mapOf("action" to "previous")) }
                    GlassButton(null, if (media[computer.id]?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        prominent = true, feel = Feel.Confirm) { send("media", mapOf("action" to "play_pause")) }
                    GlassButton(null, Icons.Rounded.SkipNext) { send("media", mapOf("action" to "next")) }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    GlassButton(null, Icons.AutoMirrored.Rounded.VolumeDown) { send("volume", mapOf("step" to -10)) }
                    GlassButton(null, Icons.AutoMirrored.Rounded.VolumeOff) { send("volume", mapOf("mute" to true)) }
                    GlassButton(null, Icons.AutoMirrored.Rounded.VolumeUp) { send("volume", mapOf("step" to 10)) }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Windows lets no program switch Do Not Disturb; GNOME does.
                    if (computer.kind == "gnome") {
                        GlassButton("Не беспокоить", Icons.Rounded.DoNotDisturbOn) { send("dnd", mapOf("on" to true)) }
                        GlassButton(null, Icons.Rounded.NotificationsActive) { send("dnd", mapOf("on" to false)) }
                    }
                    GlassButton("Заблокировать", Icons.Rounded.Lock, feel = Feel.Confirm) { send("lock", emptyMap()) }
                }
                RemoteExtras(computer)
            }
        }
    }
}
