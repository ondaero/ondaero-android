// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.net.Uri
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Joining a hub (docs/protocol.md, "Joining"): the code from a QR code, a link or typed, a proof of it bound to the
 * certificate this phone sees (the code itself never leaves the phone), then the six-digit check the owner compares
 * on the device that invited it. A hub in setup is set up instead (`POST /v1/setup`), and a person with an e-mail
 * may ask for a code by mail (`POST /v1/email-code`); an older hub has neither, and the code joins as before.
 */
object Joining {
    const val DISCOVERY_PORT = 47802
    private val json = "application/json".toMediaType()

    /** What a QR code (or a found hub and a typed code) says. */
    data class Ticket(
        val code: String, val fingerprint: String?, val hosts: List<String>, val port: Int, val name: String,
        /** A cloud account's link (`v=3`): the hub's origin; it is joined there, not at [hosts]. */
        val cloud: String? = null,
    )

    /** A hub that answered on this network. */
    data class Found(
        val name: String, val host: String, val port: Int, val fingerprint: String, val setup: Boolean,
        val emailSignin: Boolean = false,
    )

    enum class Problem { NotReached, WrongCode, TooManyTries, Denied, Expired, NotSameHub, OtherHub, UnverifiedAccount, AlreadySetUp, EmailTaken, BadField }

    /** Whether a code may be used now, with tasks from a hub this phone left (or was removed from) still on it. */
    sealed interface Rejoin {
        /** Nothing kept from before: join as the code says. */
        data object Fresh : Rejoin
        /** The same hub again: joined with its certificate pinned, so the kept tasks and changes go only there. */
        data class SameHub(val fingerprint: String) : Rejoin
        /** Another hub (or one not known): only after the kept tasks were cleared. */
        data object ClearFirst : Rejoin
        /** Paired already. */
        data object Paired : Rejoin
    }

    /**
     * [previous] is the certificate of the hub left behind, null with none; [unknownPrevious] marks tasks kept from
     * a hub whose certificate this phone no longer knows (left before it was remembered); [previousCloud] an Ondaero
     * account signed out of (its tasks go to no self-hosted hub).
     */
    fun rejoin(configured: Boolean, previous: String?, unknownPrevious: Boolean, ticket: String?,
        previousCloud: Pair<String, String>? = null): Rejoin {
        if (configured) return Rejoin.Paired
        if (previousCloud != null) return Rejoin.ClearFirst
        val before = previous?.let(HubEndpoint::pin)
        if (before == null) return if (unknownPrevious) Rejoin.ClearFirst else Rejoin.Fresh
        val offered = ticket?.let(HubEndpoint::pin) ?: return Rejoin.SameHub(before)
        return if (offered == before) Rejoin.SameHub(before) else Rejoin.ClearFirst
    }

    sealed interface Step {
        data object Connecting : Step
        data class Confirm(val check: String) : Step
        data object Done : Step
        data class Failed(val problem: Problem) : Step
    }

    fun link(code: String, fingerprint: String, hosts: List<String>, port: Int, name: String): String =
        Uri.Builder().scheme("ondaero").authority("join")
            .appendQueryParameter("v", "2")
            .appendQueryParameter("c", normal(code))
            .appendQueryParameter("fp", fingerprint)
            .appendQueryParameter("a", hosts.joinToString(","))
            .appendQueryParameter("p", port.toString())
            .appendQueryParameter("n", name)
            .build().toString()

    fun parse(text: String): Ticket? = Onboarding.parseLink(text)

    fun normal(code: String) = code.uppercase().filter { it.isLetterOrDigit() }

