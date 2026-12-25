package how.aasscc.meetingtimer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.CheckBox
import android.widget.EditText
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.Writer
import java.nio.ByteBuffer
import kotlin.concurrent.thread

private const val maxFiles=20
private const val byteLimit=8*1024*1024
private const val characterLimit=512*1024
private class OutlineLimit:Exception()

internal data class OutlineDraft(val number:String?,val parts:List<Part>,val skipped:Int)
private val whitespace=Regex("""[\s\p{Z}]+""")
private val talkNumber=Regex("""(?i)^(?:No|Nr)\.?\s*([0-9]{1,4})\b""")
private val minuteToken=Regex("""(?i)(?<![0-9])([0-9]{1,3})\s*min(?:s|utes?|ut(?:ter)?)?\b\.?""")
private val exclude=Regex("""(?i)^(?:total|i alt|samlet|varighed|duration|time allotted|to be covered|note|bemærk|no\.|nr\.)\b""")
private val timeRange=Regex("""\d\s*[-–—.,:]$""")
private val shortTitle=Regex("""[\p{Lu}][\p{L}’'-]*(?: [\p{Lu}][\p{L}’'-]*){0,5}""")
private val numbered=Regex("""^(?:[0-9]{1,3}|[IVX]+)[.):]?($|\s)""")

// Only retain candidate headings. Reject ranges, mixed units, totals and body prose.
internal fun extractOutline(text:String):OutlineDraft {
    if(text.length>characterLimit)throw OutlineLimit()
    var number:String?=null
    val parts=mutableListOf<Part>()
    var skipped=0
    for(raw in text.lineSequence()){
        val line=raw.trim().replace(whitespace," ")
        if(number==null)number=talkNumber.find(line)?.groupValues?.get(1)
        val token=minuteToken.find(line) ?: continue
        skipped++
        if(line.length>300 || token.next()!=null)continue
        val minutes=token.groupValues[1].toIntOrNull()?.takeIf{it in 1..720} ?: continue
        val before=line.take(token.range.first).trimEnd()
        val after=line.drop(token.range.last+1).trim()
        if(timeRange.containsMatchIn(before))continue
        val label=when {
            before.endsWith('(') && after==")" -> before.dropLast(1)
            before.endsWith('[') && after=="]" -> before.dropLast(1)
            after.isEmpty() && before.lastOrNull() in listOf(':','-','–','—') -> before.dropLast(1)
            after.isEmpty() && token.range.first>0 && line[token.range.first-1]==' ' &&
                (numbered.containsMatchIn(before) || before.uppercase()==before || shortTitle.matches(before)) -> before
            else -> continue
        }.trim()
        if(!validLabel(label) || exclude.containsMatchIn(label) || talkNumber.containsMatchIn(label))continue
        val hasNumber=numbered.containsMatchIn(label)
        if(!hasNumber && (label.none(Char::isLetter) || label.first().isLowerCase()))continue
        if(label.endsWith('.') && !hasNumber)continue
        if(parts.size>=100)throw OutlineLimit()
        parts+=Part(label,minutes*60)
        skipped--
    }
    return OutlineDraft(number,parts,skipped)
}

internal fun Context.outlineFromBytes(bytes:ByteArray):OutlineDraft {
    if(bytes.size>byteLimit)throw OutlineLimit()
    if(!bytes.take(5).toByteArray().contentEquals("%PDF-".toByteArray())){
        val text=Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        require('\u0000' !in text)
        return extractOutline(text.removePrefix("\uFEFF"))
    }
    PDFBoxResourceLoader.init(applicationContext)
    return PDDocument.load(bytes).use{ pdf->
        require(!pdf.isEncrypted && pdf.currentAccessPermission.canExtractContent())
        if(pdf.numberOfPages>40)throw OutlineLimit()
        val buffer=StringBuilder()
        val writer=object:Writer(){
            override fun write(c:CharArray,start:Int,len:Int){
                if(len>characterLimit-buffer.length)throw OutlineLimit()
                buffer.append(c,start,len)
            }
            override fun flush()=Unit
            override fun close()=Unit
        }
        PDFTextStripper().apply{sortByPosition=true}.writeText(pdf,writer)
        extractOutline(buffer.toString())
    }
}

private fun Context.loadOutline(uri:Uri):OutlineDraft {
    require(uri.scheme=="content")
    val input=requireNotNull(contentResolver.openInputStream(uri))
    return input.use {
        val bytes=ByteArrayOutputStream()
        val chunk=ByteArray(16384)
        while(true){
            val count=it.read(chunk)
            if(count<0)break
            if(count>byteLimit-bytes.size())throw OutlineLimit()
            bytes.write(chunk,0,count)
        }
        outlineFromBytes(bytes.toByteArray())
    }
}

internal fun MainActivity.pickOutlines(){
    val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("application/pdf","text/plain"))
        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).putExtra(Intent.EXTRA_LOCAL_ONLY,true)
    try{startActivityForResult(intent,44)}
    catch(_:android.content.ActivityNotFoundException){toast(tr("No file picker available","Ingen filvælger tilgængelig"))}
}

internal data class OutlineResult(val filename:String,val draft:OutlineDraft?,val error:String?=null)

