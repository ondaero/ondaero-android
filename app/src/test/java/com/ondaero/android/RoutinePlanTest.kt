// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import com.ondaero.android.ui.PhoneEvent
import com.ondaero.android.ui.upcomingAppointments
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.Instant

class RoutinePlanTest {
    private val utc=ZoneId.of("UTC")
    private val t=Instant.parse("2026-12-19T18:00:00Z").toEpochMilli()
    private val p=RoutinePlan(JSONObject().put("enabled",true).put("auto",true),utc)
    private fun add(id:String, trigger:String="wake", minutes:Int=0, block:JSONObject.()->Unit={}) {
        p.edit(JSONObject().put("id",id).put("title",id).put("trigger",trigger).put("delay",minutes).apply(block))
    }

    @Test fun nightShiftAndDifferentNextDay() {
        add("breakfast",minutes=30);add("lunch",minutes=300);add("dinner",minutes=600)
        p.wake(t)
        val cycle=p.cycle
        val times=p.timeline(t).map { moment(it.at,utc).toLocalTime().toString() }
        assertEquals(listOf("18:30","23:00","04:00"),times)
        p.wake(t+420*MINUTE)
        assertEquals(cycle,p.cycle)
        assertEquals(1,p.timeline(t+600*MINUTE).count { it.open })
        p.sleep(t+960*MINUTE)
        assertEquals(10,moment(p.end,utc).hour)
        p.wake(t+1290*MINUTE)
        assertNotEquals(cycle,p.cycle)
        assertEquals(16,moment(p.timeline(t+1290*MINUTE).first().at,utc).hour)
        p.sleep(t+1800*MINUTE)
        val morning = Instant.parse("2026-12-21T07:00:00Z").toEpochMilli()
        p.wake(morning)
        assertEquals(listOf("07:30","12:00","17:00"),p.timeline(morning).map {
            moment(it.at,utc).toLocalTime().toString()
        })
    }

    @Test fun correctionOnlyFutureAndNoMedicalShift() {
        add("past");add("future",minutes=60)
        add("fixed","fixed"){put("clock",20*60)}
        add("strict",minutes=50){put("protected",true)}
        p.wake(t)
        p.correct(t-20*MINUTE,t+MINUTE)
        val due=p.timeline(t+MINUTE).associate { it.id to it.at }
        assertEquals(t,due["past"])
        assertEquals(t+40*MINUTE,due["future"])
        assertEquals(t+120*MINUTE,due["fixed"])
        assertEquals(t+50*MINUTE,due["strict"])
        assertFalse(p.act(p.cycle+".strict","later",t+50*MINUTE))
        assertTrue(p.act(p.cycle+".strict","done",t+50*MINUTE))
        p.correct(t-40*MINUTE,t+51*MINUTE)
        assertFalse(p.act(p.cycle+".strict","done",t+52*MINUTE))
    }

    @Test fun nightUnlockRebootNapAndFalseEnd() {
        p.signal("unlock",t,t)
        assertEquals("asleep",p.phase)
        p.signal("open",t+MINUTE,t+MINUTE)
        assertEquals("asleep",p.phase)
        p.signal("unlock",t+4*MINUTE,t+4*MINUTE)
        assertEquals("possible",p.phase)
        p.dismiss(t+4*MINUTE)
        assertFalse(p.awake)
        p.wake(t+6*MINUTE)
        val original=p.cycle
        p.data.put("nap",true)
        p.signal("resume",t+20*MINUTE,t+20*MINUTE)
        assertEquals("nap",p.phase)
        p.data.put("nap",false)
        p.signal("shutdown",t+40*MINUTE,t+40*MINUTE)
        assertEquals("winding",p.phase)
        assertTrue(p.awake)
        p.confirmSleep(t+41*MINUTE)
        p.undo(t+42*MINUTE)
        val restart=RoutinePlan(JSONObject(p.data.toString()),utc)
        assertEquals(original,restart.cycle)
        assertTrue(restart.awake)
    }

