package how.aasscc.meetingtimer

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread

private fun MainActivity.library()=prefs().all.filterKeys{it.startsWith("plan:")}.values.mapNotNull {
    runCatching {
        val obj=JSONObject(it as String)
        Talk(decode(obj),obj.optString("catalogue"))
    }.getOrNull()
}.sortedBy{it.plan.name.lowercase()}

private fun MainActivity.input(prompt:String,value:String="")=EditText(this).apply{
    hint=prompt;isSingleLine=true;setText(value)
}

internal fun MainActivity.talkLibrary(){
    val b=page(::home)
    val talks=library()
    b.put(label(tr("Talk library","Foredragsbibliotek"),26))
    val query=input(tr("Number, language, edition or variant","Nummer, sprog, udgave eller variant"))
    b.put(query)
    val results=column()
    fun search(){
        val matches=talks.filter{it.matches(query.text.toString())}
        results.removeAllViews()
        if(matches.isEmpty())results.put(label(tr("No matching plans","Ingen matchende dispositioner"),16,muted))
        matches.forEach{ talk->
            val p=talk.plan
            val detail=if(talk.catalogue.isEmpty()) "" else "\n"+talk.catalogue
            results.put(action(p.name+" · "+time(p.total)+detail){ready(p,true){talkLibrary()}})
        }
    }
    query.setOnEditorActionListener{_,_,_->search();true}
    b.put(row(action(tr("Search","Søg"),true){search()},action(tr("New plan","Ny disposition")){editor(seed=query.text.toString())}))
    b.put(action(tr("Import PDF or text","Importér PDF eller tekst")){pickOutlines()})
    b.put(row(action(tr("Import JSON","Importér JSON")){
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),42)
    },action(tr("Export library","Eksportér bibliotek")){
        if(talks.isEmpty()) toast(tr("Save a plan first","Gem først en disposition"))
        else if(talks.size>500 || talks.sumOf{it.plan.parts.size}>5000 || talkBundle(talks).toByteArray().size>512*1024)
            toast(tr("Library too large. Export plans individually.","Biblioteket er for stort. Eksportér én disposition ad gangen."))
        else exportPlans(talks)
    }))
    b.put(label(tr("Exports include names and section timings. Rehearsals stay on this device.",
        "Eksporten indeholder navne og tider for afsnit. Øvetider gemmes kun på denne enhed."),14,muted))
    b.put(results)
    search()
}

private fun MainActivity.exportPlans(talks:List<Talk>){
    prefs().edit().putString("pendingExport",talkBundle(talks)).apply()
    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("application/json").putExtra(Intent.EXTRA_TITLE,"meeting-timer-plans.json"),43)
}

internal fun MainActivity.talkFile(code:Int,uri:Uri){
    val export=prefs().getString("pendingExport",null)
    if(code==43)prefs().edit().remove("pendingExport").apply()
    val content=findViewById<android.view.ViewGroup>(android.R.id.content)
    val original=(content.getChildAt(0) as? android.view.ViewGroup)?.getChildAt(0)
    thread {
        val result=runCatching {
            if(code==42) parseBundle(requireNotNull(contentResolver.openInputStream(uri)).feedText())
            else {
                val bytes=requireNotNull(export).toByteArray()
                requireNotNull(contentResolver.openOutputStream(uri,"wt")).use{it.write(bytes)}
                emptyList()
            }
        }
        runOnUiThread{
            if(isDestroyed || isFinishing)return@runOnUiThread
            if(code==43)toast(if(result.isSuccess)tr("Plans exported","Dispositioner eksporteret") else tr("Export failed","Eksport mislykkedes"))
            else if(result.isFailure)toast(tr("Invalid plan file. No changes made.","Ugyldig fil. Ingen ændringer foretaget."))
            else if(original?.isAttachedToWindow==true && restore()==null)reviewImport(result.getOrThrow())
        }
    }
}

