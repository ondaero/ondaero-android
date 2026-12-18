// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ondaero.android.ui.LookStore
import com.ondaero.android.ui.QuickAction
import java.text.DateFormat
import java.util.Date

/**
 * Ondaero in the system's own places (no imitation of them): the ongoing notification with the timer and the
 * music playing elsewhere and the person's quick actions, a notification as a timer phase ends, and the Quick
 * Settings tiles.
 */
object Shade {
    const val CHANNEL = "ondaero"
    const val PHASE_CHANNEL = "phase"
    const val NOTE_CHANNEL = "notes"
    const val SHARE_CHANNEL = "shared"
    const val DEVICES_CHANNEL = "devices"
    const val NOTE_ID = 1
    private const val PHASE_ID = 3
    const val TASK_KEY = "task"

    const val ACTION_TIMER = "com.ondaero.android.TIMER"
    const val ACTION_SKIP = "com.ondaero.android.SKIP"
    const val ACTION_MUSIC = "com.ondaero.android.MUSIC"
    const val ACTION_NEXT = "com.ondaero.android.NEXT"
    const val ACTION_TASK = "com.ondaero.android.TASK"

    fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_shade), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.channel_shade_about)
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(PHASE_CHANNEL, context.getString(R.string.channel_phase), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_phase_about)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(NOTE_CHANNEL, context.getString(R.string.channel_notes), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_notes_about)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(SHARE_CHANNEL, context.getString(R.string.channel_shared), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_shared_about)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(DEVICES_CHANNEL, context.getString(R.string.channel_devices),
                NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_devices_about)
            }
        )
    }

    /** A device asks to join: its name, the number it shows, and Allow / Deny right in the note. */
    fun joinAsk(context: Context, request: Sync.JoinRequest) {
        fun answer(allow: Boolean) = PendingIntent.getBroadcast(
            context, request.id.hashCode() * 2 + if (allow) 1 else 0,
            Intent(context, JoinReceiver::class.java).setAction(if (allow) JoinReceiver.ALLOW else JoinReceiver.DENY)
                .putExtra(JoinReceiver.ID, request.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Opens the app, where the join dialog (with "Whose device is it?") is shown over any screen.
        val review = PendingIntent.getActivity(context, request.id.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val check = request.check.chunked(3).joinToString(" ")
        val text = context.getString(R.string.join_text, check)
        val builder = Notification.Builder(context, DEVICES_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.join_title, request.name))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            // A quick Deny; Allow only in the app, where the person also says whose device it is.
            .addAction(Notification.Action.Builder(null, context.getString(R.string.join_deny), answer(false)).build())
            .addAction(Notification.Action.Builder(null, context.getString(R.string.join_review), review).build())
        try {
            context.getSystemService(NotificationManager::class.java).notify(joinTag(request.id), 1, builder.build())
        } catch (_: SecurityException) {
            // Notifications not allowed: the app shows it when opened.
        }
    }

    /** A new sign-in to this phone's Ondaero account: the device, and how it came in (a recovery stands out). */
    fun signedIn(context: Context, news: Sync.SignedIn) {
        val device = if (news.platform.isEmpty()) news.device else "${news.device} (${news.platform})"
        val text = context.getString(if (news.via == "recovery") R.string.account_signed_in_recovery
            else R.string.account_signed_in_text, device)
        note(context, context.getString(R.string.account_signed_in_title), text, DEVICES_CHANNEL)
    }

    fun cancelJoin(context: Context, id: String) {
        context.getSystemService(NotificationManager::class.java).cancel(joinTag(id), 1)
    }

    private fun joinTag(id: String) = "join:$id"

    /** The song another device plays, the one told last: (device id, its name, the song). */
    fun remoteSong(context: Context? = null): Triple<String, String, Sync.Media>? {
        val other = context?.getString(R.string.shade_other_device).orEmpty()
        val names = Sync.devices.value.associate { it.id to it.name }
        return Sync.media.value.entries
            .filter { it.key != Sync.me }
            .maxByOrNull { (if (it.value.playing) 1L shl 50 else 0L) + it.value.atMs }
            ?.let { Triple(it.key, names[it.key] ?: other, it.value) }
    }

    /** The ongoing notification, as things stand. */
    fun ongoing(context: Context, status: Sync.Status): Notification {
        val look = LookStore.load(context)
        val timer = Sync.timer.value?.takeIf { look.notifyTimer && it.phase != "idle" }
        val song = remoteSong(context)?.takeIf { look.notifyMusic }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_STATUS)
            .setColor(0xFF0A84FF.toInt())
        val music = song?.let { (_, where, media) ->
            "${if (media.playing) "♪" else "❚❚"} ${media.title}${if (media.artist.isNotEmpty()) " — ${media.artist}" else ""} · $where"
        }
        when {
            timer != null -> {
                val name = phaseName(context, timer.phase)
                if (timer.running && timer.endsAtMs != null) {
                    // The system counts down by itself: no update each second.
                    builder.setContentTitle(name)
                        .setUsesChronometer(true)
                        .setChronometerCountDown(true)
                        .setWhen(timer.endsAtMs - Sync.offsetMs)
                        .setShowWhen(true)
                    builder.setSubText(context.getString(R.string.shade_timer_until,
                        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timer.endsAtMs - Sync.offsetMs))))
                } else {
                    builder.setContentTitle(context.getString(R.string.shade_timer_paused, name))
                        .setSubText(context.getString(R.string.shade_timer_left, clock(timer.remainingMs)))
                }
                builder.setContentText(music ?: context.getString(R.string.shade_timer_shared))
            }
            music != null -> builder.setContentTitle(song.third.title)
                .setContentText(context.getString(R.string.shade_music_on, song.third.artist.ifEmpty { song.third.app }, song.second))
            else -> builder.setContentTitle(statusWords(context, status))
                .setContentText(devicesWords(context))
        }
        if (timer?.running == true && timer.endsAtMs != null) {
            // A Live Update (Android 16+): the countdown as a chip in the status bar and on the lock screen. Only while
            // a phase runs, as the system asks of them.
            builder.setStyle(Notification.BigTextStyle().bigText(music ?: context.getString(R.string.shade_timer_shared)))
            builder.addExtras(android.os.Bundle().apply {
                putBoolean("android.requestPromotedOngoing", true)
                putString("android.shortCriticalText", shortName(context, timer.phase))
            })
        }
        // The lock screen shows the timer, not what plays.
        builder.setVisibility(Notification.VISIBILITY_PRIVATE)
        builder.setPublicVersion(
            Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(timer?.let { phaseName(context, it.phase) } ?: "Ondaero")
                .apply {
                    if (timer?.running == true && timer.endsAtMs != null) {
                        setUsesChronometer(true).setChronometerCountDown(true).setWhen(timer.endsAtMs - Sync.offsetMs)
                            .setShowWhen(true)
                    }
                }
                .build()
        )
        // While the timer is under way, its own buttons come first (pause or resume, skip), then the person's others.
        val chosen = look.actions.sortedBy { it.ordinal }
        val order = if (timer != null) listOf(QuickAction.Timer, QuickAction.Skip) + (chosen - QuickAction.Timer - QuickAction.Skip)
        else chosen
        for (action in order) {
            val built = action(context, action, Sync.timer.value, song?.third) ?: continue
            builder.addAction(built)
            if (builder.build().actions.size >= 3) break
        }
        return builder.build()
    }

    private fun action(context: Context, action: QuickAction, timer: Sync.Timer?, song: Sync.Media?): Notification.Action? {
        fun pending(name: String, code: Int, mutable: Boolean = false) = PendingIntent.getBroadcast(
            context, code, Intent(context, ShadeReceiver::class.java).setAction(name),
            if (mutable) PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            else PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun icon(id: Int) = Icon.createWithResource(context, id)
        return when (action) {
            QuickAction.Timer -> Notification.Action.Builder(
                icon(if (timer?.running == true) R.drawable.ic_pause else R.drawable.ic_play),
                context.getString(when {
                    timer?.running == true -> R.string.timer_pause
                    timer == null || timer.phase == "idle" -> R.string.timer_start
                    else -> R.string.timer_resume
                }), pending(ACTION_TIMER, 10),
            ).build()
            QuickAction.Skip -> timer?.takeIf { it.phase != "idle" }?.let {
                Notification.Action.Builder(icon(R.drawable.ic_skip), context.getString(R.string.timer_skip), pending(ACTION_SKIP, 11)).build()
            }
            QuickAction.Music -> song?.let {
                Notification.Action.Builder(icon(if (it.playing) R.drawable.ic_pause else R.drawable.ic_play),
                    context.getString(if (it.playing) R.string.shade_music_pause else R.string.shade_music_play), pending(ACTION_MUSIC, 12)).build()
            }
            QuickAction.Next -> song?.let {
                Notification.Action.Builder(icon(R.drawable.ic_skip), context.getString(R.string.shade_music_next), pending(ACTION_NEXT, 13)).build()
            }
            QuickAction.Task -> Notification.Action.Builder(icon(R.drawable.ic_add), context.getString(R.string.shade_task),
                pending(ACTION_TASK, 14, mutable = true))
                .addRemoteInput(RemoteInput.Builder(TASK_KEY).setLabel(context.getString(R.string.shade_task_new)).build())
                .setAllowGeneratedReplies(false)
                .build()
        }
    }

    /** A phase of the timer has ended. */
    fun phaseEnded(context: Context, finished: String, next: Sync.Timer) {
        if (!LookStore.load(context).phaseAlerts) return
        val title = context.getString(if (finished == "focus") R.string.phase_ended_focus else R.string.phase_ended_break)
        val text = when {
            next.running -> context.getString(R.string.phase_ended_running, phaseName(context, next.phase))
            next.phase == "idle" -> context.getString(R.string.phase_ended_stopped)
            else -> context.getString(R.string.phase_ended_next, phaseName(context, next.phase))
        }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(context, PHASE_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (!next.running && next.phase != "idle") {
            builder.addAction(Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_play),
                context.getString(R.string.timer_start),
                PendingIntent.getBroadcast(context, 20, Intent(context, ShadeReceiver::class.java).setAction(ACTION_TIMER),
                    PendingIntent.FLAG_IMMUTABLE)).build())
        }
        try {
            context.getSystemService(NotificationManager::class.java).notify(PHASE_ID, builder.build())
        } catch (error: SecurityException) {
            // Notifications not allowed.
        }
    }

    /** The notes of the phone's own channel put away (the service starting: what was told before is old). */
    fun clearNotes(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.notification.channelId == NOTE_CHANNEL }.forEach { manager.cancel(it.id) }
    }

    /** A note for the phone itself: a reminder, another device's battery, what came from a computer. */
    fun note(context: Context, title: String, text: String, channel: String = NOTE_CHANNEL, tap: PendingIntent? = null) {
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(tap ?: PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE))
        try {
            context.getSystemService(NotificationManager::class.java)
                // The same words replace the note before, never pile up.
                .notify(1000 + ("$title\u001f$text".hashCode() and 0xFFFFF), builder.build())
        } catch (error: SecurityException) {
            // Notifications not allowed.
        }
    }

    private fun shortName(context: Context, phase: String) = when (phase) {
        "focus" -> context.getString(R.string.phase_focus)
        "long_break", "short_break" -> context.getString(R.string.phase_rest)
        else -> "Ondaero"
    }

    fun phaseName(context: Context, phase: String): String = context.getString(com.ondaero.android.ui.phaseText(phase))

    private fun clock(ms: Long): String {
        val seconds = (ms + 999) / 1000
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    private fun statusWords(context: Context, status: Sync.Status) = context.getString(
        when (status) {
            Sync.Status.Online -> R.string.shade_online
            Sync.Status.Connecting -> R.string.shade_connecting
            Sync.Status.NoServer -> R.string.shade_no_server
            Sync.Status.Refused -> R.string.shade_refused
            Sync.Status.Removed -> R.string.shade_removed
            Sync.Status.Off -> R.string.shade_off
        }
    )

    private fun devicesWords(context: Context): String {
        val online = Sync.devices.value.filter { it.online && it.id != Sync.me }.map { it.name }
        return if (online.isEmpty()) context.getString(R.string.shade_no_devices) else online.joinToString(" · ")
    }

    /** What a quick action asks, wherever it was pressed (the notification, a tile). */
    fun act(context: Context, action: String, task: String? = null) {
        if (Sync.status.value != Sync.Status.Online) LinkService.start(context)
        when (action) {
            ACTION_TIMER -> Sync.timer(if (Sync.timer.value?.running == true) "pause" else "start")
            ACTION_SKIP -> Sync.timer("skip")
            ACTION_MUSIC -> remoteSong()?.let { Sync.command(it.first, "media", mapOf("action" to "play_pause")) }
            ACTION_NEXT -> remoteSong()?.let { Sync.command(it.first, "media", mapOf("action" to "next")) }
            ACTION_TASK -> if (!task.isNullOrBlank()) Sync.addTask(task)
        }
    }
}