    @Test fun multiplePcsAndStaleReconnect() {
        add("work","start")
        p.wake(t)
        val event=JSONObject().put("id","pc1").put("op","start").put("at",t)
        p.accept(event,t+16*MINUTE,0)
        assertTrue(p.timeline(t).isEmpty())
        p.accept(event,t,0)
        p.accept(event.put("id","pc2").put("at",t+MINUTE),t+MINUTE,0)
        assertEquals(t,p.timeline(t+MINUTE).single().at)
        val done=JSONObject().put("id","tap1").put("op","done").put("key",p.cycle+".work").put("at",t+MINUTE)
        p.accept(done,t+MINUTE,0)
        p.accept(done,t+MINUTE,0)
        assertEquals("done",p.timeline(t+MINUTE).single().status)
        p.sleep(t+2*MINUTE);p.wake(t+3*MINUTE)
        p.signal("start",t+4*MINUTE,t+4*MINUTE)
        p.accept(done.put("id","tap2"),t+5*MINUTE,0)
        assertTrue(p.timeline(t+5*MINUTE).single().open)
    }

    @Test fun fallbackWindowWeekdayQuietHoursAndChain() {
        add("work","start"){put("fallback",30)}
        add("quiet",minutes=20){put("quietStart",18*60);put("quietEnd",19*60)}
        add("skipDate"){put("except","2026-12-19")}
        add("onlyMonday"){put("days",1)}
        add("after","after",5){put("after","work")}
        p.wake(t)
        assertEquals(listOf(t+30*MINUTE,t+60*MINUTE),p.timeline(t).map { it.at })
        p.act(p.cycle+".work","done",t+31*MINUTE)
        assertEquals(t+36*MINUTE,p.timeline(t+31*MINUTE).first { it.id=="after" }.at)
        assertEquals("expired",p.timeline(t+240*MINUTE).last().status)
    }

    @Test fun snoozeRetainsCycleAndDoesNotRepeatAnAction() {
        add("a")
        p.wake(t)
        val k=p.cycle+".a"
        assertTrue(p.act(k,"later",t))
        assertFalse(p.act(k,"later",t))
        val restored=RoutinePlan(JSONObject(p.data.toString()),utc)
        assertEquals(t+10*MINUTE,restored.timeline(t).single().at)
        assertTrue(restored.act(k,"skip",t+10*MINUTE))
        assertFalse(restored.act(k,"done",t+11*MINUTE))
    }

    @Test fun zoneChangesWallTimeOnlyAndHistoryIsOptional() {
        add("wake",minutes=30)
        add("clock","fixed"){put("clock",22*60)}
        p.wake(t)
        val other=RoutinePlan(JSONObject(p.data.toString()),ZoneId.of("Europe/Kyiv"))
        assertEquals(t+30*MINUTE,other.timeline(t).first().at)
        assertEquals(t+120*MINUTE,other.timeline(t).last().at)
        p.sleep(t+MINUTE)
        assertTrue(p.data.items("history").isEmpty())
        p.data.put("stats",true)
        p.wake(t+10*MINUTE)
        p.sleep(t+20*MINUTE)
        assertEquals(1,p.data.items("history").size)
        p.prune(t+31*1440*MINUTE)
        assertTrue(p.data.items("history").isEmpty())
    }

    @Test fun scheduleProposalsNeedThreeConfirmedDaysAndNeverApplyThemselves() {
        p.data.put("stats",true)
        add("a",minutes=15)
        repeat(3) { i ->
            val wake=t+i*1440*MINUTE
            p.wake(wake)
            p.act(p.cycle+".a","later",wake+16*MINUTE)
            if (i<2) assertNull(p.suggestion())
            p.sleep(wake+300*MINUTE)
        }
        assertEquals(25,p.suggestion()?.second)
        assertEquals(15,p.rules.single().getInt("delay"))
        p.data.put("stats",false)
        assertNull(p.suggestion())
    }

    @Test fun noLoopOrUnrequestedRepeats() {
        add("a"){put("limit",1)}
        add("b","after"){put("after","a")}
        assertFalse(p.validChain("a","b"))
        assertTrue(p.validChain("b","a"))
        p.wake(t)
        assertFalse(p.act(p.cycle+".a","later",t))
        assertEquals(1,p.timeline(t).size)
    }

