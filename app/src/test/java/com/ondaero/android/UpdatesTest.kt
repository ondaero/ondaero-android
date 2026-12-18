// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test fun newBuildsAreAlwaysLookedFor() {
        assertTrue(Updates.fromHub(cloud = false))
        assertTrue(Updates.fromHub(cloud = true))
    }

    private fun asset(name: String, state: String = "uploaded") = JSONObject()
        .put("name", name).put("state", state)
        .put("browser_download_url", "https://github.com/ondaero/ondaero-android/releases/download/v0.8.3/$name")

    private fun release(tag: String, vararg assets: JSONObject) =
        JSONObject().put("tag_name", tag).put("assets", JSONArray(assets.toList()))

    @Test fun aReleaseIsTakenOnlyWithItsApkAndChecksum() {
        val apk = "ondaero-0.8.3-android.apk"
        val found = Updates.release(release("v0.8.3", asset(apk), asset("$apk.sha256")))!!
        assertEquals("0.8.3", found.version.name)
        assertTrue(found.apk.endsWith("/$apk"))
        assertTrue(found.sha256.endsWith("/$apk.sha256"))
        assertNull(Updates.release(release("v0.8.3", asset(apk))))
        assertNull(Updates.release(release("v0.8.3", asset(apk), asset("$apk.sha256", state = "new"))))
        assertNull(Updates.release(release("v0.8.3", asset(apk), asset("$apk.sha256")).put("prerelease", true)))
        assertNull(Updates.release(release("nightly", asset(apk), asset("$apk.sha256"))))
    }

    @Test fun versionsCompareAsNumbers() {
        assertTrue(Updates.newer("0.8.10", "0.8.9"))
        assertTrue(Updates.newer("0.9.0", "0.8.2"))
        assertFalse(Updates.newer("0.8.2", "0.8.2"))
        assertFalse(Updates.newer("0.8.1", "0.8.2"))
        assertTrue(Updates.newer("0.8.2", "0.8.1-debug"))
    }

    @Test fun theChecksumFileNamesTheApk() {
        val hash = "a".repeat(64)
        assertEquals(hash, Updates.checksum("$hash  ondaero-0.8.3-android.apk\n", "ondaero-0.8.3-android.apk"))
        assertEquals(hash, Updates.checksum("\uFEFF${hash.uppercase()} *ondaero-0.8.3-android.apk", "ondaero-0.8.3-android.apk"))
        assertEquals(hash, Updates.checksum(hash, "x.apk"))
        assertNull(Updates.checksum("$hash  other.apk", "ondaero-0.8.3-android.apk"))
        assertNull(Updates.checksum("nope", "x.apk"))
    }
}
