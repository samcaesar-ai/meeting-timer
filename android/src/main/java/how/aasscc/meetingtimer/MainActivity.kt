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
import org.json.JSONObject
import java.time.LocalDate

class MainActivity:Activity(){
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var root:FrameLayout
    private var back:(()->Unit)?=null
    private var waiting=false
    private fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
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
                if(Settings.canDrawOverlays(this)) floatTimer() else toast("Floating access is off. The timer is still running.")
            }
        }
    }
    override fun onPause(){handler.removeCallbacksAndMessages(null);super.onPause()}
    private fun page(parent:(()->Unit)?=null):LinearLayout{
        handler.removeCallbacksAndMessages(null)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        back=parent;root.removeAllViews()
        val scroll=ScrollView(this).apply { isFillViewport=true }
        val body=column().apply {setPadding(dp(14),dp(8),dp(14),dp(8))}
        scroll.addView(body)
        root.addView(scroll,FrameLayout.LayoutParams(if(resources.configuration.screenWidthDp>660)dp(620) else -1,-1,Gravity.CENTER))
        if(parent!=null) body.put(action("‹   Back"){parent()})
        return body
    }
    private fun home(){
        val b=page()
        b.put(label("MEETING TIMER",13,mint).apply {letterSpacing=0.16f})
        b.put(label("What are you timing?",28))
        b.put(label("OFFLINE   /   PERSONAL TRIAL",12,muted))
        b.put(action("Midweek meeting",true){weeks()})
        b.put(action("Weekend meeting"){choose(weekend)})
        b.put(action("Talk or custom sequence"){editor()})
        prefs().all.filterKeys{it.startsWith("plan:")}.values.forEach { json->
            runCatching{decode(JSONObject(json as String))}.getOrNull()?.let { p->
                b.put(action(p.name+"   ·   "+time(p.total)){ready(p,true)})
            }
        }
        b.put(label("Quick countdown",17,muted))
        listOf(listOf(3,4,5),listOf(10,15,30)).forEach { times->
            b.put(row(*times.map { n->action("$n min"){single(Part("Countdown",n*60))} }.toTypedArray()))
        }
        val custom=EditText(this).apply {hint="Minutes or mm:ss";isSingleLine=true;inputType=android.text.InputType.TYPE_CLASS_TEXT}
        b.put(row(custom,action("Set timer"){duration(custom.text.toString())?.let{single(Part("Countdown",it))}?:toast("Enter 0:01 to 720:00")}))
    }
    private fun weeks(){
        val b=page(::home)
        b.put(label("Midweek meeting",27))
        b.put(label("Two saved weeks for testing. Check the date before use.",15,muted))
        val monday=LocalDate.now().with(java.time.DayOfWeek.MONDAY)
        listOf(false,true).forEach { second->
            val p=programme(second)
            val current=monday==LocalDate.of(2026,12,if(second)21 else 14)
            b.put(action(p.name+if(current) "   ·   This week" else "",current){choose(p)})
        }
    }
    private fun choose(p:Plan){
        val parent=if(p==weekend) ::home else ::weeks
        val b=page(parent)
        b.put(label(p.name,24))
        b.put(action("Time whole meeting",true){ready(p,false){choose(p)}})
        b.put(label("Or choose one part",16,muted))
        p.parts.filter{it.seconds>0&&!it.name.startsWith("Counsel")}.forEach { part->
            b.put(action(part.name+"    "+time(part.seconds)){ready(Plan(part.name,listOf(part)),false){choose(p)}})
        }
    }
    private fun editor(p:Plan?=null){
        val b=page(::home)
        b.put(label("Talk plan",26))
        val title=EditText(this).apply {hint="Number or name";setText(p?.name?:""); isSingleLine=true}
        val list=EditText(this).apply {
            minLines=5; gravity=Gravity.TOP
            hint="4 Introduction\n8 First point\n10 Second point\n5 Application\n3 Conclusion"
            setText(p?.parts?.joinToString("\n"){time(it.seconds)+" "+it.name}?:"")
        }
        b.put(title);b.put(label("One section per line. Put minutes or mm:ss first.",15,muted));b.put(list)
        b.put(action("Save and preview",true){
            val name=title.text.toString().trim()
            val lines=list.text.lines().filter{it.isNotBlank()}
            val parts=lines.mapNotNull{ line->
                val cells=line.trim().split(Regex("\\s+"),limit=2)
                if(cells.size!=2) null else duration(cells.first())?.let{Part(cells.last(),it)}
            }
            if(name.isBlank()||parts.size!=lines.size||parts.isEmpty()||parts.size>100||parts.sumOf{it.seconds}>43200)
                toast("Give the plan a name and each section a duration and label. Maximum 12 hours and 100 sections.")
            else if(name!=p?.name && prefs().contains("plan:"+name)) toast("Name already saved. Choose another name.")
            else {
                val plan=Plan(name,parts)
                prefs().edit().putString("plan:"+name,plan.encode().toString()).apply()
                ready(plan,true)
            }
        })
    }
    private fun single(part:Part)=ready(Plan(part.name,listOf(part)))
    private fun ready(p:Plan,edit:Boolean=false,parent:()->Unit=::home){
        val b=page(parent)
        b.put(label(p.name,25))
        b.put(label(if(p.meeting) "Start after the opening prayer. Tap End part before the middle song, then Start next afterwards." else time(p.total),if(p.meeting) 16 else 42,mint))
        b.put(label("Silent timer   ·   Check Do Not Disturb",14,muted))
        b.put(action("Start",true){val r=Run(p,SystemClock.elapsedRealtime());save(r);live(r)})
        if(edit)b.put(action("Edit sections"){editor(p)})
        if(p.parts.size>1)p.parts.forEachIndexed{i,item->
            if(p.meeting && item.seconds==0) return@forEachIndexed
            b.put(label(item.name+"   ·   "+if(p.meeting) time(item.seconds) else "by "+time(p.ends[i]),16))
        }
    }
    private fun live(r:Run){
        val b=page()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val compact=resources.configuration.screenHeightDp<450
        val title=label(r.plan.name,14,muted)
        b.gravity=Gravity.CENTER_VERTICAL or Gravity.START
        val clock=label("",68,mint).apply {
            gravity=Gravity.CENTER
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            fontFeatureSettings="tnum";maxLines=1
            setAutoSizeTextTypeUniformWithConfiguration(24,180,2,android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val cue=label("",22)
        val detail=label("",15,muted)
        if(!compact)b.put(title)
        b.addView(clock,LinearLayout.LayoutParams(-1,dp(if(compact) 84 else 170)))
        b.put(cue);b.put(detail)
        if(r.plan.parts.size>1){
            val undo=action("Undo"){val n=r.copy(marks=r.marks.dropLast(1));save(n);live(n)}
            undo.isEnabled=r.marks.isNotEmpty();undo.alpha=if(undo.isEnabled)1f else .4f
            val next=action(when {
                r.waiting -> "Start next"
                r.beforeBreak -> "End part"
                r.plan.meeting -> "Next item"
                else -> "Mark split"
            },true){
                val n=r.mark(SystemClock.elapsedRealtime());save(n);live(n)
            }
            next.isEnabled=r.marks.size<r.plan.parts.lastIndex
            if(!next.isEnabled)next.text="Last section"
            b.put(row(undo,next))
        }
        b.put(row(action("Float"){floatTimer()},action("Finish"){finishRun(r)}))
        handler.post(object:Runnable{
            override fun run(){
                val t=r.read(SystemClock.elapsedRealtime())
                clock.text=t.digits;clock.setTextColor(colour(t.remaining));cue.text=t.cue;detail.text=t.detail
                handler.postDelayed(this,200)
            }
        })
    }
    private fun finishRun(r:Run){
        AlertDialog.Builder(this).setMessage("Finish this timer?").setNegativeButton("Continue",null).setPositiveButton("Finish"){_,_->
            val end=SystemClock.elapsedRealtime()
            save(null);stopService(Intent(this,Panel::class.java))
            val b=page(::home)
            b.put(label("Session complete",23))
            b.put(label(time(r.activeSeconds(end)),44,mint))
            (r.marks+end).forEachIndexed { i,stamp->
                if(r.plan.meeting && r.plan.parts[i].seconds==0) return@forEachIndexed
                val seconds=r.elapsed(stamp)-(if(i==0)0 else r.elapsed(r.marks[i-1]))
                val name=if(!r.plan.meeting && i==r.marks.size && i<r.plan.parts.lastIndex)"Unmarked time" else r.plan.parts[i].name
                b.put(label(name+"   ·   "+time(seconds)))
            }
            b.put(action("Done",true){home()})
        }.show()
    }
    private fun floatTimer(){
        try {
            if(!Settings.canDrawOverlays(this)){
                waiting=true
                toast("Allow Meeting Timer to display over other apps, then return.")
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+packageName)))
            } else {
                startForegroundService(Intent(this,Panel::class.java))
                moveTaskToBack(true)
            }
        } catch(e:RuntimeException){waiting=false;toast("Float unavailable. Use split screen or the full display.")}
    }
}