    @Test fun pendingStartAfterWakeAndManualOnly() {
        add("work","start")
        p.signal("start",t,t)
        p.wake(t+2*MINUTE)
        assertEquals(t+2*MINUTE,p.timeline(t+2*MINUTE).single().at)
        p.data.put("auto",false)
        p.signal("shutdown",t+10*MINUTE,t+10*MINUTE)
        assertEquals("active",p.phase)
        p.sleep(t+11*MINUTE)
        p.signal("unlock",t+600*MINUTE,t+600*MINUTE)
        p.signal("open",t+610*MINUTE,t+610*MINUTE)
        assertEquals("asleep",p.phase)
    }

    @Test fun delayedDeliveryDoesNotBypassQuietHoursOrExtendLifetime() {
        add("late"){put("quietStart",18*60+5);put("quietEnd",19*60)}
        add("strict"){put("quietStart",18*60+5);put("quietEnd",19*60);put("protected",true)}
        p.wake(t)
        val due=p.timeline(t+10*MINUTE).associateBy { it.id }
        assertEquals(t+60*MINUTE,due["late"]!!.at)
        assertEquals("expired",due["strict"]!!.status)
        p.correct(t-10*MINUTE,t+15*MINUTE)
        assertEquals(t+120*MINUTE,p.timeline(t+60*MINUTE).first { it.id=="late" }.until)
    }

    @Test fun rebootRestoresOnlyOpenItemsAndDisablingHistoryClearsItWhileOff() {
        add("a");add("b")
        p.data.put("stats",true)
        p.wake(t)
        p.mark("a").put("shown",true)
        p.act(p.cycle+".b","done",t)
        p.signal("shutdown",t,t)
        p.refresh(t+MINUTE,reboot=true)
        assertEquals("active",p.phase)
        assertFalse(p.mark("a").optBoolean("shown"))
        assertEquals("a",p.timeline(t+MINUTE).single { it.open }.id)
        p.sleep(t+2*MINUTE)
        assertEquals(1,p.data.items("history").size)
        p.data.put("enabled",false).put("stats",false)
        p.refresh(t+3*MINUTE)
        assertTrue(p.data.items("history").isEmpty())
    }

    @Test fun calendarShowsNightAppointmentsOnceWithoutSchedulingThem() {
        val night=PhoneEvent("Meeting",t+600*MINUTE,false,moment(t+600*MINUTE,utc).toLocalDate())
        val events=listOf(night,night.copy(),night.copy(allDay=true),night.copy(begin=t-MINUTE),
            night.copy(begin=t+1440*MINUTE),night.copy(begin=t))
        p.wake(t)
        assertEquals(listOf(t,night.begin),upcomingAppointments(events,t).map { it.begin })
        assertTrue(p.timeline(t).isEmpty())
    }

    @Test fun eveningSnoozeThenDesktopCompletionSurvivesReconnect() {
        add("night","sleep",12)
        p.wake(t)
        p.sleep(t+MINUTE)
        val alarm=p.timeline(t).single()
        val tap=alarm.at+98_000L
        assertTrue(p.canDelay(alarm,tap))
        assertTrue(p.act(alarm.key,"later",tap))
        val restored=RoutinePlan(JSONObject(p.data.toString()),utc)
        val snoozed=restored.timeline(tap).single()
        assertEquals(tap+10*MINUTE,snoozed.at)
        assertFalse(restored.canDelay(snoozed,tap))
        assertFalse(restored.act(alarm.key,"later",tap+2000))
        val event=JSONObject().put("op","done").put("at",tap+3000)
            .put("key",alarm.key).put("id","desktop:one")
        restored.accept(event,tap+4000,0)
        val again=RoutinePlan(JSONObject(restored.data.toString()),utc)
        again.accept(event,tap+6000,0)
        assertEquals(tap+4000,again.mark("night").getLong("closed"))
        assertEquals("done",again.timeline(snoozed.at).single().status)
        assertEquals(1,again.mark("night").getInt("delays"))
        assertFalse(again.act(alarm.key,"later",snoozed.at))
    }

