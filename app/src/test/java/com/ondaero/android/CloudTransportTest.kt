// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudTransportTest {
    private val fp = "ab".repeat(32)

    @Test fun aCloudAddressIsHttpsOnPort443ByDefault() {
        assertEquals("https://hub.ondaero.com", Cloud.origin("hub.ondaero.com", debug = false, allowLan = false))
        assertEquals("https://hub.ondaero.com", Cloud.origin("https://hub.ondaero.com/", debug = false, allowLan = false))
        assertEquals("https://hub.ondaero.com", Cloud.origin("HTTPS://Hub.Ondaero.com:443", debug = false, allowLan = false))
        assertEquals("https://hub.example.com:8443", Cloud.origin("hub.example.com:8443", debug = false, allowLan = false))
        assertEquals("https://[2001:db8::1]", Cloud.origin("https://[2001:db8::1]", debug = false, allowLan = false))
    }

    @Test fun aCloudAddressHasNoPathQueryOrUser() {
        assertNull(Cloud.origin("https://hub.example.com/app", debug = true, allowLan = true))
        assertNull(Cloud.origin("https://hub.example.com?x=1", debug = true, allowLan = true))
        assertNull(Cloud.origin("https://me@hub.example.com", debug = true, allowLan = true))
        assertNull(Cloud.origin("ftp://hub.example.com", debug = true, allowLan = true))
        assertNull(Cloud.origin("", debug = true, allowLan = true))
        assertNull(Cloud.origin("hub example", debug = true, allowLan = true))
    }

    @Test fun plainHttpNeverInARelease() {
        for (host in listOf("localhost", "127.0.0.1", "10.0.2.2", "10.0.0.5", "hub.example.com")) {
            assertNull(host, Cloud.origin("http://$host:8080", debug = false, allowLan = true))
            assertFalse(Cloud.plainAllowed(host, debug = false, allowLan = true))
        }
    }

    @Test fun plainHttpInADebugBuildToThisMachineAndTheEmulatorsHost() {
        assertEquals("http://127.0.0.1:8080", Cloud.origin("http://127.0.0.1:8080", debug = true, allowLan = false))
        assertEquals("http://localhost:8080", Cloud.origin("http://localhost:8080", debug = true, allowLan = false))
        assertEquals("http://10.0.2.2:8080", Cloud.origin("http://10.0.2.2:8080/", debug = true, allowLan = false))
        assertEquals("http://[::1]:8080", Cloud.origin("http://[::1]:8080", debug = true, allowLan = false))
        assertEquals("http://10.0.2.2", Cloud.origin("http://10.0.2.2:80", debug = true, allowLan = false))
    }

    @Test fun plainHttpToTheLanOnlyWithTheDebugSetting() {
        assertNull(Cloud.origin("http://10.0.0.5:8080", debug = true, allowLan = false))
        assertEquals("http://10.0.0.5:8080", Cloud.origin("http://10.0.0.5:8080", debug = true, allowLan = true))
        assertEquals("http://192.168.1.20:8080", Cloud.origin("http://192.168.1.20:8080", debug = true, allowLan = true))
        assertEquals("http://172.20.0.4:8080", Cloud.origin("http://172.20.0.4:8080", debug = true, allowLan = true))
        assertEquals("http://[fd00::5]:8080", Cloud.origin("http://[fd00::5]:8080", debug = true, allowLan = true))
        // Public addresses and names are never plain, even with the switch on.
        assertNull(Cloud.origin("http://198.51.100.7:8080", debug = true, allowLan = true))
        assertNull(Cloud.origin("http://hub.example.com:8080", debug = true, allowLan = true))
        assertNull(Cloud.origin("http://10.example.com", debug = true, allowLan = true))
    }

    @Test fun eachSavedHubHasItsTransport() {
        assertEquals(Cloud.Transport.Pinned(fp), Cloud.transport(HubRecord.SelfHost(listOf("hub.test"), 47801, fp), false, false))
        // Moving from the first version: no pin yet, no client.
        assertNull(Cloud.transport(HubRecord.SelfHost(listOf("hub.test"), 47801, ""), false, false))
        assertEquals(Cloud.Transport.System, Cloud.transport(HubRecord.Cloud("https://hub.ondaero.com"), false, false))
        assertEquals(Cloud.Transport.Plain, Cloud.transport(HubRecord.Cloud("http://10.0.2.2:8080"), true, false))
        // Plain http saved by a debug build: not reached by a release, nor on the LAN once the switch is off.
        assertNull(Cloud.transport(HubRecord.Cloud("http://10.0.2.2:8080"), false, false))
        assertNull(Cloud.transport(HubRecord.Cloud("http://10.0.0.5:8080"), true, false))
        assertEquals(Cloud.Transport.Plain, Cloud.transport(HubRecord.Cloud("http://10.0.0.5:8080"), true, true))
    }

    @Test fun theCodeIsBoundToTheHubsOwnUrlOnlyWhereItWasReached() {
        assertEquals("https://hub.ondaero.com", Cloud.binding("https://hub.ondaero.com", "https://hub.ondaero.com", false))
        // A release build: a hub naming another address than the one reached gets no proof (a phishing hub relaying).
        assertNull(Cloud.binding("https://evil.example", "https://hub.ondaero.com", false))
        assertNull(Cloud.binding("https://hub.ondaero.com", null, false))
        assertNull(Cloud.binding("https://hub.ondaero.com", "", false))
        // A debug build reaching a test hub over plain http (or a tunnel) takes the hub's own https address.
        assertEquals("https://hub.test", Cloud.binding("http://10.0.2.2:8080", "https://hub.test", true))
        assertNull(Cloud.binding("http://10.0.2.2:8080", "https://hub.test", false))
        assertNull(Cloud.binding("http://10.0.2.2:8080", null, true))
    }

    @Test fun theCloudIsReadyByTheFlagOrADebugUrl() {
        assertFalse(Cloud.ready(flag = false, debug = false, override = null))
        assertFalse(Cloud.ready(flag = false, debug = false, override = "http://10.0.2.2:8080"))
        assertFalse(Cloud.ready(flag = false, debug = true, override = " "))
        assertTrue(Cloud.ready(flag = false, debug = true, override = "http://10.0.2.2:8080"))
        assertTrue(Cloud.ready(flag = true, debug = false, override = null))
        assertFalse("shipped closed", BuildConfig.CLOUD_READY)
        assertEquals("https://hub.ondaero.com", Onboarding.CLOUD_ORIGIN)
    }
}
