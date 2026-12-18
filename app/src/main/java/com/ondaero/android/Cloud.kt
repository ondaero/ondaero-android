// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.util.Locale

/**
 * Ondaero's own hub (cloud-hub-design §8): reached by an address, `https://hub.ondaero.com`, with a normal public
 * certificate the system's trust store validates (the name in it checked), not a pinned one. Only the pure decisions
 * are here: which addresses are taken, how each saved hub is reached, and what the e-mailed code is bound to.
 */
object Cloud {
    /** How a hub is reached. */
    sealed interface Transport {
        /** A self-hosted hub: its own certificate, pinned by its fingerprint, at any of its addresses. */
        data class Pinned(val fingerprint: String) : Transport

        /** Over https, trusting the system's certificates; the host name is checked. */
        data object System : Transport

        /** Plain http: only to a hub on this machine or the emulator's host, or (debug builds) on the LAN. */
        data object Plain : Transport
    }

    /** The addresses a plain-http hub may have without asking: this machine, and the emulator's host. */
    private val LOCAL = setOf("localhost", "127.0.0.1", "::1", "10.0.2.2")

    /**
     * Whether plain http to [host] is allowed: never in a release build; in a debug build to this machine and the
     * emulator's host, and to a private (LAN) address when the debug setting [allowLan] is on.
     */
    fun plainAllowed(host: String, debug: Boolean, allowLan: Boolean): Boolean {
        if (!debug) return false
        val name = host.removeSurrounding("[", "]").lowercase(Locale.ROOT)
        if (name in LOCAL) return true
        return allowLan && privateAddress(name)
    }

    /** A literal private address (10/8, 172.16/12, 192.168/16, fc00::/7, link-local); a name is never one. */
    internal fun privateAddress(host: String): Boolean {
        val literal = host.all { it.isDigit() || it == '.' } || (':' in host && host.all { it.isLetterOrDigit() || it == ':' })
        if (!literal) return false
        val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        return when (address) {
            is Inet4Address -> address.isSiteLocalAddress || address.isLinkLocalAddress
            is Inet6Address -> address.isLinkLocalAddress || (address.address[0].toInt() and 0xfe) == 0xfc
            else -> false
        }
    }

    /**
     * A cloud hub's origin from what was typed (`hub.example.com`, `https://hub.example.com:8443`,
     * `http://10.0.2.2:8080`): `scheme://host[:port]`, the port left out when it is the scheme's own (443, 80).
     * Https is the default; plain http only as [plainAllowed] says. No path, query, user or fragment.
     */
    fun origin(input: String, debug: Boolean, allowLan: Boolean): String? {
        val text = input.trim().trimEnd('/')
        if (text.isEmpty() || text.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri = runCatching { URI(if ("://" in text) text else "https://$text") }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null || uri.rawPath !in listOf("", "/")) return null
        val host = uri.host?.removeSurrounding("[", "]")?.lowercase(Locale.ROOT)?.ifEmpty { null } ?: return null
        if ('%' in host || uri.rawAuthority?.endsWith(':') == true) return null
        if (scheme == "http" && !plainAllowed(host, debug, allowLan)) return null
        val port = uri.port
        if (port != -1 && port !in 1..65535) return null
        val own = if (scheme == "https") 443 else 80
        val shown = if (':' in host) "[$host]" else host
        return if (port == -1 || port == own) "$scheme://$shown" else "$scheme://$shown:$port"
    }

    /** The host of an origin this app made ([origin]). */
    fun hostOf(origin: String): String? = runCatching { URI(origin).host?.removeSurrounding("[", "]") }.getOrNull()

    /**
     * How [record] is reached now, or null when it may not be (a plain-http hub in a release build, or on the LAN
     * with the debug setting off): the saved hub is then left alone, not reached another way.
     */
    fun transport(record: HubRecord, debug: Boolean, allowLan: Boolean): Transport? = when (record) {
        is HubRecord.SelfHost -> record.fingerprint.ifEmpty { null }?.let { Transport.Pinned(it) }
        is HubRecord.Cloud -> {
            val origin = origin(record.origin, debug, allowLan)
            when {
                origin == null -> null
                origin.startsWith("https://") -> Transport.System
                else -> Transport.Plain
            }
        }
    }

    /**
     * What the e-mailed code's proof is bound to: `/v1/info`'s `url`, as the hub gives it (its public address in one
     * spelling: hub docs/api.md, "The proof"). Only when it is the origin the app connected to, so a hub that names
     * another (a phishing hub relaying a code to the real one) gets no proof: null. A debug build also takes it when
     * they differ (a hub for testing, reached over plain http or a tunnel, still knows itself by its https address).
     */
    fun binding(origin: String, infoUrl: String?, debug: Boolean): String? {
        val said = infoUrl?.ifEmpty { null } ?: return null
        return if (said == origin || (debug && said.startsWith("https://"))) said else null
    }

    /** Whether the "Ondaero account" card signs in: the build says the cloud is open, or a debug build has its own URL. */
    fun ready(flag: Boolean, debug: Boolean, override: String?): Boolean = flag || (debug && !override.isNullOrBlank())
}

/** The hub this phone belongs to, as kept on it: a self-hosted one by addresses and certificate, a cloud one by origin. */
sealed interface HubRecord {
    data class SelfHost(val hosts: List<String>, val port: Int, val fingerprint: String) : HubRecord
    data class Cloud(val origin: String) : HubRecord

    companion object {
        const val KIND = "hub_kind"
        const val URL = "hub_url"
        private val ALL = listOf(KIND, URL, "hub_hosts", "hubs", "hub_port", "fingerprint")

        /**
         * Read back from the saved preferences. No kind is a self-hosted hub (every version before this one): its
         * own hosts, or those of the first version's address lines; with no address at all, no hub.
         */
        fun read(values: Map<String, *>): HubRecord? {
            if (values[KIND] == "cloud") {
                val origin = (values[URL] as? String)?.trim()?.ifEmpty { null } ?: return null
                return Cloud(origin)
            }
            fun lines(key: String) = (values[key] as? String).orEmpty().lines().map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
            val hosts = lines("hub_hosts").ifEmpty { lines("hubs").mapNotNull { Hub.hostOf(it) }.distinct() }
            if (hosts.isEmpty()) return null
            return SelfHost(hosts, (values["hub_port"] as? Int) ?: Hub.PORT, (values["fingerprint"] as? String).orEmpty())
        }

        /** What to save for [record]: the values to put, and the keys to remove (those of the other kind). */
        fun write(record: HubRecord): Pair<Map<String, Any>, Set<String>> {
            val put: Map<String, Any> = when (record) {
                is SelfHost -> mapOf(KIND to "selfhost", "hub_hosts" to record.hosts.joinToString("\n"),
                    "hub_port" to record.port, "fingerprint" to record.fingerprint)
                is Cloud -> mapOf(KIND to "cloud", URL to record.origin)
            }
            return put to (ALL.toSet() - put.keys)
        }

        /** The keys a forgotten hub leaves behind: none of where it was. */
        val KEYS: List<String> get() = ALL
    }
}
