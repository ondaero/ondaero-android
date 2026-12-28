// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.*
import android.content.*
import android.net.Uri
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

// Keep explicit PendingIntents out of the receiver with system-only time filters.
class RoutineTimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
            Sync.warm(context)
            Routines.update(context)
        }
    }
}

class RoutineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Sync.warm(context)
        Routines.update(context, intent.action.orEmpty(), intent.getStringExtra("key").orEmpty())
    }
}

/** Android is the one writer and alarm clock. One alarm for the earliest transition,
 * immutable action intents bound to the exact cycle and checklist item. */
internal object Routines {
    const val CHANNEL = "personal-routine-v1"
    private val main = Handler(Looper.getMainLooper())
    val view = MutableStateFlow("")
    val peers = MutableStateFlow(emptySet<String>())
    val busy = MutableStateFlow(false)
    private var supported = false
    // Reconcile after a user action even if the socket is replaced while writing.
    // Read the current ledger on every attempt, never replay a stale snapshot.
    private val reconcile = object : Runnable {
        override fun run() {
            val c = LinkService.instance ?: return
            if (supported && Sync.status.value == Sync.Status.Online && read(c).enabled) update(c,"pull")
        }
    }
    private fun prefs(c: Context) = c.getSharedPreferences("personal-routine-v1", Context.MODE_PRIVATE)
    fun read(c: Context) = RoutinePlan(JSONObject(prefs(c).getString("plan","{}") ?: "{}"))
    private fun JSONObject.ids() = optJSONArray("peers")?.let { a ->
        (0 until a.length()).map { a.getString(it) }.toSet()
    }.orEmpty()

    fun welcome(c: Context, info: JSONObject?) {
        main.post {
            val owner=Sync.person.value?.id.orEmpty()
            val store=prefs(c)
            if (owner.isNotEmpty() && !store.contains("plan")) {
                store.getString("paused:$owner",null)?.let { raw ->
                    store.edit().putString("plan",raw).remove("paused:$owner").apply()
                    view.value=raw
                }
            }
            supported = info != null
            peers.value = info?.ids().orEmpty()
            busy.value = info?.optBoolean("busy") == true
            if (info?.optBoolean("active")==true && !read(c).enabled) clearRoute()
            update(c,"pull")
        }
    }
    fun incoming(c: Context, e: JSONObject) {
        main.post {
            if (e.optString("t")=="routine_busy") busy.value=true
            else update(c,"remote",event=e)
        }
    }
    fun taskCompleted(c: Context, id: String) {
        main.post { if (prefs(c).getString("plan",null)?.contains(id)==true) update(c) }
    }
    fun detach(c: Context) {
        main.post {
            supported=false
            busy.value=false
            peers.value=emptySet()
            update(c,"detach")
        }
    }
    fun current(c: Context, item: Occurrence): Boolean {
        val now = System.currentTimeMillis()
        val p = read(c)
        return !p.data.optBoolean("nap") && p.timeline(now).any {
            it.open && it.key == item.key && it.at == item.at && now >= it.at
        }
    }

    private fun cancel(manager: NotificationManager, key: String) {
        manager.cancel(key,821)
        ReminderCards.remove("routine:"+key)
    }

