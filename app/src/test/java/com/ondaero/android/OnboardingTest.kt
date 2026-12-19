// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import com.ondaero.android.Onboarding.Stage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {
    private val fp = "ab".repeat(32)
    private val hub = Onboarding.Target("Home", listOf("hub.test"), 47801, fp, setup = false, emailSignin = false)

    @Test fun backingOutOfCloudRecoveryReturnsToTheSameEmailWithoutRequestingAnotherCode() {
        val address = "owner@example.test"
        val sent = Stage.AccountEmail(sentTo = address, recover = true)
        val recovery = Stage.AccountEmail(typed = address, recover = true)
        assertEquals(recovery, Onboarding.back(sent))
        assertEquals(Stage.AccountEmail(typed = address), Onboarding.back(recovery))
        assertEquals(Stage.AccountEmail(typed = address), Onboarding.back(Stage.AccountWait(address, "012345", "test", 123)))
        assertFalse(Account.recoverable(122L, 123L))
        assertTrue(Account.recoverable(123L, 123L))
    }

    @Test fun welcomeOnlyOnTheFirstRunWithNoHubAndNoChoice() {
        assertTrue(Onboarding.showWelcome(configured = false, chose = false, keptFromHub = false))
        assertFalse(Onboarding.showWelcome(configured = true, chose = false, keptFromHub = false))
        assertFalse(Onboarding.showWelcome(configured = false, chose = true, keptFromHub = false))
        assertFalse(Onboarding.showWelcome(configured = false, chose = false, keptFromHub = true))
    }

    @Test fun joinLinksAreReadWithEveryField() {
        val ticket = Onboarding.parseLink("ondaero://join?v=2&c=ABCD-EFGH-JKLM&fp=${fp.uppercase()}&a=hub.test,fd00%3A%3A1&p=47900&n=Our%20Home")!!
        assertEquals("ABCDEFGHJKLM", ticket.code)
        assertEquals(fp, ticket.fingerprint)
        assertEquals(listOf("hub.test", "fd00::1"), ticket.hosts)
        assertEquals(47900, ticket.port)
        assertEquals("Our Home", ticket.name)
    }

    @Test fun joinLinksFallBackOnDefaultsAndIgnoreTheUnknown() {
        val ticket = Onboarding.parseLink("  ONDAERO://join?c=abcdefgh&a=hub.test&x=1&fp=short  ")!!
        assertEquals("ABCDEFGH", ticket.code)
        assertNull(ticket.fingerprint)
        assertEquals(Hub.PORT, ticket.port)
        assertEquals("Ondaero Hub", ticket.name)
        assertEquals("A+B", Onboarding.parseLink("ondaero://join?c=ABCDEFGH&a=h&n=A%2BB")!!.name)
    }

    @Test fun badLinksAreNotTickets() {
        assertNull(Onboarding.parseLink("https://join?c=ABCDEFGHJKLM&a=hub.test"))
        assertNull(Onboarding.parseLink("ondaero://joined?c=ABCDEFGHJKLM&a=hub.test"))
        assertNull(Onboarding.parseLink("ondaero://join?c=ABC&a=hub.test"))
        assertNull(Onboarding.parseLink("ondaero://join?c=ABCDEFGHJKLM"))
        assertEquals(Hub.PORT, Onboarding.parseLink("ondaero://join?c=ABCDEFGHJKLM&a=hub.test&p=99999")!!.port)
    }

    @Test fun aLinkTheAppMakesIsReadBack() {
        // Joining.link builds with android.net.Uri; its encoding is the standard one URLDecoder reads.
        val text = "ondaero://join?v=2&c=ABCDEFGHJKLM&fp=$fp&a=hub.test%2Chub.example&p=47801&n=K%C3%B6ln%20%26%20Co"
        val ticket = Onboarding.parseLink(text)!!
        assertEquals(listOf("hub.test", "hub.example"), ticket.hosts)
        assertEquals("Köln & Co", ticket.name)
    }

    @Test fun whatIsTypedWhereACodeGoes() {
        assertEquals(Onboarding.Typed.Code("ABCDEFGHJKLM"), Onboarding.typed("abcd-efgh-jklm"))
        assertTrue(Onboarding.typed("ondaero://join?c=ABCDEFGHJKLM&a=hub.test") is Onboarding.Typed.Link)
        assertNull(Onboarding.typed("ab"))
        assertNull(Onboarding.typed("https://example.test/ABCDEFGHJKLM"))
        assertTrue(Onboarding.deviceCodeReady("ABCD-EFGH-JKLM"))
        assertFalse(Onboarding.deviceCodeReady("ABCD-EFGH"))
        assertTrue(Onboarding.emailCodeReady("abcd-efgh"))
        assertFalse(Onboarding.emailCodeReady("ABCD-EFGH-JKLM"))
    }

    @Test fun theHubSaysWhereItLeads() {
        val fresh = hub.copy(setup = true)
        assertEquals(Stage.Setup(fresh), Onboarding.afterFind(fresh))
        assertEquals(Stage.SignIn(hub), Onboarding.afterFind(hub))
    }

    @Test fun eMailSignInOnlyWhenTheHubCanMail() {
        assertEquals(listOf(Onboarding.Choice.DeviceCode, Onboarding.Choice.Invited), Onboarding.choices(hub))
        assertEquals(listOf(Onboarding.Choice.DeviceCode, Onboarding.Choice.Email, Onboarding.Choice.Invited),
            Onboarding.choices(hub.copy(emailSignin = true)))
    }

    @Test fun backWalksTheFlowInReverse() {
        assertNull(Onboarding.back(Stage.Welcome))
        assertEquals(Stage.Welcome, Onboarding.back(Stage.Cloud))
        assertEquals(Stage.Welcome, Onboarding.back(Stage.SelfHost))
        assertEquals(Stage.SelfHost, Onboarding.back(Stage.NewHub))
        assertEquals(Stage.NewHub, Onboarding.back(Stage.AfterInstall))
        assertEquals(Stage.SelfHost, Onboarding.back(Stage.Setup(hub)))
        assertEquals(Stage.AfterInstall, Onboarding.back(Stage.Setup(hub), cameFromNewHub = true))
        assertEquals(Stage.SelfHost, Onboarding.back(Stage.SignIn(hub)))
        assertEquals(Stage.SignIn(hub), Onboarding.back(Stage.Code(hub, invited = true)))
        assertEquals(Stage.Email(hub), Onboarding.back(Stage.Email(hub, sentTo = "a@b.test")))
        assertEquals(Stage.SignIn(hub), Onboarding.back(Stage.Email(hub)))
        assertNull(Onboarding.back(Stage.Done("Home", 3)))
    }

    @Test fun systemBackGoesToThePreviousStep() {
        val back = Onboarding.BackAction.Go(Stage.AfterInstall)
        assertEquals(back, Onboarding.onBack(Stage.Setup(hub.copy(setup = true)), cameFromNewHub = true, busy = false, firstRun = true))
        assertEquals(Onboarding.BackAction.Go(Stage.SelfHost), Onboarding.onBack(Stage.NewHub, false, busy = false, firstRun = true))
        assertEquals(Onboarding.BackAction.Go(Stage.SignIn(hub)), Onboarding.onBack(Stage.Code(hub), false, busy = false, firstRun = false))
    }

    @Test fun theNewScreensGoBackToWelcomeEvenOnTheFirstRun() {
        for (firstRun in listOf(true, false)) {
            assertEquals(Onboarding.BackAction.Go(Stage.Welcome), Onboarding.onBack(Stage.Cloud, false, busy = false, firstRun = firstRun))
            assertEquals(Onboarding.BackAction.Go(Stage.Welcome), Onboarding.onBack(Stage.SelfHost, false, busy = false, firstRun = firstRun))
        }
        assertTrue(Onboarding.showsBack(Stage.Cloud, busy = false))
        assertTrue(Onboarding.showsBack(Stage.SelfHost, busy = false))
    }

    @Test fun selfHostLeadsBackThroughItsOwnScreen() {
        // The address and scanner are on the first self-host screen.
        assertEquals(Onboarding.BackAction.Go(Stage.SelfHost), Onboarding.onBack(Stage.SignIn(hub), false, busy = false, firstRun = false))
        // Your own server → Install a new server → the guide → Find your hub, and Back the same way.
        assertEquals(Stage.NewHub, Onboarding.back(Stage.AfterInstall))
        assertEquals(Stage.SelfHost, Onboarding.back(Stage.NewHub))
        assertEquals(Stage.Welcome, Onboarding.back(Stage.SelfHost))
    }

    @Test fun theAccountCardSignsInToTheCloud() {
        assertTrue(Onboarding.CLOUD_READY)
        assertTrue(Onboarding.cloudCard() is Stage.AccountEmail)
        assertEquals(Stage.Cloud, Onboarding.cloudCard(ready = false))
        assertEquals("hub.ondaero.com", Onboarding.CLOUD_HUB)
        assertEquals(443, Onboarding.CLOUD_PORT)
    }

    @Test fun welcomeLeavesOnTheFirstRunAndClosesWhenReopened() {
        assertEquals(Onboarding.BackAction.Leave, Onboarding.onBack(Stage.Welcome, false, busy = false, firstRun = true))
        assertEquals(Onboarding.BackAction.Close, Onboarding.onBack(Stage.Welcome, false, busy = false, firstRun = false))
    }

    @Test fun backWaitsWhileJoiningAndOnDone() {
        assertEquals(Onboarding.BackAction.Stay, Onboarding.onBack(Stage.Code(hub), false, busy = true, firstRun = false))
        assertEquals(Onboarding.BackAction.Stay, Onboarding.onBack(Stage.Done("Home", 2), false, busy = false, firstRun = false))
    }

    @Test fun theBackArrowShowsOnTheStepsBetween() {
        assertFalse(Onboarding.showsBack(Stage.Welcome, busy = false))
        assertFalse(Onboarding.showsBack(Stage.Done("Home", 0), busy = false))
        assertFalse(Onboarding.showsBack(Stage.Email(hub), busy = true))
        assertTrue(Onboarding.showsBack(Stage.AfterInstall, busy = false))
        assertTrue(Onboarding.showsBack(Stage.NewHub, busy = false))
    }

    @Test fun setupAsksForTheCodeAndAName() {
        assertTrue(Onboarding.setupReady("abcd-efgh-jklm", " Anna ", "", "Home"))
        assertTrue(Onboarding.setupReady("ABCDEFGHJKLM", "Anna", "Anna@Example.test", ""))
        assertFalse(Onboarding.setupReady("ABCD-EFGH", "Anna", "", "Home"))
        assertFalse(Onboarding.setupReady("ABCDEFGHJKLM", "  ", "", "Home"))
        assertFalse(Onboarding.setupReady("ABCDEFGHJKLM", "x".repeat(41), "", "Home"))
        assertFalse(Onboarding.setupReady("ABCDEFGHJKLM", "Anna", "not-mail", "Home"))
    }

    @Test fun eMailsGetTheHubsBasicCheck() {
        assertEquals("anna@example.test", Onboarding.email(" Anna@Example.TEST "))
        listOf("", "anna", "@example.test", "anna@", "anna@example", "a b@example.test", "a@b@c.test", "anna@.test")
            .forEach { assertNull(it, Onboarding.email(it)) }
        assertTrue(Onboarding.optionalEmailOk(""))
    }

    @Test fun theHubsInfoIsReadAndUnknownFieldsIgnored() {
        val info = Onboarding.info(JSONObject("""{"ondaero":1,"name":"Home","port":47801,"fingerprint":"${fp.uppercase()}",
            "setup":true,"email_signin":true,"future":"x"}"""), 1)!!
        assertEquals(Onboarding.Info("Home", 47801, fp, setup = true, emailSignin = true), info)
        // An older hub: no email_signin.
        assertFalse(Onboarding.info(JSONObject("""{"ondaero":1,"name":"Old"}"""), 47801)!!.emailSignin)
        assertNull(Onboarding.info(JSONObject("""{"name":"Not a hub"}"""), 47801))
    }

    @Test fun personInvitesAreRead() {
        val invite = Onboarding.personInvite(JSONObject("""{"code":"ABCD-EFGH-JKLM","link":"ondaero://join?c=x","expires_ms":5,"emailed":true}"""))
        assertEquals(Onboarding.PersonInvite("ABCD-EFGH-JKLM", "ondaero://join?c=x", 5, true), invite)
        assertNull(Onboarding.personInvite(JSONObject("{}")))
        assertNull(Onboarding.personInvite(null))
    }

    @Test fun anInviteLinkWithNoAddressesGetsThisDevicesOnes() {
        val filled = Onboarding.withHosts("ondaero://join?v=2&c=ABCDEFGHJKLM&fp=$fp&a=&p=47801&n=Home", listOf("hub.test", "fd00::1"))
        val ticket = Onboarding.parseLink(filled)!!
        assertEquals(listOf("hub.test", "fd00::1"), ticket.hosts)
        assertEquals("Home", ticket.name)
        assertEquals(listOf("hub.test"), Onboarding.parseLink(
            Onboarding.withHosts("ondaero://join?c=ABCDEFGHJKLM&n=Home", listOf("hub.test")))!!.hosts)
        val given = "ondaero://join?c=ABCDEFGHJKLM&a=other.test"
        assertEquals(given, Onboarding.withHosts(given, listOf("hub.test")))
        assertEquals("", Onboarding.withHosts("", listOf("hub.test")))
    }

    @Test fun theCheckReadsInTwoGroups() {
        assertEquals("123 456", Onboarding.check("123456"))
    }
}
