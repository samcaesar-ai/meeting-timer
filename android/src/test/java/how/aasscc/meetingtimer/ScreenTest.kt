package how.aasscc.meetingtimer
import android.view.*
import android.widget.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ScreenTest {
    private fun all(v:View):List<TextView> = when(v){
        is TextView->listOf(v)
        is ViewGroup->(0 until v.childCount).flatMap{all(v.getChildAt(it))}
        else->emptyList()
    }
    @Test fun midweek(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        fun tap(s:String){all(a.window.decorView).first{it.text.startsWith(s)}.performClick()}
        a.prefs().edit().putLong("checked",System.currentTimeMillis()).apply();tap("Midweek meeting");tap("14–20");tap("6 · Discussion");tap("Start")
        Assert.assertEquals(300,a.restore()!!.plan.total)
        c.recreate()
        Assert.assertTrue(all(c.get().window.decorView).any{it.text=="Float"})
        c.pause().stop().destroy()
    }
    @Test fun talk(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        fun tap(s:String){all(a.window.decorView).first{it.text.startsWith(s)}.performClick()}
        tap("Talk or custom")
        val inputs=all(a.window.decorView).filterIsInstance<EditText>()
        inputs[0].setText("Test")
        inputs[1].setText("4 Intro\n26 Body")
        tap("Save and preview");tap("Start")
        Assert.assertEquals(1800,a.restore()!!.plan.total)
        Assert.assertEquals(2,a.restore()!!.plan.parts.size)
        c.pause().stop().destroy()
    }

    @Test fun alignedMenuAndSongFreePreview(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        fun labels()=all(a.window.decorView)
        val menu=labels().first{it.text=="Weekend meeting"}
        Assert.assertEquals(Gravity.START,menu.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
        menu.performClick()
        labels().first{it.text=="Time whole meeting"}.performClick()
        Assert.assertFalse(labels().any{it.text.contains("Count up") || it.text=="Ready"})
        Assert.assertTrue(labels().any{it.text.startsWith("Public talk")})
        c.pause().stop().destroy()
    }
    @Test fun panelLifecycle(){
        val c=Robolectric.buildService(Panel::class.java).create()
        val service=c.get()
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        service.save(Run(weekend,android.os.SystemClock.elapsedRealtime()))
        c.startCommand(0,1)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val field=Panel::class.java.getDeclaredField("panel").apply{isAccessible=true}
        val panel=field.get(service) as View
        Assert.assertTrue(all(panel).any{it.text.contains("Public talk")})
        c.destroy()
        Assert.assertNotNull(service.restore())
        service.save(null)
    }

    @Test fun danishMeeting(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        a.prefs().edit().putLong("checked",System.currentTimeMillis()).apply()
        fun tap(s:String){all(a.window.decorView).first{it.text.startsWith(s)}.performClick()}
        tap("Dansk");tap("Midtugemøde");tap("21.–27.");tap("6 · Hjælp");tap("Start")
        Assert.assertEquals(300,a.restore()!!.plan.total)
        Assert.assertTrue(all(a.window.decorView).any{it.text=="Flydende"})
        c.pause().stop().destroy()
    }
}
