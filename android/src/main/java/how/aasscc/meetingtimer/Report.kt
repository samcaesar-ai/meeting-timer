package how.aasscc.meetingtimer

import android.app.AlertDialog
import android.content.Context
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

private const val REPORTS="meetingReports"
private const val LIMIT=10

private data class Report(val date:LocalDateTime,val plan:Plan,val actual:List<Int>,val untilEnd:Int?) {
    val reached=plan.parts.take(actual.size)
    val planned=reached.sumOf{it.seconds}
    val timed=actual.sum()
    fun encode()=JSONObject().put("date",date.toString()).put("plan",plan.encode())
        .put("actual",JSONArray(actual)).put("untilEnd",untilEnd)
}

private fun Context.reports():List<Report>{
    val list=runCatching{JSONArray(prefs().getString(REPORTS,"[]"))}.getOrNull()?:return emptyList()
    return (0 until minOf(LIMIT,list.length())).mapNotNull{ i->
        runCatching{
            val row=list.getJSONObject(i)
            val plan=decode(row.getJSONObject("plan"))
            val times=row.getJSONArray("actual")
            require(plan.meeting && times.length() in 1..plan.parts.size)
            Report(LocalDateTime.parse(row.getString("date")),plan,List(times.length()){times.getInt(it)},
                if(row.isNull("untilEnd")) null else row.getInt("untilEnd"))
        }.getOrNull()
    }
}

// Store durations only, never raw device uptime or an inferred result for an unstarted part.
internal fun Context.recordMeeting(run:Run,end:Long){
    if(!run.plan.meeting)return
    val times=(run.marks+end).mapIndexedNotNull{ i,t->
        if(run.plan.parts[i].seconds==0) null
        else run.elapsed(t)-run.elapsed(run.marks.getOrNull(i-1)?:run.start)
    }
    val plan=run.plan.copy(parts=run.plan.parts.filter{it.seconds>0})
    val report=Report(LocalDateTime.now(),plan,times,if(run.finish<0)null else run.budget-run.wallElapsed(end))
    val rows=JSONArray().put(report.encode())
    reports().take(LIMIT-1).forEach {rows.put(it.encode())}
    prefs().edit().putString(REPORTS,rows.toString()).apply()
}

internal fun MainActivity.meetingReports(){
    val body=page(::home)
    body.put(label(tr("Meeting reports","Møderapporter"),26))
    body.put(label(tr("The last 10 meetings on this device. Breaks are excluded.",
        "De seneste 10 møder på denne enhed. Pauser er ikke medregnet."),16,muted))
    val history=reports()
    if(history.isEmpty()){
        body.put(label(tr("No meeting reports yet","Ingen møderapporter endnu")))
        return
    }
    val fmt=DateTimeFormatter.ofPattern(if(danish())"d. MMM yyyy HH:mm" else "d MMM yyyy HH:mm",
        if(danish())Locale.forLanguageTag("da-DK") else Locale.UK)
    history.forEach{ report->
        val title=report.plan.name+" · "+report.date.format(fmt)
        val count=report.actual.size.toString()+"/"+report.plan.parts.size
        body.put(action(title+"\n"+time(report.timed)+" · "+count+tr(" items timed"," punkter målt")){
            val detail=page {meetingReports()}
            detail.put(label(title,22))
            detail.put(label(tr("Actual / planned for timed items","Faktisk / planlagt tid for målte punkter"),16,muted))
            detail.put(label(time(report.timed)+" / "+time(report.planned),28,mint))
            report.untilEnd?.let{left->
                val desc=if(left<0)tr("Past deadline ","Efter sluttidspunktet ") else tr("Until deadline ","Til sluttidspunktet ")
                detail.put(label(desc+time(kotlin.math.abs(left)),16,muted))
            }
            report.plan.parts.forEachIndexed{ i,p->
                val actual=report.actual.getOrNull(i)
                val value=actual?.let(::time)?:tr("Not started","Ikke påbegyndt")
                detail.put(label(p.name+"\n"+value+" / "+time(p.seconds),17,
                    if(actual==null)muted else if(actual>p.seconds)colour(-1) else white))
            }
        })
    }
    body.put(action(tr("Clear meeting reports","Slet møderapporter")){
        AlertDialog.Builder(this)
            .setMessage(tr("Delete all meeting reports on this device?","Slet alle møderapporter på denne enhed?"))
            .setNegativeButton(tr("Cancel","Annuller"),null)
            .setPositiveButton(tr("Delete","Slet")){_,_->
                prefs().edit().remove(REPORTS).apply()
                meetingReports()
            }.show()
    })
}
