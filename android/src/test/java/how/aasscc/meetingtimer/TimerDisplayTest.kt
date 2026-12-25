package how.aasscc.meetingtimer

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class TimerDisplayTest {
    @Test fun pulseIsOptInAndSharedAcrossDisplays(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        val r=Run(weekend,1000)
        assertNull(a.claimPulse(r,30,30))
        a.prefs().edit().putBoolean("vibrate",true).apply()
        assertNull(a.claimPulse(r,31,30))
        assertEquals(Pulse.WARNING,a.claimPulse(r,30,30))
        assertNull(a.applicationContext.claimPulse(r,29,30))
        assertNull(a.claimPulse(r.togglePause(5000),0,30))
        assertEquals(Pulse.END,a.claimPulse(r,0,30))
        c.recreate()
        val b=c.get()
        assertNull(b.claimPulse(r,0,30))
        assertNull(b.claimPulse(r.mark(15000),0,30))
        val last=r.mark(15000).mark(20000)
        assertEquals(Pulse.WARNING,b.claimPulse(last,30,30))
        assertNull(b.claimPulse(r,30,30))
        val talk=Run(Plan("Talk",listOf(Part("A",30),Part("B",30))),45000)
        assertNull(b.claimPulse(talk,60,60))
        assertEquals(Pulse.WARNING,b.claimPulse(talk,30,30))
        assertNull(b.claimPulse(talk.mark(75000),30,30))
        assertEquals(Pulse.END,b.claimPulse(talk,0,0))
        c.pause().stop().destroy()
    }

    @Test @Config(qualifiers="w800dp-h360dp-land")
    fun wideTimerUsesTwoColumns(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        val body=a.page()
        val digits=a.label("")
        val actions=a.liveColumns(body,"Demo",digits)
        assertEquals(LinearLayout.HORIZONTAL,body.orientation)
        assertSame(actions,body.getChildAt(1))
        assertSame(digits.parent,body.getChildAt(0))
        assertEquals(-1,(body.parent as View).layoutParams.width)
        c.pause().stop().destroy()
    }

    private fun labels(v:View):List<TextView> = when(v){
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap{labels(v.getChildAt(it))}
        else -> emptyList()
    }

    @Test fun tapPausesAndDragDoesNot(){
        val c=Robolectric.buildService(Panel::class.java).create()
        val s=c.get()
        ShadowSettings.setCanDrawOverlays(true)
        s.prefs().edit().putBoolean("danish",false).apply()
        s.save(Run(weekend,SystemClock.elapsedRealtime()-5000))
        c.startCommand(0,1)
        val panel=Panel::class.java.getDeclaredField("panel").apply{isAccessible=true}.get(s) as View
        val digits=labels(panel).first{it.contentDescription?.endsWith("Pause")==true}
        fun tap(action:Int,x:Float=1f){
            val event=MotionEvent.obtain(10,20,action,x,1f,0)
            digits.dispatchTouchEvent(event)
            event.recycle()
        }
        fun button(name:String)=labels(panel).first{it.text==name}
        tap(MotionEvent.ACTION_DOWN)
        tap(MotionEvent.ACTION_MOVE,120f)
        tap(MotionEvent.ACTION_UP)
        assertFalse(s.restore()!!.paused)
        tap(MotionEvent.ACTION_DOWN)
        tap(MotionEvent.ACTION_UP)
        assertTrue(s.restore()!!.paused)
        assertFalse(button("End part").isEnabled)
        button("Lock").performClick()
        digits.performClick()
        assertTrue(s.restore()!!.paused)
        assertEquals(View.GONE,button("Open").visibility)
        button("Unlock").performClick()
        digits.performClick()
        assertFalse(s.restore()!!.paused)
        assertTrue(button("End part").isEnabled)
        c.destroy()
        s.save(null)
    }
}
