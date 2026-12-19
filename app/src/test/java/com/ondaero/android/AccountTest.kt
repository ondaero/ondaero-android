// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import com.ondaero.android.Onboarding.Stage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountTest {
    @Test fun pcQrAcceptsOnlyAnOpaqueScanId() {
        val id = "x_-0".repeat(8)
        val link = "ondaero://pc/v1/" + id
        check(Account.pcId(link) == id)
        for (bad in listOf(link + "?server=evil", link + "#", link.dropLast(1), link + "a",
            "https://example.org/" + id, "ondaero://join?v=3", "ondaero://pc/v1/" + "/".repeat(32))) {
            check(Account.pcId(bad) == null)
        }
    }

    private val origin = "https://hub.ondaero.com"

    // Onboarding navigation

    @Test fun theAccountCardSignsInOnlyOnceTheCloudIsReady() {
        assertEquals(Stage.Cloud, Onboarding.cloudCard(ready = false))
        assertEquals(Stage.AccountEmail(), Onboarding.cloudCard(ready = true))
        assertEquals(Stage.AccountEmail(), Onboarding.cloudCard())
    }

    @Test fun backFromTheAccountSteps() {
        assertEquals(Stage.Welcome, Onboarding.back(Stage.AccountEmail()))
        // From the code to the e-mail, kept as typed (and still a recovery if it was one).
        assertEquals(Stage.AccountEmail(typed = "me@example.com"), Onboarding.back(Stage.AccountEmail(sentTo = "me@example.com")))
        assertEquals(Stage.AccountEmail(typed = "me@example.com", recover = true),
            Onboarding.back(Stage.AccountEmail(sentTo = "me@example.com", recover = true)))
        val wait = Stage.AccountWait("me@example.com", "123456", "j", 0)
        assertEquals(Stage.AccountEmail(typed = "me@example.com"), Onboarding.back(wait))
        assertEquals(Onboarding.BackAction.Go(Stage.Welcome), Onboarding.onBack(Stage.AccountEmail(), false, busy = false, firstRun = true))
        assertTrue(Onboarding.showsBack(wait, busy = false))
    }

    @Test fun theCodeIsSixDigits() {
        assertEquals("123456", Account.code("123 456"))
        assertEquals("123456", Account.code("123-456"))
        assertNull(Account.code("12345"))
        assertNull(Account.code("1234567"))
        assertNull(Account.code("ABCD-EFGH"))
        assertTrue(Onboarding.accountCodeReady(" 123456 "))
        assertFalse(Onboarding.accountCodeReady("12 34"))
    }

    // What the hub answers

    @Test fun cloudInfoIsRead() {
        val info = Account.info(JSONObject("""{"ondaero":1,"protocol":3,"version":"0.11.0","name":"Ondaero","cloud":true,
            "signup":false,"url":"https://hub.ondaero.com","port":47801,"fingerprint":"","setup":false,"email_signin":true}"""))!!
        assertEquals(Account.Info("Ondaero", cloud = true, signup = false, url = "https://hub.ondaero.com"), info)
        assertFalse(Account.info(JSONObject("""{"ondaero":1,"name":"Home","fingerprint":"ab"}"""))!!.cloud)
        assertNull(Account.info(JSONObject("{}")))
    }

    @Test fun aFirstDeviceIsInAtOnce() {
        val answer = Account.signInAnswer(200, """{"status":"approved","token":"odd_1","device_id":"d1","person_id":"p1",
            "created":true,"device":{"id":"d1","role":"owner"},"server":{"name":"Ondaero","url":"https://hub.ondaero.com"}}""")
        assertEquals(Account.Answer.In("odd_1", "d1", "p1", created = true, role = "owner", hubName = "Ondaero"), answer)
    }

    @Test fun aNewDeviceOfAnAccountWaits() {
        val answer = Account.signInAnswer(200, """{"status":"pending","join":"j1","check":"042137","expires_in":300,
            "person_id":"p1","created":false,"recover_after_ms":1766102400000}""")
        assertEquals(Account.Answer.Waiting("j1", "042137", 300, 1766102400000), answer)
    }

    private fun error(code: String) = """{"error":{"code":"$code","message":"text for people"}}"""

    @Test fun signInRefusalsAreToldByTheirCode() {
        assertEquals(Account.Answer.Failed(Account.Problem.WrongCode), Account.signInAnswer(403, error("wrong_code")))
        assertEquals(Account.Answer.Failed(Account.Problem.SignupClosed), Account.signInAnswer(403, error("signup_closed")))
        assertEquals(Account.Answer.Failed(Account.Problem.Disabled), Account.signInAnswer(403, error("account_disabled")))
        assertEquals(Account.Answer.Failed(Account.Problem.TooManyTries), Account.signInAnswer(429, error("rate_limited")))
        assertEquals(Account.Answer.Failed(Account.Problem.TooManyDevices), Account.signInAnswer(409, error("device_limit")))
        // Plain text (404, 400, a proxy's page): by the status.
        assertEquals(Account.Answer.Failed(Account.Problem.WrongCode), Account.signInAnswer(403, "Forbidden"))
        assertEquals(Account.Answer.Failed(Account.Problem.NotCloud), Account.signInAnswer(404, "404: Not Found"))
        assertEquals(Account.Answer.Failed(Account.Problem.NotReached), Account.signInAnswer(502, "Bad Gateway"))
        assertEquals(Account.Answer.Failed(Account.Problem.NotReached), Account.signInAnswer(200, "not json"))
        assertEquals(Account.Answer.Failed(Account.Problem.NotReached), Account.signInAnswer(200, """{"status":"approved"}"""))
    }

    @Test fun theWaitEndsInOneOfThreeWays() {
        assertEquals(Account.Answer.Pending, Account.waitAnswer(200, """{"status":"pending"}"""))
        assertEquals(Account.Answer.Denied, Account.waitAnswer(200, """{"status":"denied"}"""))
        assertEquals(Account.Answer.Expired, Account.waitAnswer(404, "no such request"))
        assertEquals(Account.Answer.Expired, Account.waitAnswer(410, "expired"))
        val approved = Account.waitAnswer(200, """{"status":"approved","token":"odd_2","device_id":"d2","person_id":"p1",
            "created":false,"device":{"id":"d2","role":"owner"},"server":{"name":"Ondaero","url":"https://hub.ondaero.com"}}""")
        assertEquals(Account.Answer.In("odd_2", "d2", "p1", created = false, role = "owner", hubName = "Ondaero"), approved)
    }

    @Test fun askingForACode() {
        assertEquals(Account.Mailed.Sent, Account.mailedAnswer(202, """{"status":"accepted"}"""))
        assertEquals(Account.Mailed.SignupClosed, Account.mailedAnswer(403, error("signup_closed")))
        assertEquals(Account.Mailed.TooMany, Account.mailedAnswer(429, error("rate_limited")))
        assertEquals(Account.Mailed.Busy, Account.mailedAnswer(503, error("mail_busy")))
        assertEquals(Account.Mailed.NotReached, Account.mailedAnswer(500, "Internal Server Error"))
        assertEquals(Account.Mailed.NotReached, Account.mailedAnswer(400, "body"))
    }

    @Test fun aCloudHubSaysSoInItsWelcome() {
        assertTrue(TeamCapabilities.of(JSONObject("""{"team":true,"account":true,"person_invites":false,"mcp":false}""")).account)
        assertFalse(TeamCapabilities.of(JSONObject("""{"team":true,"person_invites":true}""")).account)
        assertTrue(TeamCapabilities.of(TeamCapabilities(account = true).json()).account)
    }

    @Test fun aCloudAccountsAddADeviceLinkIsRead() {
        // As the hub makes it: ondaero://join?v=3&u=<quote_plus(url)>&c=<code>&n=<quote(name)>.
        val ticket = Onboarding.parseLink("ondaero://join?v=3&u=https%3A%2F%2Fhub.ondaero.com&c=ABCDEFGHJKLM&n=Ondaero",
            debug = false)!!
        assertEquals("https://hub.ondaero.com", ticket.cloud)
        assertEquals("ABCDEFGHJKLM", ticket.code)
        assertEquals(listOf("hub.ondaero.com"), ticket.hosts)
        assertNull(ticket.fingerprint)
        assertEquals("Ondaero", ticket.name)
        // Typed back as a code on the same hub, it stays the cloud's.
        val target = Onboarding.Target(ticket.name, ticket.hosts, ticket.port, null, false, false, ticket.cloud)
        assertEquals("https://hub.ondaero.com", target.ticket("ABCDEFGHJKLM").cloud)
        assertTrue(Onboarding.typed("ondaero://join?v=3&u=https%3A%2F%2Fhub.ondaero.com&c=ABCDEFGHJKLM") is Onboarding.Typed.Link)
    }

    @Test fun aCloudLinkIsHttpsUnlessADebugBuildAllowsIt() {
        assertNull(Onboarding.parseLink("ondaero://join?v=3&u=http%3A%2F%2F10.0.2.2%3A8080&c=ABCDEFGHJKLM", debug = false))
        assertEquals("http://10.0.2.2:8080",
            Onboarding.parseLink("ondaero://join?v=3&u=http%3A%2F%2F10.0.2.2%3A8080&c=ABCDEFGHJKLM", debug = true)!!.cloud)
        assertNull(Onboarding.parseLink("ondaero://join?v=3&u=https%3A%2F%2Fhub.ondaero.com%2Fpath&c=ABCDEFGHJKLM", debug = false))
        assertNull(Onboarding.parseLink("ondaero://join?v=3&u=https%3A%2F%2Fhub.ondaero.com&c=AB", debug = false))
        assertNull(Onboarding.parseLink("ondaero://join?v=2&c=ABCDEFGHJKLM&a=hub.test")!!.cloud)
    }

    @Test fun changingTheEmailIsTwoSteps() {
        val me = """"user":{"id":"p1","name":"Ann","email":"ann@example.com"},"scopes":["tasks:read","tasks:write"],
            "spaces":[],"today":"2026-12-18""""
        assertEquals(Account.EmailChange.Pending, Account.emailChangeAnswer(200, """{$me,"pending":"email"}"""))
        assertEquals(Account.EmailChange.Changed("ann@example.com"), Account.emailChangeAnswer(200, "{$me}"))
        fun invalid(field: String) = """{"error":{"code":"invalid","message":"m","field":"$field"}}"""
        assertEquals(Account.EmailChange.Failed("email"), Account.emailChangeAnswer(422, invalid("email")))
        assertEquals(Account.EmailChange.Failed("email_code"), Account.emailChangeAnswer(422, invalid("email_code")))
        assertEquals(Account.EmailChange.Failed("mail_rate_limit"), Account.emailChangeAnswer(422, invalid("mail_rate_limit")))
        assertEquals(Account.EmailChange.Failed("mail_failed"), Account.emailChangeAnswer(422, invalid("mail_failed")))
        assertEquals(Account.EmailChange.Failed(""), Account.emailChangeAnswer(401, "unauthorized"))
        assertEquals(Account.EmailChange.Failed(""), Account.emailChangeAnswer(200, "{}"))
    }

    @Test fun deletingTheAccountIsACodeThenItsProof() {
        assertEquals(Account.Deletion.Sent, Account.deletionAnswer(200, """{"sent":true,"expires_in":600}"""))
        assertEquals(Account.Deletion.Deleted, Account.deletionAnswer(200, """{"deleted":true}"""))
        assertEquals(Account.Deletion.WrongCode, Account.deletionAnswer(403, error("wrong_code")))
        assertEquals(Account.Deletion.NoEmail, Account.deletionAnswer(409, error("no_email")))
        assertEquals(Account.Deletion.TooMany, Account.deletionAnswer(429, error("rate_limited")))
        assertEquals(Account.Deletion.Busy, Account.deletionAnswer(503, error("mail_busy")))
        assertEquals(Account.Deletion.Failed, Account.deletionAnswer(401, "unauthorized"))
        assertEquals(Account.Deletion.Failed, Account.deletionAnswer(200, "{}"))
    }

    @Test fun recoveryOpensADayAfterTheFirstWait() {
        assertFalse(Account.recoverable(1_000, 0))
        assertFalse(Account.recoverable(1_000, 2_000))
        assertTrue(Account.recoverable(2_000, 2_000))
    }

    @Test fun theProofIsTheHubsForSixDigits() {
        // hex(HMAC-SHA256(key = "042137", "ondaero-join:https://hub.ondaero.com")), as ondaero-hub joining::proof.
        assertEquals("e993906b5d8eedee16bfcbc110a11423364ae36aa49264c327c53e4141c7e785", Joining.proof("042 137", origin))
    }

    @Test fun signingInAgainKeepsTasksOnlyForTheSameAccount() {
        assertEquals(Account.Rejoin.Fresh, Account.rejoin(false, null, false, null, origin, "me@example.com"))
        assertEquals(Account.Rejoin.Paired, Account.rejoin(true, null, false, null, origin, "me@example.com"))
        assertEquals(Account.Rejoin.Same, Account.rejoin(false, null, false, origin to "me@example.com", origin, "ME@example.com"))
        assertEquals(Account.Rejoin.ClearFirst, Account.rejoin(false, null, false, origin to "me@example.com", origin, "you@example.com"))
        assertEquals(Account.Rejoin.ClearFirst,
            Account.rejoin(false, null, false, "https://hub.example.com" to "me@example.com", origin, "me@example.com"))
        assertEquals(Account.Rejoin.ClearFirst, Account.rejoin(false, "ab".repeat(32), false, null, origin, "me@example.com"))
        assertEquals(Account.Rejoin.ClearFirst, Account.rejoin(false, null, true, null, origin, "me@example.com"))
    }
}
