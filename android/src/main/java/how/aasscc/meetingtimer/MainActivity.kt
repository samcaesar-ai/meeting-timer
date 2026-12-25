package how.aasscc.meetingtimer

import android.app.*
import android.os.*
import android.view.*
import android.widget.*
import android.text.*
import android.graphics.Typeface
import android.provider.Settings
import android.content.Intent
import android.net.Uri
import java.time.LocalDate

class MainActivity:Activity(){
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var root:FrameLayout
    private var back:(()->Unit)?=null
    private var waiting=false
    internal val installer by lazy { UpdateInstaller(this) }
    override fun onSaveInstanceState(outState:Bundle){
        super.onSaveInstanceState(outState)
        outState.putString("pendingUpdate",installer.pendingVersion())
    }
    override fun onPostResume(){
        super.onPostResume()
        installer.resume()
    }
    override fun onDestroy(){
        installer.close()
        super.onDestroy()
    }
    internal fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        installer.permissionVersion=state?.getString("pendingUpdate")
        root=FrameLayout(this).apply {
            setBackgroundColor(ink)
            setOnApplyWindowInsetsListener{v,w->
                if(Build.VERSION.SDK_INT>=30){
                    val i=w.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    v.setPadding(i.left,i.top,i.right,i.bottom)
                }else v.setPadding(w.systemWindowInsetLeft,w.systemWindowInsetTop,w.systemWindowInsetRight,w.systemWindowInsetBottom)
                w
            }
        }
        setContentView(root)
        if(Build.VERSION.SDK_INT>=33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0){goBack()}
        if(restore()==null) home()
    }
    private fun goBack(){ back?.invoke()?: moveTaskToBack(true) }
    // API 33+ registers OnBackInvokedDispatcher in onCreate. Keep the legacy callback for API 29–32 only.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Deprecated("Android 10 to 12")
    override fun onBackPressed()=goBack()
    override fun onResume(){
        super.onResume()
        restore()?.let {
            stopService(Intent(this,Panel::class.java))
            live(it)
            if(waiting) {
                waiting=false
                if(Settings.canDrawOverlays(this)) floatTimer() else toast(tr("Floating access is off. The timer is still running.","Flydende visning er slået fra. Timeren kører stadig."))
            }
        }
    }
    override fun onPause(){installer.pause();handler.removeCallbacksAndMessages(null);super.onPause()}
    internal fun page(parent:(()->Unit)?=null):LinearLayout{
        handler.removeCallbacksAndMessages(null)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        back=parent;root.removeAllViews()
        val scroll=ScrollView(this).apply { isFillViewport=true }
        val body=column().apply {setPadding(dp(14),dp(8),dp(14),dp(8))}
        scroll.addView(body)
        root.addView(scroll,FrameLayout.LayoutParams(if(resources.configuration.screenWidthDp>660)dp(620) else -1,-1,Gravity.CENTER))
        if(parent!=null) body.put(action(tr("‹   Back","‹   Tilbage")){parent()})
        return body
    }
    internal fun weekendPlan()=if(danish()) danishWeekend else weekend
    internal fun home(){
        val b=page()
        b.put(label(tr("MEETING TIMER","MØDETIMER")+"  ·  v"+currentVersion(),13,mint).apply {letterSpacing=0.16f})
        b.put(label(tr("What are you timing?","Hvad vil du tage tid på?"),28))
        b.put(action(if(danish())"English" else "Dansk"){
            prefs().edit().putBoolean("danish",!danish()).apply()
            home()
        })
        b.put(action(tr("Midweek meeting","Midtugemøde"),true){weeks()})
        b.put(action(tr("Weekend meeting","Weekendmøde")){choose(weekendPlan())})
        b.put(action(tr("Talk or custom sequence","Foredrag eller egne punkter")){editor()})
        b.put(action(tr("Talk library","Foredragsbibliotek")){talkLibrary()})
        b.put(action(tr("Study conductor","Studieleder")){conductor()})
        b.put(action(tr("Meeting reports","Møderapporter")){meetingReports()})
        b.put(label(tr("Quick countdown","Hurtig nedtælling"),17,muted))
        listOf(listOf(3,4,5),listOf(10,15,30)).forEach { times->
            b.put(row(*times.map { n->action("$n min"){single(Part(tr("Countdown","Nedtælling"),n*60))} }.toTypedArray()))
        }
        val custom=EditText(this).apply {hint=tr("Minutes or mm:ss","Minutter eller mm:ss");isSingleLine=true;inputType=android.text.InputType.TYPE_CLASS_TEXT}
        b.put(row(custom,action(tr("Set timer","Indstil tid")){duration(custom.text.toString())?.let{single(Part(tr("Countdown","Nedtælling"),it))}?:toast(tr("Enter 0:01 to 720:00","Angiv en tid fra 0:01 til 720:00"))}))
        updateFooter(b)
    }
    private var weeksPage:View?=null
    internal fun weeks(refresh:Boolean=true){
        val b=page(::home)
        weeksPage=b
        val data=Feeds.current(this)
        val today=LocalDate.now().with(java.time.DayOfWeek.MONDAY)
        b.put(label(tr("Midweek meeting","Midtugemøde"),27))
        val last=prefs().getLong("checked",0)
        val status=if(last==0L)tr("Saved locally","Gemt lokalt") else
            tr("Checked ","Tjekket ")+android.text.format.DateFormat.getMediumDateFormat(this).format(java.util.Date(last))
        b.put(label(status+"   ·   v"+data.revision,14,muted))
        fun sync(manual:Boolean){
            Feeds.refresh(this,manual){ok->runOnUiThread{
                if(!isDestroyed && !isFinishing && b.isAttachedToWindow){
                    if(ok) weeks(false)
                    if(manual || !ok)toast(if(ok)tr("Schedule updated","Programmet er opdateret") else
                        tr("Could not refresh. Using saved weeks.","Kunne ikke opdatere. Bruger de gemte uger."))
                }
            }}
        }
        b.put(row(action(tr("Refresh","Opdatér")){sync(true)},action(tr("Import file","Importér fil")){
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),41)
        }))
        fun showWeek(m:LocalDate){
            val plan=data.weeks[m]
            if(plan==null) b.put(label(weekLabel(m,danish())+" · "+tr("No midweek meeting","Intet midtugemøde"),16,muted))
            else if(localCancellation(b,m,plan)) return
            else b.put(action(plan.name,m==today){choose(plan)})
        }
        b.put(label(tr("This week","Denne uge"),17,mint))
        if(today in data.weeks) showWeek(today) else
            b.put(label(tr("No schedule for ","Intet program for ")+weekLabel(today,danish()),16))
        b.put(label(tr("Coming up","Kommende uger"),16,muted))
        data.weeks.keys.filter{it>today}.forEach(::showWeek)
        b.put(label(tr("Previous weeks","Tidligere uger"),16,muted))
        data.weeks.keys.filter{it<today}.reversed().forEach(::showWeek)
        if(refresh && automatic())sync(false)
    }
    @Deprecated("File picker result")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==43 && resultCode!=RESULT_OK)prefs().edit().remove("pendingExport").apply()
        if(requestCode==44 && resultCode==RESULT_OK && data!=null){readOutlines(data);return}
        val uri=data?.data?:return
        if(requestCode in 42..43 && resultCode==RESULT_OK && uri.scheme=="content"){talkFile(requestCode,uri);return}
        if(requestCode!=41 || resultCode!=RESULT_OK || uri.scheme!="content")return
        kotlin.concurrent.thread{
            val ok=runCatching {
                val text=requireNotNull(contentResolver.openInputStream(uri)).feedText()
                Feeds.accept(this,text)
                prefs().edit().remove("checked").apply()
            }.isSuccess
            runOnUiThread{
                if(!isDestroyed && !isFinishing && restore()==null && weeksPage?.isAttachedToWindow==true){
                    if(ok)weeks(false)
                    toast(if(ok)tr("Schedule imported","Programmet er importeret") else tr("Invalid or older schedule. No change.","Ugyldigt eller ældre program. Ingen ændring."))
                }
            }
        }
    }
    internal fun choose(p:Plan){
        val parent:()->Unit=if(p==weekendPlan()) ::home else { { weeks() } }
        val b=page(parent)
        b.put(label(p.name,24))
        b.put(action(tr("Time whole meeting","Tag tid på hele mødet"),true){ready(p,false){choose(p)}})
        chairmanOptions(b,p)
        b.put(label(tr("Or choose one part","Eller vælg et enkelt punkt"),16,muted))
        p.parts.filter{it.seconds>0&&!it.name.startsWith("Counsel")&&!it.name.startsWith("Vejledning efter")}.forEach { part->
            b.put(action(part.name+"    "+time(part.seconds)){ready(Plan(part.name,listOf(part)),false){choose(p)}})
        }
    }
    private fun single(part:Part)=ready(Plan(part.name,listOf(part)))
    internal fun ready(p:Plan,edit:Boolean=false,parent:()->Unit=::home){
        val b=page(parent)
        b.put(label(p.name,25))
        b.put(label(if(p.meeting) tr("Start after the opening prayer. Tap End part before the middle song, then Start next afterwards.","Start efter bønnen. Tryk på Afslut punkt før den midterste sang og på Start næste efter sangen.") else time(p.total),if(p.meeting) 16 else 42,mint))
        b.put(label(vibrationHint(),14,muted))
        b.put(action("Start",true){val r=Run(p,SystemClock.elapsedRealtime());save(r);live(r)})
        if(edit)b.put(action(tr("Edit sections","Redigér afsnit")){editor(p)})
        if(edit)talkTools(b,p)
        if(!p.meeting && !edit && !p.conductor && p.parts.size==1){
            b.put(action(tr("Plan groups or videos","Planlæg grupper eller videoer")){
                conductor(p){ready(p,false,parent)}
            })
        }
        if(p.parts.size>1)p.parts.forEachIndexed{i,item->
            if(p.meeting && item.seconds==0) return@forEachIndexed
            b.put(label(item.name+"   ·   "+if(p.meeting || p.conductor) time(item.seconds) else tr("by ","senest ")+time(p.ends[i]),16))
        }
    }
    internal fun live(r:Run){
        val container=page()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val clock=label("",68,mint).apply {
            gravity=Gravity.CENTER
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            fontFeatureSettings="tnum";maxLines=1
            setAutoSizeTextTypeUniformWithConfiguration(24,180,2,android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val cue=label("",22)
        val detail=label("",15,muted)
        val b=liveColumns(container,r.plan.name,clock)
        if(!r.waiting){
            val hint=if(r.paused)tr("Tap time to resume","Tryk på tiden for at fortsætte")
                else tr("Tap time to pause","Tryk på tiden for at sætte på pause")
            clock.setOnClickListener{
                val n=r.togglePause(SystemClock.elapsedRealtime())
                save(n)
                live(n)
            }
            clock.tooltipText=hint
            clock.accessibilityDelegate=object:View.AccessibilityDelegate(){
                override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo){
                    super.onInitializeAccessibilityNodeInfo(host,info)
                    info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,hint))
                }
            }
            b.put(label(hint,14,if(r.paused)mint else muted))
        }
        b.put(cue);b.put(detail)
        if(r.plan.parts.size>1){
            val undo=action(tr("Undo","Fortryd")){val n=r.copy(marks=r.marks.dropLast(1));save(n);live(n)}
            undo.isEnabled=!r.paused && r.marks.isNotEmpty();undo.alpha=if(undo.isEnabled)1f else .4f
            val next=action(advanceLabel(r),true){
                val n=r.mark(SystemClock.elapsedRealtime());save(n);live(n)
            }
            next.isEnabled=r.marks.size<r.plan.parts.lastIndex
            if(!next.isEnabled)next.text=tr("Last section","Sidste afsnit")
            if(r.paused){next.isEnabled=false;next.alpha=.4f}
            b.put(row(undo,next))
        }
        b.put(row(action(tr("Float","Flydende")){floatTimer()},action(tr("Finish","Afslut")){finishRun(r)}))
        if(!r.paused && !r.plan.meeting && !r.plan.conductor && r.plan.parts.size>1)
            b.put(action(tr("Finish by","Slut senest")){finishBy(r)})
        val warning=prefs().getInt("warning",30)
        handler.post(object:Runnable{
            override fun run(){
                val t=r.read(SystemClock.elapsedRealtime(),danish())
                timerPulse(r,t.remaining,warning)
                clock.text=t.digits;clock.setTextColor(colour(t.remaining,warning));cue.text=t.cue;detail.text=t.detail
                handler.postDelayed(this,200)
            }
        })
    }
    private fun finishRun(r:Run){
        AlertDialog.Builder(this).setMessage(tr("Finish this timer?","Vil du afslutte tidtagningen?")).setNegativeButton(tr("Continue","Fortsæt"),null).setPositiveButton(tr("Finish","Afslut")){_,_->
            val end=SystemClock.elapsedRealtime()
            recordRehearsal(r,end)
            recordMeeting(r,end)
            save(null);stopService(Intent(this,Panel::class.java))
            val b=page(::home)
            b.put(label(tr("Session complete","Tidtagning afsluttet"),23))
            b.put(label(time(r.activeSeconds(end)),44,mint))
            if(r.finish>=0){
                val remaining=r.budget-r.wallElapsed(end)
                val result=if(remaining<0)tr("Past deadline ","Efter sluttidspunktet ") else tr("Until deadline ","Til sluttidspunktet ")
                b.put(label(result+time(kotlin.math.abs(remaining)),17,muted))
            }
            (r.marks+end).forEachIndexed { i,stamp->
                if(r.plan.meeting && r.plan.parts[i].seconds==0) return@forEachIndexed
                val seconds=r.elapsed(stamp)-(if(i==0)0 else r.elapsed(r.marks[i-1]))
                val name=if(!r.plan.meeting && !r.plan.conductor && i==r.marks.size && i<r.plan.parts.lastIndex)tr("Unmarked time","Umarkeret tid") else r.plan.parts[i].name
                val difference=seconds-r.plan.parts[i].seconds
                val comparison=if(!r.plan.meeting && !r.plan.conductor) "" else when {
                    difference>0 -> "   ·   "+time(difference)+tr(" over"," over tid")
                    difference<0 -> "   ·   "+time(-difference)+tr(" spare"," tilovers")
                    else -> "   ·   "+tr("On time","Til tiden")
                }
                b.put(label(name+"   ·   "+time(seconds)+comparison))
            }
            if(r.plan.meeting)b.put(action(tr("Meeting reports","Møderapporter")){meetingReports()})
            b.put(action(tr("Done","Færdig"),true){home()})
        }.show()
    }
    private fun floatTimer(){
        try {
            if(!Settings.canDrawOverlays(this)){
                waiting=true
                toast(tr("Allow Meeting Timer to display over other apps, then return.","Tillad visning oven på andre apps, og vend tilbage."))
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+packageName)))
            } else {
                startForegroundService(Intent(this,Panel::class.java))
                moveTaskToBack(true)
            }
        } catch(e:RuntimeException){waiting=false;toast(tr("Float unavailable. Use split screen or the full display.","Brug delt skærm eller fuld skærm i stedet."))}
    }
}
