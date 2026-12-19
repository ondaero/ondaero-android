// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.Hub
import com.ondaero.android.LinkService
import com.ondaero.android.NoteListener
import com.ondaero.android.R
import com.ondaero.android.Sync
import com.ondaero.android.Tiles

@Composable
internal fun AccessSettings(state: LazyListState, padding: PaddingValues, back: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val prefs = Hub.prefs(context)
    var resumed by remember { mutableIntStateOf(0) }
    val status by Sync.status.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resumed++ }
    SettingsPage(stringResource(R.string.link_access), state, padding, back) {
        item(key = "all-title") { SectionTitle(stringResource(R.string.set_all_devices)) }
        item(key = "all") { SharedSettings(resumed) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item(key = "tiles-title") { SectionTitle(stringResource(R.string.set_tiles)) }
            item(key = "tiles") {
                GlassCard(rows = true) {
                    CardBlock {
                        Text(stringResource(R.string.set_tiles_about), color = palette.secondary)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassButton(stringResource(R.string.tile_timer), Icons.Rounded.Timer) { Tiles.offer(context, timer = true) }
                            GlassButton(stringResource(R.string.tile_music), Icons.Rounded.MusicNote) { Tiles.offer(context, timer = false) }
                        }
                    }
                }
            }
        }
        item(key = "tell-title") { SectionTitle(stringResource(R.string.set_tell)) }
        item(key = "tell") {
            GlassCard(rows = true) {
                FeatureRow(Hub.Feature.Notes, stringResource(R.string.feature_notes), Icons.Rounded.Notifications, palette.accent)
                FeatureRow(Hub.Feature.Calls, stringResource(R.string.feature_calls), Icons.Rounded.Call, palette.accent)
                FeatureRow(Hub.Feature.Battery, stringResource(R.string.feature_battery), Icons.Rounded.BatteryChargingFull, palette.accent)
                FeatureRow(Hub.Feature.Media, stringResource(R.string.feature_media), Icons.Rounded.MusicNote, palette.accent)
            }
        }
        item(key = "allow-title") { SectionTitle(stringResource(R.string.set_permissions)) }
        item(key = "allow") {
            @Suppress("UNUSED_EXPRESSION") resumed
            GlassCard(rows = true) {
                Permission(stringResource(R.string.perm_notes), notesAllowed(context)) {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                val phone = phonePermissions()
                Permission(stringResource(R.string.perm_phone), phone.all {
                    context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
                }) { ask.launch(phone) }
                val power = context.getSystemService(PowerManager::class.java)
                Permission(stringResource(R.string.perm_background), power.isIgnoringBatteryOptimizations(context.packageName)) {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                    )
                }
            }
        }
        if (status != Sync.Status.Off) item(key = "off") {
            GlassCard(rows = true) {
                GlassRow(stringResource(R.string.link_disable), stringResource(R.string.set_off_about),
                    leading = { IconTile(Icons.Rounded.PowerSettingsNew, palette.danger) }, onClick = {
                        haptics(Feel.Reject)
                        prefs.edit().putBoolean("on", false).apply()
                        LinkService.stop(context)
                    })
            }
        }
    }
}

/** A field on glass: its label above, what is typed under. */
@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    lines: Int = 1,
    secret: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    val palette = LocalPalette.current
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        BasicTextField(
            value, onChange,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(palette.text.copy(alpha = if (palette.dark) 0.08f else 0.05f))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            textStyle = MaterialTheme.typography.bodyLarge,
            cursorBrush = SolidColor(palette.accent),
            singleLine = lines == 1,
            minLines = lines,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        )
    }
}

@Composable
private fun FeatureRow(feature: Hub.Feature, label: String, icon: ImageVector, color: Color) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(Hub.has(context, feature)) }
    Toggle(label, on, icon, color) {
        on = it
        Hub.prefs(context).edit().putBoolean(feature.key, it).apply()
    }
}

@Composable
fun Toggle(label: String, on: Boolean, icon: ImageVector? = null, color: Color? = null, subtitle: String? = null,
    change: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    val haptics = rememberHaptics()
    GlassRow(label, subtitle, leading = icon?.let { { IconTile(it, color ?: palette.accent) } },
        onClick = { change(!on) }) {
        Switch(
            checked = on,
            onCheckedChange = {
                haptics(Feel.Tick)
                change(it)
            },
        )
    }
}

