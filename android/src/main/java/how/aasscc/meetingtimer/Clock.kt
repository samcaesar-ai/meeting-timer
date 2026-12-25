package how.aasscc.meetingtimer

import java.util.Locale

data class Part(val name:String, val seconds:Int)
data class Plan(val name:String, val parts:List<Part>, val meeting:Boolean=false, val conductor:Boolean=false) {
    val total=parts.sumOf { it.seconds }
    val ends=parts.runningFold(0) { t,p -> t+p.seconds }.drop(1)
}
fun duration(s:String):Int? {
    val match=Regex("""([0-9]{1,3})(?::([0-5][0-9]))?""").matchEntire(s.trim()) ?: return null
    return (match.groupValues[1].toInt()*60+(match.groupValues[2].toIntOrNull()?:0)).takeIf { it in 1..43200 }
}
fun time(s:Int):String {
    val n=kotlin.math.abs(s)
    return (if(s<0) "+" else "")+String.format(Locale.UK,"%02d:%02d",n/60,n%60)
}
val weekend=Plan("Weekend",listOf(Part("Public talk",1800),
    Part("Ready",0),Part("Watchtower Study",3600)),true)

val danishWeekend=Plan("Weekendmøde",listOf(Part("Offentligt foredrag",1800),
    Part("Klar",0),Part("Vagttårnsstudiet",3600)),true)

data class Reading(val digits:String,val cue:String,val detail:String,val remaining:Int)
data class Run(val plan:Plan,val start:Long,val marks:List<Long> = emptyList(),
    val finish:Int=-1, val budget:Int=0, val reserve:Int=0,val pauses:List<Long> = emptyList(),val original:Plan?=null) {
    // Alternating pause and resume timestamps leave the original marks intact.
    val paused get()=pauses.size%2==1
    fun togglePause(now:Long):Run {
        if(waiting || now<maxOf(marks.lastOrNull()?:start,pauses.lastOrNull()?:start))return this
        return copy(pauses=pauses+now)
    }
    fun wallElapsed(now:Long)=((now-start).coerceAtLeast(0)/1000).toInt()
    private fun timedMillis(now:Long):Long {
        var time=(now-start).coerceAtLeast(0)
        for(i in pauses.indices step 2){
            if(pauses[i]>=now)break
            time-=minOf(now,pauses.getOrNull(i+1)?:now)-pauses[i]
        }
        return time
    }
    fun elapsed(now:Long)=(timedMillis(now)/1000).toInt()
    val waiting get()=plan.meeting && plan.parts[marks.size].seconds==0
    val beforeBreak get()=plan.meeting && plan.parts.getOrNull(marks.size+1)?.seconds==0
    fun activeSeconds(now:Long):Int {
        val points=listOf(start)+marks+now
        return (0..marks.size).sumOf { i->
            if(plan.parts[i].seconds==0) 0 else elapsed(points[i+1])-elapsed(points[i])
        }
    }
    fun mark(now:Long):Run {
        if(paused || marks.size>=plan.parts.lastIndex || now<(marks.lastOrNull()?:start)+500) return this
        return copy(marks=marks+now)
    }
    fun read(now:Long,danish:Boolean=false):Reading {
        val reading=readingAt(now,danish)
        return if(paused)reading.copy(cue=(if(danish)"Pause · " else "Paused · ")+reading.cue) else reading
    }
    private fun readingAt(now:Long,danish:Boolean):Reading {
        fun txt(en:String,da:String)=if(danish) da else en
        val elapsed=elapsed(now)
        if(plan.meeting){
            val status=if(finish<0) "" else "\n"+chairmanStatus(now,danish)
            val i=marks.size
            val part=plan.parts[i]
            val used=((timedMillis(now)-timedMillis(marks.lastOrNull()?:start))/1000).toInt()
            val left=part.seconds-used
            val next=plan.parts.drop(i+1).firstOrNull{it.seconds>0}
            if(waiting) return Reading(next?.let{time(it.seconds)} ?: "Done",
                txt("Ready · ","Klar · ")+(next?.name ?: txt("End of meeting","Mødet slutter")),txt("Clock stopped","Timeren er stoppet")+status,Int.MAX_VALUE)
            return Reading(time(left),part.name,
                (if(left<0) txt("Over","Over tid") else txt("Remaining","Tilbage"))+txt("   ·   Next: ","   ·   Næste: ")+(next?.name ?: txt("End of meeting","Mødet slutter"))+txt("   ·   Timed ","   ·   I alt ")+time(activeSeconds(now))+status,left)
        }
        if(plan.conductor) return conductorReading(now,danish)
        val left=plan.total-elapsed
        val i=plan.ends.indexOfFirst { it>elapsed }
        val cue=when {
            left<0 -> txt("Over time","Over tid")
            left==0 -> txt("Time up","Tiden er gået")
            plan.parts.size==1 -> plan.name
            i==plan.parts.lastIndex -> txt("Final section","Sidste afsnit")
            else -> time(plan.ends[i]-elapsed)+"  →  "+plan.parts[i+1].name
        }
        val delta=marks.lastOrNull()?.let { elapsed(it)-plan.ends[marks.lastIndex] }
        val status=when {
            delta==null -> ""
            delta==0 -> txt("On time","Til tiden")
            delta>0 -> time(delta)+txt(" late"," forsinket")
            else -> time(-delta)+txt(" early"," før tid")
        }
        val label=if(i>=0 && plan.parts.size>1) txt("Planned: ","Planlagt: ")+plan.parts[i].name else txt("Elapsed ","Forløbet ")+time(elapsed)
        return Reading(time(left),cue,label+if(delta!=null) txt("   ·   Mark ","   ·   Mærke ")+marks.size+": "+status else "",left)
    }
}

