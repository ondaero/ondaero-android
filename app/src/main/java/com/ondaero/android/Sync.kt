// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The phone's line to Ondaero Hub (docs/protocol.md): one WebSocket while [LinkService] runs, and what every
 * device shares, as the screens draw it.
 */
object Sync {
    private const val TAG = "Ondaero"
    /** Commands that hand this phone something (a link, text, a file): only from the person's own devices. */
    private val LOOSE = setOf("open", "clip", "file")

    enum class Status { Off, Connecting, Online, NoServer, Refused, Removed }

    data class Device(
        val id: String, val name: String, val kind: String, val battery: Int?, val charging: Boolean,
        val online: Boolean,
        /** Known through the old hub (MacroDroid): told things, never sent any. */
        val legacy: Boolean = false,
        val role: String = "owner",
        val platform: String = "",
        val appVersion: String = "",
        val lastSeenMs: Long = 0,
        /** The commands it runs (null: it did not say). */
        val accepts: List<String>? = null,
    ) {
        val computer get() = kind != "phone"

        fun runs(command: String) = accepts == null || command in accepts
    }

    /** A device asking to join, to be let in here (this phone is an owner). */
    data class JoinRequest(
        val id: String, val name: String, val kind: String, val platform: String, val check: String,
        /** Everyone on the hub (0.10.0): the approver picks whose device it is. */
        val people: List<Person> = emptyList(),
    )

    data class Media(
        val title: String, val artist: String, val app: String, val playing: Boolean,
        val positionMs: Long, val durationMs: Long, val atMs: Long,
    )

    data class TimerConfig(
        val focus: Int = 25, val shortBreak: Int = 5, val longBreak: Int = 15, val sessions: Int = 4,
        val autoBreaks: Boolean = true, val autoFocus: Boolean = false,
    )

    data class Timer(
        val phase: String, val running: Boolean, val endsAtMs: Long?, val remainingMs: Long, val durationMs: Long,
        val completed: Int, val config: TimerConfig,
    ) {
        /** Time left now, by this phone's clock put right by the server's. */
        fun left(offsetMs: Long): Long =
            if (running && endsAtMs != null) (endsAtMs - (System.currentTimeMillis() + offsetMs)).coerceAtLeast(0)
            else remainingMs
    }

    /**
     * A task (see [TaskFields]): its due date and time, its day in My day and its reminder are apart. `dueMs` is
     * the due as a moment, by the server's clock, for older devices and hubs.
     */
    data class Task(
        val id: String, val title: String, val done: Boolean, val createdMs: Long, val updatedMs: Long,
        val dueMs: Long? = null,
        val listId: String? = null,
        val note: String = "",
        val dueDate: String? = null,
        val dueTime: String? = null,
        val planDay: String? = null,
        val remindAtMs: Long? = null,
        /** null, or "daily", "weekly", "monthly", "yearly": the reminder comes again (hub 0.9.0). */
        val remindRepeat: String? = null,
        /** 0.10.0: kept on top of My day day after day; the PC island's "now". */
        val pinned: Boolean = false,
        val tags: List<String> = emptyList(),
        val subtasks: List<Subtask> = emptyList(),
        /** People of the task's space it is given to (person ids). */
        val assigneeIds: List<String> = emptyList(),
        /** Files on the task: the hub's alone, never sent back. */
        val attachments: List<Attachment> = emptyList(),
        /** The board column of its list (hub `board_columns`); null or unknown shows in the first column. */
        val columnId: String? = null,
    )

    data class Subtask(val id: String, val title: String, val done: Boolean, val position: Int)

    data class Attachment(val id: String, val name: String, val size: Long, val mime: String, val createdMs: Long, val by: String)

    /** A space of tasks (personal or shared) and this person's role in it: owner, editor or viewer. */
    data class Space(val id: String, val name: String, val role: String)

    data class Member(val spaceId: String, val personId: String, val name: String, val role: String)

    /**
     * Someone on the hub. [email] and [profile] only for this device's own person: [profile] when the hub told the
     * e-mail at all (`welcome.me.email`, even null), so it takes the `profile` op.
     */
    data class Person(val id: String, val name: String, val email: String? = null, val profile: Boolean = false)

    data class Comment(
        val id: String, val taskId: String, val text: String, val by: String, val byName: String,
        val createdMs: Long, val updatedMs: Long,
    )

    /** A list of tasks at the hub; each person has one `default` list. */
    data class TaskList(
        val id: String, val name: String, val position: Int, val default: Boolean, val updatedMs: Long,
        val spaceId: String? = null,
        /** Its board columns, in order (hub `board_columns`); none: no board. */
        val columns: List<BoardColumn> = emptyList(),
    )

    /** What every device shares as settings (the server's SETTINGS): quiet while focusing, the battery's news. */
    data class Shared(
        val focusQuiet: Boolean = true, val batteryLow: Int = 20, val batteryFull: Int = 80, val look: String? = null,
    )

    /** A finished focus session: when it ended (the server's clock) and how long it lasted. */
    data class Focus(val endMs: Long, val minutes: Int)

    /** One app's sound on a computer (its mixer). */
    data class Sound(val id: String, val name: String, val level: Int, val muted: Boolean)

    private val _status = MutableStateFlow(Status.Off)
    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    private val _media = MutableStateFlow<Map<String, Media>>(emptyMap())
    private val _timer = MutableStateFlow<Timer?>(null)
    private val _tasks = MutableStateFlow<List<Task>>(emptyList())
    private val _lists = MutableStateFlow<List<TaskList>>(emptyList())
    private val _joins = MutableStateFlow<List<JoinRequest>>(emptyList())
    private val _shared = MutableStateFlow(Shared())
    private val _focusLog = MutableStateFlow<List<Focus>>(emptyList())
    private val _mixers = MutableStateFlow<Map<String, List<Sound>>>(emptyMap())
    val shared: StateFlow<Shared> = _shared
    val focusLog: StateFlow<List<Focus>> = _focusLog
    /** Each computer's apps and their sound, as it last told (asked by [askMixer]). */
    val mixers: StateFlow<Map<String, List<Sound>>> = _mixers
    val status: StateFlow<Status> = _status
    val devices: StateFlow<List<Device>> = _devices
    val media: StateFlow<Map<String, Media>> = _media
    val timer: StateFlow<Timer?> = _timer
    val tasks: StateFlow<List<Task>> = _tasks
    /** The hub's lists, in their order; none from a hub of protocol 2 or with no hub. */
    val lists: StateFlow<List<TaskList>> = _lists
    private val _layouts = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val layouts: StateFlow<Map<String, Boolean>> = _layouts
    // Only the sync worker modifies this queue. It belongs to the signed-in person.
    private val pendingLayouts = mutableMapOf<String, Boolean>()
    private var layoutSync = false

    private fun readLayouts(data: JSONObject?): Map<String, Boolean> {
        if (data == null) return emptyMap()
        return data.keys().asSequence().mapNotNull { id ->
            when (data.optString(id)) {
                "board" -> id to true
                "list" -> id to false
                else -> null
            }
        }.toMap()
    }

    private fun sendLayout(id: String, board: Boolean) {
        teamRequest("layout_set", mapOf("list_id" to id, "layout" to if (board) "board" else "list"))
    }

    fun chooseLayout(id: String, board: Boolean) {
        val person = _me.value?.id ?: return
        worker.execute {
            if (person != _me.value?.id || id in heldNow().lists || _lists.value.none { it.id == id }) return@execute
            _layouts.value = _layouts.value + (id to board)
            if (layoutSync) {
                pendingLayouts[id] = board
                if (_status.value == Status.Online) sendLayout(id, board)
            }
            keep()
        }
    }

    private fun receiveLayout(message: JSONObject) {
        val id = message.optString("list_id")
        if (!layoutSync || _lists.value.none { it.id == id }) return
        val board = when (message.optString("layout")) {
            "board" -> true
            "list" -> false
            else -> return
        }
        if (pendingLayouts[id]?.let { it != board } == true) return
        pendingLayouts.remove(id)
        _layouts.value = _layouts.value + (id to board)
        keep()
    }
    /** Devices asking to join, waiting for this owner's yes or no. */
    val joins: StateFlow<List<JoinRequest>> = _joins

    /** A device asks to join: told so the phone can ask the person even when the app is closed. */
    @Volatile var onJoin: ((JoinRequest) -> Unit)? = null

    /** A new device signed in to this phone's Ondaero account. */
    @Volatile var onSignedIn: ((SignedIn) -> Unit)? = null

    /** Commands already run, by id: one delivered twice runs once. */
    private val done = LinkedHashSet<String>()

    /** This phone's id at the server; server time minus this phone's. */
    @Volatile var me: String? = null
        private set

    /** The address being tried, and the one the line is up on now (the files go there first). */
    @Volatile private var trying: String? = null
    @Volatile var reached: String? = null
        private set
    @Volatile var offsetMs = 0L
        private set

    /** What a computer asks of this phone: (name, args). */
    @Volatile var onCommand: ((String, JSONObject) -> Unit)? = null

    /** A note for this phone (from the server: a low battery, a reminder): (title, text). */
    @Volatile var onNote: ((String, String) -> Unit)? = null

    /** The timer was moved here while the server was away: given to it whole once back. */
    @Volatile private var timerMovedAway = false

