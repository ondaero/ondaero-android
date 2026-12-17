// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Several devices of several people played through a hub that keeps the rules of tasks-protocol.md (0.10.0):
 * what the phone's code sends, a hub as the contract says, and the phone's code reading what comes back.
 *
 * The hub here is a model of the contract, not the hub on the Pi: these tests show the phone keeps its side of
 * the contract, not that the real hub does.
 */
class TeamSimulationTest {

    /** The hub as the contract says: last write wins by updated_ms, a missing key keeps its value, puts echo to all. */
    private class Hub {
        val tasks = LinkedHashMap<String, JSONObject>()
        val taskSpace = HashMap<String, String>()
        val roles = HashMap<Pair<String, String>, String>() // (space, person) -> role
        val names = HashMap<String, String>()
        val comments = LinkedHashMap<String, JSONObject>()
        val devices = ArrayList<Device>()
        private var clock = 1_000L
        private var files = 0

        fun person(id: String, name: String) { names[id] = name }
        fun role(space: String, person: String, role: String) { roles[space to person] = role }
        private fun mayChange(space: String, person: String) = roles[space to person].let { it == "owner" || it == "editor" }
        private fun sees(space: String, person: String) = roles.containsKey(space to person)
        private fun toSpace(space: String, message: JSONObject) =
            devices.filter { sees(space, it.person) }.forEach { it.hear(JSONObject(message.toString())) }

        fun receive(from: Device, message: JSONObject) {
            when (message.getString("t")) {
                "task" -> {
                    val put = message.getJSONObject("task")
                    val id = put.getString("id")
                    val space = taskSpace[id] ?: from.space.also { taskSpace[id] = it }
                    if (!mayChange(space, from.person)) return // a viewer's put: dropped without a word
                    val old = tasks[id]
                    if (old != null && put.getLong("updated_ms") <= old.getLong("updated_ms")) return // older: dropped
                    val next = JSONObject(old?.toString() ?: "{}")
                    put.keys().forEach { key -> if (key != "attachments") next.put(key, put.get(key)) }
                    if (!next.has("attachments")) next.put("attachments", JSONArray())
                    // Assignees: only people of the space who may change tasks.
                    val asked = put.optJSONArray("assignee_ids")
                    if (asked != null) {
                        val kept = (0 until asked.length()).map { asked.getString(it) }.filter { mayChange(space, it) }
                        next.put("assignee_ids", JSONArray(kept))
                    }
                    next.put("version", (old?.optInt("version") ?: 0) + 1)
                    tasks[id] = next
                    toSpace(space, JSONObject().put("t", "task").put("op", "put").put("task", next))
                }
                "comment" -> {
                    if (message.getString("op") == "delete") {
                        val comment = comments[message.getString("id")] ?: return
                        if (comment.getString("by") != from.person) return // own comments only
                        comments.remove(comment.getString("id"))
                        val taskId = comment.getString("task_id")
                        toSpace(taskSpace.getValue(taskId), JSONObject().put("t", "comment").put("op", "delete")
                            .put("id", comment.getString("id")).put("task_id", taskId))
                        return
                    }
                    val c = message.getJSONObject("comment")
                    val space = taskSpace[c.getString("task_id")] ?: return
                    if (!mayChange(space, from.person)) return
                    val stored = JSONObject(c.toString()).put("by", from.person).put("by_name", names[from.person])
                    comments[c.getString("id")] = stored
                    toSpace(space, JSONObject().put("t", "comment").put("op", "put").put("comment", stored))
                }
            }
        }

        /** POST /v1/tasks/{id}/attachments: 201 with the file, then the task's put to the space. */
        fun upload(from: Device, taskId: String, name: String, size: Long): Int {
            val space = taskSpace[taskId] ?: return 404
            if (!mayChange(space, from.person)) return if (sees(space, from.person)) 403 else 404
            val task = tasks.getValue(taskId)
            val file = JSONObject().put("id", "f${++files}").put("name", name).put("size", size).put("mime", "image/jpeg")
                .put("created_ms", ++clock).put("by", from.person)
            task.getJSONArray("attachments").put(file)
            task.put("updated_ms", maxOf(task.getLong("updated_ms") + 1, clock))
            toSpace(space, JSONObject().put("t", "task").put("op", "put").put("task", task))
            return 201
        }

        /** DELETE /v1/attachments/{id}: 204, then the task's put to the space. */
        fun removeFile(from: Device, taskId: String, fileId: String): Int {
            val space = taskSpace[taskId] ?: return 404
            if (!mayChange(space, from.person)) return 404
            val task = tasks.getValue(taskId)
            val files = task.getJSONArray("attachments")
            task.put("attachments", JSONArray((0 until files.length()).map { files.getJSONObject(it) }.filter { it.getString("id") != fileId }))
            task.put("updated_ms", task.getLong("updated_ms") + 1)
            toSpace(space, JSONObject().put("t", "task").put("op", "put").put("task", task))
            return 204
        }
    }

