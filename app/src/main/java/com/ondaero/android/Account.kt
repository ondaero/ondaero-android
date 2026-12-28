// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * An Ondaero account on a cloud hub (hub docs/protocol.md, "A cloud hub"): `POST /v1/email-code` mails six digits,
 * `POST /v1/email-signin` with their proof (bound to the hub's origin, [Cloud.binding]) lets a first device in at
 * once, or makes a new device of an account wait for "Allow" on one of its devices (`GET /v1/joins/<id>`). With no
 * device to allow it, a fresh code with `recover: true` lets it in a day after the first wait.
 */
object Account {
    private val json = "application/json".toMediaType()

    enum class Problem { WrongCode, TooManyTries, SignupClosed, Disabled, TooManyDevices, NotReached, NotCloud, Busy, OtherHub }

    /** The `code` of a cloud hub's error (`{"error": {"code", "message"}}`); empty for a plain-text one. */
    fun errorCode(text: String): String =
        runCatching { JSONObject(text).optJSONObject("error")?.optString("code") }.getOrNull().orEmpty()

    /** A cloud hub's error code as what to tell; [status] decides when there is none (plain text). */
    private fun problemOf(status: Int, text: String): Problem = when (errorCode(text)) {
        "signup_closed" -> Problem.SignupClosed
        "wrong_code" -> Problem.WrongCode
        "account_disabled" -> Problem.Disabled
        "device_limit" -> Problem.TooManyDevices
        "rate_limited" -> Problem.TooManyTries
        "mail_busy" -> Problem.Busy
        else -> when (status) {
            403 -> Problem.WrongCode
            409 -> Problem.TooManyDevices
            429 -> Problem.TooManyTries
            503 -> Problem.Busy
            404 -> Problem.NotCloud
            else -> Problem.NotReached
        }
    }

    /** What a cloud hub says of itself (`/v1/info`). */
    data class Info(val name: String, val cloud: Boolean, val signup: Boolean, val url: String?)

    fun info(json: JSONObject): Info? {
        if (json.optInt("ondaero") != 1) return null
        return Info(json.optString("name").ifBlank { "Ondaero" }, json.optBoolean("cloud"), json.optBoolean("signup"),
            json.optString("url").ifBlank { null })
    }

    /** What a sign-in, or a wait for it, came to. */
    sealed interface Answer {
        /** In: this device's token, given once. */
        data class In(
            val token: String, val deviceId: String, val personId: String, val created: Boolean, val role: String,
            val hubName: String,
        ) : Answer

        /** The account has devices: one of them says yes, comparing [check]. */
        data class Waiting(val joinId: String, val check: String, val expiresIn: Int, val recoverAfterMs: Long) : Answer

        /** Still waiting (`GET /v1/joins`). */
        data object Pending : Answer

        /** Refused on one of the account's devices. */
        data object Denied : Answer

        /** Nobody answered in time (the request is gone at the hub). */
        data object Expired : Answer

        data class Failed(val problem: Problem) : Answer
    }

    private fun body(text: String): JSONObject? = runCatching { JSONObject(text) }.getOrNull()

    private fun admitted(answer: JSONObject): Answer {
        val token = answer.optString("token").ifEmpty { return Answer.Failed(Problem.NotReached) }
        return Answer.In(
            token,
            answer.optString("device_id").ifEmpty { answer.optJSONObject("device")?.optString("id").orEmpty() },
            (answer.opt("person_id") as? String).orEmpty(),
            answer.optBoolean("created"),
            answer.optJSONObject("device")?.optString("role")?.ifEmpty { null } ?: "owner",
            answer.optJSONObject("server")?.optString("name")?.ifBlank { null } ?: "Ondaero",
        )
    }

    /** `POST /v1/email-signin`'s answer; errors by their `code` (hub docs/api.md, "A cloud hub's account requests"). */
    fun signInAnswer(status: Int, text: String): Answer = when (status) {
        200 -> {
            val answer = body(text)
            when (answer?.optString("status")) {
                "approved" -> admitted(answer)
                "pending" -> answer.optString("join").ifEmpty { null }?.let { join ->
                    Answer.Waiting(join, answer.optString("check"), answer.optInt("expires_in", 300),
                        answer.optLong("recover_after_ms"))
                } ?: Answer.Failed(Problem.NotReached)
                else -> Answer.Failed(Problem.NotReached)
            }
        }
        else -> Answer.Failed(problemOf(status, text))
    }

    /** `GET /v1/joins/<id>`'s answer while a new device of the account waits. */
    fun waitAnswer(status: Int, text: String): Answer = when (status) {
        404, 410 -> Answer.Expired
        200 -> {
            val answer = body(text)
            when (answer?.optString("status")) {
                "approved" -> admitted(answer)
                "denied" -> Answer.Denied
                else -> Answer.Pending
            }
        }
        else -> Answer.Pending
    }

    enum class Mailed { Sent, TooMany, Busy, SignupClosed, NotReached }

    /**
     * `POST /v1/email-code`: 202 whether a code went or not; 403 `signup_closed` for an address with no account while
     * sign-up is closed, 429 `rate_limited` for a client asking too often, 503 `mail_busy` at the hub's hourly most.
     */
    fun mailedAnswer(status: Int, text: String = ""): Mailed = when {
        status in 200..299 -> Mailed.Sent
        else -> when (problemOf(status, text)) {
            Problem.SignupClosed -> Mailed.SignupClosed
            Problem.TooManyTries -> Mailed.TooMany
            Problem.Busy -> Mailed.Busy
            else -> Mailed.NotReached
        }
    }

    /** The e-mailed code: six digits, however typed ("123 456", "123-456"). */
    fun code(text: String): String? = text.filter { it.isDigit() }.takeIf { it.length == 6 && text.none { c -> c.isLetter() } }

    /** A day after the first wait, a fresh code lets the device in without a yes. */
    fun recoverable(nowMs: Long, recoverAfterMs: Long): Boolean = recoverAfterMs > 0 && nowMs >= recoverAfterMs

    // The previous verified mailbox's deadline is only a hint. The cloud authorizes every sign-in.
    private fun recoveryKey(origin: String, email: String): String {
        val bytes = (origin + "\n" + email).toByteArray()
        return java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun rememberRecovery(context: Context, origin: String, email: String, deadline: Long) {
        val prefs = context.getSharedPreferences("account-recovery", Context.MODE_PRIVATE)
        prefs.edit().clear().apply {
            if (deadline > 0) putLong(recoveryKey(origin, email), deadline)
        }.apply()
    }

    fun recoveryDeadline(context: Context, origin: String, email: String): Long {
        val mail = Onboarding.email(email) ?: return 0L
        return context.getSharedPreferences("account-recovery", Context.MODE_PRIVATE)
            .getLong(recoveryKey(origin, mail), 0L)
    }

    /** Whether to sign in now, given what this phone keeps from an earlier hub or account. */
    enum class Rejoin { Fresh, Same, ClearFirst, Paired }

    fun rejoin(configured: Boolean, previousFingerprint: String?, unknownPrevious: Boolean,
        previousCloud: Pair<String, String>?, origin: String, email: String): Rejoin = when {
        configured -> Rejoin.Paired
        previousCloud != null -> if (previousCloud.first == origin && email.isNotBlank() && previousCloud.second.equals(email, ignoreCase = true))
            Rejoin.Same else Rejoin.ClearFirst
        previousFingerprint != null || unknownPrevious -> Rejoin.ClearFirst
        else -> Rejoin.Fresh
    }

    fun rejoin(context: Context, origin: String, email: String): Rejoin = rejoin(Hub.configured(context),
        Hub.previousFingerprint(context), Hub.unknownPrevious(context), Hub.previousCloud(context), origin, email)

    // The network. Blocking.

    /** A client for [origin], only if this build may reach it (https, or plain http as [Cloud.plainAllowed] says). */
    private fun client(context: Context, origin: String): OkHttpClient? {
        if (Cloud.origin(origin, BuildConfig.DEBUG, CloudSettings.allowLan(context)) != origin) return null
        return Trust.system(OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(35, TimeUnit.SECONDS))
    }

    fun info(context: Context, origin: String): Info? {
        val client = client(context, origin) ?: return null
        return runCatching {
            client.newCall(Request.Builder().url("$origin/v1/info").build()).execute().use { response ->
                if (!response.isSuccessful) null else info(JSONObject(response.body?.string().orEmpty()))
            }
        }.getOrNull()
    }

    fun emailCode(context: Context, origin: String, email: String): Mailed {
        val client = client(context, origin) ?: return Mailed.NotReached
        val mail = Onboarding.email(email) ?: return Mailed.NotReached
        return runCatching {
            client.newCall(Request.Builder().url("$origin/v1/email-code")
                .post(JSONObject().put("email", mail).put("lang", Hub.language()).toString().toRequestBody(json)).build())
                .execute().use { mailedAnswer(it.code, it.body?.string().orEmpty()) }
        }.getOrDefault(Mailed.NotReached)
    }

    /** Signs in with the e-mailed [code]: in at once, or waiting for a yes. [recover]: after a day without one. */
    fun signIn(context: Context, origin: String, info: Info, email: String, code: String, recover: Boolean): Answer {
        val client = client(context, origin) ?: return Answer.Failed(Problem.NotReached)
        val mail = Onboarding.email(email) ?: return Answer.Failed(Problem.WrongCode)
        val digits = code(code) ?: return Answer.Failed(Problem.WrongCode)
        val binding = Cloud.binding(origin, info.url, BuildConfig.DEBUG) ?: return Answer.Failed(Problem.NotCloud)
        val payload = JSONObject()
            .put("email", mail)
            .put("proof", Joining.proof(digits, binding))
            .put("name", Hub.deviceName(context))
            .put("kind", "phone")
            .put("platform", Hub.platform())
            .put("app_version", Hub.appVersion(context))
            .putOpt("install", Hub.install(context))
            .put("tz", TimeZone.getDefault().id)
            .put("lang", Hub.language())
        if (recover) payload.put("recover", true)
        return runCatching {
            client.newCall(Request.Builder().url("$origin/v1/email-signin").post(payload.toString().toRequestBody(json)).build())
                .execute().use { signInAnswer(it.code, it.body?.string().orEmpty()) }
        }.getOrDefault(Answer.Failed(Problem.NotReached))
    }

    /** Waits up to 25 s for the account's devices to answer. */
    fun waitFor(context: Context, origin: String, joinId: String): Answer {
        val client = client(context, origin) ?: return Answer.Failed(Problem.NotReached)
        return runCatching {
            client.newCall(Request.Builder().url("$origin/v1/joins/$joinId?wait=25").build()).execute()
                .use { waitAnswer(it.code, it.body?.string().orEmpty()) }
        }.getOrDefault(Answer.Failed(Problem.NotReached))
    }

    /** In: the hub and this phone's token are kept; the phone's own tasks wait for the question (a fresh start only). */
    fun keep(context: Context, origin: String, email: String, answer: Answer.In) {
        val rejoin = rejoin(context, origin, email)
        Sync.holdLocal(context, rejoin == Rejoin.Fresh)
        Hub.keepCloud(context, origin, answer.hubName, answer.token, answer.role, Onboarding.email(email) ?: email, answer.personId)
        rememberRecovery(context, origin, email, 0L)
    }

    // The signed-in account: its e-mail, and deleting it (hub docs/api.md, "Changing the e-mail", "Deleting the account").

    /** What a change of the account's e-mail came to (`PATCH /api/v1/me`). */
    sealed interface EmailChange {
        /** A code went to the new address (the same answer whether someone has it or not). */
        data object Pending : EmailChange
        /** The account's e-mail is now [email] (or it was the same address already). */
        data class Changed(val email: String) : EmailChange
        /** Refused: [field] is `email`, `email_code`, `mail_rate_limit`, `mail_failed`, or empty (network, other). */
        data class Failed(val field: String) : EmailChange
    }

    fun emailChangeAnswer(status: Int, text: String): EmailChange {
        val answer = runCatching { JSONObject(text) }.getOrNull()
        if (status == 200 && answer != null) {
            if (answer.optString("pending") == "email") return EmailChange.Pending
            val email = answer.optJSONObject("user")?.optString("email").orEmpty()
            return if (email.isNotEmpty()) EmailChange.Changed(email) else EmailChange.Failed("")
        }
        return EmailChange.Failed(answer?.optJSONObject("error")?.optString("field").orEmpty())
    }

    /** What asking for the deletion code, or deleting, came to. */
    enum class Deletion { Sent, Deleted, WrongCode, NoEmail, TooMany, Busy, Failed }

    fun deletionAnswer(status: Int, text: String): Deletion {
        if (status == 200) {
            val answer = runCatching { JSONObject(text) }.getOrNull() ?: return Deletion.Failed
            return when {
                answer.optBoolean("deleted") -> Deletion.Deleted
                answer.optBoolean("sent") -> Deletion.Sent
                else -> Deletion.Failed
            }
        }
        return when (errorCode(text)) {
            "wrong_code" -> Deletion.WrongCode
            "no_email" -> Deletion.NoEmail
            "rate_limited" -> Deletion.TooMany
            "mail_busy" -> Deletion.Busy
            else -> if (status == 403) Deletion.WrongCode else Deletion.Failed
        }
    }

    /** A request of this phone to its cloud hub, with its token: (status, body), or null when not reached. */
    private fun call(context: Context, method: String, path: String, payload: JSONObject): Pair<Int, String>? {
        if (!Hub.isCloud(context)) return null
        val origin = Hub.addresses(context).firstOrNull() ?: return null
        val client = Hub.http(context, OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)) ?: return null
        return runCatching {
            client.newCall(Request.Builder().url(origin + path).method(method, payload.toString().toRequestBody(json))
                .header("Authorization", "Bearer ${Hub.deviceToken(context)}").build())
                .execute().use { it.code to it.body?.string().orEmpty() }
        }.getOrNull()
    }

    // Only an opaque handle is accepted. The trusted endpoint comes from the signed-in phone.
    fun pcId(link: String): String? =
        Regex("ondaero://pc/v1/([a-zA-Z0-9_-]{32})").matchEntire(link)?.groupValues?.get(1)

    data class PcRequest(val id: String, val name: String, val check: String)
    enum class PcResult { Ready, Approved, Denied, Expired, Limit, Offline, Unauthorized }

    fun pcLogin(context: Context, id: String, decision: Boolean? = null, check: String? = null): Pair<PcResult, PcRequest?> {
        val action = when (decision) { null -> "preview"; true -> "approve"; false -> "deny" }
        val body = JSONObject().put("action", action).put("id", id)
        if (decision != null) body.put("check", check)
        val (status, text) = call(context, "POST", "/v1/qr-signin", body) ?: return PcResult.Offline to null
        return when (status) {
            200 -> {
                val response = runCatching { JSONObject(text) }.getOrNull() ?: return PcResult.Offline to null
                val digits = response.optString("check")
                when {
                    decision == null && digits.matches(Regex("[0-9]{6}")) ->
                        PcResult.Ready to PcRequest(id, response.optString("name", "Windows"), digits)
                    decision == true && response.optString("status") == "ready" -> PcResult.Approved to null
                    decision == false && response.optString("status") == "denied" -> PcResult.Denied to null
                    else -> PcResult.Offline to null
                }
            }
            401, 403 -> PcResult.Unauthorized to null
            404 -> PcResult.Expired to null
            409 -> PcResult.Limit to null
            else -> PcResult.Offline to null
        }
    }

    /** Asks to change the account's e-mail to [email]: a code goes there. */
    fun changeEmail(context: Context, email: String): EmailChange {
        val mail = Onboarding.email(email) ?: return EmailChange.Failed("email")
        val (status, text) = call(context, "PATCH", "/api/v1/me", JSONObject().put("email", mail)) ?: return EmailChange.Failed("")
        return emailChangeAnswer(status, text).also { if (it is EmailChange.Changed) keepEmail(context, it.email) }
    }

    /** Confirms the new e-mail with the code mailed to it (sent as typed). */
    fun confirmEmail(context: Context, code: String): EmailChange {
        val (status, text) = call(context, "PATCH", "/api/v1/me", JSONObject().put("email_code", code.trim()))
            ?: return EmailChange.Failed("")
        return emailChangeAnswer(status, text).also { if (it is EmailChange.Changed) keepEmail(context, it.email) }
    }

    private fun keepEmail(context: Context, email: String) {
        Hub.prefs(context).edit().putString("account_email", email).apply()
    }

    /** Step one of deleting the account: a code to its address. */
    fun deletionCode(context: Context): Deletion =
        call(context, "POST", "/v1/account/delete-code", JSONObject())?.let { (status, text) -> deletionAnswer(status, text) }
            ?: Deletion.Failed

    /** Step two: the account goes, with every device of it. The proof is bound as a sign-in's ([Cloud.binding]). */
    fun delete(context: Context, code: String): Deletion {
        val digits = code(code) ?: return Deletion.WrongCode
        val origin = Hub.addresses(context).firstOrNull() ?: return Deletion.Failed
        val info = info(context, origin) ?: return Deletion.Failed
        val binding = Cloud.binding(origin, info.url, BuildConfig.DEBUG) ?: return Deletion.Failed
        val (status, text) = call(context, "POST", "/v1/account/delete",
            JSONObject().put("proof", Joining.proof(digits, binding))) ?: return Deletion.Failed
        return deletionAnswer(status, text)
    }

    /** Deleted: the hub is forgotten here, and with it the account's tasks (this phone's own stay). */
    fun forgetDeleted(context: Context) {
        Sync.stop()
        LinkService.stop(context)
        Sync.leave(context)
        Sync.clearPrevious(context)
    }

    // A cloud account's "Add a device" link (`ondaero://join?v=3&u=<origin>&c=<code>&n=<name>`).

    /** A QR identifies the hub, never the owner. Only an approved join can establish the latter. */
    internal data class QrJoin(val origin: String, val previous: Pair<String, String>?, val personId: String?) {
        val fresh get() = previous == null

        fun canRequest(): Boolean = if (previous == null) personId == null else
            previous.first == origin && (!personId.isNullOrBlank() || Onboarding.email(previous.second) != null)

        fun accepts(approvedId: String, email: String?): Boolean {
            if (!canRequest() || approvedId.isBlank()) return false
            if (previous == null) return true
            if (!personId.isNullOrBlank()) return personId == approvedId
            // Older versions remembered only the mailbox. Never compare two unknown mailboxes.
            return Onboarding.email(previous.second) == email?.let(Onboarding::email)
        }
    }

    private fun qrJoin(context: Context, origin: String): QrJoin? {
        if (Hub.configured(context) || Hub.previousFingerprint(context) != null || Hub.unknownPrevious(context)) return null
        return QrJoin(origin, Hub.previousCloud(context), Hub.cloudPersonId(context)).takeIf { it.canRequest() }
    }

    private fun profileEmail(text: String, personId: String): String? {
        val user = body(text)?.optJSONObject("user") ?: return null
        if (personId.isBlank() || user.opt("id") != personId) return null
        return (user.opt("email") as? String)?.let(Onboarding::email)
    }

    // Use the newly issued credential only with the verified origin. Do not start sync to identify the account.
    private fun profileEmail(client: OkHttpClient, origin: String, answer: Answer.In): String? = runCatching {
        val request = Request.Builder().url("$origin/api/v1/me")
            .header("Authorization", "Bearer ${answer.token}").build()
        client.newCall(request).execute().use {
            if (it.isSuccessful) profileEmail(it.body?.string().orEmpty(), answer.personId) else null
        }
    }.getOrNull()

    /** Re-check the signed-out state after waiting for the owner and before touching any local data. */
    internal fun finishQrJoin(
        client: OkHttpClient, attempt: QrJoin, answer: Answer.In, current: () -> QrJoin?,
        save: (email: String, fresh: Boolean) -> Unit,
    ): Joining.Step {
        // Only a phone signed out before we started remembering person IDs needs a profile lookup.
        val legacy = !attempt.fresh && attempt.personId.isNullOrBlank()
        val email = if (legacy) profileEmail(client, attempt.origin, answer) else attempt.previous?.second
        if (attempt != current() || !attempt.accepts(answer.personId, email)) {
            // Approval can reuse an existing device. Deleting it would also revoke its API keys.
            return Joining.Step.Failed(Joining.Problem.UnverifiedAccount)
        }
        save(email.orEmpty(), attempt.fresh)
        return Joining.Step.Done
    }

    /** Joins the account of [ticket] (a cloud link): the code's proof, then a yes on the inviting device. Blocking. */
    fun join(context: Context, ticket: Joining.Ticket, step: (Joining.Step) -> Unit) {
        val origin = ticket.cloud ?: return
        val fail = { problem: Joining.Problem -> step(Joining.Step.Failed(problem)) }
        if (Hub.configured(context)) return
        val attempt = qrJoin(context, origin) ?: return fail(Joining.Problem.OtherHub)
        step(Joining.Step.Connecting)
        val client = client(context, origin) ?: return fail(Joining.Problem.NotReached)
        val info = info(context, origin)?.takeIf { it.cloud } ?: return fail(Joining.Problem.NotReached)
        val binding = Cloud.binding(origin, info.url, BuildConfig.DEBUG) ?: return fail(Joining.Problem.NotSameHub)
        val payload = JSONObject()
            .put("proof", Joining.proof(ticket.code, binding))
            .put("name", Hub.deviceName(context))
            .put("kind", "phone")
            .put("platform", Hub.platform())
            .put("app_version", Hub.appVersion(context))
            .putOpt("install", Hub.install(context))
        val asked = runCatching {
            client.newCall(Request.Builder().url("$origin/v1/join").post(payload.toString().toRequestBody(json)).build())
                .execute().use { it.code to it.body?.string().orEmpty() }
        }.getOrNull() ?: return fail(Joining.Problem.NotReached)
        val joinId = when (asked.first) {
            200 -> runCatching { JSONObject(asked.second) }.getOrNull()?.let { answer ->
                step(Joining.Step.Confirm(answer.optString("check")))
                answer.optString("join").ifEmpty { null }
            } ?: return fail(Joining.Problem.NotReached)
            403 -> return fail(Joining.Problem.WrongCode)
            429 -> return fail(Joining.Problem.TooManyTries)
            else -> return fail(Joining.Problem.NotReached)
        }
        val until = System.currentTimeMillis() + 6 * 60_000L
        while (System.currentTimeMillis() < until) {
            val started = System.currentTimeMillis()
            when (val answer = waitFor(context, origin, joinId)) {
                is Answer.In -> {
                    step(finishQrJoin(client, attempt, answer, { qrJoin(context, origin) }) { email, fresh ->
                        Sync.holdLocal(context, fresh)
                        Hub.keepCloud(context, origin, answer.hubName.ifBlank { ticket.name }, answer.token, answer.role,
                            email, answer.personId)
                    })
                    return
                }
                Answer.Denied -> return fail(Joining.Problem.Denied)
                Answer.Expired -> return fail(Joining.Problem.Expired)
                else -> if (System.currentTimeMillis() - started < 2000) Thread.sleep(2000)
            }
        }
        fail(Joining.Problem.Expired)
    }
}
