package how.aasscc.meetingtimer

import android.content.Context
import org.json.JSONObject
import java.io.InputStream
import java.io.IOException
import java.net.URL
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

private const val SOURCE="https://raw.githubusercontent.com/samcaesar-ai/meeting-timer/main/feed/v1/feed.json"
private const val LIMIT=512*1024
private val pendingRefresh=mutableListOf<(Boolean)->Unit>()
private val names=mapOf(
    "opening" to ("Opening comments" to "Indledende bemærkninger"),
    "treasures" to ("Treasures" to "Perler fra Guds ord"),
    "gems" to ("Spiritual Gems" to "Åndelige perler"),
    "reading" to ("Bible reading" to "Oplæsning fra Bibelen"),
    "conversation" to ("Starting a conversation" to "Start en samtale"),
    "follow" to ("Following up" to "Følg op på interessen"),
    "study" to ("Making disciples" to "Hjælp eleven til at gøre fremskridt"),
    "explain" to ("Explaining your beliefs" to "Fortæl om din tro"),
    "discussion" to ("Discussion" to "Drøftelse"),
    "chairman" to ("Chairman" to "Ordstyrer"),
    "talk" to ("Talk" to "Foredrag"),
    "living" to ("Christian living" to "Vores liv som kristne"),
    "bibleStudy" to ("Congregation Bible Study" to "Menighedsbibelstudiet"),
    "closing" to ("Concluding comments" to "Afsluttende bemærkninger"),
    "break" to ("Ready" to "Klar")
)
fun Context.danish()=prefs().getBoolean("danish",resources.configuration.locales[0].language=="da")
fun Context.tr(en:String,da:String)=if(danish()) da else en
fun weekLabel(m:LocalDate,da:Boolean):String {
    val end=m.plusDays(6)
    val locale=if(da) Locale.forLanguageTag("da-DK") else Locale.UK
    fun fmt(d:LocalDate,pattern:String)=d.format(DateTimeFormatter.ofPattern(pattern,locale))
    val day=if(da)"d." else "d"
    return fmt(m,day+when {m.year!=end.year->" MMM yyyy";m.month!=end.month->" MMM";else->""})+
        "–"+fmt(end,"$day MMM yyyy")
}
data class Schedule(val revision:Int,val weeks:Map<LocalDate,Plan?>)
private fun JSONObject.integer(key:String)=get(key) as Int
fun parseSchedule(raw:String,da:Boolean):Schedule {
    val obj=JSONObject(raw)
    require(obj.integer("schemaVersion")==1)
    val rev=obj.integer("revision")
    require(rev>0)
    val rows=obj.getJSONArray("weeks")
    require(rows.length() in 1..156)
    val result=linkedMapOf<LocalDate,Plan?>()
    for(i in 0 until rows.length()){
        val row=rows.getJSONObject(i)
        val monday=LocalDate.parse(row.getString("monday"))
        require(monday.dayOfWeek.value==1 && (i==0 || result.keys.last().plusWeeks(1)==monday))
        val items=row.getJSONArray("items")
        if(row.getString("status")=="noMeeting"){
            require(items.length()==0)
            result[monday]=null
            continue
        }
        require(row.getString("status")=="scheduled" && items.length() in 7..30)
        val parts=mutableListOf<Part>()
        var number=0
        val kinds=mutableListOf<String>()
        var seconds=0
        for(j in 0 until items.length()){
            val o=items.getJSONObject(j)
            val key=o.getString("kind")
            val s=o.integer("seconds")
            val counsel=o.get("counsel") as Boolean
            kinds.add(key)
            require(if(key=="break") s==0 else s in 1..3600)
            if(key in setOf("break","chairman","discussion","opening","closing","living","bibleStudy","treasures","gems")) require(!counsel)
            if(key in setOf("conversation","follow","study","reading","explain","talk")) require(counsel)
            val pair=names[key]?:("Check item" to "Tjek punktet")
            val prefix=if(key in setOf("opening","closing","break")) "" else (++number).toString()+" · "
            parts+=Part(prefix+if(da)pair.second else pair.first,s)
            if(counsel) parts+=Part((if(da)"Vejledning efter punkt " else "Counsel after ")+number,60)
            seconds+=s
        }
        require(kinds.take(4)==listOf("opening","treasures","gems","reading"))
        require(kinds.takeLast(2)==listOf("bibleStudy","closing"))
        require(kinds.count{it=="break"}==1 && kinds.indexOf("break") in 5..kinds.size-4)
        require(kinds.distinct().filter{it in listOf("opening","closing","reading","treasures","gems","bibleStudy")}.all{k->kinds.count{it==k}==1})
        require(seconds in 4200..6000)
        result[monday]=Plan(weekLabel(monday,da),parts,true)
    }
    return Schedule(rev,result)
}

