// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test fun onlyASelfHostedHubIsAskedForNewBuilds() {
        assertTrue(Updates.fromHub(cloud = false))
        assertFalse(Updates.fromHub(cloud = true))
    }
}
