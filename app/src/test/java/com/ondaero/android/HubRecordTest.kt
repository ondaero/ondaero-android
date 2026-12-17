// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HubRecordTest {
    private val fp = "cd".repeat(32)

    /** Saves [record] over [before] as the app's preferences would. */
    private fun saved(record: HubRecord, before: Map<String, Any> = emptyMap()): Map<String, Any> {
        val (put, remove) = HubRecord.write(record)
        return before - remove + put
    }

    @Test fun aSelfHostedHubRoundTrips() {
        val record = HubRecord.SelfHost(listOf("hub.test", "fd00::1"), 47900, fp)
        assertEquals(record, HubRecord.read(saved(record)))
    }

    @Test fun aCloudHubRoundTrips() {
        val record = HubRecord.Cloud("https://hub.ondaero.com")
        val values = saved(record)
        assertEquals(record, HubRecord.read(values))
        assertEquals("cloud", values[HubRecord.KIND])
    }

    @Test fun aConfigOfAnEarlierVersionIsASelfHostedHub() {
        // 0.7.0 and before: no kind, hosts, port and the pinned certificate.
        val old = mapOf("hub_hosts" to "hub.test\nhub.example", "hub_port" to 47801, "fingerprint" to fp,
            "device_token" to "t", "hub_name" to "Home")
        assertEquals(HubRecord.SelfHost(listOf("hub.test", "hub.example"), 47801, fp), HubRecord.read(old))
        // No port saved: the hub's own.
        assertEquals(HubRecord.SelfHost(listOf("hub.test"), Hub.PORT, fp), HubRecord.read(mapOf("hub_hosts" to "hub.test", "fingerprint" to fp)))
    }

    @Test fun theFirstVersionsAddressLinesStillWork() {
        val first = mapOf("hubs" to "# home\nhttp://hub.test:47800/\nhub.test\n[fd00::1]:80", "token" to "x".repeat(16))
        assertEquals(HubRecord.SelfHost(listOf("hub.test", "fd00::1"), Hub.PORT, ""), HubRecord.read(first))
    }

    @Test fun nothingSavedIsNoHub() {
        assertNull(HubRecord.read(emptyMap<String, Any>()))
        assertNull(HubRecord.read(mapOf("hub_kind" to "cloud")))
        assertNull(HubRecord.read(mapOf("hub_hosts" to " \n# none")))
    }

    @Test fun switchingKindsLeavesNothingOfTheOther() {
        val selfHost = saved(HubRecord.SelfHost(listOf("hub.test"), 47801, fp), mapOf("hubs" to "old", "device_token" to "t"))
        val cloud = saved(HubRecord.Cloud("https://hub.ondaero.com"), selfHost)
        assertTrue(listOf("hub_hosts", "hubs", "hub_port", "fingerprint").none { it in cloud })
        assertEquals("t", cloud["device_token"])
        val back = saved(HubRecord.SelfHost(listOf("hub.test"), 47801, fp), cloud)
        assertTrue(HubRecord.URL !in back)
        assertEquals(HubRecord.SelfHost(listOf("hub.test"), 47801, fp), HubRecord.read(back))
    }

    @Test fun anAccountSignedOutOfKeepsItsTasksFromSelfHostedHubs() {
        assertEquals(Joining.Rejoin.ClearFirst,
            Joining.rejoin(false, null, false, fp, previousCloud = "https://hub.ondaero.com" to "me@example.com"))
        assertEquals(Joining.Rejoin.Fresh, Joining.rejoin(false, null, false, fp))
    }
}
