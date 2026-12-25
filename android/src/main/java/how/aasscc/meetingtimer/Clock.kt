package how.aasscc.meetingtimer

import java.util.Locale

data class Part(val name:String, val seconds:Int)
data class Plan(val name:String, val parts:List<Part>, val meeting:Boolean=false) {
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
data class Run(val plan:Plan,val start:Long,val marks:List<Long> = emptyList()) {
    fun elapsed(now:Long)=((now-start).coerceAtLeast(0)/1000).toInt()
    val waiting get()=plan.meeting && plan.parts[marks.size].seconds==0
    val beforeBreak get()=plan.meeting && plan.parts.getOrNull(marks.size+1)?.seconds==0
    fun activeSeconds(now:Long):Int {
        val points=listOf(start)+marks+now
        return (0..marks.size).sumOf { i->
            if(plan.parts[i].seconds==0) 0 else elapsed(points[i+1])-elapsed(points[i])
        }
    }
    fun mark(now:Long):Run {
        if(marks.size>=plan.parts.lastIndex || now<(marks.lastOrNull()?:start)+500) return this
        return copy(marks=marks+now)
    }
    fun read(now:Long,danish:Boolean=false):Reading {
        fun txt(en:String,da:String)=if(danish) da else en
        val elapsed=elapsed(now)
        if(plan.meeting){
            val i=marks.size
            val part=plan.parts[i]
            val used=((now-(marks.lastOrNull()?:start))/1000).toInt()
            val left=part.seconds-used
            val next=plan.parts.drop(i+1).firstOrNull{it.seconds>0}
            if(waiting) return Reading(next?.let{time(it.seconds)} ?: "Done",
                txt("Ready · ","Klar · ")+(next?.name ?: txt("End of meeting","Mødet slutter")),txt("Clock stopped","Timeren er stoppet"),Int.MAX_VALUE)
            return Reading(time(left),part.name,
                (if(left<0) txt("Over","Over tid") else txt("Remaining","Tilbage"))+txt("   ·   Next: ","   ·   Næste: ")+(next?.name ?: txt("End of meeting","Mødet slutter"))+txt("   ·   Timed ","   ·   I alt ")+time(activeSeconds(now)),left)
        }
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

