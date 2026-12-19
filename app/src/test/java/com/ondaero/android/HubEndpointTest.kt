// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.*
import org.junit.Test

class HubEndpointTest {
    @Test fun supportsBareAddressAndExplicitHttpsOrigins() {
        assertEquals("https://hub.test:47801", HubEndpoint.parse(" hub.test ")!!.origin)
        assertEquals("https://hub.test:47801", HubEndpoint.parse("HTTPS://hub.test/")!!.origin)
        assertEquals("https://hub.test:443", HubEndpoint.parse("https://hub.test:443")!!.origin)
        assertEquals("https://[fd00::1]:49181", HubEndpoint.parse("[fd00::1]:49181")!!.origin)
        assertEquals("https://192.0.2.10:6000", HubEndpoint.parse("https://192.0.2.10:6000")!!.origin)
    }
    @Test fun rejectsCleartextCredentialsPathsAndInvalidPorts() {
        listOf("http://hub.test", "ftp://hub.test", "https://u:p@hub.test", "https://hub.test/path",
            "https://hub.test?x=y", "https://hub.test#x", "hub.test:0", "hub.test:65536", "hub.test:").forEach {
            assertNull(it, HubEndpoint.parse(it))
        }
    }
    @Test fun qrOnlyPrefillsRecognizableServerAddresses() {
        listOf("https://nas", "hub.example.org", "192.0.2.10:47801", "[fd00::1]:443").forEach {
            assertEquals(HubEndpoint.parse(it), HubEndpoint.fromQr(it))
            assertNotNull(HubEndpoint.fromQr(it))
        }
        listOf("unknown", "ABCD-EFGH-IJKL", "https://hub.test/path", "http://hub.test", "https://user@hub.test",
            "ondaero://join?c=ABCD", "wifi:S:example").forEach { assertNull(it, HubEndpoint.fromQr(it)) }
    }

    @Test fun pinsMustBeFullSha256() {
        assertEquals("ab".repeat(32), HubEndpoint.pin(List(32) { "AB" }.joinToString(":")))
        assertNull(HubEndpoint.pin("aa:01"))
    }
}