    @Test fun completedHabitIsNeverReopenedByOldReminderOrRetry() {
        add("first")
        add("second",minutes=1)
        p.wake(t)
        val key=p.timeline(t).first().key
        assertTrue(p.act(key,"done",t))
        assertFalse(p.act(key,"later",t+MINUTE))
        assertFalse(p.act(key,"done",t+MINUTE))
        assertEquals("second",p.timeline(t+MINUTE).single { it.open }.id)
    }

    @Test fun oldOverdueDoesNotHideNewDeliveryOrItsSnooze() {
        add("older");add("fresh",minutes=25);add("newer",minutes=30)
        p.wake(t)
        fun selected(n:Int)=p.next(p.timeline(t+n*MINUTE),t+n*MINUTE)!!.id
        assertEquals("older",selected(10))
        assertEquals("fresh",selected(25))
        assertTrue(p.act(p.cycle+".fresh","later",t+26*MINUTE))
        assertEquals("fresh",selected(27))
        assertEquals("newer",selected(30))
        assertEquals("fresh",selected(36))
        assertTrue(p.act(p.cycle+".fresh","done",t+36*MINUTE))
        assertEquals("newer",selected(36))
        assertTrue(p.timeline(t+36*MINUTE).first {it.id=="older"}.open)
    }

    @Test fun wakeKeepsBothRecentPcSignalsEvenAfterProcessRestart() {
        add("first","start",5)
        add("resumed","resume",2)
        p.signal("start",t,t)
        p.signal("resume",t+MINUTE,t+MINUTE)
        val restored=RoutinePlan(JSONObject(p.data.toString()),utc)
        restored.wake(t+3*MINUTE)
        restored.signal("start",t+4*MINUTE,t+4*MINUTE)
        assertEquals(mapOf("first" to t+8*MINUTE,"resumed" to t+5*MINUTE),
            restored.timeline(t+4*MINUTE).associate { it.id to it.at })
        restored.sleep(t+10*MINUTE)
        restored.wake(t+11*MINUTE)
        assertTrue(restored.timeline(t+11*MINUTE).isEmpty())
    }

    @Test fun oldSignalsExpireIndividuallyAndManualModeDiscardsBoth() {
        add("first","start")
        add("resumed","resume")
        p.signal("start",t,t)
        p.signal("resume",t+14*MINUTE,t+14*MINUTE)
        p.wake(t+16*MINUTE)
        assertEquals("resumed",p.timeline(t+16*MINUTE).single().id)
        p.sleep(t+17*MINUTE)
        p.signal("start",t+18*MINUTE,t+18*MINUTE)
        p.data.put("auto",false)
        p.refresh(t+19*MINUTE)
        p.wake(t+20*MINUTE)
        assertTrue(p.timeline(t+20*MINUTE).isEmpty())
    }

    @Test fun duplicateShutdownDoesNotReplacePromptOrCancelUserChoice() {
        p.wake(t)
        fun shutdown(n:Long) = p.signal("shutdown",t+n*MINUTE,t+n*MINUTE)
        shutdown(2)
        val prompt=p.data.getString("promptId")
        shutdown(3)
        assertEquals(prompt,p.data.getString("promptId"))
        p.dismiss(t+4*MINUTE,true)
        shutdown(6)
        assertFalse(p.data.has("ask"))
        assertEquals("sleep",p.data.getString("again"))
        p.dismiss(t+14*MINUTE)
        shutdown(15)
        assertTrue(p.awake)
        assertFalse(p.data.has("ask"))
    }

    @Test fun latePcCannotMoveDueFallbackOrResurrectItAfterExpiry() {
        add("work","start",5){ put("fallback",30); put("ttl",20) }
        p.wake(t)
        val restored=RoutinePlan(JSONObject(p.data.toString()),utc)
        restored.signal("start",t+32*MINUTE,t+32*MINUTE)
        val due=restored.timeline(t+32*MINUTE).single()
        assertEquals(t+30*MINUTE,due.at)
        assertTrue(restored.act(due.key,"later",t+32*MINUTE))
        assertEquals(t+42*MINUTE,restored.timeline(t+33*MINUTE).single().at)
        p.signal("start",t+52*MINUTE,t+52*MINUTE)
        assertEquals("expired",p.timeline(t+52*MINUTE).single().status)
    }