    private fun builder() = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(5, TimeUnit.SECONDS)
    /** The certificate pin of the line being opened (learnt there only while moving from the first version). */
    @Volatile private var pin: Trust.Pin? = null
    /** Failed tries in a row: the wait before the next grows, up to a minute. */
    private var failures = 0
    private val worker = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var socket: WebSocket? = null
    private var wanted = false
    private var next = 0
    private lateinit var app: Context
    /** Changes made while away (tasks, the timer): sent once back. */
    private val waiting = ArrayDeque<String>()
    /** Task changes the hub has not confirmed (see [TaskOutbox]): kept with the cache, sent whenever the line is up. */
    private val unsent = LinkedHashMap<String, Long?>()
    private val _pendingTaskIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingTaskIds: StateFlow<Set<String>> = _pendingTaskIds
    // Caller holds the outbox lock; the immutable copy also lets Compose react to exact confirmations.
    private fun publishPendingTasks() { _pendingTaskIds.value = unsent.keys.toSet() }

    /** What was last known, read back (for a widget drawn before the line is up). */
    fun warm(context: Context) {
        if (!::app.isInitialized) app = context.applicationContext
        if (!Hub.configured(app)) _status.value = Status.NoServer
        val cold = !restored
        restore()
        if (cold) worker.execute { Alarms.sync(app, _tasks.value, offsetMs) }
    }

    fun start(context: Context) {
        app = context.applicationContext
        restore()
        worker.execute {
            if (wanted) return@execute
            wanted = true
            connect()
        }
    }

    fun stop() {
        worker.execute {
            wanted = false
            socket?.close(1000, "off")
            socket = null
            _status.value = Status.Off
        }
    }

    /** Connected again now (the settings changed). */
    fun restart(context: Context) {
        app = context.applicationContext
        worker.execute {
            socket?.close(1000, "again")
            socket = null
            wanted = true
            next = 0
            connect()
        }
    }

    private fun connect() {
        if (!wanted) return
        val addresses = Hub.addresses(app)
        if (addresses.isEmpty() || !Hub.configured(app)) {
            _status.value = Status.NoServer
            return
        }
        _status.value = Status.Connecting
        val address = addresses[next++ % addresses.size]
        trying = address
        val client = if (Hub.isCloud(app)) {
            // A cloud hub: the system's certificates, nothing pinned or learnt (welcome.tls is null there).
            pin = null
            Hub.http(app, builder()) ?: run {
                // Saved as plain http that this build may no longer reach (see Cloud.transport): left alone.
                _status.value = Status.Refused
                return
            }
        } else {
            // Paired: only the hub's own certificate. Moving from the first version: the one seen now, kept once this
            // phone's own token opened the line and the hub named the same certificate (welcome.tls).
            val linePin = Trust.Pin(Hub.fingerprint(app).ifEmpty { null })
            pin = linePin
            Trust.client(linePin, builder())
        }
        if (Hub.deviceToken(app).isEmpty() && !Hub.register(app, client, address)) {
            _status.value = Status.Refused
            later(wait())
            return
        }
        // https → wss, and (a hub for testing) http → ws.
        val url = address.replaceFirst("http", "ws") + "/v1/ws"
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer ${Hub.deviceToken(app)}")
            .build()
        socket = client.newWebSocket(request, Listener())
    }

    /** Seconds before the next try: 2, 4, 8… up to 60, and soon again once the line was up. */
    private fun wait(): Long {
        failures = (failures + 1).coerceAtMost(6)
        return (1L shl failures).coerceAtMost(60)
    }

    private fun later(seconds: Long) {
        worker.schedule({ if (wanted && socket == null) connect() }, seconds, TimeUnit.SECONDS)
    }