    /** A device as the phone's Sync keeps it: its tasks, the changes not yet confirmed, the comments it has heard. */
    private class Device(val hub: Hub, val person: String, val space: String) {
        val tasks = LinkedHashMap<String, Sync.Task>()
        val unsent = LinkedHashMap<String, Long?>()
        val comments = HashMap<String, List<Sync.Comment>>()
        var online = true
        private val inbox = ArrayList<JSONObject>()

        init { hub.devices += this }

        fun hear(message: JSONObject) { if (online) read(message) else inbox += message }

        private fun read(message: JSONObject) {
            when (message.getString("t")) {
                "task" -> {
                    val json = message.getJSONObject("task")
                    val mine = tasks[json.getString("id")]
                    val theirs = TaskFields.read(json, mine)
                    if (TaskOutbox.settles(unsent, tasks.values.toList(), theirs.id, theirs.updatedMs)) unsent.remove(theirs.id)
                    if (TeamWire.takes(mine, theirs, unsent.containsKey(theirs.id))) tasks[theirs.id] = theirs
                }
                "comment" -> if (message.getString("op") == "delete") {
                    val taskId = message.getString("task_id")
                    comments[taskId] = comments[taskId].orEmpty().filter { it.id != message.getString("id") }
                } else {
                    val comment = TeamWire.commentOf(message.getJSONObject("comment"))
                    comments[comment.taskId] = TeamWire.withComment(comments[comment.taskId].orEmpty(), comment)
                }
            }
        }

        /** A change as the task sheet saves it: newer than what the device has, sent at once if online. */
        fun change(task: Sync.Task, at: Long) {
            val next = task.copy(updatedMs = maxOf(at, (tasks[task.id]?.updatedMs ?: 0) + 1))
            tasks[next.id] = next
            unsent[next.id] = null
            if (online) send(next)
        }

        private fun send(task: Sync.Task) =
            hub.receive(this, JSONObject().put("t", "task").put("op", "put").put("task", TaskFields.write(task)))

        /** Back online: what was heard meanwhile, then every unconfirmed change again (the outbox). */
        fun reconnect() {
            online = true
            inbox.toList().also { inbox.clear() }.forEach(::read)
            unsent.filterValues { it == null }.keys.mapNotNull { tasks[it] }.forEach(::send)
        }

        fun comment(id: String, taskId: String, text: String, at: Long) =
            hub.receive(this, TeamWire.commentPut(id, taskId, text, at))

        fun uncomment(id: String) = hub.receive(this, TeamWire.commentDelete(id))
    }

    private fun task(id: String, title: String = id) = Sync.Task(id, title, false, 100, 100, listId = "list")

    private fun twoPeople(): Triple<Hub, Device, Device> {
        val hub = Hub()
        hub.person("anna", "Anna")
        hub.person("bob", "Bob")
        hub.role("team", "anna", "owner")
        hub.role("team", "bob", "editor")
        return Triple(hub, Device(hub, "anna", "team"), Device(hub, "bob", "team"))
    }

    @Test
    fun aPinTagsAndSubtasksMadeOnThePhoneReachTheOtherDevicesAndStay() {
        val hub = Hub()
        hub.person("me", "Me")
        hub.role("mine", "me", "owner")
        val phone = Device(hub, "me", "mine")
        val pc = Device(hub, "me", "mine")
        phone.change(task("t1"), 200)
        val t = phone.tasks.getValue("t1")
        phone.change(t.copy(pinned = true, tags = listOf("work"),
            subtasks = listOf(Sync.Subtask("s1", "first", true, 0), Sync.Subtask("s2", "second", false, 1))), 300)

        for (device in listOf(phone, pc)) {
            val seen = device.tasks.getValue("t1")
            assertTrue(seen.pinned)
            assertEquals(listOf("work"), seen.tags)
            assertEquals(listOf("first", "second"), seen.subtasks.map { it.title })
        }
        assertTrue("the hub's echo settles the phone's change", phone.unsent.isEmpty())
    }

    @Test
    fun anEchoOfAnEarlierPutNeverUndoesAChangeNotYetSent() {
        val hub = Hub()
        hub.person("me", "Me")
        hub.role("mine", "me", "owner")
        val phone = Device(hub, "me", "mine")
        phone.change(task("t1"), 200)
        val earlier = JSONObject().put("t", "task").put("op", "put").put("task", TaskFields.write(phone.tasks.getValue("t1")))
        phone.online = false
        phone.change(phone.tasks.getValue("t1").copy(pinned = true), 300) // saved offline
        phone.online = true
        phone.hear(earlier) // a late echo of the first put
        assertTrue(phone.tasks.getValue("t1").pinned)
        phone.reconnect()
        assertTrue(hub.tasks.getValue("t1").getBoolean("pinned"))
        assertTrue(phone.unsent.isEmpty())
    }

