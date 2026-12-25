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

class Panel:Service(){
    private val handler=Handler(Looper.getMainLooper())
    private val wm by lazy {getSystemService(WindowManager::class.java)}
    private var panel:View?=null
    private lateinit var params:WindowManager.LayoutParams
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
        val r=restore()?:return stopSelf()
        val body=column().apply{background=box(ink);setPadding(dp(8),dp(3),dp(8),dp(6))}
        val digits=label("",32,mint).apply{gravity=Gravity.CENTER;typeface=Typeface.MONOSPACE;maxLines=1;setAutoSizeTextTypeUniformWithConfiguration(14,36,1,2)}
        val cue=label("",13).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
        body.addView(digits,LinearLayout.LayoutParams(-1,dp(48)));body.addView(cue,LinearLayout.LayoutParams(-1,-2))
        params=WindowManager.LayoutParams(dp(200),-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,PixelFormat.TRANSLUCENT).apply{
            gravity=Gravity.TOP or Gravity.LEFT;x=dp(10);y=dp(50)
        }
        body.contentDescription=tr("Move timer or tap to open","Flyt timeren eller tryk for at åbne")
        body.setOnClickListener{
            startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        var x=0f;var y=0f;var baseX=0;var baseY=0;var dragging=false
        body.setOnTouchListener { v,e->
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{x=e.rawX;y=e.rawY;baseX=params.x;baseY=params.y;dragging=false}
                MotionEvent.ACTION_MOVE->{
                    val dx=e.rawX-x;val dy=e.rawY-y
                    if(abs(dx)+abs(dy)>dp(6)) dragging=true
                    if(dragging){
                        val size=resources.displayMetrics
                        params.x=(baseX+dx.toInt()).coerceIn(0,maxOf(0,size.widthPixels-v.width))
                        params.y=(baseY+dy.toInt()).coerceIn(0,maxOf(0,size.heightPixels-v.height))
                        try {wm.updateViewLayout(v,params)} catch(e:RuntimeException){failed()}
                    }
                }
                MotionEvent.ACTION_UP->if(!dragging)v.performClick()
            }
            true
        }
        wm.addView(body,params);panel=body
        handler.post(object:Runnable{
            override fun run(){
                if(!Settings.canDrawOverlays(this@Panel)){stopSelf();return}
                val t=r.read(SystemClock.elapsedRealtime(),danish())
                digits.text=t.digits;digits.setTextColor(colour(t.remaining))
                cue.text=t.cue
                handler.postDelayed(this,250)
            }
        })
    }
    override fun onConfigurationChanged(newConfig:Configuration){
        super.onConfigurationChanged(newConfig)
        panel?.let {params.x=dp(10);params.y=dp(50);runCatching{wm.updateViewLayout(it,params)}}
    }
    override fun onDestroy(){
        handler.removeCallbacksAndMessages(null)
        panel?.let {runCatching{wm.removeView(it)}}
        super.onDestroy()
    }
}