internal fun MainActivity.reviewImport(talks:List<Talk>){
    val b=page(::talkLibrary)
    val fresh=talks.filterNot{prefs().contains("plan:"+it.plan.name)}
    b.put(label(tr("Review import","Gennemse import"),24))
    b.put(label(tr("Existing names skipped","Eksisterende navne sprunget over")+" · "+(talks.size-fresh.size),16,muted))
    if(fresh.isEmpty())return
    fresh.forEach{ talk->
        val p=talk.plan
        b.put(label(p.name+" · "+time(p.total)+" "+talk.catalogue,17,mint))
        b.put(label(p.parts.joinToString("\n"){time(it.seconds)+"  "+it.name},15))
    }
    b.put(action(tr("Import plans","Importér dispositioner")+" · "+fresh.size,true){
        val edit=prefs().edit()
        fresh.filterNot{prefs().contains("plan:"+it.plan.name)}.forEach{edit.putString("plan:"+it.plan.name,it.json().toString())}
        edit.apply()
        talkLibrary()
    })
}

internal fun MainActivity.editor(p:Plan?=null,seed:String="",variant:Talk?=null){
    val b=page{if(p==null)talkLibrary() else ready(p,true)}
    b.put(label(tr("Talk plan","Disposition"),26))
    val base=variant?.plan ?: p
    val title=input(tr("Number or name","Nummer eller navn"),base?.name ?: seed)
    val list=EditText(this).apply {
        minLines=5;gravity=Gravity.TOP
        hint=tr("4 Introduction\n8 First point\n10 Second point\n5 Application\n3 Conclusion","4 Indledning\n8 Første punkt\n10 Andet punkt\n5 Anvendelse\n3 Afslutning")
        setText(base?.parts?.joinToString("\n"){time(it.seconds)+" "+it.name}?:"")
    }
    val catalogue=input(tr("Language, edition, variant (optional)","Sprog, udgave, variant (valgfrit)"),
        variant?.catalogue ?: library().find{it.plan==p}?.catalogue.orEmpty())
    b.put(title)
    b.put(label(tr("One section per line. Put minutes or mm:ss first.","Ét afsnit pr. linje. Skriv minutter eller mm:ss først."),15,muted))
    val cumulative=CheckBox(this).apply{ text=tr("Use elapsed targets instead of durations","Brug samlet tid ved slutningen af hvert afsnit") }
    cumulative.setOnCheckedChangeListener{_,checked->
        val parts=parseSections(list.text.toString(),!checked)
        if(parts!=null){
            var elapsed=0
            list.setText(parts.joinToString("\n"){elapsed+=it.seconds;time(if(checked)elapsed else it.seconds)+" "+it.name})
        }
    }
    b.put(cumulative);b.put(list);b.put(catalogue)
    if(variant!=null)b.put(label(time(variant.plan.total)+" · "+tr("Save under a new name to keep the original.","Gem under et nyt navn for at beholde originalen."),15,mint))
    b.put(action(tr("Save and preview","Gem og vis"),true){
        val name=title.text.toString().trim()
        val tags=catalogue.text.toString().trim()
        val parts=parseSections(list.text.toString(),cumulative.isChecked)
        if(!validLabel(name)||parts==null||(tags.isNotEmpty() && !validLabel(tags)))
            toast(tr("Check names and times. Limit 256 characters per label, 12 hours and 100 sections.","Tjek navne og tider. Højst 256 tegn pr. titel, 12 timer og 100 afsnit."))
        else if((variant!=null || name!=p?.name) && prefs().contains("plan:"+name))
            toast(tr("Name already saved. Choose another name.","Navnet er allerede i brug. Vælg et andet navn."))
        else {
            val plan=Plan(name,parts)
            prefs().edit().putString("plan:"+name,Talk(plan,tags).json().toString()).apply()
            ready(plan,true){talkLibrary()}
        }
    })
}

internal fun MainActivity.talkTools(b:LinearLayout,p:Plan){
    val talk=library().find{it.plan==p} ?: return
    if(talk.catalogue.isNotEmpty())b.put(label(talk.catalogue,15,muted))
    b.put(action(tr("Rescale a copy","Tilpas tiden i en kopi")){scaleTalk(talk)})
    b.put(row(action(tr("Rehearsals","Øvetider")){rehearsals(p)},action(tr("Export plan","Eksportér disposition")){exportPlans(listOf(talk))}))
}

