// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Which Ondaero Hub this phone belongs to and what it is there, kept on the phone (docs/protocol.md): a self-hosted
 * hub by its addresses and pinned certificate, or a cloud hub by its https origin ([HubRecord]).
 */
object Hub {
    const val PORT = 47801
    private val json = "application/json".toMediaType()

    fun prefs(context: Context) = context.getSharedPreferences("ondaero", Context.MODE_PRIVATE)

    /** The saved hub, of either kind; null with none. */
    fun record(context: Context): HubRecord? = HubRecord.read(prefs(context).all)

    /** The phone belongs to a cloud hub (an Ondaero account). */
    fun isCloud(context: Context): Boolean = record(context) is HubRecord.Cloud

    /** The hub's hosts, tried in turn: those it was paired by, or those of the first version's address lines. */
    fun hosts(context: Context): List<String> = when (val record = record(context)) {
        is HubRecord.SelfHost -> record.hosts
        is HubRecord.Cloud -> listOfNotNull(Cloud.hostOf(record.origin))
        null -> emptyList()
    }

    fun port(context: Context) = prefs(context).getInt("hub_port", PORT)

    /** The hub's addresses: a self-hosted hub's over TLS at its port, a cloud hub's origin. */
    fun addresses(context: Context): List<String> = when (val record = record(context)) {
        is HubRecord.Cloud -> listOf(record.origin)
        else -> hosts(context).map { "https://${bracketed(it)}:${port(context)}" }
    }

    /** How the saved hub is reached now; null before it is paired, or when it may not be reached (see [Cloud.transport]). */
    fun transport(context: Context): Cloud.Transport? =
        record(context)?.let { Cloud.transport(it, BuildConfig.DEBUG, CloudSettings.allowLan(context)) }

    /** The account's e-mail on a cloud hub, as signed in with. */
    fun accountEmail(context: Context): String? = prefs(context).getString("account_email", null)?.ifBlank { null }

    /** The addresses for a request now: the one the line is up on first, then the rest in turn. */
    fun ordered(context: Context): List<String> {
        val all = addresses(context)
        val up = Sync.reached?.takeIf { it in all } ?: return all
        return listOf(up) + (all - up)
    }

    /** The pinned certificate's fingerprint; empty only while moving from the first version. */
    fun fingerprint(context: Context): String = prefs(context).getString("fingerprint", "") ?: ""

    fun name(context: Context): String = prefs(context).getString("hub_name", null) ?: "Ondaero Hub"

    /** The first version's shared setup token (only while this phone moves over). */
    fun setupToken(context: Context): String = (prefs(context).getString("token", "") ?: "").trim()

    /** This phone's own token, given by the hub as it joined. */
    fun deviceToken(context: Context): String = (prefs(context).getString("device_token", "") ?: "").trim()

    fun role(context: Context): String = prefs(context).getString("role", "owner") ?: "owner"

    /**
     * The certificate of the hub this phone left (or was removed from) while its tasks stay here: the same hub may be
     * joined again freely; another only once they are cleared, so they and their unsent changes never go there.
     */
    fun previousFingerprint(context: Context): String? =
        prefs(context).getString("previous_fingerprint", null)?.takeIf { it.isNotBlank() }

    /** The cloud hub and account this phone signed out of while its tasks stay here: (origin, e-mail). */
    fun previousCloud(context: Context): Pair<String, String>? {
        val origin = prefs(context).getString("previous_cloud", null)?.ifBlank { null } ?: return null
        return origin to prefs(context).getString("previous_account", null).orEmpty()
    }

    /** Kept across sign-out with the cloud tasks. Older installs only have the e-mail. */
    fun cloudPersonId(context: Context): String? =
        prefs(context).getString("cloud_person_id", null)?.takeIf { it.isNotBlank() }

    /** Tasks kept from a hub whose certificate is not known (left with an earlier version). */
    fun unknownPrevious(context: Context): Boolean =
        previousFingerprint(context) == null && prefs(context).getBoolean("was_paired", false)

    internal fun hasPreviousIdentity(context: Context) =
        !configured(context) && (previousFingerprint(context) != null || unknownPrevious(context) || previousCloud(context) != null)

    fun configured(context: Context) = hosts(context).isNotEmpty() &&
        (deviceToken(context).isNotEmpty() || setupToken(context).length >= 16)

    fun on(context: Context) = prefs(context).getBoolean("on", true)

    /** What it tells and does, each one switchable in Settings. */
    enum class Feature(val key: String) {
        Notes("tell_notes"), Calls("tell_calls"), Battery("tell_battery"), Media("tell_media"), Remote("remote");
    }

    fun has(context: Context, feature: Feature) = prefs(context).getBoolean(feature.key, true)

    fun deviceName(context: Context): String =
        prefs(context).getString("name", null)
            ?: Settings.Global.getString(context.contentResolver, "device_name")
            ?: Build.MODEL