    @Test
    fun theNewerChangeWinsWhenTwoDevicesEditWhileOneIsAway() {
        val (hub, anna, bob) = twoPeople()
        anna.change(task("t1", "Plan"), 200)
        bob.online = false
        bob.change(bob.tasks.getValue("t1").copy(title = "Bob's title"), 300)
        anna.change(anna.tasks.getValue("t1").copy(title = "Anna's title", tags = listOf("later")), 400)
        bob.reconnect() // Bob's 300 is older than Anna's 400: the hub drops it, and Bob takes Anna's

        assertEquals("Anna's title", hub.tasks.getValue("t1").getString("title"))
        assertEquals("Anna's title", bob.tasks.getValue("t1").title)
        assertEquals(listOf("later"), bob.tasks.getValue("t1").tags)
    }

    @Test
    fun aTaskGivenToSomeoneShowsOnTheirDeviceAndOnlyMembersWhoMayChangeItCanBeGiven() {
        val (hub, anna, bob) = twoPeople()
        hub.person("vic", "Vic")
        hub.role("team", "vic", "viewer")
        val vic = Device(hub, "vic", "team")
        anna.change(task("t1", "Report"), 200)
        anna.change(anna.tasks.getValue("t1").copy(assigneeIds = listOf("bob", "vic", "stranger")), 300)

        assertEquals(listOf("bob"), bob.tasks.getValue("t1").assigneeIds)
        assertEquals(listOf("bob"), anna.tasks.getValue("t1").assigneeIds)
        assertEquals(listOf("bob"), vic.tasks.getValue("t1").assigneeIds)

        val lists = listOf(Sync.TaskList("list", "Team", 0, false, 0, spaceId = "team"))
        val spaces = listOf(Sync.Space("team", "Team", "owner"))
        val members = listOf(Sync.Member("team", "anna", "Anna", "owner"), Sync.Member("team", "bob", "Bob", "editor"),
            Sync.Member("team", "vic", "Vic", "viewer"))
        assertEquals(listOf("anna", "bob"), TeamWire.assignable(anna.tasks.getValue("t1"), lists, spaces, members).map { it.personId })
    }

    @Test
    fun aViewersChangeIsDroppedAndTheyKeepTheTeamsVersion() {
        val (hub, anna, _) = twoPeople()
        hub.person("vic", "Vic")
        hub.role("team", "vic", "viewer")
        val vic = Device(hub, "vic", "team")
        anna.change(task("t1", "Budget"), 200)
        vic.change(vic.tasks.getValue("t1").copy(title = "Vic was here"), 300)

        assertEquals("Budget", hub.tasks.getValue("t1").getString("title"))
        assertEquals("Budget", anna.tasks.getValue("t1").title)
        assertEquals("the viewer's copy stays wrong until the next welcome", "Vic was here", vic.tasks.getValue("t1").title)
    }

    @Test
    fun commentsReachEveryoneWithTheWritersNameAndOnlyTheWriterRemovesThem() {
        val (_, anna, bob) = twoPeople()
        anna.change(task("t1", "Trip"), 200)
        anna.comment("c1", "t1", "  Tickets bought  ", 300)
        bob.comment("c2", "t1", "Hotel next", 400)

        for (device in listOf(anna, bob)) {
            val thread = device.comments.getValue("t1")
            assertEquals(listOf("Tickets bought", "Hotel next"), thread.map { it.text })
            assertEquals(listOf("Anna", "Bob"), thread.map { it.byName })
        }
        bob.uncomment("c1") // not Bob's: the hub drops it
        assertEquals(2, anna.comments.getValue("t1").size)
        anna.uncomment("c1")
        assertEquals(listOf("c2"), bob.comments.getValue("t1").map { it.id })
        assertEquals(listOf("c2"), anna.comments.getValue("t1").map { it.id })
    }

    @Test
    fun aFileAttachedOnOneDeviceShowsOnTheOthersAndGoesFromAllWhenRemoved() {
        val (hub, anna, bob) = twoPeople()
        anna.change(task("t1", "Receipts"), 200)
        assertEquals(201, hub.upload(anna, "t1", "receipt.jpg", 831_962))
        val file = bob.tasks.getValue("t1").attachments.single()
        assertEquals("receipt.jpg", file.name)
        assertEquals("anna", file.by)

        // The phone never sends files back: a later edit keeps them at the hub.
        bob.change(bob.tasks.getValue("t1").copy(tags = listOf("money")), 10_000)
        assertFalse(TaskFields.write(bob.tasks.getValue("t1")).has("attachments"))
        assertEquals(1, anna.tasks.getValue("t1").attachments.size)

        assertEquals(204, hub.removeFile(bob, "t1", file.id))
        assertTrue(anna.tasks.getValue("t1").attachments.isEmpty())
        assertTrue(bob.tasks.getValue("t1").attachments.isEmpty())
    }
}
