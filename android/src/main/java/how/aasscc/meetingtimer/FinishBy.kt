package how.aasscc.meetingtimer

import android.app.AlertDialog
import android.os.SystemClock
import android.widget.*
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Preserve elapsed planned time and all marked sections, including early marks.
// Distribute the change over the remaining unlocked portions only.
internal fun Run.fitTalk(elapsed:Int,target:Int,locked:Set<Int>):Plan? {
    if(plan.meeting || plan.conductor || target !in 1..43200 || elapsed !in 0 until target)return null
    val first=maxOf(marks.size,plan.ends.count{it<=elapsed})
    if(first>=plan.parts.size)return null
    val prefix=plan.ends.getOrNull(first-1)?:0
    val used=(elapsed-prefix).coerceAtLeast(0)
    val rest=plan.parts.drop(first).toMutableList()
    rest[0]=rest[0].copy(seconds=rest[0].seconds-used)
    val scaled=Plan(plan.name,rest).rescale(target-prefix-used,locked.map{it-first}.filter{it>=0}.toSet())?:return null
    val result=scaled.parts.toMutableList()
    result[0]=result[0].copy(seconds=result[0].seconds+used)
    return plan.copy(parts=plan.parts.take(first)+result)
}

internal fun MainActivity.finishBy(r:Run){
    val fmt=DateTimeFormatter.ofPattern("HH:mm",Locale.UK)
    val elapsed=r.elapsed(SystemClock.elapsedRealtime())
    val first=maxOf(r.marks.size,r.plan.ends.count{it<=elapsed})
    if(first>=r.plan.parts.size)return toast(tr("No planned time left","Ingen planlagt tid tilbage"))
    val body=column()
    val input=EditText(this).apply{
        isSingleLine=true
        setText(LocalTime.now().plusSeconds((r.plan.total-elapsed).toLong()).format(fmt))
    }
    body.put(label(tr("Finish at (24-hour clock)","Sluttidspunkt (24 timer)"),16,mint))
    body.put(input)
    body.put(label(tr("Tick sections to protect their time. The clock keeps running. Pausing later moves the finish.",
        "Markér afsnit der skal beholde deres tid. Uret går videre. En senere pause udskyder sluttidspunktet."),15))
    val boxes=(first..r.plan.parts.lastIndex).associateWith{i->
        CheckBox(this).apply{text=r.plan.parts[i].name;body.put(this)}
    }
    val title=tr("Finish by","Slut senest")
    val dialog=AlertDialog.Builder(this).setTitle(title).setView(ScrollView(this).apply{addView(body)})
        .setNegativeButton(tr("Cancel","Annuller"),null)
        .setPositiveButton(tr("Preview","Vis forslag"),null).show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
        val text=input.text.toString().trim()
        val finish=runCatching{LocalTime.parse(text,fmt)}.getOrNull()
        val seconds=finish?.takeIf{it.format(fmt)==text}?.let{untilFinish(LocalTime.now().toSecondOfDay(),it.toSecondOfDay())}
        val now=r.elapsed(SystemClock.elapsedRealtime())
        val proposed=seconds?.let{r.fitTalk(now,now+it,boxes.filterValues{it.isChecked}.keys)}
        if(proposed==null){
            toast(tr("Check HH:mm and leave time for unlocked sections.","Tjek TT:mm og afsæt tid til de ulåste afsnit."))
            return@setOnClickListener
        }
        dialog.dismiss()
        val summary=proposed.parts.indices.filter{proposed.parts[it]!=r.plan.parts[it]}.joinToString("\n"){
            proposed.parts[it].name+"   "+time(r.plan.parts[it].seconds)+" → "+time(proposed.parts[it].seconds)
        }
        AlertDialog.Builder(this).setTitle("$title $text")
            .setMessage(tr("This session only","Kun denne gang")+"\n"+summary)
            .setNegativeButton(tr("Cancel","Annuller"),null)
            .setPositiveButton(tr("Apply","Anvend")){_,_->
                val current=r.elapsed(SystemClock.elapsedRealtime())
                if(restore()!=r || current>=proposed.total || proposed.parts.indices.any{
                    proposed.parts[it]!=r.plan.parts[it] && minOf(proposed.ends[it],r.plan.ends[it])<=current
                })toast(tr("Timing changed. Preview again.","Tiden har ændret sig. Se forslaget igen."))
                else {
                    val adjusted=r.copy(plan=proposed,original=r.original?:r.plan)
                    save(adjusted)
                    live(adjusted)
                }
            }.show()
    }
}
