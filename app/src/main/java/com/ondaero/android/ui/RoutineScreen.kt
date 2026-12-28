// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.ondaero.android.ui

import android.Manifest
import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ondaero.android.*
import com.ondaero.android.R
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val triggers=listOf("wake","sleep","fixed","start","resume","shutdown","after","unlock","open")
private fun clock(minutes:Int) = "%02d:%02d".format(minutes/60,minutes%60)
private val stamp=DateTimeFormatter.ofPattern("dd.MM  HH:mm")
private fun rule(title:String="",trigger:String="wake",minutes:Int=0) =
    JSONObject().put("id",uid()).put("title",title).put("trigger",trigger).put("delay",minutes)

@Composable
private fun Panel(body:@Composable ColumnScope.()->Unit) {
    val colors=LocalPalette.current
    Column(Modifier.fillMaxWidth().background(colors.glass,RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp)) { CompositionLocalProvider(LocalContentColor provides colors.text) { body() } }
}
@Composable
private fun Toggle(label:String,checked:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clickable { change(!checked) },verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(checked,change)
    }
}
@Composable
private fun Chip(text:String,selected:Boolean=false,click:()->Unit) =
    FilterChip(selected,click,label={ Text(text) })
@Composable
private fun TimeChoice(minutes:Int, change:(Int)->Unit) {
    val c=LocalContext.current
    Chip(clock(minutes)) { TimePickerDialog(c,{ _,h,m -> change(h*60+m) },minutes/60,minutes%60,true).show() }
}
@Composable
private fun NumberInput(label:Int,initial:Int,range:IntRange,set:(Int)->Unit) {
    var raw by remember(label) { mutableStateOf(initial.toString()) }
    val n=raw.toIntOrNull()
    OutlinedTextField(raw,{ raw=it.filter(Char::isDigit).take(5) },label={Text(stringResource(label))},
        singleLine=true,isError=n==null || n !in range,
        supportingText={Text("${range.first} – ${range.last}")},
        trailingIcon={TextButton(enabled=n!=null && n in range,onClick={set(n!! )}){Text("✓")}})
}
@Composable
private fun DayTrack(plan:RoutinePlan, items:List<Occurrence>, next:Occurrence?, now:Long, count:Int) {
    val colors=LocalPalette.current
    val span=routineSpan(plan.start,plan.end,items.map { it.at },now)
    val from=moment(span.from,plan.zone)
    val to=moment(span.to,plan.zone)
    val fmt=if (from.toLocalDate()==to.toLocalDate()) DateTimeFormatter.ofPattern("HH:mm") else stamp
    val accent=colors.accent
    val muted=colors.secondary
    val ink=colors.text
    val nextTime=next?.let { moment(it.at,plan.zone) }
    val headline=if (nextTime==null) stringResource(R.string.rt_empty)
        else stringResource(R.string.rt_next)+"  "+fmt.format(nextTime)
    Column(Modifier.fillMaxWidth().background(accent.copy(alpha=0.075f),RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(headline,Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,color=accent)
            Text("$count / ${items.size}",style=MaterialTheme.typography.labelLarge,color=ink)
        }
        if (next!=null) Text(next.title,style=MaterialTheme.typography.titleMedium,color=ink)
        // All times and actions remain accessible in the list below the track.
        Canvas(Modifier.fillMaxWidth().height(30.dp)) {
            val pad=8.dp.toPx()
            fun point(time:Long)=Offset(pad+(size.width-2*pad).coerceAtLeast(0f)*span.position(time),center.y)
            val width=3.dp.toPx()
            drawLine(muted.copy(alpha=0.23f),point(span.from),point(span.to),width,StrokeCap.Round)
            drawLine(accent.copy(alpha=0.52f),point(span.from),point(now),width,StrokeCap.Round)
            for (item in items) {
                val pos=point(item.at)
                if (item.status=="done") drawCircle(accent,4.dp.toPx(),pos)
                else if (!item.open) drawCircle(muted,2.dp.toPx(),pos)
                else drawCircle(muted,3.dp.toPx(),pos,style=Stroke(1.5.dp.toPx()))
            }
            val cursor=point(now)
            if (now in span.from..span.to)
                drawLine(ink,cursor-Offset(0f,pad),cursor+Offset(0f,pad),2.dp.toPx(),StrokeCap.Round)
            if (next!=null) {
                val pos=point(next.at)
                drawCircle(accent.copy(alpha=0.18f),8.dp.toPx(),pos)
                drawCircle(accent,5.dp.toPx(),pos)
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(fmt.format(from),style=MaterialTheme.typography.labelSmall,color=muted)
            Text(fmt.format(to),style=MaterialTheme.typography.labelSmall,color=muted)
        }
    }
}

@Composable
internal fun RoutineScreen(padding:PaddingValues, back:()->Unit) {
    val c=LocalContext.current
    val raw by Routines.view.collectAsStateWithLifecycle()
    val devices by Sync.devices.collectAsStateWithLifecycle()
    val peers by Routines.peers.collectAsStateWithLifecycle()
    val busy by Routines.busy.collectAsStateWithLifecycle()
    val link by Sync.status.collectAsStateWithLifecycle()
    var notifications by remember { mutableStateOf(Routines.permitted(c)) }
    var exact by remember { mutableStateOf(Alarms.exact(c)) }
    LifecycleResumeEffect(c) {
        notifications=Routines.permitted(c)
        exact=Alarms.exact(c)
        onPauseOrDispose { }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val p=if (raw.isBlank()) Routines.read(c) else RoutinePlan(JSONObject(raw))
    val d=p.data
    val items=p.timeline(now)
    val next=p.next(items,now)
    var editor by remember { mutableStateOf<JSONObject?>(null) }
    var confirm by remember { mutableStateOf("") }
    var correct by remember { mutableStateOf(false) }
    val state=rememberLazyListState()
    val examples=stringResource(R.string.rt_examples).split(';')
    val labels=stringResource(R.string.rt_triggers).split(';')
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri!=null) runCatching {
            requireNotNull(c.contentResolver.openOutputStream(uri)).use { it.write(JSONArray(d.items("history")).toString(2).toByteArray()) }
        }.onFailure { Toast.makeText(c,R.string.rt_exporterror,Toast.LENGTH_LONG).show() }
    }
    fun change(block:RoutinePlan.()->Unit) = Routines.update(c,"settings",change=block)
    fun set(key:String,value:Any) = change { data.put(key,value) }
    fun act(op:String,key:String="")=Routines.update(c,op,key)
    LaunchedEffect(Unit) {
        Routines.update(c)
        while (true) { delay(15000);now=System.currentTimeMillis() }
    }
    BackHandler(onBack=back)
    SettingsPage(stringResource(R.string.rt_title),state,padding,back) {
        item {
            Panel {
                Toggle(stringResource(R.string.rt_enable),p.enabled) { set("enabled",it) }
                Text(stringResource(R.string.rt_intro),style=MaterialTheme.typography.bodySmall)
                if (!notifications) Text(stringResource(R.string.rt_denied))
                if (!exact) Text(stringResource(R.string.rt_exact))
                if (p.enabled && link!=Sync.Status.Online && (d.optJSONArray("peers")?.length() ?: 0)>0)
                    Text(stringResource(R.string.rt_offline),color=LocalPalette.current.secondary,
                        style=MaterialTheme.typography.bodyMedium)
                if (p.enabled) FlowRow {
                    TextButton({
                        val manager=c.getSystemService(android.app.NotificationManager::class.java)
                        val channel=manager.areNotificationsEnabled() && manager.getNotificationChannel(Routines.CHANNEL)!=null
                        val settings=Intent(if(channel) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName)
                        if (channel) settings.putExtra(Settings.EXTRA_CHANNEL_ID,Routines.CHANNEL)
                        runCatching { c.startActivity(settings) }.onFailure {
                            c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+c.packageName)))
                        }
                    }) { Text(stringResource(R.string.pl_set_notifications)) }
                    if (!exact && android.os.Build.VERSION.SDK_INT>=31) TextButton({
                        val uri=Uri.parse("package:"+c.packageName)
                        runCatching { c.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,uri)) }
                            .onFailure { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,uri)) }
                    }) { Text(stringResource(R.string.pl_a11y_open_exact_alarms)) }
                }
            }
        }
        if (p.enabled) {
            item {
                Panel {
                    Text(stringResource(if (d.optBoolean("nap")) R.string.rt_nap else if (p.awake) R.string.rt_active else R.string.rt_asleep),
                        style=MaterialTheme.typography.headlineSmall)
                    if (p.start>0) Text(stringResource(R.string.rt_startday)+"  "+stamp.format(moment(p.start,p.zone)))
                    if (d.has("ask")) {
                        Text(stringResource(if (p.awake) R.string.rt_end_q else R.string.rt_awake_q))
                        FlowRow {
                            TextButton({act("dismiss")}) { Text(stringResource(if (p.awake) R.string.rt_cancel else R.string.rt_still)) }
                            TextButton({act("wait")}) { Text(stringResource(R.string.rt_wait)) }
                        }
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Button({act(if (p.awake) "sleep" else "wake")}) { Text(stringResource(if (p.awake) R.string.rt_sleep else R.string.rt_wake)) }
                        if (p.awake) {
                            Chip(stringResource(if (d.optBoolean("nap")) R.string.rt_resume_day else R.string.rt_nap)) {set("nap",!d.optBoolean("nap"))}
                            TextButton({correct=true}) { Text(stringResource(R.string.rt_correct)) }
                        } else if (p.end>0) TextButton({change{undo(System.currentTimeMillis())}}) {Text(stringResource(R.string.rt_undo))}
                    }
                    if (items.isNotEmpty()) {
                        val count=items.count { it.status=="done" }
                        DayTrack(p,items,next,now,count)
                    }
                }
            }
            item { RoutineCalendar(now) }
            items(items.size,key={items[it].key}) { i ->
                val o=items[i]
                Panel {
                    Text(stamp.format(moment(o.at,p.zone))+"    "+o.rule.optString("icon")+" "+o.title,
                        style=MaterialTheme.typography.titleMedium,color=if (o.key==next?.key) LocalPalette.current.accent else LocalPalette.current.text)
                    if (o.open && o.rule.optBoolean("task") && p.mark(o.id).optBoolean("localOnly"))
                        Text(stringResource(R.string.rt_local_delivery),style=MaterialTheme.typography.bodySmall)
                    if (o.open) FlowRow {
                        TextButton({act("done",o.key)}) { Text(stringResource(R.string.rt_done)) }
                        if (p.canDelay(o,now))
                            TextButton({act("later",o.key)}) {Text(stringResource(R.string.rt_later))}
                        TextButton({act("skip",o.key)}) {Text(stringResource(R.string.rt_skip))}
                    } else Text(stringResource(when(o.status){"done"->R.string.rt_done;"expired"->R.string.rt_expired;else->R.string.rt_skip}))
                }
            }
        }
        item {
            Panel {
                Text(stringResource(R.string.rt_rules),style=MaterialTheme.typography.titleLarge)
                for (r in p.rules) {
                    val kind=r.optString("trigger")
                    val time=if (kind=="fixed") clock(r.optInt("clock",480)) else "+${r.optInt("delay")}′"
                    Column(Modifier.fillMaxWidth().clickable { editor=r }.padding(vertical=9.dp)) {
                        Text(r.optString("icon")+" "+r.optString("title")+"  "+r.optString("category"),style=MaterialTheme.typography.titleMedium)
                        Text(labels[triggers.indexOf(kind).coerceAtLeast(0)]+"  "+time+
                            if (r.optBoolean("paused") || r.optLong("pauseUntil")>now) " · "+stringResource(R.string.rt_paused) else "",
                            color=LocalPalette.current.secondary)
                    }
                }
                if (p.rules.size<64) OutlinedButton({editor=rule()}) {Text(stringResource(R.string.rt_add))}
                if (p.rules.isEmpty()) TextButton({
                    change {
                        val kinds=listOf("wake","wake","wake","wake","wake","start","shutdown","sleep")
                        examples.forEachIndexed { i,t -> edit(rule(t,kinds[i],listOf(0,10,30,300,600,0,0,0)[i])) }
                    }
                }) {Text(stringResource(R.string.rt_template))}
                if (!p.auto && p.rules.any{ it.optString("trigger") in listOf("start","resume","shutdown","unlock","open") })
                    Text(stringResource(R.string.rt_noevent))
            }
        }
        item {
            Panel {
                Text(stringResource(R.string.rt_devices),style=MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.rt_share),style=MaterialTheme.typography.bodySmall)
                Toggle(stringResource(R.string.rt_auto),d.optBoolean("auto")) {set("auto",it)}
                if (d.optBoolean("auto")) {
                    Toggle(stringResource(R.string.rt_askEnd),d.optBoolean("askEnd",true)) {set("askEnd",it)}
                    NumberInput(R.string.rt_absence,d.optInt("absence",360),30..1440) {set("absence",it)}
                    NumberInput(R.string.rt_confirm,d.optInt("confirm",3),1..60) {set("confirm",it)}
                }
                if (busy) Text(stringResource(R.string.rt_busy))
                else if (peers.isEmpty()) Text(stringResource(R.string.rt_local))
                else for (device in devices.filter {it.id in peers}) {
                    val ids=d.optJSONArray("peers") ?: JSONArray()
                    val chosen=(0 until ids.length()).map { ids.getString(it) }.toSet()
                    Toggle(device.name,device.id in chosen) { set("peers",JSONArray(if (it) chosen+device.id else chosen-device.id)) }
                }
            }
        }
        item {
            Panel {
                Toggle(stringResource(R.string.rt_stats),d.optBoolean("stats")) {set("stats",it)}
                if (d.optBoolean("stats")) {
                    NumberInput(R.string.rt_retention,d.optInt("retention",30),1..365) {set("retention",it)}
                    val history=d.items("history")
                    history.takeLast(7).reversed().forEach { r ->
                        Text(stamp.format(moment(r.getLong("start"),p.zone))+" → "+stamp.format(moment(r.getLong("end"),p.zone))+"   ✓ "+r.optInt("done"))
                    }
                    p.suggestion()?.let { (habit, minutes) ->
                        Text(stringResource(R.string.rt_hint))
                        Text(habit.getString("title")+"  ·  +"+minutes+"′")
                        TextButton({editor=JSONObject(habit.toString()).put("delay",minutes).put("reviewed",System.currentTimeMillis())}) {
                            Text(stringResource(R.string.rt_review))
                        }
                    }
                    TextButton({export.launch("ondaero-routine.json")}) {Text(stringResource(R.string.rt_export))}
                    TextButton({confirm="forget"}) {Text(stringResource(R.string.rt_forget))}
                }
                TextButton({confirm="erase"}) { Text(stringResource(R.string.rt_erase)) }
            }
        }
    }
    if (correct) {
        val local=moment(p.start,p.zone)
        var date by remember {mutableStateOf(local.toLocalDate())}
        var minute by remember {mutableIntStateOf(local.hour*60+local.minute)}
        val at=date.atTime(minute/60,minute%60).atZone(p.zone).toInstant().toEpochMilli()
        AlertDialog(onDismissRequest={correct=false},title={Text(stringResource(R.string.rt_correct))},
            text={Column{
                FlowRow {
                    Chip("−"){date=date.minusDays(1)}
                    Text("  $date  ",Modifier.padding(top=12.dp))
                    Chip("+"){date=date.plusDays(1)}
                }
                TimeChoice(minute){minute=it}
            }},confirmButton={TextButton({change{correct(at,System.currentTimeMillis())};correct=false},enabled=at in 1..now){Text(stringResource(R.string.rt_save))}})
    }
    if (confirm!="") AlertDialog(onDismissRequest={confirm=""},title={Text(stringResource(R.string.rt_confirm_delete))},
        confirmButton={TextButton({if(confirm=="erase") act("erase") else set("history",JSONArray());confirm=""}){Text(stringResource(R.string.rt_delete))}},
        dismissButton={TextButton({confirm=""}){Text(stringResource(R.string.rt_cancel))}})
    editor?.let { r -> RuleDialog(r,p.rules,labels,{editor=null}) { list ->
        set("rules",JSONArray(list));editor=null
    } }
}

