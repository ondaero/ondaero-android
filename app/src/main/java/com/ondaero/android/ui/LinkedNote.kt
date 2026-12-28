// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextDecoration
import com.ondaero.android.WebNote

@Composable
internal fun LinkedNote(note: WebNote) {
    val context = LocalContext.current
    val styles = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary,
        textDecoration = TextDecoration.Underline))
    Text(buildAnnotatedString {
        append(note.text)
        for (span in note.spans) {
            val link = LinkAnnotation.Url(span.url, styles) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(span.url))
                    .addCategory(Intent.CATEGORY_BROWSABLE)) }
                    .onFailure { android.widget.Toast.makeText(context, span.url, android.widget.Toast.LENGTH_SHORT).show() }
            }
            addLink(link, span.start, span.end)
        }
    })
}
