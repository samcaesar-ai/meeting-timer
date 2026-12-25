package how.aasscc.meetingtimer

import android.view.Gravity
import android.widget.EditText

private const val VIDEO="▶ "

// A plain line has weight 1. Use *2 for double weight or @mm:ss for protected playback.
internal fun studyPlan(name:String,total:Int,lines:String):Plan {
    val groups=lines.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.map { line ->
        val token=line.substringBefore(' ')
        val label=line.substringAfter(' ',"").trim()
        require(!line.startsWith(VIDEO))
        when(line.first()){
            '@' -> {
                require(label.isNotBlank())
                Part(VIDEO+label,requireNotNull(duration(token.drop(1))))
            }
            '*' -> {
                val weight=token.drop(1).toInt()
                require(weight in 1..100 && label.isNotBlank() && !label.startsWith(VIDEO))
                Part(label,-weight)
            }
            else -> Part(line,-1)
        }
    }.toList()
    require(groups.size in 1..100 && total in 1..43200)
    val pool=total-groups.sumOf{maxOf(0,it.seconds)}
    val weight=groups.sumOf{maxOf(0,-it.seconds)}
    require(weight>0 && pool>=weight)
    var used=0
    return Plan(name,groups.map {
        if(it.seconds>0) it else {
            val start=pool*used/weight
            used-=it.seconds
            it.copy(seconds=pool*used/weight-start)
        }
    },conductor=true)
}

internal fun Run.conductorReading(now:Long,da:Boolean):Reading {
    fun txt(en:String,dn:String)=if(da)dn else en
    val part=plan.parts[marks.size]
    val started=elapsed(marks.lastOrNull()?:start)
    val spent=elapsed(now)-started
    val left=plan.total-elapsed(now)
    val video=part.name.startsWith(VIDEO)
    val remaining=plan.parts.drop(marks.size)
    val reserved=remaining.filter{it.name.startsWith(VIDEO)}.sumOf{it.seconds}
    val speaking=remaining.sumOf{it.seconds}-reserved
    val target=if(video) part.seconds else
        (plan.total-started-reserved).coerceAtLeast(0)*part.seconds/speaking
    val outstanding=reserved-if(video)spent.coerceIn(0,part.seconds) else 0
    val next=plan.parts.getOrNull(marks.size+1)
    val detail=txt("Total left ","Tid tilbage ")+time(left)+
        txt(" · Discussion "," · Drøftelse ")+time(left-outstanding)+
        (if(outstanding>0)" · ▶ "+time(outstanding) else "")+
        (if(next!=null)txt("\nNext · ","\nNæste · ")+next.name else "")
    return Reading(time(target-spent),part.name,detail,minOf(target-spent,if(video)left else left-outstanding))
}

internal fun MainActivity.conductor(source:Plan?=null,parent:()->Unit=::home){
    val b=page(parent)
    val name=source?.name?:tr("Study conductor","Studieleder")
    b.put(label(name,26))
    b.put(label(tr("Total including videos, in minutes or mm:ss","Samlet tid med videoer i minutter eller mm:ss"),15,muted))
    val lengthKey=if(source==null)"studyLength" else "itemLength"
    val groupKey=if(source==null)"studyGroups" else "itemGroups"
    val total=EditText(this).apply{isSingleLine=true;setText(source?.let{time(it.total)}?:prefs().getString(lengthKey,"60"))}
    b.put(total)
    b.put(label(tr("One group per line. Use *2 for twice the time or @6 for a six-minute video. Mark each change to rebalance the remaining groups.",
        "Én gruppe pr. linje. Skriv *2 for dobbelt tid eller @6 for en video på seks minutter. Markér hvert skift for at fordele den resterende tid på ny."),16))
    val groups=EditText(this).apply {
        minLines=5;gravity=Gravity.TOP
        val example=if(source!=null)tr("Introduction\nDiscussion","Indledning\nDrøftelse") else tr("1–3\n*2 4–7\n8–10\n*2 11–15\nReview","1–3\n*2 4–7\n8–10\n*2 11–15\nRepetition")
        setText(prefs().getString(groupKey,example))
    }
    b.put(groups)
    b.put(action(tr("Preview timings","Vis tidsplan"),true){
        val lines=groups.text.toString()
        val length=total.text.toString()
        val p=runCatching { studyPlan(name,requireNotNull(duration(length)),lines) }.getOrNull()
        if(p==null) toast(tr("Check durations and labels. Allow time for discussion. Maximum 100 groups.","Tjek tider og navne. Afsæt tid til drøftelsen. Højst 100 grupper."))
        else {
            prefs().edit().putString(groupKey,lines).putString(lengthKey,length).apply()
            ready(p,false){conductor(source?.copy(parts=listOf(Part(name,p.total))),parent)}
        }
    })
}