    fun proof(code: String, fingerprint: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(normal(code).toByteArray(), "HmacSHA256"))
        return mac.doFinal("ondaero-join:$fingerprint".toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** Hubs on this network, asked by a broadcast. Blocking, about [waitMs]. */
    fun discover(waitMs: Int = 1500): List<Found> {
        val found = linkedMapOf<String, Found>()
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 300
                val ask = "ONDAERO?".toByteArray()
                for (target in broadcasts()) {
                    runCatching { socket.send(DatagramPacket(ask, ask.size, target, DISCOVERY_PORT)) }
                }
                val until = System.currentTimeMillis() + waitMs
                val buffer = ByteArray(2048)
                while (System.currentTimeMillis() < until) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val answer = runCatching { JSONObject(String(packet.data, 0, packet.length)) }.getOrNull() ?: continue
                    val info = Onboarding.info(answer, Hub.PORT) ?: continue
                    val host = packet.address.hostAddress ?: continue
                    val fingerprint = info.fingerprint.orEmpty()
                    found.putIfAbsent(fingerprint.ifEmpty { host }, Found(info.name, host, info.port, fingerprint,
                        info.setup, info.emailSignin))
                }
            }
        } catch (_: Exception) {
            // No network: nothing found.
        }
        return found.values.toList()
    }

    private fun broadcasts(): List<InetAddress> {
        val each = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }.filter { it.address is Inet4Address }.mapNotNull { it.broadcast }
        }.getOrDefault(emptyList())
        return (each + InetAddress.getByName("255.255.255.255")).distinct()
    }

    private fun client(pin: Trust.Pin): OkHttpClient = Trust.client(pin, OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS))

    private fun address(host: String, port: Int) = "https://${Hub.bracketed(host)}:$port"

    /**
     * What a typed address says of its hub (`/v1/info`), with the certificate seen there. Blocking. Null when it
     * isn't reached, or isn't an Ondaero Hub; [fingerprint], when given, must match.
     */
    fun info(host: String, port: Int, fingerprint: String?): Onboarding.Target? {
        val pin = Trust.Pin(fingerprint)
        return try {
            client(pin).newCall(Request.Builder().url("${address(host, port)}/v1/info").build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val info = Onboarding.info(JSONObject(response.body?.string().orEmpty()), port) ?: return null
                Onboarding.Target(info.name, listOf(host), port, pin.seen ?: info.fingerprint, info.setup, info.emailSignin)
            }
        } catch (_: Exception) {
            null
        }
    }

    /** What may be done now with a hub of [fingerprint], given what this phone keeps from an earlier hub. */
    private fun allowed(context: Context, fingerprint: String?): Rejoin =
        rejoin(Hub.configured(context), Hub.previousFingerprint(context), Hub.unknownPrevious(context), fingerprint,
            Hub.previousCloud(context))

    private fun body(context: Context) = JSONObject()
        .put("name", Hub.deviceName(context))
        .put("kind", "phone")
        .put("platform", Hub.platform())
        .put("app_version", Hub.appVersion(context))
        .putOpt("install", Hub.install(context))

    /** Joins the hub of [ticket]; [step] is told each step. Blocking, up to the five minutes the owner has. */
    fun join(context: Context, ticket: Ticket, step: (Step) -> Unit) {
        if (ticket.cloud != null) { Account.join(context, ticket, step); return }
        val rejoin = allowed(context, ticket.fingerprint)
        if (rejoin == Rejoin.Paired) return
        if (rejoin == Rejoin.ClearFirst) { step(Step.Failed(Problem.OtherHub)); return }
        // Back to the hub left behind: only its own certificate, whatever the code or a found address says.
        val expected = (rejoin as? Rejoin.SameHub)?.fingerprint ?: ticket.fingerprint
        step(Step.Connecting)
        var problem = Problem.NotReached
        for (host in ticket.hosts) {
            val origin = address(host, ticket.port)
            val pin = Trust.Pin(expected)
            val client = client(pin)
            val payload = body(context)
            val joined = try {
                // The proof needs the certificate seen, so the line is opened first.
                client.newCall(Request.Builder().url("$origin/v1/info").build()).execute().close()
                val seen = pin.seen ?: continue
                payload.put("proof", proof(ticket.code, seen))
                client.newCall(Request.Builder().url("$origin/v1/join").post(payload.toString().toRequestBody(json)).build())
                    .execute().use { response ->
                        when (response.code) {
                            200 -> JSONObject(response.body?.string().orEmpty()) to seen
                            403 -> { step(Step.Failed(Problem.WrongCode)); return }
                            429 -> { step(Step.Failed(Problem.TooManyTries)); return }
                            else -> null
                        }
                    }
            } catch (_: SSLException) {
                problem = if (rejoin is Rejoin.SameHub) Problem.OtherHub else Problem.NotSameHub
                null
            } catch (_: Exception) {
                null
            } ?: continue
            val (answer, seen) = joined
            // An invite, an e-mailed code or a new hub's first code is let in at once: nothing to compare.
            if (answer.optString("status") != "approved") step(Step.Confirm(answer.optString("check")))
            val joinId = answer.getString("join")
            val until = System.currentTimeMillis() + answer.optInt("expires_in", 300) * 1000L
            while (System.currentTimeMillis() < until) {
                val status = try {
                    client.newBuilder().readTimeout(35, TimeUnit.SECONDS).build()
                        .newCall(Request.Builder().url("$origin/v1/joins/$joinId?wait=25").build()).execute()
                        .use { response ->
                            if (response.code == 404) { step(Step.Failed(Problem.Expired)); return }
                            JSONObject(response.body?.string().orEmpty())
                        }
                } catch (_: Exception) {
                    Thread.sleep(2000)
                    continue
                }
                when (status.optString("status")) {
                    "approved" -> {
                        val server = status.optJSONObject("server") ?: JSONObject()
                        val hosts = listOf(host) + (ticket.hosts - host)
                        Sync.holdLocal(context, rejoin == Rejoin.Fresh)
                        Hub.keep(context, hosts, ticket.port, seen,
                            server.optString("name", ticket.name), status.getString("token"),
                            status.optJSONObject("device")?.optString("role") ?: "member")
                        step(Step.Done)
                        return
                    }
                    "denied" -> { step(Step.Failed(Problem.Denied)); return }
                }
            }
            step(Step.Failed(Problem.Expired))
            return
        }
        step(Step.Failed(problem))
    }

    /** What the person typed to set up a new hub. */
    data class SetupForm(val code: String, val ownerName: String, val ownerEmail: String, val hubName: String)

    /**
     * Sets up [hub] (in setup) with its setup code: this phone becomes its owner's first device. An older hub has no
     * `/v1/setup` (404): the setup code is its first code, which joins at once. Blocking.
     */
    fun setup(context: Context, hub: Onboarding.Target, form: SetupForm, step: (Step) -> Unit) {
        val rejoin = allowed(context, hub.fingerprint)
        if (rejoin == Rejoin.Paired) return
        if (rejoin == Rejoin.ClearFirst) { step(Step.Failed(Problem.OtherHub)); return }
        val expected = (rejoin as? Rejoin.SameHub)?.fingerprint ?: hub.fingerprint
        step(Step.Connecting)
        var problem = Problem.NotReached
        for (host in hub.hosts) {
            val origin = address(host, hub.port)
            val pin = Trust.Pin(expected)
            val client = client(pin)
            val answer = try {
                client.newCall(Request.Builder().url("$origin/v1/info").build()).execute().close()
                val seen = pin.seen ?: continue
                val payload = body(context)
                    .put("proof", proof(form.code, seen))
                    .put("owner_name", Onboarding.name(form.ownerName) ?: form.ownerName.trim())
                Onboarding.email(form.ownerEmail)?.let { payload.put("owner_email", it) }
                form.hubName.trim().ifEmpty { null }?.let { payload.put("hub_name", it) }
                client.newCall(Request.Builder().url("$origin/v1/setup").post(payload.toString().toRequestBody(json)).build())
                    .execute().use { response ->
                        when (response.code) {
                            200, 201 -> JSONObject(response.body?.string().orEmpty()) to seen
                            404 -> {
                                // An older hub: the setup code is its first code.
                                join(context, hub.ticket(form.code), step)
                                return
                            }
                            403 -> { step(Step.Failed(Problem.WrongCode)); return }
                            409 -> {
                                val error = runCatching { JSONObject(response.body?.string().orEmpty()).optString("error") }.getOrDefault("")
                                step(Step.Failed(if (error == "email_taken") Problem.EmailTaken else Problem.AlreadySetUp)); return
                            }
                            400 -> { step(Step.Failed(Problem.BadField)); return }
                            429 -> { step(Step.Failed(Problem.TooManyTries)); return }
                            else -> null
                        }
                    }
            } catch (_: SSLException) {
                problem = if (rejoin is Rejoin.SameHub) Problem.OtherHub else Problem.NotSameHub
                null
            } catch (_: Exception) {
                null
            } ?: continue
            val (result, seen) = answer
            val token = result.optString("token").ifEmpty { null } ?: continue
            Sync.holdLocal(context, rejoin == Rejoin.Fresh)
            Hub.keep(context, listOf(host) + (hub.hosts - host), hub.port, seen,
                (result.optJSONObject("server")?.optString("name") ?: result.optString("name"))
                    .ifEmpty { form.hubName.trim().ifEmpty { hub.name } }, token,
                (result.optJSONObject("device")?.optString("role") ?: result.optString("role")).ifEmpty { "owner" })
            step(Step.Done)
            return
        }
        step(Step.Failed(problem))
    }

    enum class Mailed { Sent, NotOffered, NotReached, TooMany }

    /**
     * Asks [hub] to mail a sign-in code to [email]. The hub says the same for any address (so nobody learns which
     * exist): Sent means only that it was asked. Blocking.
     */
    fun emailCode(hub: Onboarding.Target, email: String): Mailed {
        val mail = Onboarding.email(email) ?: return Mailed.NotOffered
        for (host in hub.hosts) {
            val client = client(Trust.Pin(hub.fingerprint))
            try {
                val body = JSONObject().put("email", mail).put("lang", Hub.language()).toString().toRequestBody(json)
                client.newCall(Request.Builder().url("${address(host, hub.port)}/v1/email-code").post(body).build())
                    .execute().use { response ->
                        return when {
                            response.isSuccessful -> Mailed.Sent
                            response.code == 429 -> Mailed.TooMany
                            response.code == 404 -> Mailed.NotOffered
                            else -> Mailed.NotReached
                        }
                    }
            } catch (_: Exception) {
                continue
            }
        }
        return Mailed.NotReached
    }
}
