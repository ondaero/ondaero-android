// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import java.net.URLDecoder
import java.util.Locale
import org.json.JSONObject

/**
 * Getting started (onboarding spec C1–C5): Welcome, finding the hub, setting a new one up or signing in to one,
 * and the question about this phone's own tasks once joined. Only the pure decisions are here; the screens are in
 * ui/Welcome.kt and the network in [Joining].
 */
object Onboarding {
    /** The first run: no hub and no earlier choice (Welcome's "Use on this device only" is one). */
    fun showWelcome(configured: Boolean, chose: Boolean, keptFromHub: Boolean): Boolean =
        !configured && !chose && !keptFromHub

    /** Ondaero's own hub (the "Ondaero account" card): a public address with a normal, system-trusted certificate. */
    const val CLOUD_HUB = "hub.ondaero.com"
    const val CLOUD_PORT = 443
    const val CLOUD_ORIGIN = "https://$CLOUD_HUB"

    /**
     * Whether the cloud is open (the build's flag; shipped false). Until then the "Ondaero account" card has the
     * "Soon" badge and leads to [Stage.Cloud]; a debug build with its own cloud URL signs in anyway
     * ([CloudSettings.ready]).
     */
    val CLOUD_READY: Boolean = BuildConfig.CLOUD_READY

    /** Where Welcome's "Ondaero account" card leads: the e-mail sign-in once the cloud is [ready], else "soon". */
    fun cloudCard(ready: Boolean = CLOUD_READY): Stage = if (ready) Stage.AccountEmail() else Stage.Cloud

    /** A hub to set up or sign in to: found on this network, typed, or from a link. */
    data class Target(
        val name: String,
        val hosts: List<String>,
        val port: Int,
        /** Known from the network or a link; only a candidate until a join proves it. */
        val fingerprint: String?,
        val setup: Boolean,
        val emailSignin: Boolean,
        /** A cloud account's origin (from its "Add a device" link). */
        val cloud: String? = null,
    ) {
        fun ticket(code: String) = Joining.Ticket(code, fingerprint, hosts, port, name, cloud)
    }

    fun target(found: Joining.Found) =
        Target(found.name, listOf(found.host), found.port, found.fingerprint.ifEmpty { null }, found.setup, found.emailSignin)

    /** What `/v1/info` (or the UDP answer) says of a hub; unknown fields are ignored, missing ones are an older hub. */
    data class Info(val name: String, val port: Int, val fingerprint: String?, val setup: Boolean, val emailSignin: Boolean)

    fun info(json: JSONObject, fallbackPort: Int): Info? {
        if (json.optInt("ondaero") != 1) return null
        return Info(
            json.optString("name").ifBlank { "Ondaero Hub" },
            json.optInt("port", fallbackPort).takeIf { it in 1..65535 } ?: fallbackPort,
            json.optString("fingerprint").lowercase(Locale.ROOT).takeIf { it.matches(Regex("[0-9a-f]{64}")) },
            json.optBoolean("setup"),
            json.optBoolean("email_signin"),
        )
    }

    /** Where the person is in getting started. */
    sealed interface Stage {
        /** The three choices: only on this device, an Ondaero account, one's own server. */
        data object Welcome : Stage
        /** The Ondaero account while the cloud is not open yet: use on this device or one's own server instead. */
        data object Cloud : Stage
        /** Connect by address or QR, discover a local hub, or open the installation guide. */
        data object SelfHost : Stage
        /** How to run a hub of one's own, before finding it. */
        data object NewHub : Stage
        /** Return to the connection form from the guide, with automatic discovery. */
        data object AfterInstall : Stage
        /** A hub in setup: the setup code, the owner's name and e-mail, the hub's name. */
        data class Setup(val hub: Target) : Stage
        /** A hub in use: how to sign in. */
        data class SignIn(val hub: Target) : Stage
        /** A code from another device, a link, or an invite. */
        data class Code(val hub: Target, val invited: Boolean = false) : Stage
        /** Sign-in by e-mail: the address first, then the code mailed to it. */
        data class Email(val hub: Target, val sentTo: String? = null) : Stage
        /**
         * The Ondaero account: the e-mail ([typed] as it was left), then the six digits mailed to it ([sentTo]).
         * [recover]: a new device of the account that nobody allowed signs in with a fresh code, a day after it asked.
         */
        data class AccountEmail(val sentTo: String? = null, val recover: Boolean = false, val typed: String = "") : Stage
        /** A new device of the account waits for "Allow" on one of its devices; [ended] once refused or out of time. */
        data class AccountWait(
            val email: String, val check: String, val joinId: String, val recoverAfterMs: Long, val ended: WaitEnd? = null,
            val recovering: Boolean = false, val expiresAtMs: Long = Long.MAX_VALUE,
        ) : Stage
        /** Joined: what to do with the tasks made here before. */
        data class Done(val hubName: String, val localTasks: Int) : Stage
    }

