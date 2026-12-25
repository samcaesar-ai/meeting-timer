package how.aasscc.meetingtimer

import android.os.SystemClock
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ArrayAdapter
import android.widget.Spinner
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

private data class MeetingEdits(val finish:String,val reserve:String,val times:List<String>,val visit:Boolean) {
    fun encode(source:Plan)=JSONObject().put("source",source.encode()).put("finish",finish)
        .put("reserve",reserve).put("times",JSONArray(times)).put("visit",visit).toString()
}

// A schedule revision can change a particular week or just append later weeks.
// Reuse only edits whose complete source programme still matches in a common language.
private fun restoreEdits(data:String,source:Plan):MeetingEdits?=runCatching {
    val json=JSONObject(data)
    require(decode(json.getJSONObject("source"))==source)
    val values=json.getJSONArray("times")
    require(values.length()==source.parts.count{it.seconds>0})
    MeetingEdits(json.getString("finish"),json.getString("reserve"),
        List(values.length()){values.getString(it)},json.getBoolean("visit"))
}.getOrNull()

internal fun MainActivity.localCancellation(b:LinearLayout,m:LocalDate,plan:Plan):Boolean {
    if(!prefs().getBoolean("cancelled:$m",false)) return false
    b.put(label(plan.name+" · "+tr("No meeting (local)","Intet møde (lokalt)"),16,muted))
    b.put(action(tr("Restore meeting","Gendan mødet")){
        prefs().edit().remove("cancelled:$m").apply()
        weeks(false)
    })
    return true
}

internal fun MainActivity.chairmanOptions(b:LinearLayout,p:Plan) {
    b.put(action(tr("Chairman mode","Ordstyrer")){chairmanSetup(p)})
    if(p==weekendPlan()) return
    val students=p.students()
    if(students.isNotEmpty()) b.put(action(tr("Student assignments only","Kun elevopgaver")){
        val body=page { choose(p) }
        body.put(label(p.name,23))
        students.forEach { s->
            body.put(action(s.name+" · "+time(s.seconds)){ ready(Plan(s.name,listOf(s)),false){choose(p)} })
        }
    })
}