// The end clock is fixed at Start. The budget uses elapsed realtime even over midnight.
internal fun untilFinish(start:Int,finish:Int):Int? =
    Math.floorMod(finish-start,86400).takeIf { it in 1..43200 }

internal data class Outlook(val toEnd:Int,val slack:Int,val latest:Int,val outstanding:Int)
internal fun Run.outlook(now:Long):Outlook {
    val i=marks.size
    val elapsed=elapsed(now)
    // The estimate covers all remaining shared time, including untimed handovers.
    val shared=(reserve-(elapsed-activeSeconds(now))).coerceAtLeast(0)
    val future=plan.total-plan.ends[i]+shared
    val current=(plan.parts[i].seconds-elapsed+elapsed(marks.lastOrNull()?:start)).coerceAtLeast(0)
    val remaining=budget-wallElapsed(now)
    return Outlook(remaining,remaining-future-current,
        Math.floorMod(finish-future,86400),shared)
}

fun Run.chairmanStatus(now:Long,danish:Boolean,compact:Boolean=false):String {
    if(finish<0) return ""
    fun t(en:String,da:String)=if(danish)da else en
    fun clock(s:Int)=String.format(Locale.UK,"%02d:%02d",s/3600,s/60%60)
    val v=outlook(now)
    val delta=when{
        v.slack<0 -> t("Short ","Mangler ")
        reserve==0 -> t("Unallocated ","Ikke fordelt ")
        else -> t("Est. spare ","Anslået luft ")
    }+time(kotlin.math.abs(v.slack))
    if(compact) return clock(finish)+" · "+delta
    val limit=if(waiting) t("Start by ","Start senest ") else t("End by ","Slut senest ")
    return t("Meeting ends ","Mødet slutter ")+clock(finish)+" ("+time(v.toEnd)+") · "+
        limit+clock(v.latest)+" · "+delta+
        t(" · Timed work left "," · Resterende punkter ")+time(v.toEnd-v.slack-v.outstanding)
}

internal fun Part.isCounsel()=name.startsWith("Counsel after ") || name.startsWith("Vejledning efter punkt ")
internal fun Plan.students()=parts.filterIndexed { i,_ -> parts.getOrNull(i+1)?.isCounsel()==true }

internal fun Plan.withHandovers():Plan {
    val timed=parts.filter { it.seconds>0 }
    return copy(parts=buildList {
        timed.forEachIndexed { i,p->
            if(i>0) add(Part("",0))
            add(p)
        }
    })
}
