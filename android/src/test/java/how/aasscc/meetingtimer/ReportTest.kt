package how.aasscc.meetingtimer

import android.content.DialogInterface
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ReportTest {
    private fun labels(v:View):List<TextView> = when(v){
        is TextView->listOf(v)
        is ViewGroup->(0 until v.childCount).flatMap{labels(v.getChildAt(it))}
        else->emptyList()
    }

    @Test fun savedWeekFollowsLanguageButRejectsRevisedProgramme(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        val date=LocalDate.parse("2026-12-14")
        fun part()=Feeds.current(a).weeks.getValue(date)!!
        fun views()=labels(a.window.decorView)
        fun tap(s:String)=views().first{it.text==s}.performClick()
        fun inputs()=views().filterIsInstance<EditText>()
        a.choose(part()); tap("Chairman mode")
        inputs()[2].setText("2:15")
        inputs()[1].setText("7")
        tap("Review meeting");tap("Save for this week")
        assertEquals(60,part().parts.first().seconds)
        a.prefs().edit().putBoolean("danish",true).apply()
        a.choose(part());tap("Ordstyrer")
        assertEquals("2:15",inputs()[2].text.toString())
        assertEquals("7",inputs()[1].text.toString())
        val source=JSONObject(a.assets.open("feed.json").feedText())
        source.put("revision",source.getInt("revision")+1)
        val weeks=source.getJSONArray("weeks")
        (0 until weeks.length()).map{weeks.getJSONObject(it)}.first{it.getString("monday")==date.toString()}
            .getJSONArray("items").getJSONObject(0).put("seconds",90)
        Feeds.accept(a,source.toString())
        a.choose(part());tap("Ordstyrer")
        assertEquals("01:30",inputs()[2].text.toString())
        tap("Nulstil lokale tider")
        assertFalse(a.prefs().contains("chairman:$date"))
        c.pause().stop().destroy()
    }

    @Test fun reportsAreBoundedAndExcludeBreaks(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        fun views()=labels(a.window.decorView)
        fun tap(s:String)=views().first{it.text.startsWith(s)}.performClick()
        repeat(11){i->
            val run=Run(weekend.copy(name="Meeting $i"),0).mark(1805000).mark(2000000)
            a.recordMeeting(run,5600000)
        }
        a.recordMeeting(Run(Plan("Rehearsal",listOf(Part("Talk",60))),0),1000)
        assertEquals(10,JSONArray(a.prefs().getString("meetingReports",null)).length())
        a.meetingReports()
        assertFalse(views().any{it.text.startsWith("Meeting 0 ")})
        tap("Meeting 10")
        assertTrue(views().any{it.text=="90:05 / 90:00"})
        assertTrue(views().any{it.text=="Public talk\n30:05 / 30:00"})
        val partial=Run(weekend,0,finish=12*3600,budget=180)
            .togglePause(30000).togglePause(60000).mark(90000)
        a.recordMeeting(partial,120000)
        a.meetingReports();tap("Weekend")
        assertTrue(views().any{it.text=="01:00 / 30:00"})
        assertTrue(views().any{it.text=="Until deadline 01:00"})
        assertTrue(views().any{it.text=="Watchtower Study\nNot started / 60:00"})
        a.meetingReports();tap("Clear meeting reports")
        ShadowAlertDialog.getLatestAlertDialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(a.prefs().contains("meetingReports"))
        c.pause().stop().destroy()
    }
}
