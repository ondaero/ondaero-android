// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

internal const val MINUTE = 60000L
internal fun JSONObject.items(key: String): List<JSONObject> {
    val a = optJSONArray(key) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}
internal fun moment(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone)
internal fun uid() = UUID.randomUUID().toString()
internal data class Occurrence(val rule: JSONObject, val key: String, val base: Long, val at: Long, val until: Long, val status: String) {
    val id get() = rule.getString("id")
    val title get() = rule.getString("title")
    val open get() = status == ""
}

/** Actual elapsed time, not wall-clock hours. Keep a crossing of midnight or
 * a daylight-saving change on one continuous personal day. */
internal data class RoutineSpan(val from:Long, val to:Long) {
    fun position(time:Long):Float = ((time.coerceIn(from,to)-from).toDouble()/(to-from)).toFloat()
}

internal fun routineSpan(start:Long, end:Long, times:List<Long>, now:Long):RoutineSpan {
    val left=minOf(start,times.minOrNull() ?: start)
    val last=maxOf(end.takeIf { it>0 } ?: now,times.maxOrNull() ?: start)
    return RoutineSpan(left,maxOf(left+MINUTE,last))
}

/** One private ledger per installation. Time and zone are explicit for replay and tests.
 * Only an explicit wake starts another cycle. Never touch calendar or task dates. */
internal class RoutinePlan(val data: JSONObject = JSONObject(), val zone: ZoneId = ZoneId.systemDefault()) {
    val rules get() = data.items("rules")
    val start get() = data.optLong("start")
    val end get() = data.optLong("end")
    val cycle get() = data.optString("cycle")
    val awake get() = start > 0 && end == 0L
    val enabled get() = data.optBoolean("enabled")
    val auto get() = enabled && data.optBoolean("auto")
    val phase get() = when {
        data.optString("ask") == "wake" -> "possible"
        data.optString("ask") == "sleep" -> "winding"
        !awake -> "asleep"
        data.optBoolean("nap") -> "nap"
        else -> "active"
    }
    private fun map(k: String) = data.optJSONObject(k) ?: JSONObject().also { data.put(k,it) }
    fun mark(id: String) = map("marks").optJSONObject(id) ?: JSONObject().also { map("marks").put(id,it) }
    fun edit(r: JSONObject) {
        val id = r.getString("id")
        val list = rules.toMutableList()
        val at = list.indexOfFirst { it.getString("id") == id }
        if (at < 0) { if (list.size >= 64) return; list.add(r) } else list[at] = r
        data.put("rules",JSONArray(list))
    }
    fun prompt(kind: String, now: Long) {
        data.put("ask",kind).put("asked",now).put("promptId",uid()).remove("showPrompt")
    }
    fun dismiss(now: Long, later: Boolean = false) {
        data.put("mute",now + (if (later) 10 else data.optInt("absence",360)) * MINUTE)
        if (later) data.put("again",data.optString("ask"))
        else data.remove("again")
        data.remove("ask")
        data.remove("candidate")
    }
    fun wake(now: Long) {
        if (awake) return
        val pending = data.optJSONObject("pendingPc")
        data.put("cycle",uid()).put("start",now).put("zone",zone.id).put("end",0L)
            .put("last",now).put("nap",false).put("mute",0L)
            .put("marks",JSONObject()).put("events",JSONObject())
        listOf("ask","again","candidate","pendingPc").forEach { data.remove(it) }
        // Earlier plans stored only the last {op,at}. Read it until the next cycle.
        if (auto && pending != null) for (op in listOf("start","resume")) {
            val at = pending.optLong(op, if (pending.optString("op")==op) pending.optLong("at") else 0L)
            if (at>0 && now-at in 0..15*MINUTE) map("events").put(op,now)
        }
    }
    fun sleep(now: Long) {
        if (!awake || now < start) return
        data.put("end",now).put("last",now).put("nap",false).put("mute",0L)
        listOf("ask","again","candidate").forEach { data.remove(it) }
        if (data.optBoolean("stats")) {
            val record = JSONObject().put("start",start).put("end",now).put("cycle",cycle)
                .put("done",timeline(now).count { it.status == "done" })
                .put("delays",rules.sumOf { mark(it.getString("id")).optInt("delays") })
            val delayed = JSONObject()
            for (r in rules) {
                val id = r.getString("id")
                if (!r.optBoolean("protected") && mark(id).optInt("delays")>0)
                    delayed.put(id, mark(id).optInt("delays"))
            }
            record.put("delayed",delayed)
            data.put("history",JSONArray((data.items("history")+record).takeLast(365)))
            prune(now)
        }
    }
    // Suggest one explicitly reviewable adjustment. Only confirmed cycles are evidence.
    fun suggestion(): Pair<JSONObject,Int>? {
        if (!data.optBoolean("stats")) return null
        val days = data.items("history").takeLast(7)
        for (r in rules) {
            if (r.optBoolean("protected") || r.optBoolean("paused") || r.optString("trigger")!="wake") continue
            val id = r.getString("id")
            val recent = days.filter { it.optLong("end")>r.optLong("reviewed") }
            if (recent.count { (it.optJSONObject("delayed")?.optInt(id) ?: 0)>0 } >= 3)
                return r to r.optInt("delay")+10
        }
        return null
    }