/** What every device of the person shares: quiet while focusing, the battery's news. */
@Composable
private fun SharedSettings(resumed: Int) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val shared by Sync.shared.collectAsStateWithLifecycle()
    val quiet = remember(resumed) { com.ondaero.android.Asks.canQuiet(context) }
    GlassCard(rows = true) {
        Toggle(stringResource(R.string.shared_quiet), shared.focusQuiet, Icons.Rounded.DoNotDisturbOn, palette.accent,
            stringResource(R.string.shared_quiet_about)) {
            Sync.setShared("focus_quiet", it)
        }
        if (shared.focusQuiet && !quiet) {
            Permission(stringResource(R.string.shared_quiet_allow), false) {
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }
        Level(stringResource(R.string.shared_battery_low), shared.batteryLow.toFloat() / 50f,
            if (shared.batteryLow == 0) stringResource(R.string.shared_never) else "${shared.batteryLow}%") { value ->
            val step = (value * 10).toInt() * 5
            if (step != shared.batteryLow) Sync.setShared("battery_low", step)
        }
        Level(stringResource(R.string.shared_battery_full), if (shared.batteryFull == 0) 0f else (shared.batteryFull - 50) / 50f,
            if (shared.batteryFull == 0) stringResource(R.string.shared_never) else "${shared.batteryFull}%") { value ->
            val step = if (value < 0.05f) 0 else 50 + (value * 10).toInt() * 5
            if (step != shared.batteryFull) Sync.setShared("battery_full", step)
        }
        Text(stringResource(R.string.shared_battery_note), style = MaterialTheme.typography.bodyMedium,
            color = palette.secondary, modifier = Modifier.rowInset())
    }
}

@Composable
private fun Permission(label: String, done: Boolean, allow: () -> Unit) {
    val palette = LocalPalette.current
    GlassRow(label, leading = { IconTile(Icons.Rounded.Security, if (done) palette.good else palette.secondary) },
        onClick = if (done) null else allow) {
        Text(stringResource(if (done) R.string.perm_granted else R.string.perm_allow),
            style = MaterialTheme.typography.labelLarge.copy(color = if (done) palette.good else palette.accent))
    }
}

private fun phonePermissions(): Array<String> = listOfNotNull(
    Manifest.permission.READ_PHONE_STATE,
    Manifest.permission.READ_CALL_LOG,
    Manifest.permission.READ_CONTACTS,
    Manifest.permission.ANSWER_PHONE_CALLS,
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null,
).toTypedArray()

private fun notesAllowed(context: Context): Boolean {
    val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
    val own = ComponentName(context, NoteListener::class.java).flattenToString()
    return enabled.split(':').any { it == own }
}

// Look