    @Test fun earlySignalReplacesFallbackAndStrictRulesNeverUseFallback() {
        add("work","start",20){ put("fallback",30) }
        add("strict","resume",5){ put("fallback",30); put("protected",true) }
        p.wake(t)
        p.signal("start",t+22*MINUTE,t+22*MINUTE)
        assertEquals(t+42*MINUTE,p.timeline(t+30*MINUTE).single().at)
        p.signal("resume",t+50*MINUTE,t+50*MINUTE)
        assertEquals(t+55*MINUTE,p.timeline(t+50*MINUTE).last().at)
    }

    @Test fun onlyVerifiedPrivateDefaultListCanReceiveRoutines() {
        val mine=Sync.TaskList("tasks","Tasks",0,true,1,"home")
        val me=Sync.Member("home","me","","owner")
        val spaces=listOf(Sync.Space("home","Home","owner"))
        fun choose(people:List<Sync.Member>, online:Boolean=true, held:Set<String> = emptySet(),
                   candidates:List<Sync.TaskList> = listOf(mine)) =
            personalRoutineList(online,"me",candidates,spaces,people,held)
        assertEquals("tasks",choose(listOf(me)))
        assertNull(choose(listOf(me),online=false))
        assertNull(choose(emptyList()))
        assertNull(choose(listOf(me),held=setOf("tasks")))
        assertNull(choose(listOf(me.copy(role="editor"))))
        assertNull(choose(listOf(me,Sync.Member("home","guest","","viewer"))))
        assertNull(choose(listOf(me,Sync.Member("board:tasks","guest","","editor"))))
        assertEquals("tasks",choose(listOf(me,Sync.Member("board:other","guest","","viewer"))))
        assertNull(choose(listOf(me),candidates=listOf(mine,mine.copy(id="extra"))))
    }

    @Test fun notificationFallbackDoesNotCreateAnotherTaskWhenReconnected() {
        add("work"){put("task",true)}
        p.wake(t)
        val o=p.timeline(t).single()
        assertFalse(p.deliveredAsTask(o){_,_->false})
        p.mark(o.id).put("shown",true).put("localOnly",true)
        val cold=RoutinePlan(JSONObject(p.data.toString()),utc)
        cold.refresh(t+MINUTE,reboot=true)
        assertFalse(cold.deliveredAsTask(o){_,_->error("duplicate after reboot")})
        assertTrue(cold.act(o.key,"later",t+MINUTE))
        assertFalse(cold.deliveredAsTask(cold.timeline(t+11*MINUTE).single()){_,_->error("duplicate after snooze")})
        cold.sleep(t+12*MINUTE)
        cold.wake(t+24*60*MINUTE)
        val next=cold.timeline(t+24*60*MINUTE).single()
        assertTrue(cold.deliveredAsTask(next){_,_->true})
        val restored=RoutinePlan(JSONObject(cold.data.toString()),utc)
        assertTrue(restored.deliveredAsTask(next){_,_->error("created a second task")})
    }

    @Test fun pendingPcFromPreviousVersionCanStillBeConsumedOnce() {
        add("work","start")
        p.data.put("pendingPc",JSONObject().put("op","start").put("at",t))
        p.wake(t+MINUTE)
        assertEquals(t+MINUTE,p.timeline(t+MINUTE).single().at)
        assertFalse(p.data.has("pendingPc"))
    }

    @Test fun failedNotificationCanRetryWithSameTaskId() {
        add("work"){put("task",true)}
        p.wake(t)
        val o=p.timeline(t).single()
        val ids=mutableListOf<String>()
        assertFalse(p.deliveredAsTask(o){id,_->ids.add(id);false})
        assertTrue(p.deliveredAsTask(o){id,_->ids.add(id);true})
        assertEquals(ids.first(),ids.last())
        assertTrue(p.deliveredAsTask(o){_,_->error("repeated delivery")})
    }

