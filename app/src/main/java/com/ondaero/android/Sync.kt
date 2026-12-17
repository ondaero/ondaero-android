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
    )

    data class Subtask(val id: String, val title: String, val done: Boolean, val position: Int)

    data class Attachment(val id: String, val name: String, val size: Long, val mime: String, val createdMs: Long, val by: String)

    /** A space of tasks (personal or shared) and this person's role in it: owner, editor or viewer. */
    data class Space(val id: String, val name: String, val role: String)

    data class Member(val spaceId: String, val personId: String, val name: String, val role: String)

    data class Person(val id: String, val name: String)

    data class Comment(
        val id: String, val taskId: String, val text: String, val by: String, val byName: String,
        val createdMs: Long, val updatedMs: Long,
    )

    /** A list of tasks at the hub; each person has one `default` list. */
    data class TaskList(val id: String, val name: String, val position: Int, val default: Boolean, val updatedMs: Long, val spaceId: String? = null)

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
    /** Devices asking to join, waiting for this owner's yes or no. */
    val joins: StateFlow<List<JoinRequest>> = _joins

    /** A device asks to join: told so the phone can ask the person even when the app is closed. */
    @Volatile var onJoin: ((JoinRequest) -> Unit)? = null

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
    private var socket: WebSocket? = null
    private var wanted = false
    private var next = 0
    private lateinit var app: Context
    /** Changes made while away (tasks, the timer): sent once back. */
    private val waiting = ArrayDeque<String>()
    /** Task changes the hub has not confirmed (see [TaskOutbox]): kept with the cache, sent whenever the line is up. */
    private val unsent = LinkedHashMap<String, Long?>()

    /** What was last known, read back (for a widget drawn before the line is up). */
    fun warm(context: Context) {
        if (!::app.isInitialized) app = context.applicationContext
        restore()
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
        // Paired: only the hub's own certificate. Moving from the first version: the one seen now, kept once this
        // phone's own token opened the line and the hub named the same certificate (welcome.tls).
        val linePin = Trust.Pin(Hub.fingerprint(app).ifEmpty { null })
        pin = linePin
        val client = Trust.client(linePin, builder())
        if (Hub.deviceToken(app).isEmpty() && !Hub.register(app, client, address)) {
            _status.value = Status.Refused
            later(wait())
            return
        }
        val url = address.replaceFirst("https", "wss") + "/v1/ws"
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
            if (code == 401 || code == 4001) {
                // The hub no longer knows this phone: it was removed there. It does not come back by itself.
                Hub.prefs(app).edit().remove("device_token").apply()
                if (Hub.setupToken(app).length < 16) {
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
                synchronized(unsent) {
                    val (tasks, still) = TaskOutbox.merge(tasksOf(message.getJSONArray("tasks"), _tasks.value), _tasks.value, unsent)
                    _tasks.value = tasks
                    unsent.clear()
                    unsent.putAll(still)
                }
                message.optJSONArray("lists")?.let { _lists.value = mergeLists(listsOf(it)) }
                readPeople(message)
                sendUnsentLists()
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
                        if (data.optString("code") == "reminder" && task.isNotEmpty()) Alarms.show(app, task, title, text)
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
                        if (mine == null || list.updatedMs >= mine.updatedMs) unsentLists.remove(list.id)
                    }
                    _lists.value = (_lists.value.filter { it.id != list.id } + list).sortedBy { it.position }
                } else {
                    _lists.value = _lists.value.filter { it.id != message.optString("id") }
                }
                keep()
            }
            "task" -> {
                if (message.getString("op") == "delete") {
                    settle(message.getString("id"), message.optLong("updated_ms"))
                    _tasks.value = _tasks.value.filter { it.id != message.getString("id") }
                } else {
                    val json = message.getJSONObject("task")
                    val mine = _tasks.value.firstOrNull { it.id == json.optString("id") }
                    val task = TaskFields.read(json, mine)
                    settle(task.id, task.updatedMs)
                    // An older version (the echo of an earlier put, say) never undoes a change the hub has not had yet.
                    val waiting = synchronized(unsent) { unsent.containsKey(task.id) }
                    if (!(waiting && mine != null && mine.updatedMs > task.updatedMs)) {
                        val kept = _tasks.value.filter { it.id != task.id }
                        _tasks.value = (kept + task).sortedBy { it.createdMs }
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
                val from = sender?.name ?: "компьютера"
                val args = (message.optJSONObject("args") ?: JSONObject()).put("_from", from)
                onCommand?.invoke(name, args)
            }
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
                        _lists.value = _lists.value.filter { it.spaceId != space }
                        _tasks.value = _tasks.value.filter { it.listId !in gone }
                        _spaces.value = _spaces.value.filter { it.id != space }
                        _members.value = _members.value.filter { it.spaceId != space }
                    }
                }
                keep()
            }
            "comment" -> {
                if (message.optString("op") == "put") {
                    message.optJSONObject("comment")?.let { c ->
                        val comment = commentOf(c)
                        val was = _comments.value[comment.taskId].orEmpty()
                        _comments.value = _comments.value + (comment.taskId to
                            (was.filter { it.id != comment.id } + comment).sortedBy { it.createdMs })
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
                _comments.value = _comments.value + (task to (0 until items.length()).map { commentOf(items.getJSONObject(it)) })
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
            .put("app_version", Hub.appVersion(app)).put("accepts", accepts))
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
    ): Task {
        val now = System.currentTimeMillis() + offsetMs
        val task = Task(
            UUID.randomUUID().toString(), title.trim(), false, now, now,
            dueMs = TaskFields.moment(dueDate, dueTime)?.plus(offsetMs), listId = listId,
            dueDate = dueDate, dueTime = dueTime, planDay = planDay,
        )
        putTask(task)
        return task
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

    fun setDone(task: Task, done: Boolean) = putTask(task.copy(done = done, updatedMs = stamp(task)))

    fun rename(task: Task, title: String) = putTask(task.copy(title = title.trim(), updatedMs = stamp(task)))

    /** Its title and due time at once (`dueMs` by the server's clock), as one change. */
    fun editTask(task: Task, title: String, dueMs: Long?) =
        change(task) { withDue(it, dueMs).copy(title = title) }

    /** Deleted everywhere; the time of the deletion, for [restoreTask]. */
    fun deleteTask(task: Task): Long {
        val stamp = stamp(task)
        _tasks.value = _tasks.value.filter { it.id != task.id }
        synchronized(unsent) { unsent[task.id] = stamp }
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
    fun putList(name: String, list: TaskList? = null): TaskList {
        val now = System.currentTimeMillis() + offsetMs
        val next = list?.copy(name = name.trim(), updatedMs = maxOf(now, list.updatedMs + 1))
            ?: TaskList(UUID.randomUUID().toString(), name.trim(), (_lists.value.maxOfOrNull { it.position } ?: -1) + 1,
                false, now)
        _lists.value = (_lists.value.filter { it.id != next.id } + next).sortedBy { it.position }
        synchronized(unsentLists) { unsentLists += next.id }
        send(listPut(next))
        keep()
        return next
    }

    private fun listPut(list: TaskList) = JSONObject().put("t", "list").put("op", "put").put("list",
        JSONObject().put("id", list.id).put("name", list.name).put("position", list.position)
            .put("updated_ms", list.updatedMs))

    /** The hub's lists, with this phone's changes it has not taken yet kept on top. */
    private fun mergeLists(server: List<TaskList>): List<TaskList> = synchronized(unsentLists) {
        val mine = _lists.value.filter { it.id in unsentLists }
        val kept = mine.filter { local -> server.none { it.id == local.id && it.updatedMs >= local.updatedMs } }
        unsentLists.retainAll(kept.map { it.id }.toSet())
        (server.filter { s -> kept.none { it.id == s.id } } + kept).sortedBy { it.position }
    }

    private fun sendUnsentLists() {
        val pending = synchronized(unsentLists) { _lists.value.filter { it.id in unsentLists } }
        pending.forEach { send(listPut(it)) }
    }

    private fun putTask(task: Task) {
        _tasks.value = (_tasks.value.filter { it.id != task.id } + task).sortedBy { it.createdMs }
        synchronized(unsent) { unsent[task.id] = null }
        send(putting(task))
        keep()
    }

    private fun deletion(id: String, stamp: Long) =
        JSONObject().put("t", "task").put("op", "delete").put("id", id).put("updated_ms", stamp)

    private fun putting(task: Task): JSONObject =
        JSONObject().put("t", "task").put("op", "put").put("task", TaskFields.write(task))

    /**
     * A task's files as the hub just answered (an upload's 201, a removal's 204), here at once; the hub's own put
     * follows and says the same. Never sent: files are the hub's.
     */
    fun attachments(taskId: String, how: (List<Attachment>) -> List<Attachment>) {
        _tasks.value = _tasks.value.map { if (it.id == taskId) it.copy(attachments = how(it.attachments)) else it }
        keep()
    }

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
            if (TaskOutbox.settles(unsent, _tasks.value, id, updatedMs)) unsent.remove(id)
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
        json.optJSONObject("me")?.let { _me.value = Person(it.optString("person_id"), it.optString("name")) }
        json.optJSONArray("spaces")?.let { a -> _spaces.value = (0 until a.length()).map { spaceOf(a.getJSONObject(it)) } }
        json.optJSONArray("members")?.let { a -> _members.value = (0 until a.length()).map { memberOf(a.getJSONObject(it)) } }
    }

    private fun spaceOf(json: JSONObject) = Space(json.optString("id"), json.optString("name"), json.optString("role"))
    private fun spaceJson(s: Space) = JSONObject().put("id", s.id).put("name", s.name).put("role", s.role)
    private fun memberOf(json: JSONObject) =
        Member(json.optString("space_id"), json.optString("person_id"), json.optString("name"), json.optString("role"))
    private fun memberJson(m: Member) = JSONObject().put("space_id", m.spaceId).put("person_id", m.personId)
        .put("name", m.name).put("role", m.role)
    private fun commentOf(json: JSONObject) = Comment(
        json.optString("id"), json.optString("task_id"), json.optString("text"), json.optString("by"),
        json.optString("by_name"), json.optLong("created_ms"), json.optLong("updated_ms"),
    )

    /** The space a task is in, by its list. */
    fun spaceOf(task: Task): Space? {
        val list = _lists.value.firstOrNull { it.id == task.listId } ?: _lists.value.firstOrNull { it.default }
        return _spaces.value.firstOrNull { it.id == list?.spaceId }
    }

    /** Everyone in a task's space who may be given it (owners and editors). */
    fun assignable(task: Task): List<Member> {
        val space = spaceOf(task) ?: return emptyList()
        return _members.value.filter { it.spaceId == space.id && it.role != "viewer" }
    }

    /** The comments of a task, asked for again (the answer fills [comments]). */
    fun askComments(taskId: String) = send(JSONObject().put("t", "comments").put("task_id", taskId))

    fun putComment(taskId: String, text: String) {
        val now = System.currentTimeMillis() + offsetMs
        send(JSONObject().put("t", "comment").put("op", "put").put("comment", JSONObject()
            .put("id", UUID.randomUUID().toString()).put("task_id", taskId).put("text", text.trim())
            .put("created_ms", now).put("updated_ms", now)))
    }

    fun deleteComment(comment: Comment) =
        send(JSONObject().put("t", "comment").put("op", "delete").put("id", comment.id))

    private fun listsOf(array: JSONArray) = (0 until array.length()).map { taskListOf(array.getJSONObject(it)) }.sortedBy { it.position }

    private fun taskListOf(json: JSONObject) = TaskList(
        id = json.getString("id"), name = json.optString("name"), position = json.optInt("position"),
        default = json.optBoolean("default"), updatedMs = json.optLong("updated_ms"),
        spaceId = json.optString("space_id").ifEmpty { null },
    )

    private fun listJson(list: TaskList) = JSONObject().put("id", list.id).put("name", list.name)
        .put("position", list.position).put("default", list.default).put("updated_ms", list.updatedMs)
        .put("space_id", list.spaceId ?: JSONObject.NULL)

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
                .put("me", _me.value?.let { JSONObject().put("person_id", it.id).put("name", it.name) } ?: JSONObject.NULL)
                .put("spaces", JSONArray(_spaces.value.map(::spaceJson)))
                .put("members", JSONArray(_members.value.map(::memberJson)))
                .put("lists", JSONArray(_lists.value.map(::listJson)))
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
        val text = app.getSharedPreferences("sync-cache", Context.MODE_PRIVATE).getString("last", null) ?: return
        try {
            val json = JSONObject(text)
            offsetMs = json.optLong("offset")
            _devices.value = devicesOf(json.getJSONArray("devices")).map { it.copy(online = false) }
            _tasks.value = tasksOf(json.getJSONArray("tasks"), emptyList())
            readPeople(json)
            json.optJSONArray("lists")?.let { _lists.value = listsOf(it) }
            _shared.value = sharedOf(json.getJSONObject("settings"))
            val log = json.getJSONArray("focus_log")
            _focusLog.value = (0 until log.length()).map { focusOf(log.getJSONObject(it)) }
            json.optJSONObject("timer")?.let { _timer.value = timerOf(it) }
            timerMovedAway = json.optBoolean("moved")
            json.optJSONArray("unsent_lists")?.let { ids ->
                synchronized(unsentLists) { for (i in 0 until ids.length()) unsentLists += ids.getString(i) }
            }
            json.optJSONArray("unsent")?.let { list ->
                synchronized(unsent) {
                    for (i in 0 until list.length()) {
                        val entry = list.getJSONObject(i)
                        unsent[entry.getString("id")] = if (entry.isNull("deleted_ms")) null else entry.getLong("deleted_ms")
                    }
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "cache: ${error.message}")
        }
    }

    /** For the screens' clocks: time since boot, ticking. */
    fun uptime() = SystemClock.elapsedRealtime()
}