internal fun MainActivity.readOutlines(data:Intent){
    val uris=buildList {
        data.data?.let{add(it)}
        data.clipData?.let{clip->repeat(clip.itemCount){i->clip.getItemAt(i).uri?.let{add(it)}}}
    }.distinct()
    if(uris.size !in 1..maxFiles || uris.any{it.scheme!="content"}){
        toast(tr("Choose 1 to 20 local PDF or text files.","Vælg 1 til 20 lokale PDF- eller tekstfiler."))
        return
    }
    val page=page(::talkLibrary)
    val status=label(tr("Reading local outlines…","Læser lokale dispositioner…"),22)
    page.put(status)
    thread {
        val results=mutableListOf<OutlineResult>()
        for((index,uri) in uris.withIndex()){
            if(isDestroyed || isFinishing)return@thread
            val filename=runCatching{
                contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
                    if(it.moveToFirst())it.getString(0)?.take(200)?.takeIf(::validLabel) else null
                }
            }.getOrNull() ?: tr("File ","Fil ")+(index+1)
            results+=try{
                OutlineResult(filename,loadOutline(uri))
            }catch(_:OutlineLimit){
                OutlineResult(filename,null,tr("File too large. Limit 8 MiB, 40 PDF pages, 512k characters and 100 headings.",
                    "Filen er for stor. Højst 8 MiB, 40 PDF-sider, 512.000 tegn og 100 overskrifter."))
            }catch(_:LinkageError){
                OutlineResult(filename,null,tr("Unsupported PDF. Try an unlocked text file.","PDF-filen understøttes ikke. Prøv en ulåst tekstfil."))
            }catch(_:Exception){
                OutlineResult(filename,null,tr("Cannot read file. Use an unlocked text PDF or UTF-8 text.",
                    "Kan ikke læse filen. Brug en ulåst PDF med tekst eller UTF-8-tekst."))
            }
        }
        runOnUiThread{
            if(!isDestroyed && !isFinishing && page.isAttachedToWindow && restore()==null)reviewOutlines(results)
        }
    }
}

internal fun MainActivity.reviewOutlines(results:List<OutlineResult>){
    val b=page(::talkLibrary)
    b.put(label(tr("Check outline timings","Tjek tiderne i dispositionerne"),24))
    b.put(label(tr("Only headings with explicit minutes are suggested. Check for missing or extra sections. Edit or remove lines before previewing. Use minutes or mm:ss followed by a heading.",
        "Kun overskrifter med minutangivelse foreslås. Tjek om der mangler afsnit eller er for mange. Ret eller fjern linjer før gennemsyn. Skriv minutter eller mm:ss efterfulgt af en overskrift."),16,muted))
    val rows=results.mapNotNull{ result->
        b.put(label(result.filename,18,mint))
        val draft=result.draft
        if(draft==null){
            b.put(label(result.error.orEmpty()))
            return@mapNotNull null
        }
        if(draft.skipped>0)b.put(label(tr("Unclear timing lines skipped","Uklare tidsangivelser sprunget over")+" · "+draft.skipped,15,muted))
        if(draft.parts.isNotEmpty())b.put(label(tr("Detected total","Fundet tid i alt")+" · "+time(draft.parts.sumOf{it.seconds}),15,muted))
        if(draft.parts.isEmpty())b.put(label(tr("No headings found. Scanned pages are unsupported. Enter timings manually below.",
            "Ingen overskrifter fundet. Scannede sider understøttes ikke. Angiv tiderne manuelt nedenfor.")))
        val include=CheckBox(this).apply{
            text=tr("Include this plan","Medtag denne disposition")
            isChecked=draft.parts.isNotEmpty()
        }
        val name=EditText(this).apply{
            isSingleLine=true
            hint=tr("Number or name","Nummer eller navn")
            setText(draft.number ?: result.filename.substringBeforeLast('.'))
        }
        val lines=EditText(this).apply{
            minLines=2
            hint=tr("5 Introduction","5 Indledning")
            setText(draft.parts.joinToString("\n"){time(it.seconds)+" "+it.name})
        }
        b.put(include);b.put(name);b.put(lines)
        Triple(include,name,lines)
    }
    if(rows.isEmpty())return
    b.put(action(tr("Preview plans","Gennemse dispositioner"),true){
        val plans=mutableListOf<Talk>()
        for((include,title,lines) in rows){
            if(!include.isChecked)continue
            val name=title.text.toString().trim()
            if(!validLabel(name) || plans.any{it.plan.name==name} || prefs().contains("plan:"+name)){
                title.error=tr("Choose a unique name","Vælg et unikt navn")
                title.requestFocus()
                return@action
            }
            val parts=parseSections(lines.text.toString(),false)
            if(parts==null){
                lines.error=tr("Check timings and headings. Maximum 12 hours and 100 sections.",
                    "Tjek tider og overskrifter. Højst 12 timer og 100 afsnit.")
                lines.requestFocus()
                return@action
            }
            plans+=Talk(Plan(name,parts))
        }
        if(plans.isEmpty())toast(tr("Select a plan first","Vælg først en disposition"))
        else reviewImport(plans)
    })
}
