package how.aasscc.meetingtimer

import android.os.*
import android.view.*
import android.widget.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

class PauseTest {
    @Test fun multiplePausesPreserveFractionsAndSplits(){
        val r=Run(Plan("Test",listOf(Part("A",60),Part("B",60))),0)
        val paused=r.togglePause(59550)
        assertEquals("01:01",paused.read(123000).digits)
        assertTrue(paused.read(123000).cue.startsWith("Paused"))
        assertEquals(paused,paused.mark(120000))
        val second=paused.togglePause(100050).mark(100500).togglePause(100900)
        assertEquals(60,second.elapsed(100500))
        assertEquals(60,second.activeSeconds(300000))
        val resumed=second.togglePause(300000)
        assertEquals("00:59",resumed.read(300600).digits)
        assertEquals(60,resumed.elapsed(resumed.marks.first()))
    }
    @Test fun chairmanDeadlineContinues(){
        val r=Run(weekend,0,finish=40000,budget=6000).togglePause(10000)
        assertEquals("29:50",r.read(90000).digits)
        assertEquals(5910,r.outlook(90000).toEnd)
        assertEquals(520,r.outlook(90000).slack)
        val waiting=r.togglePause(90000).mark(120000)
        assertEquals(waiting,waiting.togglePause(125000))
        assertEquals(40,waiting.activeSeconds(150000))
    }
    @Test fun retimeOnlyTheUnspentPortion(){
        val plan=Plan("Test",listOf(Part("A",600),Part("B",900),Part("C",300)))
        val r=Run(plan,0)
        assertEquals(listOf(525,675,300),r.fitTalk(300,1500,setOf(2))!!.parts.map{it.seconds})
        assertEquals(listOf(600,600,300),r.mark(450000).fitTalk(460,1500,setOf(2))!!.parts.map{it.seconds})
        assertNull(r.fitTalk(300,590,setOf(2)))
        assertEquals(1800,r.plan.total)
    }
    @Test fun missingWeekRefresh(){
        assertTrue(Feeds.due(3600000,false))
        assertFalse(Feeds.due(3600000,true))
        assertFalse(Feeds.due(60000,false))
        assertTrue(Feeds.due(86400000,true))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class PauseScreenTest {
    private fun labels(v:View):List<TextView> = when(v){
        is TextView->listOf(v)
        is ViewGroup->(0 until v.childCount).flatMap{labels(v.getChildAt(it))}
        else->emptyList()
    }
    @Test fun finishByRequiresConfirmationAndPreservesSavedPlan(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        val original=Plan("Demo",listOf(Part("First",1500),Part("Closing",300)))
        val r=Run(original,SystemClock.elapsedRealtime())
        a.save(r)
        a.live(r)
        labels(a.window.decorView).first{it.text=="Finish by"}.performClick()
        val input=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        val fields=labels(input.window!!.decorView)
        fields.filterIsInstance<EditText>().first().setText(java.time.LocalTime.now().plusMinutes(20).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")))
        fields.filterIsInstance<CheckBox>().last().performClick()
        input.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        assertEquals(r,a.restore())
        val preview=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        preview.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val adjusted=a.restore()!!
        assertEquals(original,adjusted.original)
        assertTrue(adjusted.plan.total in 1140..1201)
        assertEquals(300,adjusted.plan.parts.last().seconds)
        c.pause().stop().destroy()
    }

    @Test fun tapsPersistAcrossRotation(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        val r=Run(weekend,SystemClock.elapsedRealtime())
        a.save(r)
        a.live(r)
        fun tap(){
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            labels(c.get().window.decorView).first{it.tooltipText!=null}.performClick()
        }
        tap()
        val paused=a.restore()!!
        assertTrue(paused.paused)
        c.recreate()
        assertEquals(paused,c.get().restore())
        tap()
        assertFalse(c.get().restore()!!.paused)
        c.pause().stop().destroy()
    }
}
