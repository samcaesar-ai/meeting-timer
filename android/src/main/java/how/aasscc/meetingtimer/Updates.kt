package how.aasscc.meetingtimer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.CheckBox
import android.widget.LinearLayout
import org.json.JSONArray
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val REPO="samcaesar-ai/meeting-timer"
private val versionPattern=Regex("""[0-9]{1,5}\.[0-9]{1,5}\.[0-9]{1,5}""")
private fun versionNumber(s:String):Long {
    require(versionPattern.matches(s))
    return s.split('.').fold(0L){n,part->n*100000+part.toLong()}
}
internal enum class Channel(val suffix:String) {
    PERSONAL("update"), TRIAL("trial");
    fun filename(version:String)="Meeting-Timer-$version-$suffix.apk"
    fun url(version:String)="https://github.com/$REPO/releases/download/v$version/"+filename(version)
    val latestKey get()="latest:$suffix"
    val checkedKey get()="releaseCheck:$suffix"
}

private fun Context.channel()=if(packageName.endsWith(".trial"))Channel.TRIAL else Channel.PERSONAL

internal fun availableRelease(json:String,channel:Channel):String? {
    val rows=JSONArray(json)
    return (0 until rows.length()).mapNotNull { i->
        val release=rows.getJSONObject(i)
        val tag=release.getString("tag_name")
        val version=tag.removePrefix("v")
        if(release.getBoolean("draft") || tag!="v$version" || !versionPattern.matches(version))return@mapNotNull null
        val assets=release.getJSONArray("assets")
        version.takeIf{(0 until assets.length()).any{j->
            val file=assets.getJSONObject(j)
            file.getString("name")==channel.filename(version) && file.getString("state")=="uploaded"
        }}
    }.maxByOrNull(::versionNumber)
}

internal fun fetchRelease(channel:Channel):String {
    val connection=URL("https://api.github.com/repos/$REPO/releases?per_page=20").openConnection() as HttpsURLConnection
    return try {
        connection.instanceFollowRedirects=false
        connection.connectTimeout=6000
        connection.readTimeout=8000
        connection.useCaches=false
        check(connection.responseCode==200)
        requireNotNull(availableRelease(connection.inputStream.feedText(),channel))
    } finally { connection.disconnect() }
}

internal fun Context.automatic()=prefs().getBoolean("autoUpdates",true)
internal fun Context.currentVersion()=packageManager.getPackageInfo(packageName,0).versionName?:"0.0.0"

private object Releases {
    private val pending=mutableListOf<(Boolean)->Unit>()
    @Synchronized fun check(c:Context,force:Boolean,done:(Boolean)->Unit){
        val app=c.applicationContext
        val channel=app.channel()
        if(!force && System.currentTimeMillis()-app.prefs().getLong(channel.checkedKey,0) in 0L until 86400000L) return
        pending.add(done)
        if(pending.size>1)return
        kotlin.concurrent.thread(name="check-release"){
            val ok=runCatching{
                val latest=fetchRelease(channel)
                app.prefs().edit().putString(channel.latestKey,latest).putLong(channel.checkedKey,System.currentTimeMillis()).apply()
            }.isSuccess
            val callbacks=synchronized(this){pending.toList().also{pending.clear()}}
            callbacks.forEach{it(ok)}
        }
    }
}

private fun MainActivity.releaseLink(holder:LinearLayout){
    holder.removeAllViews()
    val latest=prefs().getString(channel().latestKey,null)?:return
    if(!versionPattern.matches(latest) || versionNumber(latest)<=versionNumber(currentVersion()))return
    val caption=if(channel()==Channel.TRIAL)tr("Download trial ","Hent prøveversion ")
        else tr("Download update ","Hent opdatering ")
    holder.put(action(caption+latest,true){
        runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(channel().url(latest))))}
            .onFailure{toast(tr("No browser available","Ingen browser tilgængelig"))}
    })
}

internal fun MainActivity.updateFooter(b:LinearLayout){
    val link=column()
    b.addView(link,2)
    releaseLink(link)
    b.put(action(tr("Updates and warnings","Opdateringer og advarsler")+" · "+currentVersion()){settingsPage()})
    if(automatic()){
        Feeds.refresh(this,false){}
        Releases.check(this,false){ok->runOnUiThread{if(ok && b.isAttachedToWindow)releaseLink(link)}}
    }
}

private fun MainActivity.settingsPage(){
    val b=page(::home)
    b.put(label(tr("Colour warning","Farveadvarsel"),22))
    val choices=listOf(0,15,30,60,120)
    choices.chunked(3).forEach{ chunk->
        b.put(row(*chunk.map{n->
            action(if(n==0)tr("Off","Fra") else time(n),n==prefs().getInt("warning",30)){
                prefs().edit().putInt("warning",n).apply()
                settingsPage()
            }
        }.toTypedArray()))
    }
    b.put(label(tr("Updates","Opdateringer")+" · "+currentVersion(),22))
    b.put(CheckBox(this).apply{
        setTextColor(white)
        text=tr("Check GitHub daily when opening the app","Tjek GitHub dagligt når appen åbnes")
        isChecked=automatic()
        setOnCheckedChangeListener{_,on->prefs().edit().putBoolean("autoUpdates",on).apply()}
    })
    b.put(label(tr("Schedules update automatically when checks are enabled. You choose when to install an app update. Your plans are never sent.",
        "Programmet opdateres automatisk når funktionen er slået til. Du vælger selv hvornår en ny version installeres. Dine planer sendes aldrig."),15,muted))
    val schedule=label("",16,mint)
    val app=label("",16,mint)
    val link=column()
    fun showSchedule(){
        val data=Feeds.current(this)
        val description=tr("Schedule ","Program ")+"v"+data.revision+" · "+tr("Through ","Til og med ")+data.weeks.keys.last().plusDays(6)
        schedule.text=description
    }
    showSchedule()
    releaseLink(link)
    b.put(action(tr("Check now","Tjek nu"),true){
        val checking=tr("Checking…","Tjekker…")
        app.text=checking
        schedule.text=checking
        Feeds.refresh(this,true){ok->runOnUiThread{
            if(b.isAttachedToWindow){
                showSchedule()
                if(!ok)schedule.append(tr("\nCheck failed. Using saved weeks.","\nKunne ikke tjekke. Bruger gemte uger."))
            }
        }}
        Releases.check(this,true){ok->runOnUiThread{
            if(b.isAttachedToWindow){
                app.text=if(ok)tr("Latest version ","Nyeste version ")+prefs().getString(channel().latestKey,"") else
                    tr("Could not check the app version","Kunne ikke tjekke appversionen")
                releaseLink(link)
            }
        }}
    })
    b.put(schedule);b.put(app);b.put(link)
}
