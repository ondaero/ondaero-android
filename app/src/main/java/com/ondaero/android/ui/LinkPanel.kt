// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ondaero.android.CloudSettings
import com.ondaero.android.Hub
import com.ondaero.android.LinkService
import com.ondaero.android.Onboarding
import com.ondaero.android.R
import com.ondaero.android.Sync

@Composable
internal fun LinkPanel(
    configured: Boolean, status: Sync.Status,
    connect: (Onboarding.Stage) -> Unit, manage: () -> Unit,
) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    if (!configured) {
        Column(verticalArrangement = Arrangement.spacedBy(Ui.gap)) {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(Icons.Rounded.Smartphone, palette.accent, 44.dp)
                    Text(stringResource(when {
                        status == Sync.Status.Removed -> R.string.shade_removed
                        else -> R.string.ob_local
                    }), style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.link_local_hint),
                    color = palette.secondary, style = MaterialTheme.typography.bodyMedium)
            }
            SectionTitle(stringResource(R.string.link_choose))
            GlassCard(rows = true) {
                GlassRow(stringResource(R.string.ob_cloud), stringResource(R.string.link_email),
                    leading = { IconTile(Icons.Rounded.Cloud, palette.accent) },
                    onClick = { connect(Onboarding.cloudCard(CloudSettings.ready(context))) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
                }
                GlassRow(stringResource(R.string.ob_self), stringResource(R.string.link_own),
                    leading = { IconTile(Icons.Rounded.Dns, palette.accent) },
                    onClick = { connect(Onboarding.Stage.SelfHost) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
                }
            }
        }
        return
    }

    val cloud = Hub.isCloud(context)
    GlassCard(rows = true) {
        GlassRow(if (cloud) stringResource(R.string.ob_cloud) else Hub.name(context),
            stringResource(R.string.pl_manage_pairing),
            leading = { IconTile(if (cloud) Icons.Rounded.Cloud else Icons.Rounded.Dns, palette.accent) },
            onClick = manage) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.secondary)
        }
        if (cloud && Hub.role(context) == "owner") {
            Column(Modifier.padding(12.dp)) { PcLoginButton() }
        }
        if (status != Sync.Status.Online) {
            val off = status == Sync.Status.Off || !Hub.on(context)
            val hint = when {
                off -> R.string.link_stopped
                status == Sync.Status.Refused -> R.string.shade_refused
                else -> R.string.link_wait
            }
            Text(stringResource(hint), Modifier.rowInset(), style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
            GlassButton(stringResource(if (off) R.string.link_enable else R.string.link_retry), Icons.Rounded.Refresh,
                Modifier.fillMaxWidth().padding(8.dp), prominent = true) {
                if (off) Hub.prefs(context).edit().putBoolean("on", true).apply()
                if (LinkService.instance == null) LinkService.start(context) else Sync.restart(context)
            }
        }
    }
}
