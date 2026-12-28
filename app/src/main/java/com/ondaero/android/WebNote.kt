// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import java.net.URI

internal data class WebSpan(val start: Int, val end: Int, val url: String)
internal data class WebNote(val text: String, val spans: List<WebSpan>)

private val prefix = Regex("""(?i)\[([^\[\]\r\n]+)]\((?=https?://)|(?<![^\s(<\[{"'«“])https?://""")

internal fun webNote(raw: String): WebNote {
    val shown = StringBuilder()
    val spans = mutableListOf<WebSpan>()
    var copied = 0
    var next = 0
    while (next < raw.length) {
        val match = prefix.find(raw, next) ?: break
        val label = match.groups[1]?.value
        val start = if (label == null) match.range.first else match.range.last + 1
        var end = start
        var depth = 0
        while (end < raw.length) {
            val c = raw[end]
            if (c.isWhitespace() || c.isISOControl() || c in "<>\"" || c == '\'' && label == null) break
            if (c == '(') depth++
            if (c == ')' && depth-- == 0) break
            end++
        }
        next = maxOf(end, match.range.last + 1)
        if (label != null && raw.getOrNull(end) != ')') continue
        var url = raw.substring(start, end)
        if (label == null) {
            url = url.trimEnd('.', ',', ';', ':', '!', '?', '}', '»', '”', '…')
            if ('[' !in url) url = url.removeSuffix("]")
        }
        val uri = runCatching { URI(url) }.getOrNull() ?: continue
        if (uri.host.isNullOrEmpty() || uri.rawUserInfo != null || uri.port > 65535) continue
        shown.append(raw, copied, match.range.first)
        val at = shown.length
        shown.append(label ?: url)
        spans.add(WebSpan(at, shown.length, url.replaceFirst(uri.scheme, uri.scheme.lowercase())))
        copied = if (label == null) start + url.length else end + 1
        next = copied
    }
    shown.append(raw, copied, raw.length)
    return WebNote(shown.toString(), spans)
}