private fun MainActivity.chairmanSetup(original:Plan,unsaved:MeetingEdits?=null) {
    val midweek=original!=weekendPlan()
    // Keep the localised week and its reference programme on the same feed revision.
    val (monday,source)=if(midweek) synchronized(Feeds) {
        val day=Feeds.current(this).weeks.entries.firstOrNull{it.value==original}?.key
        day to day?.let{if(danish()) Feeds.current(this,false).weeks[it] else original}
    } else null to weekend
    val storageKey="chairman:"+(monday?.toString()?:"weekend")
    val saved=source?.let{prefs().getString(storageKey,null)}
    val restored=if(saved!=null && source!=null)restoreEdits(saved,source) else null
    val draft=unsaved?:restored
    val b=page{choose(original)}
    b.put(label(tr("Chairman","Ordstyrer")+" · "+original.name,22))
    if(saved!=null){
        if(unsaved==null)b.put(label(if(restored!=null)tr("Using saved local timings","Bruger lokalt gemte tider")
            else tr("The programme changed. Check the new timings before saving again.",
                "Programmet er ændret. Tjek de nye tider inden du gemmer igen."),15,muted))
        b.put(action(tr("Reset local timings","Nulstil lokale tider")){
            prefs().edit().remove(storageKey).apply()
            chairmanSetup(original)
        })
    }
    b.put(label(tr("Finish time (24-hour clock)","Sluttidspunkt (24 timer)"),16,mint))
    fun field(value:String,description:String)=EditText(this).apply {
        isSingleLine=true
        contentDescription=description
        setText(value)
        setTextColor(white)
    }
    val fmt=DateTimeFormatter.ofPattern("HH:mm",Locale.UK)
    val key=if(midweek)"midweekFinish" else "weekendFinish"
    val end=field(draft?.finish?:prefs().getString(key,null)?:LocalTime.now().plusMinutes(105).format(fmt),
        tr("Finish time","Sluttidspunkt"))
    b.put(end)
    b.put(label(tr("Estimate for remaining songs, prayers and transitions (minutes or mm:ss). Leave blank to show unallocated time.",
        "Anslået tid til resten af sangene, bønnerne og skiftene (minutter eller mm:ss). Lad feltet stå tomt for at se ufordelt tid."),15,muted))
    val reserve=field(draft?.reserve?:"",tr("Estimated shared time","Anslået fælles tid"))
    b.put(reserve)
    val parts=original.parts.filter{it.seconds>0}
    val values=parts.mapIndexed { i,p->field(draft?.times?.get(i)?:time(p.seconds),p.name)}
    val studyIndex=parts.size-2
    var visit=draft?.visit?:false
    val service=tr("Service talk","Tjenesteforedrag")
    val list=column()
    val names=parts.map {label(it.name)}
    parts.indices.forEach{ i->list.put(row(names[i],values[i]))}
    fun updateStudy(){
        val name=if(visit)service else parts[studyIndex].name
        names[studyIndex].text=name
        values[studyIndex].contentDescription=name
    }
    if(midweek){
        if(parts.filterNot{it.isCounsel()}.sumOf{it.seconds}!=85*60)
            b.put(label(tr("Check this week. The total before counsel differs from 85 minutes.",
                "Tjek denne uge. Tiden uden vejledning afviger fra 85 minutter."),16,colour(30)))
        val toggle=android.widget.CheckBox(this).apply{
            setTextColor(white)
            text=tr("Circuit visit · replace the Bible study with a 30-minute service talk",
                "Kredstilsynsmandens besøg · erstat bibelstudiet med et tjenesteforedrag på 30 minutter")
            isChecked=visit
            updateStudy()
            setOnCheckedChangeListener{_,checked->
                visit=checked
                values[studyIndex].setText(if(checked)"30:00" else time(parts[studyIndex].seconds))
                updateStudy()
            }
        }
        b.put(toggle)
        if(monday!=null)b.put(action(tr("No local meeting this week","Intet lokalt møde denne uge")){
            prefs().edit().putBoolean("cancelled:$monday",true).apply()
            weeks(false)
        })
    }
    b.put(label(tr("Edit mm:ss or enter 0 to skip. Skipping an assignment also skips its counsel.",
        "Ret mm:ss eller skriv 0 for at springe over. Springes en elevopgave over, udelades vejledningen også."),15,muted))
    b.put(list)
    b.put(action(tr("Review meeting","Gennemgå mødet"),true){
        val target=runCatching{ LocalTime.parse(end.text.toString().trim(),fmt) }.getOrNull()
        if(target==null || target.format(fmt)!=end.text.toString().trim())
            return@action toast(tr("Enter HH:mm, e.g. 21:15","Angiv TT:mm, fx 21:15"))
        val shared=reserve.text.toString().trim()
        val allowance=if(shared.isEmpty() || shared=="0") 0 else duration(shared)
            ?:return@action toast(tr("Check estimated time","Tjek den anslåede tid"))
        val edited=mutableListOf<Part>()
        var skipped=false
        parts.forEachIndexed { i,part->
            val value=values[i].text.toString().trim()
            skipped=value in setOf("0","00","00:00","0:00") || (part.isCounsel() && skipped)
            if(!skipped){
                val secs=duration(value) ?:return@action toast(tr("Check time for ","Tjek tiden for ")+part.name)
                edited+=Part(if(visit && i==studyIndex) service else part.name,secs)
            }
        }
        if(edited.isEmpty() || edited.sumOf{it.seconds}+allowance>43200)
            return@action toast(tr("Choose at least one item, maximum 12 hours","Vælg mindst ét punkt, højst 12 timer"))
        // The chairman reviews the meeting before the service talk on a circuit visit.
        if(visit && edited.size>=2 && edited[edited.lastIndex-1].name==service)
            edited.add(edited.removeAt(edited.lastIndex-1))
        val plan=original.copy(parts=edited)
        val edits=MeetingEdits(target.format(fmt),shared,values.map{it.text.toString().trim()},visit)
        val preview=page {chairmanSetup(original,edits)}
        preview.put(label(original.name+" · "+target.format(fmt),22))
        preview.put(label(tr("Timed items ","Punkter med tid ")+time(plan.total)+
            tr(" · Estimate "," · Anslået tid ")+time(allowance),17,mint))
        preview.put(label(tr("Start after prayer. Tap End part at each handover, then Start next when the next part begins. The deadline keeps running.",
            "Start efter bønnen. Tryk på Afslut punkt ved hvert skift og på Start næste når næste punkt begynder. Mødets sluttid ændres ikke."),16,muted))
        preview.put(label(tr("Start with","Begynd med"),15,mint))
        val join=Spinner(this).apply {
            adapter=ArrayAdapter(this@chairmanSetup,android.R.layout.simple_spinner_dropdown_item,
                edited.map{it.name})
        }
        preview.put(join)
        preview.put(action("Start",true){
            val deadline=target.toSecondOfDay()
            val seconds=untilFinish(LocalTime.now().toSecondOfDay(),deadline)
            if(seconds==null) toast(tr("Set a finish time within the next 12 hours","Vælg en sluttid inden for de næste 12 timer"))
            else {
                prefs().edit().putString(key,target.format(fmt)).apply()
                val selected=plan.copy(parts=edited.drop(join.selectedItemPosition.coerceAtLeast(0))).withHandovers()
                val r=Run(selected,SystemClock.elapsedRealtime(),finish=deadline,budget=seconds,reserve=allowance)
                save(r)
                live(r)
            }
        })
        if(source!=null){
            val saveText=if(midweek)tr("Save for this week","Gem for denne uge")
                else tr("Save weekend defaults","Gem som standard for weekendmøder")
            preview.put(action(saveText){
                prefs().edit().putString(storageKey,edits.encode(source)).apply()
                toast(tr("Timings saved on this device","Tiderne er gemt på denne enhed"))
            })
        }
        edited.forEach { preview.put(label(it.name+" · "+time(it.seconds))) }
    })
}