private fun MainActivity.scaleTalk(talk:Talk){
    val p=talk.plan
    val b=page{ready(p,true)}
    b.put(label(p.name+" · "+time(p.total),22))
    b.put(label(tr("Target duration (minutes or mm:ss)","Ønsket varighed (minutter eller mm:ss)"),16,mint))
    val target=input("mm:ss","30:00")
    b.put(target)
    b.put(label(tr("Tick sections to keep their original duration.","Markér de afsnit der skal beholde deres varighed."),16,muted))
    val boxes=p.parts.map{part->
        val caption=time(part.seconds)+"  "+part.name
        CheckBox(this).apply{text=caption;b.put(this)}
    }
    b.put(action(tr("Review copy","Gennemse kopi"),true){
        val scaled=duration(target.text.toString())?.let{seconds-> p.rescale(seconds,boxes.indices.filter{boxes[it].isChecked}.toSet())}
        if(scaled==null)toast(tr("Check the target and leave room for unlocked sections.","Tjek tiden, og giv plads til de ulåste afsnit."))
        else editor(p,variant=talk.copy(plan=scaled.copy(name=p.name+" · "+time(scaled.total))))
    })
}

private fun MainActivity.history(p:Plan)=JSONArray(prefs().getString("history:"+p.name,"[]"))

internal fun MainActivity.recordRehearsal(r:Run,end:Long){
    if(r.plan.meeting || r.plan.conductor || library().none{it.plan==(r.original?:r.plan)})return
    val previous=history(r.plan)
    val session=JSONObject().put("date",System.currentTimeMillis()).put("plan",r.plan.encode())
        .put("elapsed",JSONArray((r.marks+end).map{r.elapsed(it)}))
    val latest=JSONArray().put(session)
    repeat(minOf(previous.length(),19)){latest.put(previous.getJSONObject(it))}
    prefs().edit().putString("history:"+r.plan.name,latest.toString()).apply()
}

private fun MainActivity.rehearsals(p:Plan){
    val b=page{ready(p,true)}
    val sessions=history(p)
    b.put(label(p.name,23))
    b.put(label(tr("Last 20 rehearsals · actual / planned","Seneste 20 øvetider · faktisk / planlagt"),16,mint))
    if(sessions.length()==0)b.put(label(tr("Mark splits during your talk to compare sections after finishing.","Markér tiderne under foredraget for at sammenligne afsnit bagefter.")))
    repeat(sessions.length()){ index->
        val row=sessions.getJSONObject(index)
        val original=decode(row.getJSONObject("plan"))
        val elapsed=row.getJSONArray("elapsed")
        val stamp=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(row.getLong("date")))
        b.put(label(stamp+" · "+time(elapsed.getInt(elapsed.length()-1))+" / "+time(original.total),17,mint))
        var previous=0
        repeat(elapsed.length()){i->
            val seconds=elapsed.getInt(i)-previous
            previous+=seconds
            val unmarked=i==elapsed.length()-1 && i<original.parts.lastIndex
            val name=if(unmarked)tr("Unmarked time","Umarkeret tid") else original.parts[i].name
            val budget=if(unmarked)original.parts.drop(i).sumOf{it.seconds} else original.parts[i].seconds
            b.put(label(name+" · "+time(seconds)+" / "+time(budget),15))
        }
    }
    if(sessions.length()>0)b.put(action(tr("Clear rehearsals","Slet øvetider")){
        AlertDialog.Builder(this).setMessage(tr("Clear history for this plan?","Slet øvetiderne for denne disposition?"))
            .setNegativeButton(tr("Cancel","Annullér"),null).setPositiveButton(tr("Clear","Slet")){_,_->
                prefs().edit().remove("history:"+p.name).apply();rehearsals(p)
            }.show()
    })
}