    fun refresh(now: Long, reboot: Boolean = false) {
        if (data.has("history")) prune(now)
        if (!enabled || !auto || reboot) {
            listOf("ask","candidate","again","pendingPc").forEach { data.remove(it) }
        }
        if (reboot) {
            // Android removes active notifications at boot. Only restore
            // outstanding actions, never turn a restart into a wake signal.
            rules.forEach { mark(it.getString("id")).remove("shown") }
        }
    }

    fun prune(now: Long) {
        val limit = now - data.optInt("retention",30).coerceIn(1,365)*1440*MINUTE
        data.put("history",JSONArray(data.items("history").filter { data.optBoolean("stats") && it.optLong("end") >= limit }))
    }
    fun undo(now: Long) {
        if (end == 0L) return
        data.put("end",0L).put("last",now).remove("ask")
        data.put("history",JSONArray(data.items("history").filterNot { it.optString("cycle")==cycle }))
        map("events").remove("shutdown")
    }
    fun correct(newStart: Long, now: Long) {
        if (!awake || newStart !in 1..now) return
        for (o in timeline(now)) {
            val r = o.rule
            if (r.optString("trigger")!="wake" || o.at<=now || !o.open || r.optBoolean("protected") ||
                newStart + r.optInt("delay")*MINUTE<=now) mark(o.id).put("fixed",o.base)
        }
        data.put("start", newStart)
    }
    fun signal(op: String, at: Long, now: Long) {
        if (!auto || now-at !in 0..15*MINUTE || data.optBoolean("nap")) return
        if (op == "shutdown") {
            // Several computers may end their sessions together. Keep one actionable
            // prompt, including its original timeout and any explicit snooze/dismissal.
            if (awake && at>=start && at>=data.optLong("mute") && data.optBoolean("askEnd",true) &&
                !data.has("ask") && !data.has("again") && !map("events").has("shutdown"))
                prompt("sleep",now)
            return
        }
        if (op !in listOf("start","resume","open","unlock")) return
        if (awake && at>=start && !map("events").has(op)) map("events").put(op,at)
        if (!awake && op in listOf("start","resume") && at>=end) {
            val pending = map("pendingPc")
            pending.put(op,maxOf(at,pending.optLong(op)))
        }
        if (at < data.optLong("last")) return
        val quiet = at - data.optLong("last",end)
        data.put("last",at)
        if (awake || at < data.optLong("mute") || data.has("ask")) return
        val threshold = data.optInt("absence",360) * MINUTE
        val candidate = data.optLong("candidate")
        if (candidate > 0 && at-candidate in data.optInt("confirm",3)*MINUTE..60*MINUTE) {
            prompt("wake",now)
            data.remove("candidate")
        } else if (quiet >= threshold) data.put("candidate",at)
    }
    fun confirmSleep(now: Long) {
        if (data.optString("ask")=="sleep") map("events").put("shutdown",now)
        sleep(now)
    }
    fun validChain(id: String, predecessor: String): Boolean {
        val visited = mutableSetOf(id)
        var next = predecessor
        while (visited.add(next)) {
            val r = rules.find { it.optString("id")==next } ?: return false
            if (r.optString("trigger")!="after") return true
            next = r.optString("after")
        }
        return false
    }