fun InputStream.feedText():String = use {
    val buffer=ByteArray(LIMIT+1)
    var offset=0
    while(offset<=LIMIT){
        val n=read(buffer,offset,buffer.size-offset)
        if(n<0) break
        offset+=n
    }
    require(offset<=LIMIT)
    String(buffer,0,offset,Charsets.UTF_8)
}

object Feeds {
    fun current(c:Context,da:Boolean=c.danish()):Schedule{
        val builtin=parseSchedule(c.assets.open("feed.json").feedText(),da)
        val cached=c.prefs().getString("schedule",null)?:return builtin
        return runCatching{parseSchedule(cached,da)}.getOrNull()?.takeIf{it.revision>=builtin.revision}?:builtin
    }
    @Synchronized fun accept(c:Context,raw:String){
        val candidate=parseSchedule(raw,false)
        val previous=current(c)
        require(candidate.revision>=previous.revision)
        if(candidate.revision==previous.revision){
            require(candidate==parseSchedule(c.prefs().getString("schedule",null)
                ?.takeIf{runCatching{parseSchedule(it,false).revision}.getOrNull()==previous.revision}
                ?:c.assets.open("feed.json").feedText(),false))
        }else{
            require(candidate.weeks.keys.containsAll(previous.weeks.keys))
            check(c.prefs().edit().putString("schedule",raw).remove("etag").commit())
        }
    }
    // A newly missing Monday merits a check even if Sunday was just refreshed.
    internal fun due(age:Long,covered:Boolean)=age<0 || age>=if(covered)86400000L else 900000L

    private fun request(app:Context) {
        val conn=URL(SOURCE).openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects=false
            conn.connectTimeout=6000
            conn.readTimeout=8000
            conn.useCaches=false
            val etag=app.prefs().getString("etag",null)
            if(etag!=null)conn.setRequestProperty("If-None-Match",etag)
            when(val code=conn.responseCode){
                304 -> check(etag!=null && app.prefs().getString("etag",null)==etag)
                200 -> {
                    val raw=conn.inputStream.feedText()
                    synchronized(this){
                        accept(app,raw)
                        app.prefs().edit().putString("etag",conn.getHeaderField("ETag")).apply()
                    }
                }
                in 500..599 -> throw IOException("Temporary server error")
                else -> error("Unexpected status $code")
            }
            app.prefs().edit().putLong("checked",System.currentTimeMillis()).apply()
        } finally {conn.disconnect()}
    }

    @Synchronized fun refresh(c:Context,manual:Boolean,done:(Boolean)->Unit){
        val app=c.applicationContext
        val age=System.currentTimeMillis()-app.prefs().getLong("checked",0L)
        if(!manual && !due(age,true)){
            if(!due(age,false) || LocalDate.now().with(java.time.DayOfWeek.MONDAY) in current(app).weeks)return
        }
        pendingRefresh.add(done)
        if(pendingRefresh.size>1)return
        kotlin.concurrent.thread(name="schedule-refresh"){
            val ok=runCatching {
                try{request(app)}catch(e:IOException){
                    Thread.sleep(500)
                    request(app)
                }
            }.isSuccess
            val callbacks=synchronized(this){pendingRefresh.toList().also{pendingRefresh.clear()}}
            callbacks.forEach{it(ok)}
        }
    }
}