    enum class Choice { DeviceCode, Email, Invited }

    enum class WaitEnd { Denied, Expired }

    /** How to sign in to [hub]: by e-mail only when it says it can mail (an older hub never does). */
    fun choices(hub: Target): List<Choice> =
        listOfNotNull(Choice.DeviceCode, Choice.Email.takeIf { hub.emailSignin }, Choice.Invited)

    /** Where a hub leads: one in setup to the setup form, one in use to signing in. */
    fun afterFind(hub: Target): Stage = if (hub.setup) Stage.Setup(hub) else Stage.SignIn(hub)

    /** One step back; null at Welcome (or a stage that is not left by Back). */
    fun back(stage: Stage, cameFromNewHub: Boolean = false): Stage? = when (stage) {
        Stage.Welcome -> null
        Stage.Cloud, Stage.SelfHost -> Stage.Welcome
        Stage.NewHub -> Stage.SelfHost
        Stage.AfterInstall -> Stage.NewHub
        is Stage.Setup, is Stage.SignIn -> if (cameFromNewHub) Stage.AfterInstall else Stage.SelfHost
        is Stage.Code -> if (stage.hub.setup) Stage.Setup(stage.hub) else Stage.SignIn(stage.hub)
        is Stage.Email -> if (stage.sentTo != null) stage.copy(sentTo = null) else Stage.SignIn(stage.hub)
        is Stage.AccountEmail -> when {
            stage.sentTo != null -> stage.copy(sentTo = null, typed = stage.sentTo)
            stage.recover -> stage.copy(recover = false)
            else -> Stage.Welcome
        }
        is Stage.AccountWait -> Stage.AccountEmail(typed = stage.email)
        is Stage.Done -> null
    }

    /** What Back does on a step of getting started (system Back and the top bar's arrow alike). */
    sealed interface BackAction {
        /** Nothing: a join is under way, or Done waits for its answer. */
        data object Stay : BackAction
        /** Not handled here: on the first run Welcome lets the system leave the app (no choice made yet). */
        data object Leave : BackAction
        /** Getting started closes, back to where it was opened from. */
        data object Close : BackAction
        /** The step before. */
        data class Go(val stage: Stage) : BackAction
    }

    fun onBack(stage: Stage, cameFromNewHub: Boolean, busy: Boolean, firstRun: Boolean): BackAction = when {
        busy || stage is Stage.Done -> BackAction.Stay
        stage == Stage.Welcome -> if (firstRun) BackAction.Leave else BackAction.Close
        else -> back(stage, cameFromNewHub)?.let { BackAction.Go(it) } ?: BackAction.Close
    }

    /** The top bar's back arrow: on every step but Welcome and Done, and not while a join is under way. */
    fun showsBack(stage: Stage, busy: Boolean): Boolean = !busy && stage != Stage.Welcome && stage !is Stage.Done

    /** A person's name as the hub takes it: trimmed, 1–40 characters. */
    fun name(text: String): String? = text.trim().takeIf { it.length in 1..40 }

    /** A basic e-mail check, as the hub's (an @ with something on both sides and a dot after it). */
    fun email(text: String): String? {
        val value = text.trim().lowercase(Locale.ROOT)
        val at = value.indexOf('@')
        if (at <= 0 || at != value.lastIndexOf('@') || value.any { it.isWhitespace() } || value.length > 254) return null
        val domain = value.substring(at + 1)
        if ('.' !in domain || domain.startsWith('.') || domain.endsWith('.')) return null
        return value
    }

    /** An optional e-mail: blank is fine (none), otherwise it must be one. */
    fun optionalEmailOk(text: String) = text.isBlank() || email(text) != null

    /** The setup code is the 12-letter code the hub logs. */
    fun setupReady(code: String, ownerName: String, email: String, hubName: String) =
        Joining.normal(code).length == 12 && name(ownerName) != null && optionalEmailOk(email) &&
            hubName.trim().length <= 40

    /** A code from another device or an invite: 12 letters (or a link that holds one). */
    fun deviceCodeReady(code: String) = Joining.normal(code).length >= 12