@Composable
private fun RuleDialog(original:JSONObject,rules:List<JSONObject>,labels:List<String>,close:()->Unit,save:(List<JSONObject>)->Unit) {
    var raw by remember {mutableStateOf(original.toString())}
    val r=JSONObject(raw)
    val id=r.getString("id")
    val i=rules.indexOfFirst { it.optString("id")==id }
    val others=rules.filterNot { it.optString("id")==id }
    fun set(k:String,v:Any) {raw=r.put(k,v).toString()}
    val kind=r.optString("trigger")
    var deleting by remember {mutableStateOf(false)}
    var first by remember {mutableStateOf(false)}
    Dialog(onDismissRequest=close) {
        Surface(shape=RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                for ((k,label) in listOf("title" to R.string.rt_name,"icon" to R.string.rt_icon,"category" to R.string.rt_category))
                    OutlinedTextField(r.optString(k),{set(k,it.take(if(k=="icon") 10 else 80))},singleLine=true,label={Text(stringResource(label))})
                FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    triggers.forEachIndexed { index,name -> Chip(labels[index],kind==name){set("trigger",name)} }
                }
                if (kind=="fixed") TimeChoice(r.optInt("clock",480)){set("clock",it)}
                if (kind=="after") FlowRow {
                    others.forEach { o -> Chip(o.getString("title"),r.optString("after")==o.getString("id")){set("after",o.getString("id"))} }
                }
                val fields=buildList {
                    if (kind!="fixed") add("delay" to R.string.rt_delay)
                    add("ttl" to R.string.rt_ttl)
                    if (!r.optBoolean("protected")) add("limit" to R.string.rt_limit)
                    if (kind in listOf("start","resume","unlock","open") && !r.optBoolean("protected")) add("fallback" to R.string.rt_fallback)
                }
                for ((k,label) in fields) {
                    val value=when(k) {
                        "ttl" -> r.optString(k,"120")
                        "limit" -> r.optString(k,"12")
                        else -> r.optString(k)
                    }
                    OutlinedTextField(value,{set(k,it.filter(Char::isDigit).take(4))},label={Text(stringResource(label))},singleLine=true)
                }
                val mask=r.optInt("days",127)
                FlowRow { stringResource(R.string.rt_week).split(' ').forEachIndexed { n,label ->
                    val bit=1 shl n
                    Chip(label,mask and bit != 0){set("days",mask xor bit)}
                } }
                OutlinedTextField(r.optString("except"),{set("except",it.take(400))},label={Text(stringResource(R.string.rt_except))})
                Toggle(stringResource(R.string.rt_quiet),r.optInt("quietStart",-1)>=0) {
                    r.put("quietEnd",if(it) 420 else -1);set("quietStart",if(it) 1320 else -1)
                }
                if(r.optInt("quietStart",-1)>=0) Row {
                    TimeChoice(r.optInt("quietStart")){set("quietStart",it)}
                    TimeChoice(r.optInt("quietEnd")){set("quietEnd",it)}
                }
                Toggle(stringResource(R.string.rt_protected),r.optBoolean("protected")){set("protected",it)}
                Toggle(stringResource(R.string.rt_task),r.optBoolean("task")){set("task",it)}
                if (r.optBoolean("task")) Text(stringResource(R.string.rt_warning))
                Toggle(stringResource(R.string.rt_paused),r.optBoolean("paused")){set("paused",it)}
                Toggle(stringResource(R.string.rt_pause),r.optLong("pauseUntil")>System.currentTimeMillis()) {
                    set("pauseUntil",if(it) System.currentTimeMillis()+1440*MINUTE else 0L)
                }
                if (i>0) Toggle(stringResource(R.string.rt_order),first){first=it}
                val valid=r.optString("title").isNotBlank() && mask!=0 && r.optInt("ttl",120)>0 &&
                    (r.optBoolean("protected") || r.optInt("limit",12) in 1..99) &&
                    (!r.optBoolean("protected") || kind!="fixed" || r.has("clock")) &&
                    r.optString("except").split(',', ' ').all {it.isBlank() || runCatching {LocalDate.parse(it)}.isSuccess} &&
                    (kind!="after" || RoutinePlan(JSONObject().put("rules",JSONArray(rules))).validChain(id,r.optString("after")))
                FlowRow {
                    Button({
                        for ((k,_) in fields) if(r.optString(k)=="") r.remove(k)
                        val result=others.toMutableList()
                        result.add(if(first) i-1 else if(i<0) result.size else i,r)
                        save(result)
                    },enabled=valid){Text(stringResource(R.string.rt_save))}
                    TextButton(close){Text(stringResource(R.string.rt_cancel))}
                    if(i>=0) TextButton({if(deleting) save(others) else deleting=true}) {Text(stringResource(if(deleting) R.string.rt_confirm_delete else R.string.rt_delete))}
                }
            }
        }
    }
}
// Calendar context is deliberately limited to this screen. Nothing is written
// to the ledger, sent to peers or scheduled as a second reminder.
internal fun upcomingAppointments(events: List<PhoneEvent>, now: Long): List<PhoneEvent> =
    events.filter { !it.allDay && it.begin >= now && it.begin < now + 1440*MINUTE }
        .distinctBy { it.title to it.begin }.sortedBy { it.begin }.take(6)

