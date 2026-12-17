// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ondaero.android.R
import com.ondaero.android.Transfers
import com.ondaero.android.Transfers.State
import com.ondaero.android.Transfers.Way
import java.util.Date

/** How many transfers Home shows; the rest are kept but not listed. */
private const val SHOWN = 5

/** Home's Transfers: the title with Clear, then the newest files sent and received, each with its bar while it goes. */
@Composable
fun TransfersTitle(transfers: List<Transfers.Transfer>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(stringResource(R.string.transfers_title), Modifier.weight(1f))
        if (transfers.any { it.state != State.Going }) {
            TextButton(onClick = { Transfers.clear(context) }, modifier = Modifier.padding(top = 10.dp)) {
                Text(stringResource(R.string.transfers_clear), color = LocalPalette.current.accent)
            }
        }
    }
}

@Composable
fun TransfersCard(transfers: List<Transfers.Transfer>, modifier: Modifier = Modifier) {
    GlassCard(modifier, padding = 8.dp) {
        transfers.take(SHOWN).forEach { TransferRow(it) }
    }
}

@Composable
private fun TransferRow(transfer: Transfers.Transfer) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val out = transfer.way == Way.Out
    val color = when {
        transfer.state == State.Failed -> palette.danger
        out -> palette.accent
        else -> palette.good
    }
    val time = DateFormat.getTimeFormat(context).format(Date(transfer.at))
    val subtitle = buildString {
        append(if (out) "→ " else "← ")
        append(transfer.peer)
        append(" · ")
        append(time)
        append(" · ")
        append(when (transfer.state) {
            State.Going -> Transfers.progressText(context, transfer)
            State.Done -> Transfers.sizeText(transfer.size)
            State.Failed -> stringResource(if (out) R.string.transfer_failed_out else R.string.transfer_failed_in)
        })
    }
    val openable = !out && transfer.state == State.Done && transfer.uri.isNotEmpty()
    Column(Modifier.padding(horizontal = 8.dp)) {
        GlassRow(
            transfer.name,
            subtitle,
            leading = {
                IconTile(
                    when {
                        transfer.state == State.Failed -> Icons.Rounded.ErrorOutline
                        out -> Icons.Rounded.FileUpload
                        else -> Icons.Rounded.FileDownload
                    },
                    color,
                )
            },
            onClick = if (openable) ({ Transfers.open(context, transfer) }) else null,
        ) {
            val end = when (transfer.state) {
                State.Going -> "${transfer.percent}%"
                State.Done -> if (out) stringResource(R.string.transfer_done_out)
                    else if (openable) stringResource(R.string.transfer_done_in) else ""
                State.Failed -> ""
            }
            if (end.isNotEmpty()) {
                Text(end, style = MaterialTheme.typography.labelLarge,
                    color = if (transfer.state == State.Going) palette.text else color)
            }
        }
        if (transfer.state == State.Going) {
            val shown by animateFloatAsState(transfer.fraction, label = "transfer")
            LinearProgressIndicator(
                progress = { shown },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = color,
                trackColor = palette.secondary.copy(alpha = 0.25f),
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}