/** The notification's buttons. */
class ShadeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Sync.warm(context)
        if (intent.action == Widgets.ACTION_TOGGLE_TASK) {
            Sync.warm(context)
            if (Sync.status.value != Sync.Status.Online && Hub.configured(context)) LinkService.start(context)
            val id = intent.getStringExtra(Widgets.EXTRA_TASK)
            Sync.tasks.value.firstOrNull { it.id == id }?.let { Sync.setDone(it, true) }
            Widgets.refresh(context)
            return
        }
        val task = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Shade.TASK_KEY)?.toString()
        Shade.act(context, intent.action ?: return, task)
        Widgets.refresh(context)
        // The reply field put back, the notification as it now is.
        LinkService.instance?.refresh()
    }
}

/** The Quick Settings tiles, told to look again. */
object Tiles {
    /** The system's own offer to add a tile to the panel (Android 13+). */
    fun offer(context: Context, timer: Boolean) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
        val bar = context.getSystemService(android.app.StatusBarManager::class.java)
        val (tile, label, icon) = if (timer) Triple(TimerTile::class.java, context.getString(R.string.tile_timer), R.drawable.ic_timer)
        else Triple(MusicTile::class.java, context.getString(R.string.tile_music), R.drawable.ic_music)
        bar.requestAddTileService(ComponentName(context, tile), label, Icon.createWithResource(context, icon),
            context.mainExecutor) { }
    }

    fun refresh(context: Context) {
        for (tile in listOf(TimerTile::class.java, MusicTile::class.java)) {
            try {
                TileService.requestListeningState(context, ComponentName(context, tile))
            } catch (error: Exception) {
                // Not added to the panel.
            }
        }
    }
}