@Composable
private fun RoutineCalendar(now: Long) {
    val c = LocalContext.current
    val permission = Manifest.permission.READ_CALENDAR
    fun allowed() = c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var visible by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var events by remember { mutableStateOf<List<PhoneEvent>>(emptyList()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { enabled = it }
    LifecycleResumeEffect(Unit) {
        visible = true
        onPauseOrDispose { visible = false }
    }
    LaunchedEffect(visible, enabled, now / MINUTE) {
        if (!visible || !enabled || !allowed()) {
            events = emptyList()
            if (visible && enabled) enabled = false
            return@LaunchedEffect
        }
        val found = withContext(Dispatchers.IO) {
            runCatching { phoneEvents(c, LocalDate.now(), 3L) }.getOrDefault(emptyList())
        }
        events = upcomingAppointments(found, now)
    }
    Panel {
        Toggle(stringResource(R.string.rt_calendar),enabled) { on ->
            if (on && !allowed()) ask.launch(permission) else enabled = on
        }
        if (visible && enabled) {
            if (events.isEmpty()) Text(stringResource(R.string.rt_nothing))
            for (event in events) {
                val time = stamp.format(moment(event.begin, java.time.ZoneId.systemDefault()))
                Text("$time   "+event.title)
            }
        }
    }
}
