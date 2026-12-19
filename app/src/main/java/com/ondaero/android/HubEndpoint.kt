// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import java.net.URI
import java.util.Locale

/** Address entered for a real Hub. Paths are not supported by the device protocol. */
internal data class HubEndpoint(val host: String, val port: Int) {
    val origin: String get() = "https://${if (':' in host) "[$host]" else host}:$port"

    companion object {
        fun parse(input: String): HubEndpoint? {
            val text = input.trim()
            if (text.isEmpty() || text.any { it.isWhitespace() || it.isISOControl() }) return null
            val explicitScheme = "://" in text
            val uri = runCatching { URI(if (explicitScheme) text else "https://$text") }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
                uri.rawQuery != null || uri.rawFragment != null || uri.rawPath !in listOf("", "/")) return null
            val host = uri.host?.removeSurrounding("[", "]")?.lowercase(Locale.ROOT) ?: return null
            if (host.isEmpty() || '%' in host || uri.rawAuthority?.endsWith(':') == true) return null
            // The hub listens on 47801: "https://host" means that port too (onboarding spec C2).
            val port = if (uri.port == -1) Hub.PORT else uri.port
            if (port !in 1..65535) return null
            return HubEndpoint(host, port)
        }

        /** Avoid treating an arbitrary word or a pairing code as a hostname from a QR code. */
        fun fromQr(text: String): HubEndpoint? = parse(text)?.takeIf {
            text.trim().startsWith("https://", ignoreCase = true) || '.' in it.host || ':' in text
        }

        fun pin(value: String): String? = value.trim().replace(":", "").lowercase(Locale.ROOT)
            .takeIf { it.matches(Regex("[0-9a-f]{64}")) }
    }
}
