// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RejoinAndPlansTest {
    private val hubA = "a".repeat(64)
    private val hubB = "b".repeat(64)

    @Test fun nothingKeptJoinsAsTheCodeSays() {
        assertEquals(Joining.Rejoin.Fresh, Joining.rejoin(false, null, false, hubB))
        assertEquals(Joining.Rejoin.Fresh, Joining.rejoin(false, null, false, null))
        assertEquals(Joining.Rejoin.Paired, Joining.rejoin(true, hubA, false, hubA))
    }

    @Test fun theHubLeftBehindMayBeJoinedAgainPinnedToItsCertificate() {
        assertEquals(Joining.Rejoin.SameHub(hubA), Joining.rejoin(false, hubA, false, hubA))
        // A typed code carries no certificate: the previous one is pinned, so another hub cannot answer.
        assertEquals(Joining.Rejoin.SameHub(hubA), Joining.rejoin(false, hubA, false, null))
        val spelledOtherwise = hubA.uppercase().chunked(2).joinToString(":")
        assertEquals(Joining.Rejoin.SameHub(hubA), Joining.rejoin(false, hubA, false, spelledOtherwise))
    }

    @Test fun anotherHubOnlyAfterTheKeptTasksAreCleared() {
        assertEquals(Joining.Rejoin.ClearFirst, Joining.rejoin(false, hubA, false, hubB))
        // Left with an earlier version, certificate unknown: no hub can be told apart, so clear first.
        assertEquals(Joining.Rejoin.ClearFirst, Joining.rejoin(false, null, true, hubA))
        assertEquals(Joining.Rejoin.ClearFirst, Joining.rejoin(false, null, true, null))
    }

    @Test fun capabilitiesAbsentMeanTheOlderHub() {
        assertEquals(TeamCapabilities.NONE, TeamCapabilities.of(null))
        val said = TeamCapabilities.of(JSONObject("""{"team":true,"personal_plan":true,"invite_email":false,"assistant_chat":true}"""))
        assertEquals(TeamCapabilities(team = true, personalPlan = true, inviteEmail = false, assistantChat = true), said)
        assertEquals(said, TeamCapabilities.of(said.json()))
    }

    @Test fun planModeFollowsTheHub() {
        val private = TeamCapabilities(team = true, personalPlan = true)
        assertEquals(PlanMode.Local, Plans.mode(false, true, null))
        // Left a hub: its tasks in its spaces cannot be planned, the phone's own can.
        assertEquals(PlanMode.Unavailable, Plans.mode(false, false, private))
        assertEquals(PlanMode.Shared, Plans.mode(true, false, TeamCapabilities.NONE))
        assertEquals(PlanMode.Private, Plans.mode(true, false, private))
        // Paired, before the first welcome: queued as private, never written into the shared task.
        assertEquals(PlanMode.Private, Plans.mode(true, false, null))
    }

    @Test fun unconfirmedChoicesShowOverTheSnapshotAndSettleOnlyWhenUnchanged() {
        val snapshot = mapOf("one" to "2026-12-17", "two" to "2026-12-17")
        val pending = mapOf("two" to null, "three" to "2026-12-17")
        assertEquals(mapOf("one" to "2026-12-17", "three" to "2026-12-17"), Plans.view(snapshot, pending))
        assertEquals(mapOf("two" to null), Plans.settle(pending, "three", "2026-12-17"))
        // Changed again after it was sent: the newer choice stays queued.
        assertEquals(pending, Plans.settle(pending, "three", null))
        assertEquals(pending, Plans.settle(pending, "missing", null))
    }

    @Test fun queuedChoicesAreNeverPublishedToTheTeamByAnUpgradedPhone() {
        val private = TeamCapabilities(personalPlan = true)
        assertEquals(Plans.Queued.SendAfterList, Plans.queued(null, private))
        assertEquals(Plans.Queued.SendAfterList, Plans.queued(TeamCapabilities.NONE, private))
        assertEquals(Plans.Queued.ApplyShared, Plans.queued(null, TeamCapabilities.NONE))
        assertEquals(Plans.Queued.Drop, Plans.queued(private, TeamCapabilities.NONE))
    }

    @Test fun plansSurviveTheDiskRoundTrip() {
        val snapshot = mapOf("one" to "2026-12-17")
        assertEquals(snapshot, Plans.snapshotOf(JSONObject(Plans.snapshotJson(snapshot).toString())))
        val pending = mapOf("one" to "2026-12-18", "two" to null)
        assertEquals(pending, Plans.pendingOf(JSONObject(Plans.pendingJson(pending).toString())))
        assertEquals(emptyMap<String, String>(), Plans.snapshotOf(null))
    }

    @Test fun afterLeavingQuickCaptureFallsBackToThePhonesOwnList() {
        val kept = Sync.TaskList("personal", "Personal", 0, true, 1, "mine")
        // Spaces are gone with the person: the kept default list is not writable, the built-in one is.
        assertEquals("", TeamWire.captureDestination(null, listOf(kept), emptyList(), standalone = true))
        assertNull(TeamWire.captureDestination("personal", listOf(kept), emptyList(), standalone = true))
    }
}
