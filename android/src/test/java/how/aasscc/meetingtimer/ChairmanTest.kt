package how.aasscc.meetingtimer

import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class ChairmanTest {
    @Test fun lateStart() {
        val finish=21*3600+15*60
        val budget=untilFinish(19*3600+33*60,finish)!!
        assertEquals(102*60,budget)
        val r=Run(programme(false).withHandovers(),0,finish=finish,budget=budget)
        assertEquals(14*60,r.outlook(0).slack)
        assertEquals(14*60,r.outlook(60000).slack)
        assertEquals(13*60,r.outlook(120000).slack)
        assertEquals("01:00",r.read(0).digits)
        assertTrue(r.read(0).detail.contains("21:15"))
        assertTrue(r.read(0,true).detail.contains("Ikke fordelt"))
        assertEquals(1200,untilFinish(23*3600+50*60,600))
        assertNull(untilFinish(3600,3500))
    }
    @Test fun noDoubleCounting() {
        val r=Run(weekend.withHandovers(),0,finish=12*3600,budget=6000,reserve=420)
        assertEquals(180,r.outlook(0).slack)
        assertEquals(12*3600-3600-420,r.outlook(0).latest)
        val waiting=r.mark(1800000)
        assertTrue(waiting.waiting)
        assertEquals(180,waiting.outlook(2100000).slack)
        assertEquals(120,waiting.outlook(2100000).outstanding)
        assertEquals(120,waiting.outlook(2280000).slack)
        val study=waiting.mark(2280000)
        assertEquals(120,study.outlook(2300000).slack)
        assertEquals(1820,study.activeSeconds(2300000))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ChairmanScreenTest {
    private fun labels(v:View):List<TextView> = when(v){
        is TextView->listOf(v)
        is ViewGroup->(0 until v.childCount).flatMap{labels(v.getChildAt(it))}
        else->emptyList()
    }
    @Test fun joinAtStudy(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        fun tap(s:String){labels(a.window.decorView).first{it.text==s}.performClick()}
        tap("Weekend meeting");tap("Chairman mode");tap("Review meeting")
        fun spinner(v:View):android.widget.Spinner? = when(v){
            is android.widget.Spinner->v
            is ViewGroup->(0 until v.childCount).firstNotNullOfOrNull{spinner(v.getChildAt(it))}
            else->null
        }
        spinner(a.window.decorView)!!.setSelection(1)
        tap("Start")
        assertEquals(listOf(Part("Watchtower Study",3600)),a.restore()!!.plan.parts)
        c.pause().stop().destroy()
    }
    @Test fun localChangesAndVisit(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        a.prefs().edit().putLong("checked",System.currentTimeMillis()).apply()
        fun views()=labels(a.window.decorView)
        fun tap(s:String){views().first{it.text.startsWith(s)}.performClick()}
        tap("Midweek meeting");tap("14–20");tap("Chairman mode")
        tap("No local meeting");tap("Restore meeting");tap("14–20");tap("Chairman mode")
        views().filterIsInstance<CheckBox>().first().performClick()
        val fields=views().filterIsInstance<EditText>()
        fields[0].setText(LocalTime.now().plusHours(2).withSecond(0).withNano(0).toString())
        fields[1].setText("8")
        fields.first{it.contentDescription.toString().contains("Bible reading")}.setText("0")
        tap("Review meeting");tap("‹");tap("Review meeting");views().first{it.text=="Start"}.performClick()
        val run=a.restore()!!
        assertEquals(480,run.reserve)
        assertTrue(run.budget>0)
        assertTrue(run.beforeBreak)
        assertEquals("Service talk",run.plan.parts.last().name)
        assertEquals("Concluding comments",run.plan.parts.dropLast(2).last().name)
        assertFalse(run.plan.parts.any{it.name.contains("Bible reading") || it.name=="Counsel after 3"})
        c.pause().stop().destroy()
    }
}