    private fun clearRoute() = Sync.routine(JSONObject().put("op","clear"))
    private fun intent(c: Context, op: String, key: String) = PendingIntent.getBroadcast(c,0,
        Intent(c,RoutineReceiver::class.java).setAction(op).putExtra("key",key)
            .setData(Uri.Builder().scheme("ondaero-routine").authority("local").appendPath(key).build()),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun permitted(c: Context): Boolean {
        val m=c.getSystemService(NotificationManager::class.java)
        return m.areNotificationsEnabled() && m.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }
    private fun post(c: Context, tag: String, key: String, title: String, actions: List<Pair<String,Int>>): Boolean {
        val local=Language.wrap(c)
        val m=c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(CHANNEL,local.getString(R.string.rt_title),NotificationManager.IMPORTANCE_HIGH))
        if (!permitted(c)) return false
        val open=PendingIntent.getActivity(c,821,Intent(c,MainActivity::class.java)
            .setAction("com.ondaero.android.ROUTINE").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b=Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setVisibility(if (tag.startsWith("prompt:") || !TaskPrefs.prefs.value.lockTitle)
                Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PUBLIC)
            .setLocalOnly(true).setOnlyAlertOnce(true)
            .setContentTitle(local.getString(R.string.rt_title)).setContentText(title)
            .setStyle(Notification.BigTextStyle().bigText(title)).setContentIntent(open)
        for ((op,label) in actions) b.addAction(Notification.Action.Builder(null,local.getString(label),intent(c,op,key)).build())
        return runCatching { m.notify(tag,821,b.build());true }.getOrDefault(false)
    }
    fun update(context: Context, op: String = "tick", key: String = "", event: JSONObject? = null,
               change: RoutinePlan.() -> Unit = {}) {
        val c=context.applicationContext
        if (Looper.myLooper()!=Looper.getMainLooper()) {
            main.post { update(c,op,key,event,change) }
            return
        }
        TaskPrefs.load(c)
        val p=read(c)
        val d=p.data
        val now=System.currentTimeMillis()
        val user=Sync.person.value?.id.orEmpty()
        val manager=c.getSystemService(NotificationManager::class.java)
        val alarms=c.getSystemService(AlarmManager::class.java)
        val timer=intent(c,"tick","clock")
        if (!p.enabled && op !in listOf("settings","detach","erase","pull") && !d.has("owner")) return
        val old=d.optJSONArray("visible")
        val was=p.enabled
        if (op=="detach" || op=="erase" ||
            (user.isNotEmpty() && d.optString("owner").let { it.isNotEmpty() && it!=user })) {
            if (op=="erase" && supported) clearRoute()
            alarms.cancel(timer)
            for (i in 0 until (old?.length() ?: 0)) cancel(manager,old!!.getString(i))
            val edit=prefs(c).edit()
            val owner=d.optString("owner")
            if (op!="erase" && owner.isNotEmpty()) {
                d.put("enabled",false)
                listOf("visible","peers","ask","again","seen","candidate").forEach { d.remove(it) }
                edit.putString("paused:$owner",d.toString())
            } else if (op=="erase") edit.remove("paused:$owner")
            edit.remove("plan").apply()
            view.value="{}"
            return
        }
        p.change()
        if (user.isNotEmpty() && (p.enabled || op=="settings")) d.put("owner",user)
        p.refresh(now,op=="boot")
        if (!p.enabled) {
            if (was && supported) clearRoute()
            alarms.cancel(timer)
            for (i in 0 until (old?.length() ?: 0)) cancel(manager,old!!.getString(i))
            d.remove("visible")
            d.remove("ask")
            d.remove("again")
            save(c,d)
            return
        }
        val prompt = d.optString("promptId")
        when (op) {
            "wake","sleep" -> if (key.isEmpty() || (key==prompt && d.optString("ask")==op)) {
                if (op=="wake") p.wake(now) else p.confirmSleep(now)
            }
            "dismiss","wait" -> if (d.has("ask") && (key.isEmpty() || key==prompt)) p.dismiss(now,op=="wait")
            "done","later","skip" -> p.act(key,op,now)
            "unlock","open" -> p.signal(op,now,now)
            "remote" -> if (event!=null && event.optString("from") in d.ids() && !busy.value) p.accept(event,now,Sync.offsetMs)
        }
        if (d.has("again") && now>=d.optLong("mute")) {
            p.prompt(d.getString("again"),now)
            d.remove("again")
        }
        val live=mutableSetOf<String>()
        var next=Long.MAX_VALUE
        fun schedule(at: Long) { if (at>now) next=minOf(next,at) }
        if (d.has("again")) schedule(d.optLong("mute"))
        p.rules.forEach { schedule(it.optLong("pauseUntil")) }
        if (d.has("ask")) {
            val wake=d.getString("ask")=="wake"
            val tag="prompt:"+d.getString("promptId")
            if (now-d.optLong("asked")>=15*MINUTE) p.dismiss(now)
            else {
                schedule(d.optLong("asked")+15*MINUTE)
                live.add(tag)
                if (!d.optBoolean("showPrompt") && post(c,tag,d.getString("promptId"),
                    Language.wrap(c).getString(if (wake) R.string.rt_awake_q else R.string.rt_end_q),
                    listOf(d.getString("ask") to if (wake) R.string.rt_begin else R.string.rt_sleep,
                        "dismiss" to if (wake) R.string.rt_still else R.string.rt_cancel,"wait" to R.string.rt_wait)))
                    d.put("showPrompt",true)
            }
        }
        val taskMap=Sync.tasks.value.associateBy { it.id }
        for (o in p.timeline(now)) {
            val id=p.mark(o.id).optString("taskId")
            if (id.isNotEmpty() && o.open && taskMap[id]?.done==true) p.act(o.key,"done",now)
            if (o.status=="done" && taskMap[id]?.done==false) Sync.setDone(taskMap.getValue(id),true)
        }
        val items=p.timeline(now)
        for (o in items) if (o.status=="expired") p.mark(o.id).put("status","expired")
        val paused=d.optBoolean("nap")
        for (o in items.filter { it.open && !paused }) {
            if (now<o.at) { schedule(o.at);continue }
            val m=p.mark(o.id)
            schedule(o.until)
            if (!m.has("fixed")) m.put("fixed",o.base)
            if (p.deliveredAsTask(o,Sync::routineTask)) continue
            live.add(o.key)
            if (m.optBoolean("shown")) continue
            val actions=buildList {
                add("done" to R.string.rt_done)
                if (p.canDelay(o,now)) add("later" to R.string.rt_later)
                add("skip" to R.string.rt_skip)
            }
            if (post(c,o.key,o.key,o.title,actions)) {
                m.put("shown",true).put("localOnly",true)
                ReminderCards.offerRoutine(c,o)
            }
        }
        for (i in 0 until (old?.length() ?: 0)) {
            val tag=old!!.getString(i)
            if (tag !in live) {
                cancel(manager,tag)
                if (tag.startsWith(p.cycle+".")) p.mark(tag.substringAfter('.')).remove("shown")
            }
        }
        d.put("visible",JSONArray(live))
        if (next==Long.MAX_VALUE) alarms.cancel(timer)
        else if (!Alarms.exact(c) || runCatching {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next,timer)
        }.isFailure) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,next,timer)
        if (!save(c,d)) return
        // A notification action can start a cold process without an active socket.
        // Restore the selected link, then publish the saved plan on welcome.
        if (op in listOf("done","skip","later","wake","sleep","tick") && d.ids().isNotEmpty() &&
            LinkService.instance == null && Hub.configured(c) && Hub.prefs(c).getBoolean("on",true)) {
            LinkService.start(c)
        }
        if (op in listOf("later","done","skip","remote")) {
            main.removeCallbacks(reconcile)
            main.postDelayed(reconcile,3500)
        }
        if (!supported || busy.value || user.isEmpty()) return
        val devices=d.ids().intersect(peers.value)
        if (devices.isEmpty()) {
            if (op=="pull" || op=="settings") clearRoute()
            return
        }
        val first=p.next(items,now)
        val state=JSONObject().put("phase",p.phase).put("auto",p.auto)
            .put("title",first?.title.orEmpty()).put("key",first?.key.orEmpty())
            .put("at",first?.at ?: 0L).put("total",items.size).put("done",items.count { it.status=="done" })
        Sync.routine(JSONObject().put("op","publish").put("peers",JSONArray(devices)).put("state",state)
            .put("pull",op=="pull").put("ack",event?.optString("id")))
    }
    private fun save(c: Context,d: JSONObject): Boolean {
        val raw=d.toString()
        if (raw!=view.value && (raw!="{}" || prefs(c).contains("plan"))) {
            // Persist before publishing or acknowledging a remote completion.
            if (!prefs(c).edit().putString("plan",raw).commit()) {
                android.util.Log.w("Ondaero","Routine state was not persisted")
                return false
            }
            view.value=raw
        }
        return true
    }
}