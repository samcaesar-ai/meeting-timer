package how.aasscc.meetingtimer

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import kotlin.math.abs

internal fun Context.advanceLabel(r:Run)=when {
    r.marks.size>=r.plan.parts.lastIndex -> tr("Last section","Sidste afsnit")
    r.waiting -> tr("Start next","Start næste")
    r.beforeBreak -> tr("End part","Afslut punkt")
    r.plan.meeting -> tr("Next item","Næste punkt")
    r.plan.conductor -> tr("Next","Næste")
    else -> tr("Mark split","Markér tid")
}

// Keep a relative height rather than reusing pixels from a different orientation.
internal data class PanelDock(val right:Boolean, val heightFraction:Float) {
    fun offset(maxX:Int,maxY:Int,margin:Int):Pair<Int,Int> {
        val inset=minOf(margin,maxX/2)
        return (if(right) maxX-inset else inset) to
            (maxY*heightFraction.coerceIn(0f,1f)).toInt()
    }
    companion object {
        fun nearest(x:Int,y:Int,maxX:Int,maxY:Int)=PanelDock(
            x>maxX/2, y.coerceIn(0,maxY).toFloat()/maxOf(1,maxY)
        )
    }
}

class Panel:Service(){
    private val handler=Handler(Looper.getMainLooper())
    private val wm by lazy {getSystemService(WindowManager::class.java)}
    private var panel:View?=null
    private lateinit var params:WindowManager.LayoutParams
    private var dragging=false
    private var locked=false
    private val settings by lazy { prefs() }
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        try {
            val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("clock",tr("Floating timer","Flydende timer"),NotificationManager.IMPORTANCE_LOW).apply{setSound(null,null)})
            startForeground(1,Notification.Builder(this,"clock").setSmallIcon(R.drawable.status)
                .setContentTitle(tr("Timer running","Timeren kører")).setContentText(tr("Return to the timer","Tilbage til timeren")).setOngoing(true).setContentIntent(open).build())
            if(panel==null) attach()
        } catch(e:RuntimeException){failed()}
        return START_NOT_STICKY
    }
    private fun failed(){
        Toast.makeText(this,tr("Panel unavailable. Reopen Meeting Timer to continue.","Åbn appen igen for at fortsætte."),Toast.LENGTH_LONG).show()
        stopSelf()
    }
    private fun attach(){
        var run=restore()?:return stopSelf()
        val body=column().apply{background=box(ink);setPadding(dp(5),dp(3),dp(5),dp(4))}
        val digits=label("",32,mint).apply{gravity=Gravity.CENTER;typeface=Typeface.MONOSPACE;maxLines=1;setAutoSizeTextTypeUniformWithConfiguration(14,36,1,2)}
        val cue=label("",13).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
        val status=label("",13,muted).apply{visibility=View.GONE}
        val header=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        header.addView(digits,LinearLayout.LayoutParams(0,dp(48),1f))
        body.addView(header,LinearLayout.LayoutParams(-1,-2))
        body.addView(cue,LinearLayout.LayoutParams(-1,-2))
        body.addView(status,LinearLayout.LayoutParams(-1,-2))

        val warning=settings.getInt("warning",30)
        val da=danish()
        fun render(){
            val now=SystemClock.elapsedRealtime()
            val t=run.read(now,da)
            timerPulse(run,t.remaining,warning)
            val hint=when {
                locked || run.waiting -> ""
                run.paused -> " ▶"
                else -> " Ⅱ"
            }
            val display=t.digits+hint
            digits.text=display
            digits.contentDescription=t.digits+when {
                locked || run.waiting -> ""
                run.paused -> tr(" · Resume"," · Fortsæt")
                else -> tr(" · Pause"," · Sæt på pause")
            }
            digits.setTextColor(colour(t.remaining,warning))
            cue.text=t.cue
            status.text=run.chairmanStatus(now,da,compact=true)
            status.visibility=if(status.text.isEmpty()) View.GONE else View.VISIBLE
        }
        fun control(name:String,primary:Boolean=false)=action(name,primary){}.apply {
            textSize=13f
            minimumHeight=dp(48)
            setPadding(dp(5),dp(3),dp(5),dp(3))
        }
        val open=control(tr("Open","Åbn"))
        header.addView(open,LinearLayout.LayoutParams(dp(56),-2))
        val lock=control("")
        val undo=control(tr("Undo","Fortryd"))
        val next=control("",true)
        val controls=row(lock,undo,next)
        (next.layoutParams as LinearLayout.LayoutParams).weight=1.55f
        body.addView(controls,LinearLayout.LayoutParams(-1,-2))
        fun refresh(){
            lock.text=if(locked) tr("Unlock","Lås op") else tr("Lock","Lås")
            body.contentDescription=if(locked) tr("Timer locked","Timeren er låst")
                else tr("Drag to move","Træk for at flytte")
            open.visibility=if(locked)View.GONE else View.VISIBLE
            undo.visibility=if(locked || run.plan.parts.size<2) View.GONE else View.VISIBLE
            undo.isEnabled=!run.paused && run.marks.isNotEmpty()
            undo.alpha=if(undo.isEnabled) 1f else .45f
            next.visibility=undo.visibility
            next.text=advanceLabel(run)
            next.isEnabled=!run.paused && run.marks.size<run.plan.parts.lastIndex
            next.alpha=if(next.isEnabled) 1f else .45f
            render()
        }
        fun update(n:Run){
            if(locked || restore()!=run) return
            run=n
            save(run)
            refresh()
        }
        lock.setOnClickListener{locked=!locked;refresh()}
        undo.setOnClickListener{if(undo.isEnabled)update(run.copy(marks=run.marks.dropLast(1)))}
        next.setOnClickListener{if(next.isEnabled)update(run.mark(SystemClock.elapsedRealtime()))}
        refresh()
        params=WindowManager.LayoutParams(dp(232),-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,PixelFormat.TRANSLUCENT).apply{
            gravity=Gravity.TOP or Gravity.LEFT;x=dp(10);y=dp(50)
        }
        digits.setOnClickListener {
            if(!run.waiting)update(run.togglePause(SystemClock.elapsedRealtime()))
        }
        open.setOnClickListener{
            if(!locked) startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        var x=0f;var y=0f;var baseX=0;var baseY=0
        val gesture=View.OnTouchListener { targetView,e->
            if(locked) return@OnTouchListener true
            val v=body
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{x=e.rawX;y=e.rawY;baseX=params.x;baseY=params.y;dragging=false}
                MotionEvent.ACTION_MOVE->{
                    val dx=e.rawX-x;val dy=e.rawY-y
                    if(abs(dx)+abs(dy)>dp(6)) dragging=true
                    if(dragging){
                        val (maxX,maxY)=travel(v)
                        move(v,(baseX+dx.toInt()).coerceIn(0,maxX),(baseY+dy.toInt()).coerceIn(0,maxY))
                    }
                }
                MotionEvent.ACTION_UP->if(!dragging){
                    if(targetView===digits && abs(e.rawX-x)+abs(e.rawY-y)<=dp(6)) digits.performClick()
                } else {
                    dragging=false
                    val (maxX,maxY)=travel(v)
                    val target=PanelDock.nearest(params.x,params.y,maxX,maxY)
                    settings.edit().putBoolean("panelRight",target.right).putFloat("panelY",target.heightFraction).apply()
                    snap(v)
                }
                MotionEvent.ACTION_CANCEL->{dragging=false;snap(v)}
            }
            true
        }
        body.setOnTouchListener(gesture)
        digits.setOnTouchListener(gesture)
        body.addOnLayoutChangeListener { v,_,_,_,_,_,_,_,_ -> if(!dragging) snap(v) }
        wm.addView(body,params);panel=body
        handler.post(object:Runnable{
            override fun run(){
                if(!Settings.canDrawOverlays(this@Panel)){stopSelf();return}
                render()
                handler.postDelayed(this,250)
            }
        })
    }
    private fun travel(v:View):Pair<Int,Int>{
        val size=resources.displayMetrics
        var width=size.widthPixels
        var height=size.heightPixels
        if(Build.VERSION.SDK_INT>=30){
            v.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())?.let {
                width-=it.left+it.right
                height-=it.top+it.bottom
            }
        }
        return maxOf(0,width-v.width) to maxOf(0,height-v.height)
    }
    private fun move(v:View,x:Int,y:Int){
        if(params.x==x && params.y==y) return
        params.x=x;params.y=y
        try {wm.updateViewLayout(v,params)} catch(e:RuntimeException){failed()}
    }
    private fun snap(v:View){
        val (maxX,maxY)=travel(v)
        val target=PanelDock(settings.getBoolean("panelRight",false),settings.getFloat("panelY",.08f))
        val (x,y)=target.offset(maxX,maxY,dp(8))
        move(v,x,y)
    }
    override fun onConfigurationChanged(newConfig:Configuration){
        super.onConfigurationChanged(newConfig)
        dragging=false
        panel?.let {params.width=dp(232);snap(it)}
    }
    override fun onDestroy(){
        handler.removeCallbacksAndMessages(null)
        panel?.let {runCatching{wm.removeView(it)}}
        super.onDestroy()
    }
}
