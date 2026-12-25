package how.aasscc.meetingtimer

import android.view.*
import android.widget.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

// Screen tests must never start background HTTP requests. Live tests explicitly opt in.
class OfflineTestApp:android.app.Application(){
    override fun onCreate(){
        super.onCreate()
        prefs().edit().putBoolean("autoUpdates",false).apply()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class UpdatesTest {
    @Test fun publishedTrialsOnly(){
        fun release(v:String,draft:Boolean=false,file:String="Meeting-Timer-$v-trial.apk")=
            """{"tag_name":"v$v","draft":$draft,"assets":[{"name":"$file","state":"uploaded"}]}"""
        assertEquals("0.10.0",availableRelease(listOf(release("0.9.0"),release("0.10.0"),
            release("1.0.0",true),release("1.1.1",file="other.apk"),release("1.2.3/bad")).toString(),Channel.TRIAL))
        assertNull(availableRelease("[]",Channel.TRIAL))
        val mixed=listOf(release("1.0.0"),release("0.9.0",file="Meeting-Timer-0.9.0-update.apk")).toString()
        assertEquals("0.9.0",availableRelease(mixed,Channel.PERSONAL))
        assertEquals("1.0.0",availableRelease(mixed,Channel.TRIAL))
        assertNull(availableRelease("[${release("1.0.0")}]",Channel.PERSONAL))
        assertTrue(Channel.TRIAL.url("1.0.0").endsWith("/v1.0.0/Meeting-Timer-1.0.0-trial.apk"))
    }
    @Test fun liveTrial(){
        Assume.assumeTrue(System.getenv("CHECK_MEETING_FEED")=="yes")
        assertTrue(fetchRelease(Channel.TRIAL).isNotBlank())
    }
    private fun labels(v:View):List<TextView> = when(v){
        is TextView->listOf(v)
        is ViewGroup->(0 until v.childCount).flatMap{labels(v.getChildAt(it))}
        else->emptyList()
    }
    @Test fun installedVersionVisibleInBothLanguages(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        fun views()=labels(a.window.decorView)
        val version=a.currentVersion()
        assertTrue(views().any{it.text=="MEETING TIMER  ·  v$version"})
        views().first{it.text=="Dansk"}.performClick()
        assertTrue(views().any{it.text=="MØDETIMER  ·  v$version"})
        c.pause().stop().destroy()
    }
    @Test fun settingsAndConductor(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        fun views()=labels(a.window.decorView)
        fun tap(s:String){views().first{it.text.startsWith(s)}.performClick()}
        tap("Updates and warnings");tap("01:00")
        assertEquals(60,a.prefs().getInt("warning",30))
        tap("‹");tap("Dansk");tap("Studieleder")
        val fields=views().filterIsInstance<EditText>()
        fields.first().setText("15")
        fields.last().setText("1–4\n@6 Video\n*2 5–10")
        tap("Vis tidsplan");tap("Start")
        val r=a.restore()!!
        assertTrue(r.plan.conductor)
        assertEquals(listOf(180,360,360),r.plan.parts.map{it.seconds})
        assertTrue(views().any{it.text=="Næste"})
        c.pause().stop().destroy()
    }
    @Test fun videoWithinAssignment(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        fun views()=labels(a.window.decorView)
        fun tap(s:String){views().first{it.text.startsWith(s)}.performClick()}
        tap("Weekend meeting");tap("Watchtower Study");tap("Plan groups")
        val fields=views().filterIsInstance<EditText>()
        assertEquals("60:00",fields.first().text.toString())
        fields.last().setText("A\n@6 Clip\nB")
        tap("Preview timings");tap("Start")
        assertEquals(listOf(1620,360,1620),a.restore()!!.plan.parts.map{it.seconds})
        c.pause().stop().destroy()
    }
    @Test fun personalBuildNeverLinksToTrialInstall(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        a.prefs().edit().putString("latest","8.0.0").apply()
        a.home()
        val views=labels(a.window.decorView)
        assertFalse(views.any{it.text.startsWith("Update to")})
        a.prefs().edit().putString(Channel.PERSONAL.latestKey,"0.3.1").apply()
        a.home()
        assertFalse(labels(a.window.decorView).any{it.text.startsWith("Update to")})
        a.prefs().edit().putString(Channel.PERSONAL.latestKey,"8.0.0").apply()
        a.home()
        labels(a.window.decorView).first{it.text=="Update to 8.0.0"}.performClick()
        val prompt=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        prompt.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val intent=Shadows.shadowOf(a).nextStartedActivity
        assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,intent.action)
        assertEquals("package:"+a.packageName,intent.dataString)
        c.pause().resume()
        assertNull(Shadows.shadowOf(a).nextStartedActivity)
        c.pause().stop().destroy()
    }
    @Test fun migrateOldActiveTimer(){
        val a=RuntimeEnvironment.getApplication()
        a.save(Run(weekend,500L))
        val json=org.json.JSONObject(a.prefs().getString("active","")!!)
        listOf("finish","budget","reserve","conductor").forEach{json.remove(it)}
        a.prefs().edit().putString("active",json.toString()).apply()
        assertEquals(Run(weekend,500L),a.restore())
    }
}
class StudyTest {
    @Test fun videoAndRebalance(){
        val r=Run(studyPlan("Test",900,"A\n@6 Video\n*2 B"),0)
        assertEquals("03:00",r.read(0).digits)
        val video=r.mark(240000)
        assertEquals("04:00",video.read(360000).digits)
        assertTrue(video.read(360000).detail.contains("Discussion 05:00"))
        assertTrue(video.read(600000).detail.contains("Discussion 05:00"))
        assertEquals("05:00",video.mark(600000).read(600000).digits)
        assertEquals("+01:00",video.mark(600000).read(960000).digits)
    }
    @Test fun invalidGroups(){
        for(line in listOf("","@5 Video","@5 Video\nA","*0 A","*1000 B","@1","▶ Video")){
            assertThrows(IllegalArgumentException::class.java){studyPlan("Test",300,line)}
        }
    }
}
