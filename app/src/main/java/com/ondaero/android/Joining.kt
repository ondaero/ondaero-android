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
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Joining a hub (docs/protocol.md, "Joining"): the code from a QR code or typed, a proof of it bound to the
 * certificate this phone sees (the code itself never leaves the phone), then the six-digit check the owner compares
 * on the device that invited it.
 */
object Joining {
    const val DISCOVERY_PORT = 47802

    /** What a QR code (or a found hub and a typed code) says. */
    data class Ticket(
        val code: String, val fingerprint: String?, val hosts: List<String>, val port: Int, val name: String,
    )

    /** A hub that answered on this network. */
    data class Found(val name: String, val host: String, val port: Int, val fingerprint: String, val setup: Boolean)

    enum class Problem { NotReached, WrongCode, TooManyTries, Denied, Expired, NotSameHub, OtherHub }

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
     * a hub whose certificate this phone no longer knows (left before it was remembered).
     */
    fun rejoin(configured: Boolean, previous: String?, unknownPrevious: Boolean, ticket: String?): Rejoin {
        if (configured) return Rejoin.Paired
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

    fun parse(text: String): Ticket? {
        val uri = runCatching { Uri.parse(text.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "ondaero" || uri.authority != "join") return null
        val code = normal(uri.getQueryParameter("c").orEmpty())
        val hosts = uri.getQueryParameter("a").orEmpty().split(",").mapNotNull { Hub.hostOf(it) }
        if (code.length < 8 || hosts.isEmpty()) return null
        return Ticket(
            code, uri.getQueryParameter("fp")?.lowercase()?.takeIf { it.length == 64 }, hosts,
            uri.getQueryParameter("p")?.toIntOrNull() ?: Hub.PORT, uri.getQueryParameter("n") ?: "Ondaero Hub",
        )
    }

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
                    if (answer.optInt("ondaero") != 1) continue
                    val host = packet.address.hostAddress ?: continue
                    val fingerprint = answer.optString("fingerprint")
                    found.putIfAbsent(fingerprint, Found(answer.optString("name", "Ondaero Hub"), host,
                        answer.optInt("port", Hub.PORT), fingerprint, answer.optBoolean("setup")))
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

    /** Joins the hub of [ticket]; [step] is told each step. Blocking, up to the five minutes the owner has. */
    fun join(context: Context, ticket: Ticket, step: (Step) -> Unit) {
        val rejoin = rejoin(Hub.configured(context), Hub.previousFingerprint(context), Hub.unknownPrevious(context),
            ticket.fingerprint)
        if (rejoin == Rejoin.Paired) return
        if (rejoin == Rejoin.ClearFirst) { step(Step.Failed(Problem.OtherHub)); return }
        // Back to the hub left behind: only its own certificate, whatever the code or a found address says.
        val expected = (rejoin as? Rejoin.SameHub)?.fingerprint ?: ticket.fingerprint
        step(Step.Connecting)
        var problem = Problem.NotReached
        for (host in ticket.hosts) {
            val address = "https://${Hub.bracketed(host)}:${ticket.port}"
            val pin = Trust.Pin(expected)
            val client = Trust.client(pin, OkHttpClient.Builder()
                .followRedirects(false).followSslRedirects(false)
                .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS))
            val body = JSONObject()
                .put("name", Hub.deviceName(context))
                .put("kind", "phone")
                .put("platform", Hub.platform())
                .put("app_version", Hub.appVersion(context))
            val joined = try {
                // The proof needs the certificate seen, so the line is opened first.
                client.newCall(Request.Builder().url("$address/v1/info").build()).execute().close()
                val seen = pin.seen ?: continue
                body.put("proof", proof(ticket.code, seen))
                client.newCall(
                    Request.Builder().url("$address/v1/join")
                        .post(body.toString().toRequestBody("application/json".toMediaType())).build()
                ).execute().use { response ->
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
            step(Step.Confirm(answer.optString("check")))
            val joinId = answer.getString("join")
            val until = System.currentTimeMillis() + answer.optInt("expires_in", 300) * 1000L
            while (System.currentTimeMillis() < until) {
                val status = try {
                    client.newBuilder().readTimeout(35, java.util.concurrent.TimeUnit.SECONDS).build()
                        .newCall(Request.Builder().url("$address/v1/joins/$joinId?wait=25").build()).execute()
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
}