    /** An Ondaero account's e-mailed code: six digits. */
    fun accountCodeReady(code: String) = Account.code(code) != null

    /** The e-mailed code: 8 letters (`XXXX-XXXX`). */
    fun emailCodeReady(code: String) = Joining.normal(code).length == 8

    /** What was typed or pasted where a code goes: a link (with its hub) or the code alone. */
    sealed interface Typed {
        data class Link(val ticket: Joining.Ticket) : Typed
        data class Code(val code: String) : Typed
    }

    fun typed(text: String): Typed? {
        parseLink(text)?.let { return Typed.Link(it) }
        val code = Joining.normal(text)
        return if (code.length >= 8 && !text.contains("://")) Typed.Code(code) else null
    }

    /**
     * `ondaero://join?v=2&c=<code>&fp=<fp>&a=<hosts>&p=<port>&n=<hub name>`: from a QR code, an invite e-mail or a
     * link opened on the phone. A cloud account's "Add a device" link is `ondaero://join?v=3&u=<origin>&c=<code>&n=…`
     * (an https origin; plain http only as a debug build allows it, [debug]). Unknown parameters are ignored.
     */
    fun parseLink(text: String, debug: Boolean = BuildConfig.DEBUG): Joining.Ticket? {
        val value = text.trim()
        val prefix = "ondaero://join"
        if (!value.startsWith(prefix, ignoreCase = true)) return null
        val rest = value.substring(prefix.length)
        if (rest.isNotEmpty() && rest[0] != '?' && rest[0] != '/') return null
        val query = rest.substringAfter('?', "").substringBefore('#')
        val params = query.split('&').filter { it.isNotEmpty() }.associate { pair ->
            val key = pair.substringBefore('=')
            val raw = pair.substringAfter('=', "")
            key to (runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull() ?: raw)
        }
        val code = Joining.normal(params["c"].orEmpty())
        if (params["v"] == "3" || params.containsKey("u")) {
            // Plain http to the LAN is checked again when the link is used (the debug switch).
            val origin = Cloud.origin(params["u"].orEmpty(), debug, allowLan = debug) ?: return null
            if (code.length < 8) return null
            return Joining.Ticket(code, null, listOfNotNull(Cloud.hostOf(origin)), Onboarding.CLOUD_PORT,
                params["n"]?.trim()?.ifEmpty { null } ?: "Ondaero", cloud = origin)
        }
        val hosts = params["a"].orEmpty().split(",").mapNotNull { Hub.hostOf(it) }.distinct()
        if (code.length < 8 || hosts.isEmpty()) return null
        val port = params["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: Hub.PORT
        val fingerprint = params["fp"]?.lowercase(Locale.ROOT)?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
        return Joining.Ticket(code, fingerprint, hosts, port, params["n"]?.trim()?.ifEmpty { null } ?: "Ondaero Hub")
    }

    /**
     * A hub's invite link with no addresses (`a=` empty or missing: the hub may not know how it is reached) gets
     * the ones this device knows; a link with addresses, or not a join link, is left as it is.
     */
    fun withHosts(link: String, hosts: List<String>): String {
        if (hosts.isEmpty() || !link.startsWith("ondaero://join", ignoreCase = true)) return link
        val base = link.substringBefore('?')
        val params = link.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
        val given = params.firstOrNull { it.substringBefore('=') == "a" }?.substringAfter('=', "").orEmpty()
        if (given.isNotEmpty()) return link
        val encoded = "a=" + java.net.URLEncoder.encode(hosts.joinToString(","), "UTF-8")
        val rest = params.filter { it.substringBefore('=') != "a" }
        val at = rest.indexOfFirst { it.substringBefore('=') == "c" }
        val next = if (at >= 0) rest.take(at + 1) + encoded + rest.drop(at + 1) else rest + encoded
        return base + "?" + next.joinToString("&")
    }

    /** The six digits to compare, as people read them: "123 456". */
    fun check(digits: String) = digits.chunked(3).joinToString(" ")

    /** The person invite's answer (`person_invite_create`): what to show. */
    data class PersonInvite(val code: String, val link: String, val expiresMs: Long, val emailed: Boolean)

    fun personInvite(result: JSONObject?): PersonInvite? {
        result ?: return null
        val code = result.optString("code").ifEmpty { return null }
        return PersonInvite(code, result.optString("link"), result.optLong("expires_ms"), result.optBoolean("emailed"))
    }
}