    @Test fun nightTimelineHasNoMidnightResetAndRetainsAfterSleepEvents() {
        val shift=routineSpan(t,0,listOf(t+10*60*MINUTE),t+60*MINUTE)
        assertEquals(0.6f,shift.position(t+6*60*MINUTE),0.001f)
        val rest=routineSpan(t,t+9*60*MINUTE,listOf(t+10*60*MINUTE),t+14*60*MINUTE)
        assertEquals(shift,rest)
        assertEquals(1f,rest.position(t+14*60*MINUTE))
        assertEquals(0f,rest.position(t-1))
    }

    @Test fun dayScaleHandlesSameTimeItemsAndSpringClockChange() {
        val start=Instant.parse("2026-03-29T00:00:00Z").toEpochMilli()
        val berlin=ZoneId.of("Europe/Berlin")
        assertEquals(1,moment(start,berlin).hour)
        assertEquals(4,moment(start+120*MINUTE,berlin).hour)
        val day=routineSpan(start,0,listOf(start+120*MINUTE),start)
        assertEquals(0.5f,day.position(start+60*MINUTE))
        assertEquals(0f,routineSpan(t,t,listOf(t,t),t).position(t))
    }

    @Test fun phoneAndPcRequireConfirmedWake() {
        add("first","start",10)
        p.wake(t-9*60*MINUTE)
        p.sleep(t-7*60*MINUTE)
        val previous=p.cycle
        val start=JSONObject().put("op","start").put("at",t).put("id","pc1:1")
        p.accept(start,t,0)
        p.accept(start,t+4*MINUTE,0)
        assertEquals("asleep",p.phase)
        p.signal("unlock",t+4*MINUTE,t+4*MINUTE)
        assertEquals("possible",p.phase)
        assertEquals(previous,p.cycle)
        assertTrue(p.timeline(t+4*MINUTE).isEmpty())
        p.wake(t+5*MINUTE)
        assertNotEquals(previous,p.cycle)
        assertEquals(t+15*MINUTE,p.timeline(t+5*MINUTE).single().at)
        p.accept(start.put("id","pc2:2").put("at",t+8*MINUTE),t+8*MINUTE,0)
        assertEquals(t+15*MINUTE,p.timeline(t+8*MINUTE).single().at)
    }

    @Test fun rebootAndShortBreakCannotConfirmOldWakeSignal() {
        p.signal("unlock",t,t)
        val cold=RoutinePlan(JSONObject(p.data.toString()),utc)
        cold.refresh(t+3*MINUTE,reboot=true)
        cold.signal("resume",t+4*MINUTE,t+4*MINUTE)
        assertEquals("asleep",cold.phase)
        assertFalse(cold.data.has("ask"))
        cold.wake(t+5*MINUTE)
        cold.sleep(t+45*MINUTE)
        cold.signal("unlock",t+60*MINUTE,t+60*MINUTE)
        cold.signal("start",t+65*MINUTE,t+65*MINUTE)
        assertEquals("asleep",cold.phase)
        assertFalse(cold.data.has("ask"))
    }

    @Test fun sessionEndOnlyPromptsAndExplicitSleepFiresOnce() {
        add("evening","shutdown",2)
        p.wake(t)
        val signal=JSONObject().put("op","shutdown").put("at",t+MINUTE).put("id","win:1")
        p.accept(signal,t+MINUTE,0)
        assertTrue(p.awake)
        assertEquals("winding",p.phase)
        assertTrue(p.timeline(t+MINUTE).isEmpty())
        p.confirmSleep(t+2*MINUTE)
        p.accept(signal,t+3*MINUTE,0)
        assertEquals(t+4*MINUTE,p.timeline(t+3*MINUTE).single().at)
        p.undo(t+5*MINUTE)
        assertTrue(p.awake)
        assertTrue(p.timeline(t+5*MINUTE).isEmpty())
    }
}