@Composable
internal fun LookScreen(state: LazyListState, padding: PaddingValues, back: () -> Unit) {
    val context = LocalContext.current
    val look = LocalLook.current
    val palette = LocalPalette.current
    val set = { change: (Look) -> Look ->
        LookStore.update(context, change = change)
        LinkService.instance?.refresh()
        Tiles.refresh(context)
    }
    val configured = Hub.configured(context)
    SettingsPage(stringResource(R.string.look_title), state, padding, back) {
        item(key = "theme-title") { SectionTitle(stringResource(R.string.look_theme)) }
        item(key = "theme") {
            GlassCard(rows = true) {
                CardBlock {
                    PlannerSegments(ThemeMode.entries.map { stringResource(it.label) }, ThemeMode.entries.indexOf(look.theme)) { index ->
                        set { it.copy(theme = ThemeMode.entries[index]) }
                    }
                }
            }
        }
        item(key = "accent-title") { SectionTitle(stringResource(R.string.look_colour)) }
        item(key = "accent") {
            GlassCard {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Accent.entries.forEach { accent ->
                        val color = if (accent == Accent.Wallpaper) MaterialTheme.colorScheme.primary.takeIf {
                            look.accent == Accent.Wallpaper
                        } ?: Color(accent.argb) else Color(accent.argb)
                        val chosen = look.accent == accent
                        val label = stringResource(accent.label)
                        Box(
                            Modifier.size(42.dp).semantics { contentDescription = label }.clip(CircleShape)
                                .border(if (chosen) 2.5.dp else 0.dp, palette.text, CircleShape)
                                .padding(if (chosen) 4.dp else 0.dp).clip(CircleShape)
                                .background(
                                    if (accent == Accent.Wallpaper) androidx.compose.ui.graphics.Brush.sweepGradient(
                                        listOf(Color(0xFFFF375F), Color(0xFFFF9F0A), Color(0xFF30D158),
                                            Color(0xFF0A84FF), Color(0xFF5E5CE6), Color(0xFFFF375F)),
                                    ) else SolidColor(color),
                                )
                                .springPress({ set { it.copy(accent = accent) } }, Feel.Tick),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(if (look.accent == Accent.Wallpaper) R.string.look_wallpaper_note else look.accent.label),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        item(key = "glass-title") { SectionTitle(stringResource(R.string.look_glass)) }
        item(key = "glass") {
            GlassCard(rows = true) {
                Level(stringResource(R.string.look_transparency), look.transparency, "${(look.transparency * 100).toInt()}%") { v ->
                    set { it.copy(transparency = v) }
                }
                Level(stringResource(R.string.look_blur), look.blur, "${look.blurDp.toInt()} dp", enabled = !look.simple) { v ->
                    set { it.copy(blur = v) }
                }
                Level(stringResource(R.string.look_radius), (look.radius - 8f) / 32f, "${look.radius.toInt()} dp") { v ->
                    set { it.copy(radius = 8f + v * 32f) }
                }
                Toggle(stringResource(R.string.look_simple), look.simple, subtitle = stringResource(R.string.look_simple_about)) {
                    v -> set { it.copy(simple = v) }
                }
            }
        }
        item(key = "size-title") { SectionTitle(stringResource(R.string.look_size)) }
        item(key = "size") {
            GlassCard(rows = true) {
                Level(stringResource(R.string.look_scale), (look.scale - 0.85f) / 0.35f, "${(look.scale * 100).toInt()}%") { v ->
                    set { it.copy(scale = 0.85f + v * 0.35f) }
                }
                Level(stringResource(R.string.look_speed), (look.speed - 0.5f) / 1.5f, "×%.1f".format(look.speed)) { v ->
                    set { it.copy(speed = 0.5f + v * 1.5f) }
                }
                Toggle(stringResource(R.string.look_haptics), look.haptics) { v -> set { it.copy(haptics = v) } }
            }
        }
        if (configured) item(key = "shade-title") { SectionTitle(stringResource(R.string.look_shade)) }
        if (configured) item(key = "shade") {
            GlassCard(rows = true) {
                Toggle(stringResource(R.string.look_notify_timer), look.notifyTimer) { v -> set { it.copy(notifyTimer = v) } }
                Toggle(stringResource(R.string.look_notify_music), look.notifyMusic) { v -> set { it.copy(notifyMusic = v) } }
                Toggle(stringResource(R.string.look_phase_alerts), look.phaseAlerts) { v -> set { it.copy(phaseAlerts = v) } }
            }
        }
        if (configured) item(key = "actions-title") { SectionTitle(stringResource(R.string.look_actions)) }
        if (configured) item(key = "actions") {
            GlassCard(rows = true) {
                QuickAction.entries.forEach { action ->
                    Toggle(stringResource(action.label), action in look.actions) { v ->
                        set { it.copy(actions = if (v) it.actions + action else it.actions - action) }
                    }
                }
                Text(stringResource(R.string.look_actions_note),
                    style = MaterialTheme.typography.labelMedium, modifier = Modifier.rowInset())
            }
        }
        item(key = "reset") {
            GlassButton(stringResource(R.string.look_reset), danger = true, feel = Feel.Reject) {
                LookStore.reset(context)
                LinkService.instance?.refresh()
            }
        }
    }
}

/** A level with a slider, its value at its end. */
@Composable
private fun Level(label: String, value: Float, shown: String, enabled: Boolean = true, change: (Float) -> Unit) {
    val palette = LocalPalette.current
    val haptics = rememberHaptics()
    Column(Modifier.rowInset()) {
        Row {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(shown, style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = change,
            onValueChangeFinished = { haptics(Feel.Tick) },
            enabled = enabled,
        )
    }
}
