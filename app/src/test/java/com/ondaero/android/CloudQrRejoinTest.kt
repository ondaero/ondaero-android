// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudQrRejoinTest {
    private val origin = "https://hub.example.org"
    private val previous = origin to "owner@example.org"
    private val legacy = Account.QrJoin(origin, previous, null)
    private val returning = legacy.copy(personId = "owner")
    private val approval = Account.waitAnswer(200, """{"status":"approved","token":"test",
        "device_id":"this-phone","person_id":"owner"}""") as Account.Answer.In
    private val calls = mutableListOf<String>()
    private val saved = mutableListOf<Pair<String, Boolean>>()

    // Intercept every request locally. The profile must be read with the approved device's credential.
    private fun finish(attempt: Account.QrJoin, profile: String? = null, answer: Account.Answer.In = approval,
        current: Account.QrJoin? = attempt): Joining.Step {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("Bearer test", request.header("Authorization"))
            assertEquals(origin, request.url.toString().removeSuffix(request.url.encodedPath))
            calls += "${request.method} ${request.url.encodedPath}"
            val unavailable = request.method == "GET" && profile == null
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (unavailable) 503 else 200).message("test").body(profile.orEmpty().toResponseBody()).build()
        }.build()
        return Account.finishQrJoin(client, attempt, answer, { current }) { email, fresh -> saved += email to fresh }
    }

    @Test fun aCloudQrAfterLogoutCanReachApprovalAndKeepsPendingChanges() {
        val qr = Joining.parse("ondaero://join?v=3&u=https%3A%2F%2Fhub.example.org&c=ABCD1234WXYZ")!!
        val attempt = Account.QrJoin(qr.cloud!!, previous, approval.personId)
        assertTrue(attempt.canRequest())
        assertEquals(Joining.Step.Done, finish(attempt))
        assertEquals(listOf(previous.second to false), saved)
        assertTrue(calls.isEmpty())
    }

    @Test fun freshQrStillHoldsLocalTasks() {
        assertEquals(Joining.Step.Done, finish(Account.QrJoin(origin, null, null)))
        assertEquals(listOf("" to true), saved)
        assertTrue(calls.isEmpty())
    }

    @Test fun accountIdWorksWithoutAMailboxAndRejectsAnotherOwnerWithTheSameMail() {
        assertTrue(returning.copy(previous = origin to "").accepts("owner", null))
        assertEquals(Joining.Step.Failed(Joining.Problem.UnverifiedAccount), finish(returning, answer = approval.copy(personId = "other")))
        assertTrue(saved.isEmpty())
        assertTrue(calls.isEmpty())
    }

    @Test fun anotherOriginAndUnknownPreviousIdentityCannotRequestApproval() {
        assertFalse(returning.copy(origin = "https://different.example.org").canRequest())
        assertFalse(legacy.copy(previous = origin to "").canRequest())
        assertFalse(legacy.copy(previous = origin to "unknown").canRequest())
        assertFalse(returning.copy(previous = null).canRequest())
        assertFalse(returning.accepts("", previous.second))
    }

    @Test fun phoneSignedOutOnAnOlderBuildVerifiesTheMailboxWithTheHub() {
        val profile = """{"user":{"id":"owner","email":"Owner@example.org"}}"""
        assertEquals(Joining.Step.Done, finish(legacy, profile))
        assertEquals(listOf("GET /api/v1/me"), calls)
        assertEquals(listOf(previous.second to false), saved)
    }

    @Test fun legacyJoinDoesNotTrustAnUnverifiedProfileOrAnotherMailbox() {
        for (profile in listOf(null, "bad json", """{"user":{"id":"owner","email":null}}""",
            """{"user":{"id":"other","email":"owner@example.org"}}""",
            """{"user":{"id":"owner","email":"other@example.org"}}""")) {
            calls.clear()
            assertTrue(finish(legacy, profile) is Joining.Step.Failed)
            assertTrue(saved.isEmpty())
            assertEquals(listOf("GET /api/v1/me"), calls)
        }
    }

    @Test fun aLateApprovalCannotReplaceTheCurrentAccount() {
        assertEquals(Joining.Step.Failed(Joining.Problem.UnverifiedAccount), finish(returning, current = null))
        assertTrue(calls.isEmpty())
        assertTrue(saved.isEmpty())
    }
}