    /**
     * What tells the hub this phone signs in again, and is not one more: the same after the app is installed anew.
     * Null when the system says nothing of use. Never the system's id itself, only a digest of it.
     */
    fun install(context: Context): String? =
        install(runCatching { Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull())

    /** [androidId]: the system's id for this app's signing key and the phone's user, 64 bits in hex. */
    fun install(androidId: String?): String? {
        // 9774d56d682e549c: one and the same on many phones with an old system's fault.
        val id = androidId?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{8,16}")) && it != "9774d56d682e549c" } ?: return null
        if (id.all { it == '0' }) return null
        return java.security.MessageDigest.getInstance("SHA-256").digest("ondaero-install:$id".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    fun platform(): String = "Android ${Build.VERSION.RELEASE}"

    /** The language of the app's words (it follows the phone's): the hub writes the account's e-mails in it. */
    fun language(): String = java.util.Locale.getDefault().toLanguageTag()

    fun appVersion(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""

    /** A client that talks only to the paired hub; null before it is paired (or while it may not be reached). */
    fun http(context: Context, builder: OkHttpClient.Builder? = null): OkHttpClient? =
        when (val transport = transport(context)) {
            is Cloud.Transport.Pinned -> Trust.Pin(transport.fingerprint)
                .let { pin -> if (builder != null) Trust.client(pin, builder) else Trust.client(pin) }
            Cloud.Transport.System, Cloud.Transport.Plain -> if (builder != null) Trust.system(builder) else Trust.system()
            null -> null
        }

    /** Joined: where the hub is, its certificate, this phone's token. The first version's lines are dropped. */
    fun keep(
        context: Context, hosts: List<String>, port: Int, fingerprint: String, name: String, token: String, role: String,
    ) {
        prefs(context).edit()
            .record(HubRecord.SelfHost(hosts, port, fingerprint))
            .remove("was_paired")
            .remove("previous_fingerprint")
            .remove("previous_cloud").remove("previous_account").remove("account_email")
            .remove("cloud_person_id")
            .putString("hub_name", name)
            .putString("device_token", token)
            .putString("role", role)
            .putBoolean("on", true)
            .remove("hubs")
            .remove("token")
            .apply()
    }

    /** Signed in to a cloud hub at [origin] as the account of [email]. */
    fun keepCloud(context: Context, origin: String, name: String, token: String, role: String, email: String, personId: String) {
        prefs(context).edit()
            .record(HubRecord.Cloud(origin))
            .remove("was_paired")
            .remove("previous_fingerprint")
            .remove("previous_cloud").remove("previous_account")
            .putString("account_email", email)
            .putString("cloud_person_id", personId)
            .putString("hub_name", name)
            .putString("device_token", token)
            .putString("role", role)
            .putBoolean("on", true)
            .remove("token")
            .apply()
    }

    private fun SharedPreferences.Editor.record(record: HubRecord) = apply {
        val (put, remove) = HubRecord.write(record)
        remove.forEach { remove(it) }
        put.forEach { (key, value) -> if (value is Int) putInt(key, value) else putString(key, value.toString()) }
    }

    /** Moved from the first version: the certificate seen on a line this phone's own token opened, kept from now on. */
    fun pin(context: Context, fingerprint: String, port: Int) {
        prefs(context).edit()
            .putString("hub_hosts", hosts(context).joinToString("\n"))
            .putInt("hub_port", port)
            .putString("fingerprint", fingerprint)
            .remove("hubs")
            .apply()
    }

    /** This phone forgets the hub (it was removed there, or the person disconnected it). */
    fun forget(context: Context, person: Sync.Person? = null) {
        val cloud = record(context) as? HubRecord.Cloud
        val edit = prefs(context).edit()
        if (cloud != null) {
            // The account's tasks stay here: they may go back only to the same account.
            // A session opened before we stored person IDs may still have its signed-in profile.
            val id = cloudPersonId(context) ?: person?.id
            val email = person?.takeIf { it.id == id }?.email ?: accountEmail(context)
            edit.putString("previous_cloud", cloud.origin).putString("previous_account", email.orEmpty())
                .putString("cloud_person_id", id)
                .remove("previous_fingerprint").putBoolean("was_paired", false)
        } else {
            val left = fingerprint(context).ifBlank { null } ?: previousFingerprint(context)
            val unknown = left == null && (configured(context) || unknownPrevious(context))
            edit.apply { if (left != null) putString("previous_fingerprint", left) else remove("previous_fingerprint") }
                .putBoolean("was_paired", unknown)
        }
        HubRecord.KEYS.forEach { edit.remove(it) }
        edit.remove("hub_name").remove("device_token").remove("token").remove("role").remove("account_email")
            .apply()
    }

    /** The kept tasks were cleared: any hub may be joined now. */
    fun clearPrevious(context: Context) {
        prefs(context).edit().remove("previous_fingerprint").remove("was_paired").remove("previous_cloud")
            .remove("previous_account").remove("cloud_person_id").apply()
    }

    /**
     * Read-only authentication against the candidate(s), using only the saved certificate pin. Do not replace an
     * identity or send the old credential to a different certificate. Leave saved connection intact on failure.
     */
    internal fun saveVerifiedAddresses(context: Context, endpoints: List<HubEndpoint>): Boolean {
        if (isCloud(context) || endpoints.isEmpty() || endpoints.size > 8 || endpoints.map { it.port }.distinct().size != 1) return false
        val pinned = HubEndpoint.pin(fingerprint(context)) ?: return false
        val oldToken = deviceToken(context).takeIf { it.isNotBlank() } ?: return false
        val oldAddresses = addresses(context)
        val client = Trust.client(Trust.Pin(pinned), OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false)
            .callTimeout(5, java.util.concurrent.TimeUnit.SECONDS))
        val accepted = endpoints.distinct().all { endpoint ->
            runCatching {
                val request = Request.Builder().url(endpoint.origin + "/v1/devices")
                    .header("Authorization", "Bearer $oldToken").build()
                client.newCall(request).execute().use { response ->
                    response.isSuccessful && JSONObject(response.body?.string().orEmpty()).optJSONArray("devices") != null
                }
            }.getOrDefault(false)
        }
        if (!accepted || HubEndpoint.pin(fingerprint(context)) != pinned || deviceToken(context) != oldToken ||
            addresses(context) != oldAddresses) return false
        return prefs(context).edit().putString("hub_hosts", endpoints.map { it.host }.distinct().joinToString("\n"))
            .putInt("hub_port", endpoints.first().port).remove("hubs").commit()
    }

    /** This phone made a device of the hub with the first version's setup token. Blocking. */
    fun register(context: Context, client: OkHttpClient, address: String): Boolean {
        val setup = setupToken(context)
        if (setup.length < 16 || isCloud(context)) return false
        val payload = JSONObject().put("name", deviceName(context)).put("kind", "phone").toString()
        return try {
            val answer = call(client, Request.Builder().url("$address/v1/register").post(payload.toRequestBody(json))
                .header("Authorization", "Bearer $setup").build()) ?: return false
            prefs(context).edit().putString("device_token", answer.getString("token")).apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    // What an owner does with the hub. Blocking; each says whether it worked.

    /** An invite for a new device: the code and the QR code's text, or null. */
    data class Invite(val code: String, val link: String, val seconds: Int)

    fun invite(context: Context): Invite? {
        val answer = request(context, "POST", "/v1/invites", JSONObject().put("role", "owner")) ?: return null
        val code = answer.getString("code")
        // A cloud hub makes its own link (`v=3`, with its address).
        answer.optString("link").takeIf { isCloud(context) && it.isNotEmpty() }
            ?.let { return Invite(code, it, answer.optInt("expires_in", 600)) }
        val link = Joining.link(code, answer.optString("fingerprint"), hosts(context),
            answer.optInt("port", port(context)), answer.optString("name"))
        return Invite(code, link, answer.optInt("expires_in", 600))
    }

    /**
     * Yes or no to a device asking to join. With yes, whose it is (hub 0.10.0): someone on the hub (`personId`), a new
     * person (`newPerson`), or with neither, the approver's own.
     */
    fun answerJoin(context: Context, joinId: String, allow: Boolean, personId: String? = null, newPerson: String? = null): Boolean =
        request(context, "POST", "/v1/joins/$joinId", JSONObject().put("allow", allow).apply {
            // A cloud hub: a device is always its account's (the hub refuses anyone else).
            if (isCloud(context)) return@apply
            if (allow && personId != null) put("person_id", personId)
            if (allow && !newPerson.isNullOrBlank()) put("new_person", newPerson.trim())
        }) != null

    fun rename(context: Context, deviceId: String, name: String): Boolean =
        request(context, "PATCH", "/v1/devices/$deviceId", JSONObject().put("name", name)) != null

    fun remove(context: Context, deviceId: String): Boolean =
        request(context, "DELETE", "/v1/devices/$deviceId", null) != null

    private fun request(context: Context, method: String, path: String, payload: JSONObject?): JSONObject? {
        val client = http(context) ?: return null
        val body = payload?.toString()?.toRequestBody(json)
        for (address in ordered(context)) {
            try {
                val request = Request.Builder().url(address + path).method(method, body)
                    .header("Authorization", "Bearer ${deviceToken(context)}").build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) return JSONObject(response.body?.string().orEmpty().ifEmpty { "{}" })
                    if (response.code in 400..499) return null
                }
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

    private fun call(client: OkHttpClient, request: Request): JSONObject? =
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else JSONObject(response.body?.string().orEmpty())
        }

    /** "http://10.0.0.5:47800/x", "[fd00::1]:80", "hub.local" → the host alone. */
    fun hostOf(line: String): String? {
        var rest = line.trim().substringAfter("://").substringBefore("/").substringBefore("?")
        if (rest.isEmpty()) return null
        if (rest.startsWith("[")) return rest.substringAfter("[").substringBefore("]").ifEmpty { null }
        if (rest.count { it == ':' } == 1) rest = rest.substringBefore(":")
        return rest.ifEmpty { null }
    }

    fun bracketed(host: String) = if (':' in host) "[$host]" else host

    fun hostsJson(context: Context): JSONArray = JSONArray(hosts(context))
}