/** The shared timer: start and pause from the panel; when it ends, by the clock. */
class TimerTile : TileService() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Language.wrap(newBase))

    override fun onStartListening() {
        val tile = qsTile ?: return
        val timer = Sync.timer.value
        tile.icon = Icon.createWithResource(this, R.drawable.ic_timer)
        when {
            timer == null || Sync.status.value != Sync.Status.Online && timer.phase == "idle" -> {
                tile.label = getString(R.string.phase_idle)
                tile.subtitle = getString(if (timer == null) R.string.tile_no_link else R.string.tile_not_started)
                tile.state = Tile.STATE_INACTIVE
            }
            timer.running && timer.endsAtMs != null -> {
                tile.label = Shade.phaseName(this, timer.phase)
                tile.subtitle = getString(R.string.shade_timer_until,
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timer.endsAtMs - Sync.offsetMs)))
                tile.state = Tile.STATE_ACTIVE
            }
            timer.phase == "idle" -> {
                tile.label = getString(R.string.phase_idle)
                tile.subtitle = getString(R.string.tile_focus_min, timer.config.focus)
                tile.state = Tile.STATE_INACTIVE
            }
            else -> {
                tile.label = Shade.phaseName(this, timer.phase)
                tile.subtitle = getString(R.string.timer_paused)
                tile.state = Tile.STATE_INACTIVE
            }
        }
        tile.updateTile()
    }

    override fun onClick() {
        Shade.act(this, Shade.ACTION_TIMER)
    }
}

/** What plays on another device: play and pause from the panel. */
class MusicTile : TileService() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Language.wrap(newBase))

    override fun onStartListening() {
        val tile = qsTile ?: return
        val song = Shade.remoteSong(this)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_music)
        if (song == null) {
            tile.label = getString(R.string.tile_music)
            tile.subtitle = getString(R.string.tile_music_none)
            tile.state = Tile.STATE_UNAVAILABLE
        } else {
            tile.label = song.third.title
            tile.subtitle = getString(R.string.tile_music_on, song.second)
            tile.state = if (song.third.playing) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }

    override fun onClick() {
        Shade.act(this, Shade.ACTION_MUSIC)
    }
}