    private class Listener : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                received(JSONObject(text))
            } catch (error: Exception) {
                Log.w(TAG, "message: ${error.message}")
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            dropped(webSocket, response?.code)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            dropped(webSocket, code)
        }
    }

    private fun dropped(webSocket: WebSocket, code: Int?) {
        worker.execute {
            if (socket !== webSocket) return@execute
            socket = null
            // 4001 removed; 4003 an account disabled or deleted (a cloud hub): its token is gone either way.
            if (code == 401 || code == 4001 || code == 4003) {
                // The hub no longer knows this phone: it was removed there. It does not come back by itself; the phone
                // goes on alone with what it has, and may join that hub again.
                Hub.prefs(app).edit().remove("device_token").apply()
                if (Hub.setupToken(app).length < 16) {
                    ReminderSteps.clear(app)
        Hub.forget(app, _me.value)
                    dropIdentity()
                    _status.value = Status.Removed
                    return@execute
                }
            }
            if (wanted) {
                _status.value = Status.Connecting
                later(wait())
            }
        }
    }

    private fun received(message: JSONObject) {
        when (message.optString("t")) {
            "assistant_chat_result" -> _assistantChatReply.value = message
            "list_result" -> {
                val id = synchronized(unsentListDeletes) { listRequests.remove(message.optString("request_id")) }
                val refusal = TaskListOps.refusal(message)
                // Refused: the deletion is dropped; the hub sends the list and its tasks again, and they come back.
                if (id != null && refusal != null) {
                    synchronized(unsentListDeletes) { unsentListDeletes.remove(id) }
                    _listRefused.value = ListRefusal(id, refusal)
                    keep()
                }
            }
            "team_result" -> {
                when (message.optString("op")) {
                    "plan_list" -> if (message.optString("request_id") == planSnapshotId && message.optBoolean("ok")) {
                        message.optJSONArray("result")?.let { array ->
                            planSnapshot = (0 until array.length()).mapNotNull { i ->
                                val row = array.optJSONObject(i) ?: return@mapNotNull null
                                row.optString("task_id").ifEmpty { null }?.let { it to row.optString("day") }
                            }.toMap()
                            planListed = true
                            publishPlans()
                            sendPendingPlans()
                        }
                    }
                    "plan_set" -> {
                        val sent = planRequests.remove(message.optString("request_id"))
                        if (sent != null) {
                            planPending = Plans.settle(planPending, sent.first, sent.second)
                            if (message.optBoolean("ok")) message.optJSONObject("result")?.let(::readPlanChange)
                            // Refused (the task gone, say): the hub's own list is the truth again.
                            else planSnapshotId = teamRequest("plan_list")
                            publishPlans()
                        }
                    }
                    // Its own flow: a reply to another op right after it must not hide it.
                    "person_invite_create" -> _personInviteReply.value = message
                    else -> _teamReply.value = message
                }
            }
            "team_layout_changed" -> receiveLayout(message)
            "team_plan_changed" -> if (planListed) readPlanChange(message)
            "team_invites_changed" -> teamRequest("invites_list")
            "routine_event", "routine_busy" -> Routines.incoming(app,message)
            "welcome" -> {
                val tls = message.optJSONObject("tls")
                val seen = pin?.seen
                if (Hub.fingerprint(app).isEmpty() && seen != null) {
                    // Moved from the first version: kept only if the hub names the certificate this line saw.
                    if (tls == null || tls.optString("fingerprint") != seen) {
                        Log.w(TAG, "the hub named another certificate")
                        socket?.close(1000, "not the same hub")
                        return
                    }
                    Hub.pin(app, seen, tls.optInt("port", Hub.PORT))
                }
                failures = 0
                reached = trying
                val you = message.getJSONObject("you")
                me = you.getString("id")
                Hub.prefs(app).edit().putString("role", you.optString("role", "owner")).apply()
                hello()
                offsetMs = message.getLong("server_ms") - System.currentTimeMillis()
                _devices.value = devicesOf(message.getJSONArray("devices"))
                val server = timerOf(message.getJSONObject("timer"))
                val now = System.currentTimeMillis() + offsetMs
                val mine = _timer.value
                if (timerMovedAway && mine != null) {
                    // Moved here while away: the phone's timer, whole, is the last word.
                    timerMovedAway = false
                    send(JSONObject().put("t", "timer").put("action", "set")
                        .put("args", JSONObject(TimerMath.dump(TimerMath.tick(mine, now), now))))
                } else {
                    _timer.value = server
                }
                val previousPerson = _me.value?.id
                readPeople(message)
                if (previousPerson != _me.value?.id) {
                    pendingLayouts.clear()
                    _layouts.value = emptyMap()
                }
                val roles = if (message.has("spaces")) _spaces.value.associate { it.id to it.role } else null
                val writable = message.optJSONArray("lists")?.let {
                    val visible = mergeLists(listsOf(it), roles)
                    _lists.value = LocalTasks.withHeldLists(visible, _lists.value, heldNow())
                    visible.filter { l -> roles == null || l.spaceId == null || roles[l.spaceId] in setOf("owner", "editor") }
                        .mapTo(hashSetOf()) { l -> l.id }
                }
                synchronized(unsent) {
                    val (tasks, still) = TaskOutbox.merge(tasksOf(message.getJSONArray("tasks"), _tasks.value), _tasks.value, unsent, writable)
                    _tasks.value = LocalTasks.withHeld(tasks, _tasks.value, heldNow())
                    unsent.clear()
                    unsent.putAll(still)
                    publishPendingTasks()
                }
                // Lists deleted here that the hub has not heard of yet stay gone, with their tasks.
                synchronized(unsentListDeletes) {
                    val (store, still) = TaskListOps.merge(_lists.value, _tasks.value, unsentListDeletes, writable)
                    _lists.value = store.lists
                    _tasks.value = store.tasks
                    listRequests.clear()
                    unsentListDeletes.clear()
                    unsentListDeletes.putAll(still)
                }
                layoutSync = message.optJSONObject("team_capabilities")?.optBoolean("list_layouts") == true
                val visibleIds = _lists.value.mapTo(hashSetOf()) { it.id } - heldNow().lists
                pendingLayouts.keys.retainAll(visibleIds)
                _layouts.value = (_layouts.value + readLayouts(message.optJSONObject("layouts")) + pendingLayouts)
                    .filterKeys { it in visibleIds }
                welcomedCapabilities(TeamCapabilities.of(message.optJSONObject("team_capabilities")))
                sendUnsentLists()
                if (layoutSync) pendingLayouts.forEach { (id, board) -> sendLayout(id, board) }
                message.optJSONObject("settings")?.let { _shared.value = sharedOf(it) }
                message.optJSONArray("focus_log")?.let { log ->
                    _focusLog.value = (0 until log.length()).map { focusOf(log.getJSONObject(it)) }
                }
                val media = message.getJSONObject("media")
                _media.value = media.keys().asSequence().associateWith { mediaOf(media.getJSONObject(it)) }
                _status.value = Status.Online
                worker.execute {
                    while (waiting.isNotEmpty()) socket?.send(waiting.removeFirst())
                }
                sendUnsent()
                ReminderSteps.resume(app)
                Routines.welcome(app,message.optJSONObject("routine"))
                LinkService.instance?.welcomed()
                keep()
            }
            "settings" -> {
                _shared.value = sharedOf(message.getJSONObject("data"))
                keep()
            }
            "focus_log" -> {
                _focusLog.value = _focusLog.value + focusOf(message.getJSONObject("entry"))
                keep()
            }
            "event" -> {
                val data = message.optJSONObject("data") ?: JSONObject()
                when (message.optString("kind")) {
                    // Only the server's own notes (a battery, a reminder): another device's are not news here, and a
                    // phone's own shown back to it would go round (MacroDroid tells every notification).
                    "note" -> if (message.optString("from") == "hub") {
                        val (title, text) = hubNote(data)
                        val task = data.optJSONObject("args")?.optString("task_id").orEmpty()
                        // A task's reminder: shown once, whether this phone's own alarm or the hub came first.
                        if (data.optString("code") == "reminder" && task.isNotEmpty()) Alarms.show(Language.wrap(app), task, title, text)
                        else onNote?.invoke(title, text)
                    }
                    "mixer" -> {
                        val apps = data.optJSONArray("apps") ?: JSONArray()
                        _mixers.value = _mixers.value + (message.optString("from") to (0 until apps.length()).map {
                            val sound = apps.getJSONObject(it)
                            Sound(sound.optString("id"), sound.optString("name"), sound.optInt("level"),
                                sound.optBoolean("muted"))
                        })
                    }
                }
            }
            "device" -> {
                val device = deviceOf(message.getJSONObject("device"))
                _devices.value = _devices.value.filter { it.id != device.id } + device
            }
            "device_removed" -> _devices.value = _devices.value.filter { it.id != message.getString("id") }
            "media" -> {
                val device = message.getString("device")
                val data = message.optJSONObject("data")
                _media.value = if (data == null) _media.value - device else _media.value + (device to mediaOf(data))
            }
            "timer" -> {
                _timer.value = timerOf(message.getJSONObject("state"))
                keep()
            }
            "list" -> {
                if (message.optString("op") == "put") {
                    val list = taskListOf(message.getJSONObject("list"))
                    synchronized(unsentLists) {
                        val mine = _lists.value.firstOrNull { it.id == list.id }
                        if (mine == null || list.updatedMs >= mine.updatedMs) {
                            unsentLists.remove(list.id)
                            unsentColumns.remove(list.id)
                        }
                    }
                    if (!synchronized(unsentLists) { list.id in unsentLists }) {
                        _lists.value = (_lists.value.filter { it.id != list.id } + list).sortedBy { it.position }
                    }
                } else {
                    // A list deleted (here or elsewhere): its tasks go with it; the hub's task deletes follow.
                    val id = message.optString("id")
                    synchronized(unsentListDeletes) { unsentListDeletes.remove(id) }
                    dropList(id)
                }
                keep()
            }
            "task" -> {
                if (message.getString("op") == "delete") {
                    settle(message.getString("id"), message.optLong("updated_ms"))
                    _tasks.value = _tasks.value.filter { it.id != message.getString("id") }
                    pruneTaskState()
                } else {
                    val json = message.getJSONObject("task")
                    val mine = _tasks.value.firstOrNull { it.id == json.optString("id") }
                    val task = TaskFields.read(json, mine)
                    ReminderSteps.received(_me.value?.id, json)
                    Log.i(TAG, "task in ${task.id.take(8)} at ${task.updatedMs} v${json.optInt("version")}: ${brief(task)}")
                    settle(task.id, task.updatedMs)
                    // An older version (the echo of an earlier put, say) never undoes a change the hub has not had yet.
                    val waiting = synchronized(unsent) { unsent.containsKey(task.id) }
                    // A task of a list deleted here, before the hub has heard: it goes with the list.
                    val listGone = task.listId != null && synchronized(unsentListDeletes) { task.listId in unsentListDeletes }
                    if (!listGone && TeamWire.takes(mine, task, waiting)) {
                        val kept = _tasks.value.filter { it.id != task.id }
                        _tasks.value = (kept + task).sortedBy { it.createdMs }
                        if (task.done) Routines.taskCompleted(app, task.id)
                    }
                }
                keep()
            }
            "command" -> {
                val id = message.optString("id")
                if (id.isNotEmpty()) {
                    synchronized(done) {
                        if (!done.add(id)) return
                        if (done.size > 200) done.remove(done.first())
                    }
                }
                val sender = _devices.value.firstOrNull { it.id == message.optString("from") }
                val name = message.getString("name")
                // A member's device (someone else's) may not hand this phone links, text or files.
                if (sender != null && sender.role != "owner" && name in LOOSE) return
                // Who asked, by name, for what is said of it ("Файл от «Ноутбук»").
                val from = sender?.name ?: app.getString(R.string.from_computer)
                val args = (message.optJSONObject("args") ?: JSONObject()).put("_from", from)
                onCommand?.invoke(name, args)
            }
            "profile_result" -> {
                message.optJSONObject("me")?.let { readMe(it) }
                _profileReply.value = message
            }
            "device_signed_in" -> {
                val device = message.optJSONObject("device")?.optString("name") ?: message.optString("device")
                val news = SignedIn(device, message.optString("person_name"), message.optString("via"),
                    message.optJSONObject("device")?.optString("platform").orEmpty())
                _signedIn.value = news
                // An Ondaero account: every new sign-in is a security notice, told even with the app closed.
                if (Hub.isCloud(app)) onSignedIn?.invoke(news)
            }
            "me" -> readMe(message)
            "join_request" -> {
                val request = JoinRequest(
                    message.getString("join_id"), message.optString("name"), message.optString("kind"),
                    message.optString("platform"), message.optString("check"),
                    message.optJSONArray("people")?.let { a ->
                        (0 until a.length()).map { a.getJSONObject(it) }.map { Person(it.optString("id"), it.optString("name")) }
                    }.orEmpty(),
                )
                _joins.value = _joins.value.filter { it.id != request.id } + request
                onJoin?.invoke(request)
                val seconds = message.optLong("expires_in", 300)
                worker.schedule({ joinDone(request.id) }, seconds, TimeUnit.SECONDS)
            }
            "join_done" -> joinDone(message.getString("join_id"))
            "space" -> if (message.optString("op") == "put") {
                message.optJSONObject("space")?.let { s ->
                    val space = spaceOf(s)
                    _spaces.value = _spaces.value.filter { it.id != space.id } + space
                    keep()
                }
            }
            "member" -> {
                if (message.optString("op") == "put") {
                    message.optJSONObject("member")?.let { m ->
                        val member = memberOf(m)
                        _members.value = _members.value.filter { !(it.spaceId == member.spaceId && it.personId == member.personId) } + member
                        if (member.personId == _me.value?.id) {
                            _spaces.value = _spaces.value.map { if (it.id == member.spaceId) it.copy(role = member.role) else it }
                        }
                    }
                } else {
                    val space = message.optString("space_id")
                    val person = message.optString("person_id")
                    _members.value = _members.value.filter { !(it.spaceId == space && it.personId == person) }
                    // This person left the space: its lists and tasks go from here; the hub sends no deletes.
                    if (person == _me.value?.id) {
                        val gone = _lists.value.filter { it.spaceId == space }.map { it.id }.toSet()
                        gone.forEach { dropList(it) }
                        _spaces.value = _spaces.value.filter { it.id != space }
                        _members.value = _members.value.filter { it.spaceId != space }
                    }
                }
                keep()
            }
            "comment" -> {
                if (message.optString("op") == "put") {
                    message.optJSONObject("comment")?.let { c ->
                        val comment = TeamWire.commentOf(c)
                        _comments.value = _comments.value + (comment.taskId to
                            TeamWire.withComment(_comments.value[comment.taskId].orEmpty(), comment))
                    }
                } else {
                    val task = message.optString("task_id")
                    val id = message.optString("id")
                    _comments.value = _comments.value.mapValues { (key, list) -> if (key == task || task.isEmpty()) list.filter { it.id != id } else list }
                }
            }
            "comments" -> {
                val task = message.optString("task_id")
                val items = message.optJSONArray("items") ?: JSONArray()
                _comments.value = _comments.value + (task to (0 until items.length()).map { TeamWire.commentOf(items.getJSONObject(it)) })
            }
        }
    }

    fun joinDone(id: String) {
        _joins.value = _joins.value.filter { it.id != id }
        if (::app.isInitialized) Shade.cancelJoin(app, id)
    }

    /** The hub's own note in this phone's language (the hub words it in English and names it by a code). */
    private fun hubNote(data: JSONObject): Pair<String, String> {
        val args = data.optJSONObject("args") ?: JSONObject()
        val device = args.optString("device")
        val level = args.optInt("level")
        return when (data.optString("code")) {
            "battery_low" -> app.getString(R.string.note_battery_low) to
                app.getString(R.string.note_battery_low_text, device, level)
            "battery_full" -> app.getString(R.string.note_battery_full) to
                app.getString(R.string.note_battery_full_text, device, level)
            "reminder" -> app.getString(R.string.note_reminder) to args.optString("title", data.optString("text"))
            "assigned" -> app.getString(R.string.pl_assigned_title) to
                listOf(args.optString("title", data.optString("text")), args.optString("by")).filter { it.isNotEmpty() }.joinToString(" · ")
            else -> data.optString("title") to data.optString("text")
        }
    }

    /** What this phone is and which commands it runs (the Remote switch off: none from the computers). */
    private fun hello() {
        val accepts = JSONArray(listOf("media", "find", "open", "clip", "file") +
            if (Hub.has(app, Hub.Feature.Remote)) listOf("reject", "answer", "silence", "reply") else emptyList())
        send(JSONObject().put("t", "hello").put("platform", Hub.platform())
            .put("app_version", Hub.appVersion(app)).put("accepts", accepts)
            .putOpt("install", Hub.install(app)))
    }

    /** Said again after the Remote switch changed. */
    fun said(context: Context) {
        app = context.applicationContext
        if (_status.value == Status.Online) hello()
    }

    // What the phone says

    private fun send(message: JSONObject, keep: Boolean = false) {
        val text = message.toString()
        worker.execute {
            val sent = socket?.send(text) ?: false
            if (!sent && keep && waiting.size < 200) waiting.addLast(text)
        }
    }

    fun event(kind: String, data: Map<String, Any?>) {
        val values = JSONObject()
        data.forEach { (key, value) -> if (value != null) values.put(key, value) }
        send(JSONObject().put("t", "event").put("kind", kind).put("data", values))
    }

    fun command(to: String, name: String, args: Map<String, Any> = emptyMap()) {
        send(JSONObject().put("t", "command").put("to", to).put("name", name).put("args", JSONObject(args)))
    }

    fun publishMedia(media: Media?) {
        val data = media?.let {
            JSONObject().put("title", it.title).put("artist", it.artist).put("app", it.app)
                .put("playing", it.playing).put("position_ms", it.positionMs).put("duration_ms", it.durationMs)
                .put("at_ms", System.currentTimeMillis() + offsetMs)
        }
        send(JSONObject().put("t", "media").put("data", data ?: JSONObject.NULL))
    }

    /** When this phone last moved the timer itself: its phase changing then is no news to tell. */
    @Volatile var timerTouchedAt = 0L
        private set

    fun timer(action: String, args: Map<String, Any> = emptyMap()) {
        timerTouchedAt = System.currentTimeMillis()
        if (_status.value != Status.Online) {
            // The server away: the phone counts by itself, and tells it once back.
            val now = System.currentTimeMillis() + offsetMs
            _timer.value = TimerMath.apply(_timer.value ?: TimerMath.idle(), action, now, args)
            timerMovedAway = true
            keep()
            return
        }
        send(JSONObject().put("t", "timer").put("action", action).put("args", JSONObject(args)), keep = true)
    }

    /** While the server is away, a phase that ran out ends here too. */
    fun tickAway() {
        val timer = _timer.value ?: return
        if (_status.value == Status.Online || !timer.running) return
        val now = System.currentTimeMillis() + offsetMs
        val ticked = TimerMath.tick(timer, now)
        if (ticked != timer) {
            _timer.value = ticked
            timerMovedAway = true
            keep()
        }
    }

    /** A shared setting changed here: kept at once, and told to every device. */
    fun setShared(key: String, value: Any) {
        val now = _shared.value
        _shared.value = when (key) {
            "focus_quiet" -> now.copy(focusQuiet = value as Boolean)
            "battery_low" -> now.copy(batteryLow = value as Int)
            "battery_full" -> now.copy(batteryFull = value as Int)
            "look" -> now.copy(look = value as String)
            else -> now
        }
        send(JSONObject().put("t", "settings").put("data", JSONObject().put(key, value)), keep = true)
        keep()
    }

    /** A computer asked for its apps' sound (it answers with a "mixer" event). */
    fun askMixer(device: String) = command(device, "mixer", mapOf("action" to "list"))

    /** The due as a moment (`dueMs` by the server's clock): its date and time here. */
    fun setDue(task: Task, dueMs: Long?) = change(task) { withDue(it, dueMs) }

    private fun withDue(task: Task, dueMs: Long?): Task {
        val (date, time) = TaskFields.split(dueMs?.minus(offsetMs))
        return task.copy(dueMs = dueMs, dueDate = date, dueTime = time)
    }

    /** A new task; `dueMs` by the server's clock. */
    fun addTask(title: String, dueMs: Long? = null) {
        addTask(title, listId = null).let { task -> if (dueMs != null) setDue(task, dueMs) }
    }

    /**
     * A new task with only what it needs: its title, and the list, due date and day in My day if any. With no
     * list, the hub puts it in the person's default list.
     */
    fun addTask(
        title: String,
        listId: String?,
        dueDate: String? = null,
        dueTime: String? = null,
        planDay: String? = null,
        remindAtMs: Long? = null,
        tags: List<String> = emptyList(),
        columnId: String? = null,
    ): Task {
        val now = System.currentTimeMillis() + offsetMs
        val task = Task(
            UUID.randomUUID().toString(), title.trim(), false, now, now,
            dueMs = TaskFields.moment(dueDate, dueTime)?.plus(offsetMs), listId = listId,
            dueDate = dueDate, dueTime = dueTime, remindAtMs = remindAtMs, tags = tags, columnId = columnId,
        )
        val onTask = planMode(task).let { it == PlanMode.Local || it == PlanMode.Shared }
        val local = if (onTask) task.copy(planDay = planDay) else task
        putTask(local)
        if (planDay != null && !onTask) setPlan(task, planDay)
        return local
    }

    fun quickAddTask(title: String, selectedListId: String?, dueDate: String?, planDay: String?, remindAtMs: Long?,
        dueTime: String? = null, tags: List<String> = emptyList(), columnId: String? = null): Task? {
        if (title.isBlank() || !::app.isInitialized) return null
        val destination = TeamWire.captureDestination(selectedListId, _lists.value, _spaces.value, standalone()) ?: return null
        // Recheck the exact destination after editing. Never fall back to another column or list.
        if (columnId != null && (destination != selectedListId ||
                !BoardColumns.acceptsTask(_lists.value.firstOrNull { it.id == destination }, _capabilities.value, columnId))) return null
        return addTask(title, destination.ifEmpty { null }, dueDate = dueDate, planDay = planDay,
            remindAtMs = remindAtMs?.plus(offsetMs), dueTime = dueTime, tags = tags, columnId = columnId)
    }

    /**
     * Any change to a task, as one: the due moment for older devices follows its date and time. Only what `how`
     * changes is changed; the reminder stays when the due date moves, and the other way round.
     */
    fun change(task: Task, how: (Task) -> Task) {
        val now = _tasks.value.firstOrNull { it.id == task.id } ?: task
        var next = how(now)
        if (next.dueDate != now.dueDate || next.dueTime != now.dueTime) {
            next = next.copy(dueMs = TaskFields.moment(next.dueDate, next.dueTime)?.plus(offsetMs))
        }
        if (next == now) return
        putTask(next.copy(title = next.title.trim(), updatedMs = stamp(now)))
    }

    internal fun markReminderStep(task: Task, step: String, checked: Boolean) {
        val person = _me.value?.id
        if (person.isNullOrEmpty() || holdsHere(task) || !Hub.configured(app)) {
            change(task) { it.markStep(step, checked) }
        } else {
            ReminderSteps.enqueue(app, ReminderSteps.Edit(person, task.id, step, checked))
        }
    }

    fun setDone(task: Task, done: Boolean) = change(task) { it.copy(done = done) }

    fun rename(task: Task, title: String) = putTask(task.copy(title = title.trim(), updatedMs = stamp(task)))

    /** Its title and due time at once (`dueMs` by the server's clock), as one change. */
    fun editTask(task: Task, title: String, dueMs: Long?) =
        change(task) { withDue(it, dueMs).copy(title = title) }

    /** Deleted everywhere; the time of the deletion, for [restoreTask]. */
    fun deleteTask(task: Task): Long {
        val stamp = stamp(task)
        _tasks.value = _tasks.value.filter { it.id != task.id }
        // The phone's own: gone here only (still named held, so an Undo puts it back here too).
        if (task.id in heldNow().tasks) {
            publishHeld()
            keep()
            return stamp
        }
        synchronized(unsent) { unsent[task.id] = stamp; publishPendingTasks() }
        send(deletion(task.id, stamp))
        keep()
        return stamp
    }

    /** A deleted task back (undo): put again, newer than its deletion, as the hub then takes it. */
    fun restoreTask(task: Task, deletedMs: Long) = putTask(task.copy(updatedMs = stamp(task.copy(updatedMs = deletedMs))))

    private fun stamp(task: Task) = maxOf(System.currentTimeMillis() + offsetMs, task.updatedMs + 1)

    /** Lists made or renamed here that the hub has not put back yet: kept over a restart, sent again. */
    private val unsentLists = LinkedHashSet<String>()

    /**
     * A new list (`list` null) or a list renamed, here at once and at the hub when it hears (0.9.0): the phone makes
     * the id; the newer change wins. With no hub, the list lives on this phone until one is paired.
     */
    fun putList(name: String, list: TaskList? = null, spaceId: String? = null): TaskList {
        val now = System.currentTimeMillis() + offsetMs
        val next = list?.copy(name = name.trim(), updatedMs = maxOf(now, list.updatedMs + 1))
            ?: TaskList(UUID.randomUUID().toString(), name.trim(), (_lists.value.maxOfOrNull { it.position } ?: -1) + 1,
                false, now, spaceId = spaceId)
        _lists.value = (_lists.value.filter { it.id != next.id } + next).sortedBy { it.position }
        if (next.id in heldNow().lists) {
            keep()
            return next
        }
        synchronized(unsentLists) { unsentLists += next.id }
        send(TeamWire.listPut(next))
        keep()
        return next
    }

    /** Lists whose columns were changed here and not yet put back by the hub: their puts carry the columns. */
    private val unsentColumns = LinkedHashSet<String>()

    /**
     * A list's columns changed (added, renamed or deleted), here at once and at the hub when it hears; only with a
     * hub that keeps columns, and only by an owner or editor (the screens offer it only then). Tasks of a deleted
     * column move to the first column left, here as at the hub (whose task puts follow).
     */
    fun setColumns(list: TaskList, how: (List<BoardColumn>) -> List<BoardColumn>) {
        if (_capabilities.value?.boardColumns != true) return
        val now = _lists.value.firstOrNull { it.id == list.id } ?: list
        val columns = how(now.columns)
        if (now.columns == columns) return
        val next = now.copy(columns = columns, updatedMs = maxOf(System.currentTimeMillis() + offsetMs, now.updatedMs + 1))
        _lists.value = (_lists.value.filter { it.id != next.id } + next).sortedBy { it.position }
        _tasks.value = BoardColumns.reassigned(_tasks.value, next.id, columns)
        if (next.id in heldNow().lists) {
            keep()
            return
        }
        synchronized(unsentLists) {
            unsentLists += next.id
            unsentColumns += next.id
        }
        send(TeamWire.listPut(next, columns = true))
        keep()
    }

    fun addColumn(list: TaskList, name: String) =
        setColumns(list) { BoardColumns.added(it, UUID.randomUUID().toString(), name) }

    fun shiftColumn(list: TaskList, id: String, right: Boolean) {
        val current = _lists.value.firstOrNull { it.id == list.id } ?: return
        if (_capabilities.value?.boardColumns != true || !TeamWire.writableList(current, _spaces.value, false)) return
        val next = BoardColumns.shifted(current.columns, id, right)
        if (current.columns == next) return
        val first = current.columns.first().id
        // Unassigned tasks follow the first slot by default. Bind them before that slot changes.
        if (first != next.first().id) {
            _tasks.value.filter { it.listId == current.id && it.columnId == null }.forEach { task ->
                moveToColumn(task, first)
            }
        }
        setColumns(current) { BoardColumns.shifted(it, id, right) }
    }

    fun renameColumn(list: TaskList, id: String, name: String) = setColumns(list) { BoardColumns.renamed(it, id, name) }

    fun deleteColumn(list: TaskList, id: String) = setColumns(list) { BoardColumns.removed(it, id) }

    /** A task put in a column of its list. */
    fun moveToColumn(task: Task, columnId: String) = change(task) { it.copy(columnId = columnId) }

    /** The hub's lists, with this phone's changes it has not taken yet kept on top. */
    private fun mergeLists(server: List<TaskList>, roles: Map<String, String>?): List<TaskList> = synchronized(unsentLists) {
        val mine = _lists.value.filter { it.id in unsentLists &&
            (roles == null || it.spaceId == null || roles[it.spaceId] == "owner" || roles[it.spaceId] == "editor") }
        val kept = mine.filter { local -> server.none { it.id == local.id && it.updatedMs >= local.updatedMs } }
        unsentLists.retainAll(kept.map { it.id }.toSet())
        unsentColumns.retainAll(unsentLists)
        (server.filter { s -> kept.none { it.id == s.id } } + kept).sortedBy { it.position }
    }

    private fun sendUnsentLists() {
        val pending = synchronized(unsentLists) { _lists.value.filter { it.id in unsentLists } }
        val columns = synchronized(unsentLists) { unsentColumns.toSet() }
        pending.forEach { send(TeamWire.listPut(it, columns = it.id in columns)) }
        val deletions = synchronized(unsentListDeletes) { unsentListDeletes.toList() }
        deletions.forEach { (id, stamp) -> sendListDeletion(id, stamp) }
    }

    /** Lists deleted here that the hub has not confirmed: id to the deletion's stamp; kept over a restart. */
    private val unsentListDeletes = LinkedHashMap<String, Long>()

    /** This device's list deletions the hub has not answered yet: request id to list id (this line only). */
    private val listRequests = HashMap<String, String>()

    /** A list the hub kept (its own default, or not this person's to delete): for a word on screen. */
    data class ListRefusal(val listId: String, val why: TaskListOps.Refusal)

    private val _listRefused = MutableStateFlow<ListRefusal?>(null)
    val listRefused: StateFlow<ListRefusal?> = _listRefused

    fun listRefusalShown() { _listRefused.value = null }

    private fun sendListDeletion(id: String, stamp: Long) {
        val request = UUID.randomUUID().toString()
        synchronized(unsentListDeletes) { listRequests[request] = id }
        send(TaskListOps.deletion(id, stamp, request))
    }

    /**
     * A list deleted with its tasks: here at once; at the hub when it hears (offline, the deletion waits). With no
     * hub, only here. The number of tasks that went with it.
     */
    fun deleteList(list: TaskList): Int {
        val gone = TaskListOps.tasksOf(_tasks.value, list.id).size
        dropList(list.id)

        val own = synchronized(heldLock) {
            (list.id in held.lists).also { if (it) held = held.copy(lists = held.lists - list.id) }
        }
        publishHeld()
        if (!standalone() && !own) {
            val stamp = maxOf(System.currentTimeMillis() + offsetMs, list.updatedMs + 1)
            synchronized(unsentListDeletes) { unsentListDeletes[list.id] = stamp }
            sendListDeletion(list.id, stamp)
        }
        keep()
        return gone
    }

    private fun pruneTaskState() {
        val visible = _tasks.value.mapTo(hashSetOf()) { it.id }
        _comments.value = _comments.value.filterKeys { it in visible }
        planRequests.entries.removeIf { it.value.first !in visible }
        synchronized(planLock) {
            planPending = planPending.filterKeys { it in visible }
            planSnapshot = planSnapshot.filterKeys { it in visible }
        }
        publishPlans()
    }

    /** A list and its tasks gone from the phone, and their changes not sent yet with them. */
    private fun dropList(id: String) {
        _layouts.value = _layouts.value - id
        worker.execute { pendingLayouts.remove(id) }
        synchronized(unsentLists) {
            unsentLists.remove(id)
            unsentColumns.remove(id)
        }
        val store = TaskListOps.withoutList(_lists.value, _tasks.value, id)
        val gone = _tasks.value.filter { it.listId == id }.map { it.id }.toSet()
        _lists.value = store.lists
        _tasks.value = store.tasks
        if (gone.isNotEmpty()) pruneTaskState()
        if (gone.isNotEmpty()) synchronized(unsent) {
            gone.forEach { unsent.remove(it) }
            publishPendingTasks()
        }
    }

    /** The done tasks of a list deleted, as one change; given back for Undo. */
    fun clearCompleted(list: TaskList?): List<Pair<Task, Long>> {
        val all = withBuiltIn(_lists.value)
        return TaskListOps.completed(_tasks.value, list, all).map { it to deleteTask(it) }
    }

    /** The lists with the phone's own default when none is the default (as the Lists screen shows them). */
    private fun withBuiltIn(lists: List<TaskList>): List<TaskList> =
        if (lists.any { it.default }) lists else listOf(TaskList("", "", -1, true, 0)) + lists

    internal fun routine(message: JSONObject) {
        val text = message.put("t","routine").toString()
        val origin = socket ?: return // Welcome republishes the latest snapshot, not obsolete packets.
        worker.execute {
            if (socket === origin && wanted && !origin.send(text)) {
                origin.cancel()
                dropped(origin,null)
            }
        }
    }

    internal fun routineTask(id: String, title: String): Boolean {
        if (_tasks.value.any { it.id == id }) return true
        val personal = if (standalone()) null else personalRoutineList(
            _status.value == Status.Online, _me.value?.id, _lists.value, _spaces.value,
            _members.value, heldNow().lists,
        ) ?: return false
        val now = System.currentTimeMillis() + offsetMs
        putTask(Task(id,title,false,now,now,listId=personal))
        return true
    }

    private fun putTask(task: Task) {
        if (task.done) Routines.taskCompleted(app, task.id)
        if (holdsHere(task)) {
            _tasks.value = (_tasks.value.filter { it.id != task.id } + task).sortedBy { it.createdMs }
            publishHeld()
            keep()
            return
        }
        Log.i(TAG, "task out ${task.id.take(8)} at ${task.updatedMs}: ${brief(task)}")
        _tasks.value = (_tasks.value.filter { it.id != task.id } + task).sortedBy { it.createdMs }
        synchronized(unsent) { unsent[task.id] = null; publishPendingTasks() }
        send(putting(task))
        keep()
    }

    private fun deletion(id: String, stamp: Long) =
        JSONObject().put("t", "task").put("op", "delete").put("id", id).put("updated_ms", stamp)

    private fun putting(task: Task): JSONObject =
        JSONObject().put("t", "task").put("op", "put")
            .put("task", TaskFields.write(task, column = _capabilities.value?.boardColumns == true))

    /**
     * A task's files as the hub just answered (an upload's 201, a removal's 204), here at once; the hub's own put
     * follows and says the same. Never sent: files are the hub's.
     */
    fun attachments(taskId: String, how: (List<Attachment>) -> List<Attachment>) {
        _tasks.value = _tasks.value.map { if (it.id == taskId) it.copy(attachments = how(it.attachments)) else it }
        keep()
    }

    /** What the log says of a task: no title, only what the team fields hold. */
    private fun brief(t: Task) =
        "pinned=${t.pinned} tags=${t.tags.size} subtasks=${t.subtasks.size} files=${t.attachments.size} done=${t.done}"

    /** How many task changes the hub has not confirmed yet. */
    fun pending(): Int = synchronized(unsent) { unsent.size }

    /** Every unconfirmed task change, again: the hub takes each once, by its stamp. */
    private fun sendUnsent() {
        val messages = synchronized(unsent) {
            unsent.mapNotNull { (id, deletedMs) ->
                if (deletedMs != null) deletion(id, deletedMs) else _tasks.value.firstOrNull { it.id == id }?.let(::putting)
            }
        }
        messages.forEach { send(it) }
    }

    /** The hub's word on a task: the phone's change to it is confirmed once the hub has one as new. */
    private fun settle(id: String, updatedMs: Long) {
        synchronized(unsent) {
            if (TaskOutbox.settles(unsent, _tasks.value, id, updatedMs)) {
                unsent.remove(id)
                publishPendingTasks()
            }
        }
    }

    // Reading the server's JSON

    private fun devicesOf(array: JSONArray) = (0 until array.length()).map { deviceOf(array.getJSONObject(it)) }

    private fun deviceOf(json: JSONObject) = Device(
        id = json.getString("id"), name = json.optString("name"), kind = json.optString("kind"),
        battery = if (json.isNull("battery")) null else json.optInt("battery"),
        charging = json.optBoolean("charging"), online = json.optBoolean("online"),
        legacy = json.optBoolean("legacy"),
        role = json.optString("role", "owner"), platform = json.optString("platform"),
        appVersion = json.optString("app_version"), lastSeenMs = json.optLong("last_seen_ms"),
        accepts = json.optJSONArray("accepts")?.let { list -> (0 until list.length()).map { list.getString(it) } },
    )

    private fun mediaOf(json: JSONObject) = Media(
        title = json.optString("title"), artist = json.optString("artist"), app = json.optString("app"),
        playing = json.optBoolean("playing"), positionMs = json.optLong("position_ms"),
        durationMs = json.optLong("duration_ms"), atMs = json.optLong("at_ms"),
    )

    private fun timerOf(json: JSONObject): Timer {
        val config = json.optJSONObject("config") ?: JSONObject()
        return Timer(
            phase = json.optString("phase", "idle"), running = json.optBoolean("running"),
            endsAtMs = if (json.isNull("ends_at_ms")) null else json.getLong("ends_at_ms"),
            remainingMs = json.optLong("remaining_ms"), durationMs = json.optLong("duration_ms"),
            completed = json.optInt("completed_sessions"),
            config = TimerConfig(
                config.optInt("focus_minutes", 25), config.optInt("short_break_minutes", 5),
                config.optInt("long_break_minutes", 15), config.optInt("sessions_before_long_break", 4),
                config.optBoolean("auto_start_breaks", true), config.optBoolean("auto_start_focus", false),
            ),
        )
    }

    /** The hub's tasks, each read onto the phone's copy so fields the hub does not know yet stay. */
    private fun tasksOf(array: JSONArray, mine: List<Task>): List<Task> {
        val byId = mine.associateBy { it.id }
        return (0 until array.length()).map { array.getJSONObject(it) }.map { TaskFields.read(it, byId[it.optString("id")]) }
    }

    // Who's who (hub 0.10.0): this person, their spaces and everyone in them.

    private val _assistantChatReply = MutableStateFlow<JSONObject?>(null)
    internal val assistantChatReply: StateFlow<JSONObject?> = _assistantChatReply

    internal fun assistantChatRequest(operation: AssistantChatWire.Operation, text: String? = null): String? {
        val personId = _me.value?.id ?: return null
        if (_status.value != Status.Online || _capabilities.value?.assistantChat != true) return null
        val id = UUID.randomUUID().toString()
        val msg = AssistantChatWire.request(id, operation, text)?.toString() ?: return null
        worker.execute {
            // Chat requests are not persisted or retried. An OkHttp refusal means nothing entered its send queue.
            val sent = _status.value == Status.Online && _me.value?.id == personId && socket?.send(msg) == true
            if (!sent) _assistantChatReply.value = AssistantChatWire.localRefusal(id)
        }
        return id
    }

    // My day (see [Plans]). With a hub of `personal_plan` each person's own: the last `plan_list` kept on the phone
    // for that person, and choices the hub has not confirmed queued on disk and sent after the next `plan_list`.

    private val _capabilities = MutableStateFlow<TeamCapabilities?>(null)
    /** What the paired hub said it can do; null with none paired or before its first welcome. */
    val capabilities: StateFlow<TeamCapabilities?> = _capabilities
    private val _personalPlans = MutableStateFlow<Map<String, String>>(emptyMap())
    val personalPlans: StateFlow<Map<String, String>> = _personalPlans
    private val planLock = Any()
    private var planSnapshot: Map<String, String> = emptyMap()
    private var planPending: Map<String, String?> = emptyMap()
    /** The person whose snapshot [planSnapshot] is, once read from disk. */
    private var planOwner: String? = null
    private var planLoaded = false
    /** `plan_list` has come on this line: queued choices may go. */
    @Volatile private var planListed = false
    @Volatile private var planSnapshotId = ""
    /** plan_set requests on their way: request id to (task, day). */
    private val planRequests = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String?>>()

    private fun plansPrefs() = app.getSharedPreferences("plans", Context.MODE_PRIVATE)

    /** No hub and nobody: the phone keeps its tasks by itself. */
    fun standalone(): Boolean = ::app.isInitialized && !Hub.configured(app) && _me.value == null

    /** A task this phone plans on itself: no hub, and not in a space kept from one. */
    fun standalonePlan(task: Task): Boolean =
        standalone() && _lists.value.none { it.id == task.listId && it.spaceId != null }

    fun planMode(task: Task): PlanMode =
        Plans.mode(::app.isInitialized && Hub.configured(app), standalonePlan(task), _capabilities.value)

    fun plannerTask(task: Task, plans: Map<String, String> = _personalPlans.value): Task = when (planMode(task)) {
        PlanMode.Local, PlanMode.Shared -> task
        else -> TeamWire.plannerTask(task, plans, false)
    }

    /** Whether My day can take this task now (a viewer's shared plan would be dropped by the hub). */
    fun canSetPlan(task: Task): Boolean = when (planMode(task)) {
        PlanMode.Private -> true
        PlanMode.Unavailable -> false
        PlanMode.Local, PlanMode.Shared -> spaceOf(task)?.role != "viewer"
    }

    private fun readPlanChange(message: JSONObject) {
        val taskId = message.optString("task_id")
        if (taskId.isEmpty() || !message.has("day")) return
        val day = message.optString("day").takeUnless { message.isNull("day") }
        synchronized(planLock) {
            planSnapshot = if (day == null) planSnapshot - taskId else planSnapshot + (taskId to day)
        }
        publishPlans()
    }

    /** Puts a task in My day ([day] today) or takes it out (null). False when it cannot be planned now. */
    fun setPlan(task: Task, day: String?): Boolean {
        when (planMode(task)) {
            PlanMode.Local, PlanMode.Shared -> { change(task) { it.copy(planDay = day) }; return true }
            PlanMode.Unavailable -> return false
            PlanMode.Private -> Unit
        }
        synchronized(planLock) { planPending = planPending + (task.id to day) }
        publishPlans()
        if (planListed && _status.value == Status.Online) sendPlan(task.id, day)
        return true
    }

    private fun sendPlan(taskId: String, day: String?) {
        val id = UUID.randomUUID().toString()
        planRequests[id] = taskId to day
        send(JSONObject().put("t", "team").put("op", "plan_set").put("request_id", id).put("task_id", taskId)
            .put("day", day ?: JSONObject.NULL))
    }

    private fun sendPendingPlans() {
        val pending = synchronized(planLock) { planPending }
        pending.forEach { (task, day) -> sendPlan(task, day) }
    }

    /** The welcome said what the hub can do: My day follows, and choices queued before it are settled. */
    private fun welcomedCapabilities(now: TeamCapabilities) {
        val before = _capabilities.value
        _capabilities.value = now
        planListed = false
        planRequests.clear()
        loadPlans()
        when (Plans.queued(before, now)) {
            Plans.Queued.SendAfterList -> planSnapshotId = teamRequest("plan_list")
            Plans.Queued.ApplyShared -> {
                val pending = synchronized(planLock) { planPending.also { planPending = emptyMap() } }
                pending.forEach { (id, day) -> _tasks.value.firstOrNull { it.id == id }?.let { t -> change(t) { it.copy(planDay = day) } } }
            }
            Plans.Queued.Drop -> synchronized(planLock) { planPending = emptyMap() }
        }
        pruneTaskState()
    }

    /** The snapshot kept for the person now known (a person's plans are never shown to another). */
    private fun loadPlans() {
        if (!::app.isInitialized) return
        val person = _me.value?.id
        synchronized(planLock) {
            if (planLoaded && person == planOwner) return
            planLoaded = true
            planOwner = person
            val prefs = plansPrefs()
            planSnapshot = person?.let { p ->
                Plans.snapshotOf(prefs.getString("snapshot:$p", null)?.let { runCatching { JSONObject(it) }.getOrNull() })
            }.orEmpty()
            if (planPending.isEmpty()) {
                planPending = Plans.pendingOf(prefs.getString("pending", null)?.let { runCatching { JSONObject(it) }.getOrNull() })
            }
        }
    }

    /** What My day shows, kept on disk for the next start and the widget. */
    private fun publishPlans() {
        val (snapshot, pending, owner) = synchronized(planLock) { Triple(planSnapshot, planPending, planOwner) }
        _personalPlans.value = Plans.view(snapshot, pending)
        if (!::app.isInitialized) return
        plansPrefs().edit().apply {
            if (owner != null) putString("snapshot:$owner", Plans.snapshotJson(snapshot).toString())
            putString("pending", Plans.pendingJson(pending).toString())
        }.apply()
        runCatching { Widgets.refresh(app) }
    }

    /**
     * This phone left its hub or was removed there: who it was there goes (the person, their spaces, plans and
     * the hub's capabilities); the tasks and their unsent changes stay for that hub until cleared.
     */
    private fun dropIdentity() {
        if (::app.isInitialized) Routines.detach(app)
        _layouts.value = emptyMap()
        pendingLayouts.clear()
        layoutSync = false
        _me.value = null
        me = null
        reached = null
        _spaces.value = emptyList()
        _members.value = emptyList()
        _comments.value = emptyMap()
        _joins.value = emptyList()
        _devices.value = emptyList()
        _media.value = emptyMap()
        _mixers.value = emptyMap()
        _capabilities.value = null
        planListed = false
        planRequests.clear()
        synchronized(planLock) {
            planSnapshot = emptyMap()
            planPending = emptyMap()
            planOwner = null
            planLoaded = true
        }
        _personalPlans.value = emptyMap()
        if (::app.isInitialized) plansPrefs().edit().clear().apply()
        keep()
    }

    /** Disconnected here (Devices): the hub is forgotten, and the phone goes on by itself. */
    fun leave(context: Context) {
        app = context.applicationContext
        ReminderSteps.clear(app)
        Hub.forget(app, _me.value)
        worker.execute {
            dropIdentity()
            if (_status.value != Status.Online) _status.value = Status.NoServer
        }
    }

    /** How many changes kept from the previous hub would be lost by [clearPrevious]. */
    fun unsentCount(): Int = pending() + ReminderSteps.pending.value.size + synchronized(unsentLists) { unsentLists.size } +
        synchronized(unsentListDeletes) { unsentListDeletes.size }

    /** The tasks kept from a previous hub are cleared, with their unsent changes: any hub may be joined now. */
    fun clearPrevious(context: Context) {
        app = context.applicationContext
        worker.execute {
            if (Hub.configured(app)) return@execute
            synchronized(unsent) { unsent.clear(); publishPendingTasks() }
            synchronized(unsentLists) { unsentLists.clear(); unsentColumns.clear() }
            synchronized(unsentListDeletes) { unsentListDeletes.clear() }
            waiting.clear()
            // The phone's own tasks (kept on this device) were never the previous hub's: they stay.
            val own = heldNow()
            _tasks.value = _tasks.value.filter { it.id in own.tasks }
            _lists.value = _lists.value.filter { it.id in own.lists }
            dropIdentity()
            ReminderSteps.clear(app)
            Hub.clearPrevious(app)
        }
    }

    private val _teamReply = MutableStateFlow<JSONObject?>(null)
    val teamReply: StateFlow<JSONObject?> = _teamReply
    fun teamRequest(operation: String, fields: Map<String, String> = emptyMap()): String {
        val id = UUID.randomUUID().toString()
        val msg = JSONObject().put("t", "team").put("op", operation).put("request_id", id)
        fields.forEach { (key, value) -> msg.put(key, value) }
        send(msg)
        return id
    }

    private val _me = MutableStateFlow<Person?>(null)
    private val _spaces = MutableStateFlow<List<Space>>(emptyList())
    private val _members = MutableStateFlow<List<Member>>(emptyList())
    private val _comments = MutableStateFlow<Map<String, List<Comment>>>(emptyMap())
    val person: StateFlow<Person?> = _me
    val spaces: StateFlow<List<Space>> = _spaces
    val members: StateFlow<List<Member>> = _members
    /** Comments of the tasks opened lately, by task id: asked for when a task opens. */
    val comments: StateFlow<Map<String, List<Comment>>> = _comments

    private fun readPeople(json: JSONObject) {
        json.optJSONObject("me")?.let {
            // `email` present (even null): the hub takes the profile op; absent: an older hub, no Profile editing.
            val profile = it.has("email") || it.optBoolean("profile")
            val email = if (it.has("email") && !it.isNull("email")) it.optString("email").ifEmpty { null } else null
            _me.value = Person(it.optString("person_id"), it.optString("name"), email, profile)
        }
        json.optJSONArray("spaces")?.let { a -> _spaces.value = (0 until a.length()).map { spaceOf(a.getJSONObject(it)) } }
        json.optJSONArray("members")?.let { a -> _members.value = (0 until a.length()).map { memberOf(a.getJSONObject(it)) } }
    }

    private fun spaceOf(json: JSONObject) = Space(json.optString("id"), json.optString("name"), json.optString("role"))
    private fun spaceJson(s: Space) = JSONObject().put("id", s.id).put("name", s.name).put("role", s.role)
    private fun memberOf(json: JSONObject) =
        Member(json.optString("space_id"), json.optString("person_id"), json.optString("name"), json.optString("role"))
    private fun memberJson(m: Member) = JSONObject().put("space_id", m.spaceId).put("person_id", m.personId)
        .put("name", m.name).put("role", m.role)

    /** The space a task is in, by its list. */
    fun spaceOf(task: Task): Space? = TeamWire.spaceOf(task, _lists.value, _spaces.value)

    /** Everyone in a task's space who may be given it (owners and editors). */
    fun assignable(task: Task): List<Member> = TeamWire.assignable(task, _lists.value, _spaces.value, _members.value)

    /** The comments of a task, asked for again (the answer fills [comments]). */
    fun askComments(taskId: String) = send(JSONObject().put("t", "comments").put("task_id", taskId))

    fun putComment(taskId: String, text: String) {
        send(TeamWire.commentPut(UUID.randomUUID().toString(), taskId, text, System.currentTimeMillis() + offsetMs))
    }

    fun deleteComment(comment: Comment) =
        send(TeamWire.commentDelete(comment.id))

    private fun listsOf(array: JSONArray) = (0 until array.length()).map { taskListOf(array.getJSONObject(it)) }.sortedBy { it.position }

    private fun taskListOf(json: JSONObject) = TaskList(
        id = json.getString("id"), name = json.optString("name"), position = json.optInt("position"),
        default = json.optBoolean("default"), updatedMs = json.optLong("updated_ms"),
        spaceId = json.optString("space_id").takeUnless { it.isBlank() || json.isNull("space_id") },
        columns = BoardColumns.read(json.optJSONArray("columns")),
    )

    private fun listJson(list: TaskList) = JSONObject().put("id", list.id).put("name", list.name)
        .put("position", list.position).put("default", list.default).put("updated_ms", list.updatedMs)
        .put("space_id", list.spaceId ?: JSONObject.NULL)
        .put("columns", BoardColumns.json(list.columns))

    private fun sharedOf(json: JSONObject) = Shared(
        focusQuiet = json.optBoolean("focus_quiet", true), batteryLow = json.optInt("battery_low", 20),
        batteryFull = json.optInt("battery_full", 80),
        look = json.opt("look")?.takeIf { it != JSONObject.NULL }?.toString(),
    )

    private fun focusOf(json: JSONObject) = Focus(json.optLong("end_ms"), json.optInt("minutes"))

    // What was last known, kept on the phone: the screens and the timer work while the server is away.

    private fun keep() {
        if (!::app.isInitialized) return
        worker.execute {
            Alarms.sync(app, _tasks.value, offsetMs)
            // The home screen's widgets follow every change, hub or no hub.
            runCatching { Widgets.refresh(app) }
            val timer = _timer.value
            val json = JSONObject()
                .put("devices", JSONArray(_devices.value.map {
                    JSONObject().put("id", it.id).put("name", it.name).put("kind", it.kind)
                        .put("battery", it.battery ?: JSONObject.NULL).put("charging", it.charging)
                }))
                .put("tasks", JSONArray(_tasks.value.map { TaskFields.write(it).put("attachments", TaskFields.attachmentsJson(it)) }))
                .put("me", _me.value?.let {
                    JSONObject().put("person_id", it.id).put("name", it.name).put("profile", it.profile)
                        .apply { if (it.profile) put("email", it.email ?: JSONObject.NULL) }
                } ?: JSONObject.NULL)
                .put("held_tasks", JSONArray(heldNow().tasks.toList()))
                .put("held_lists", JSONArray(heldNow().lists.toList()))
                .put("held_answered", heldAnswered)
                .put("spaces", JSONArray(_spaces.value.map(::spaceJson)))
                .put("members", JSONArray(_members.value.map(::memberJson)))
                .put("lists", JSONArray(_lists.value.map(::listJson)))
                .put("layouts", JSONObject(_layouts.value.mapValues { if (it.value) "board" else "list" }))
                .put("pending_layouts", JSONObject(pendingLayouts.mapValues { if (it.value) "board" else "list" }))
                .put("layout_sync", layoutSync)
                .put("team_capabilities", _capabilities.value?.json() ?: JSONObject.NULL)
                .put("settings", JSONObject().put("focus_quiet", _shared.value.focusQuiet)
                    .put("battery_low", _shared.value.batteryLow).put("battery_full", _shared.value.batteryFull)
                    .put("look", _shared.value.look ?: JSONObject.NULL))
                .put("focus_log", JSONArray(_focusLog.value.map {
                    JSONObject().put("end_ms", it.endMs).put("minutes", it.minutes)
                }))
                .put("unsent", JSONArray(synchronized(unsent) {
                    unsent.map { (id, deletedMs) -> JSONObject().put("id", id).put("deleted_ms", deletedMs ?: JSONObject.NULL) }
                }))
                .put("unsent_lists", JSONArray(synchronized(unsentLists) { unsentLists.toList() }))
                .put("unsent_list_columns", JSONArray(synchronized(unsentLists) { unsentColumns.toList() }))
                .put("unsent_list_deletes", JSONArray(synchronized(unsentListDeletes) {
                    unsentListDeletes.map { (id, stamp) -> JSONObject().put("id", id).put("deleted_ms", stamp) }
                }))
                .put("moved", timerMovedAway)
                .put("offset", offsetMs)
            if (timer != null) {
                json.put("timer", JSONObject(TimerMath.dump(timer, System.currentTimeMillis() + offsetMs))
                    .put("running", timer.running))
            }
            app.getSharedPreferences("sync-cache", Context.MODE_PRIVATE).edit().putString("last", json.toString())
                .apply()
        }
    }

    /** Read back once a run: after that, the line and the phone's own changes are newer than the cache. */
    @Volatile private var restored = false

    private fun restore() {
        if (restored || _timer.value != null || _devices.value.isNotEmpty()) return
        restored = true
        ReminderSteps.restore(app)
        val text = app.getSharedPreferences("sync-cache", Context.MODE_PRIVATE).getString("last", null) ?: return
        try {
            val json = JSONObject(text)
            offsetMs = json.optLong("offset")
            _devices.value = devicesOf(json.getJSONArray("devices")).map { it.copy(online = false) }
            _tasks.value = tasksOf(json.getJSONArray("tasks"), emptyList())
            // Who this phone was at a hub counts only while it is paired there.
            if (Hub.configured(app)) {
                readPeople(json)
                _layouts.value = readLayouts(json.optJSONObject("layouts"))
                pendingLayouts.putAll(readLayouts(json.optJSONObject("pending_layouts")))
                layoutSync = json.optBoolean("layout_sync")
                _capabilities.value = json.optJSONObject("team_capabilities")?.let(TeamCapabilities::of)
                loadPlans()
                publishPlans()
            }
            json.optJSONArray("lists")?.let { _lists.value = listsOf(it) }
            synchronized(heldLock) {
                held = LocalTasks.Held(strings(json.optJSONArray("held_tasks")), strings(json.optJSONArray("held_lists")))
            }
            heldAnswered = json.optBoolean("held_answered", true)
            publishHeld()
            _shared.value = sharedOf(json.getJSONObject("settings"))
            val log = json.getJSONArray("focus_log")
            _focusLog.value = (0 until log.length()).map { focusOf(log.getJSONObject(it)) }
            json.optJSONObject("timer")?.let { _timer.value = timerOf(it) }
            timerMovedAway = json.optBoolean("moved")
            json.optJSONArray("unsent_lists")?.let { ids ->
                synchronized(unsentLists) { for (i in 0 until ids.length()) unsentLists += ids.getString(i) }
            }
            json.optJSONArray("unsent_list_columns")?.let { ids ->
                synchronized(unsentLists) { for (i in 0 until ids.length()) unsentColumns += ids.getString(i) }
            }
            json.optJSONArray("unsent_list_deletes")?.let { list ->
                synchronized(unsentListDeletes) {
                    for (i in 0 until list.length()) {
                        val entry = list.getJSONObject(i)
                        unsentListDeletes[entry.getString("id")] = entry.getLong("deleted_ms")
                    }
                }
            }
            json.optJSONArray("unsent")?.let { list ->
                synchronized(unsent) {
                    for (i in 0 until list.length()) {
                        val entry = list.getJSONObject(i)
                        unsent[entry.getString("id")] = if (entry.isNull("deleted_ms")) null else entry.getLong("deleted_ms")
                    }
                    publishPendingTasks()
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "cache: ${error.message}")
        }
    }

    private fun strings(array: JSONArray?): Set<String> =
        if (array == null) emptySet() else (0 until array.length()).map { array.optString(it) }.filter { it.isNotEmpty() }.toSet()

    // The phone's own tasks on joining (see [LocalTasks]).

    private val heldLock = Any()
    private var held = LocalTasks.Held()
    /** Whether "Move N tasks to the hub?" was answered (true with nothing held). */
    @Volatile private var heldAnswered = true
    private val _localAsk = MutableStateFlow(0)
    /** Tasks waiting for the question (0: nothing to ask). */
    val localAsk: StateFlow<Int> = _localAsk
    private val _localKept = MutableStateFlow(0)
    /** Tasks kept on this device only (after Keep): Devices offers to move them later. */
    val localKept: StateFlow<Int> = _localKept

    private fun heldNow(): LocalTasks.Held = synchronized(heldLock) { held }

    private fun holdsHere(task: Task): Boolean = synchronized(heldLock) {
        val stays = LocalTasks.staysHere(task.id, task.listId, held)
        if (!stays && task.id in held.tasks) held = held.copy(tasks = held.tasks - task.id)
        else if (stays && task.id !in held.tasks) held = held.copy(tasks = held.tasks + task.id)
        stays
    }

    private fun publishHeld() {
        val (now, answered) = synchronized(heldLock) { held to heldAnswered }
        val count = LocalTasks.count(_tasks.value, now)
        _localAsk.value = if (answered) 0 else count
        _localKept.value = if (answered) count else 0
    }

    /**
     * Joining: a [fresh] join (nothing kept from a hub) holds back what was made here, before the line opens, so
     * nothing goes to the hub until the person says so. Called on the joining thread, before the hub is kept.
     */
    fun holdLocal(context: Context, fresh: Boolean) {
        if (!::app.isInitialized) app = context.applicationContext
        if (!fresh) return
        synchronized(heldLock) {
            held = LocalTasks.hold(true, _tasks.value, _lists.value, held)
            heldAnswered = !LocalTasks.ask(_tasks.value, held, false)
        }
        // Nothing made here was ever at a hub: no change of it is owed to this one.
        synchronized(unsent) { unsent.clear(); publishPendingTasks() }
        synchronized(unsentLists) { unsentLists.clear(); unsentColumns.clear() }
        synchronized(unsentListDeletes) { unsentListDeletes.clear() }
        publishHeld()
        keep()
    }

    /** Move: the phone's own lists and tasks go to the hub as new ones (lists first, so tasks find them). */
    fun moveLocal() {
        val now = synchronized(heldLock) { held.also { held = LocalTasks.Held(); heldAnswered = true } }
        synchronized(unsentLists) { unsentLists += _lists.value.filter { it.id in now.lists }.map { it.id } }
        synchronized(unsent) {
            _tasks.value.filter { it.id in now.tasks }.forEach { unsent[it.id] = null }
            publishPendingTasks()
        }
        publishHeld()
        sendUnsentLists()
        sendUnsent()
        keep()
    }

    /** Keep on this device: in the phone's own lists; tasks in none go to a new one named [listName]. */
    fun keepLocal(listName: String) {
        synchronized(heldLock) {
            val (tasks, lists, next) = LocalTasks.keep(_tasks.value, _lists.value, held) {
                val now = System.currentTimeMillis() + offsetMs
                TaskList(UUID.randomUUID().toString(), listName, (_lists.value.maxOfOrNull { it.position } ?: -1) + 1, false, now)
            }
            _tasks.value = tasks
            _lists.value = lists
            held = next
            heldAnswered = true
        }
        publishHeld()
        keep()
    }

    private val _personInviteReply = MutableStateFlow<JSONObject?>(null)
    /** The hub's answer to `person_invite_create`. */
    val personInviteReply: StateFlow<JSONObject?> = _personInviteReply

    /** This person changed (here or on another device): `{"t":"me"}`, or the `me` of a `profile_result`. */
    private fun readMe(message: JSONObject) {
        val id = message.optString("person_id")
        val now = _me.value ?: return
        if (id.isNotEmpty() && id != now.id) return
        val name = message.optString("name").ifEmpty { now.name }
        val email = when {
            !message.has("email") -> now.email
            message.isNull("email") -> null
            else -> message.optString("email").ifEmpty { null }
        }
        _me.value = now.copy(name = name, email = email, profile = true)
        _members.value = _members.value.map { if (it.personId == now.id) it.copy(name = name) else it }
        keep()
    }

    /** Whether this person's name and e-mail can be changed here: the hub says `profile`, or told `me.email`. */
    fun profileEditable(): Boolean = _me.value?.profile == true || _capabilities.value?.profile == true

    /**
     * A new device came in: told to owner devices (an e-mailed code or a person invite), and on a cloud hub to every
     * device of the account (`via` `email`, `approved` or `recovery`).
     */
    data class SignedIn(val device: String, val person: String, val via: String, val platform: String = "")

    private val _signedIn = MutableStateFlow<SignedIn?>(null)
    val signedIn: StateFlow<SignedIn?> = _signedIn
    fun signedInShown() { _signedIn.value = null }

    private val _profileReply = MutableStateFlow<JSONObject?>(null)
    /** The hub's answer to [profile]. */
    val profileReply: StateFlow<JSONObject?> = _profileReply

    /** This person's name and e-mail (`""` clears it), changed at the hub; the request id, or null when it can't be. */
    fun profile(name: String?, email: String?): String? {
        if (_status.value != Status.Online || !profileEditable()) return null
        val id = UUID.randomUUID().toString()
        val message = JSONObject().put("t", "profile").put("request_id", id)
        if (name != null) message.put("name", name)
        if (email != null) message.put("email", email)
        send(message)
        return id
    }

    /** A team op with fields of any JSON kind (null leaves a field out). */
    fun teamRequestJson(operation: String, fields: Map<String, Any?>): String {
        val id = UUID.randomUUID().toString()
        val msg = JSONObject().put("t", "team").put("op", operation).put("request_id", id)
        fields.forEach { (key, value) -> if (value != null) msg.put(key, value) }
        send(msg)
        return id
    }

    /** For the screens' clocks: time since boot, ticking. */
    fun uptime() = SystemClock.elapsedRealtime()
}