    fun timeline(now: Long): List<Occurrence> {
        if (!enabled || start==0L) return emptyList()
        val anchor = moment(start, ZoneId.of(data.optString("zone",zone.id)))
        val date = anchor.toLocalDate()
        val events = map("events")
        return rules.mapNotNull { r ->
            val id = r.getString("id")
            val m = mark(id)
            val kind = r.optString("trigger","wake")
            val result = m.optString("status")
            if (r.optBoolean("paused") || r.optLong("pauseUntil")>now ||
                r.optString("except").split(',', ' ').contains(date.toString()) ||
                r.optInt("days",127) and (1 shl (date.dayOfWeek.value-1)) == 0) return@mapNotNull null
            if (end>0 && kind !in listOf("sleep","shutdown") && result=="") return@mapNotNull null
            val delay = r.optInt("delay")*MINUTE
            val computed = when(kind) {
                "wake" -> start + delay
                "sleep" -> if (end>0) end+delay else 0L
                "fixed" -> {
                    val h = r.optInt("clock",480).coerceIn(0,1439)
                    val local = moment(start,zone)
                    val first = local.toLocalDate().atTime(h/60,h%60).atZone(zone)
                    (if (first.isBefore(local)) first.plusDays(1) else first).toInstant().toEpochMilli()
                }
                "after" -> mark(r.optString("after")).let { if (it.optString("status")=="done") it.optLong("closed")+delay else 0L }
                else -> {
                    // Decide by event time even when Android defers the alarm or the
                    // phone reconnects before it runs. A late PC cannot renew the TTL.
                    val fallback = r.optInt("fallback",-1)
                    val backup = if (kind in listOf("start","resume","unlock","open") &&
                        fallback>=0 && !r.optBoolean("protected")) start+fallback*MINUTE else 0L
                    val signal = events.optLong(kind)
                    if (signal>0 && (backup==0L || signal<=backup)) signal+delay else backup
                }
            }
            val base = m.optLong("fixed",computed)
            if (base<=0) return@mapNotNull null
            if (r.optBoolean("protected") && !m.has("fixed")) m.put("fixed",base)
            val until = base + r.optInt("ttl",120)*MINUTE
            val due = m.optLong("later",base)
            val q1 = r.optInt("quietStart",-1)
            val q2 = r.optInt("quietEnd",-1)
            // A late alarm must respect quiet hours at actual delivery too. Keep
            // the original expiry even when forwarding to the end of the window.
            val delivering = result.isEmpty() && !m.optBoolean("shown") && !m.has("taskId")
            val local = moment(if (delivering) maxOf(due,now) else due,zone)
            val minute = local.hour*60 + local.minute
            val quiet = q1>=0 && q2>=0 && if (q1<=q2) minute in q1 until q2 else minute>=q1 || minute<q2
            val at = if (!quiet || r.optBoolean("protected")) due else local.toLocalDate()
                .plusDays(if (minute>=q2) 1L else 0L).atTime(q2/60,q2%60).atZone(zone).toInstant().toEpochMilli()
            val status = when {
                result!="" -> result
                now>=until || at>=until || (quiet && r.optBoolean("protected")) -> "expired"
                else -> ""
            }
            Occurrence(r,"$cycle.$id",base,at,until,status)
        }.sortedBy { it.at }
    }
    // A stale overdue item must not mask a new alert or the one just snoozed.
    // Prefer the latest delivery or action, then the earliest upcoming item.
    fun next(items: List<Occurrence>, now: Long): Occurrence? {
        if (data.optBoolean("nap")) return null
        val open=items.filter { it.open }
        val due=open.lastOrNull { it.at<=now }
        val snoozed=open.filter { it.at>now && mark(it.id).has("deferredAt") }
            .maxByOrNull { mark(it.id).optLong("deferredAt") }
        if (snoozed!=null && (due==null || mark(snoozed.id).optLong("deferredAt") >= due.at))
            return snoozed
        return due ?: open.firstOrNull()
    }

    // Choose one delivery route for the occurrence, even after a reconnect,
    // permission change, or reboot. A failed notification may still be retried.
    fun deliveredAsTask(o: Occurrence, create: (String, String) -> Boolean): Boolean {
        val m = mark(o.id)
        if (m.has("taskId")) return true
        if (!o.rule.optBoolean("task") || m.optBoolean("localOnly") || m.optBoolean("shown") ||
            m.has("deferredAt")) return false
        val id = UUID.nameUUIDFromBytes(o.key.toByteArray()).toString()
        if (!create(id,o.title)) return false
        m.put("taskId",id)
        return true
    }

    fun canDelay(o: Occurrence, now: Long) = o.open && !o.rule.optBoolean("protected") &&
        now >= o.at && now + 10 * MINUTE < o.until &&
        mark(o.id).optInt("delays") + 1 < o.rule.optInt("limit",12)

    fun act(key: String, op: String, now: Long): Boolean {
        val o = timeline(now).find { it.key==key && it.open } ?: return false
        val m = mark(o.id)
        when (op) {
            "done","skip" -> m.put("status",op).put("closed",now)
            "later" -> {
                if (!canDelay(o,now)) return false
                m.put("later",now+10*MINUTE).put("deferredAt",now).put("delays",m.optInt("delays")+1).remove("shown")
            }
            else -> return false
        }
        m.put("fixed",o.base)
        return true
    }
    fun accept(e: JSONObject, now: Long, skew: Long) {
        val id=e.optString("id")
        val at=e.optLong("at")-skew
        val seen=map("seen")
        seen.keys().asSequence().toList().filter { now-seen.optLong(it)>15*MINUTE }.forEach { seen.remove(it) }
        if (id.isEmpty() || seen.has(id) || now-at !in -5000L..15*MINUTE) return
        seen.put(id,now)
        val op=e.optString("op")
        if (e.optString("key").isEmpty()) signal(op,minOf(at,now),now) else act(e.optString("key"),op,now)
    }
}