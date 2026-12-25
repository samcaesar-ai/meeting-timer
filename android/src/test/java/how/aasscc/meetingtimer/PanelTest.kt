package how.aasscc.meetingtimer

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class PanelTest {
    @Test fun positionSurvivesRotationAndClamps(){
        val right=PanelDock.nearest(170,250,200,1000)
        assertEquals(192 to 250,right.offset(200,1000,8))
        assertEquals(992 to 50,right.offset(1000,200,8))
        assertEquals(8 to 0,PanelDock.nearest(10,-9,200,400).offset(200,400,8))
        assertEquals(0 to 0,right.offset(0,0,8))
        assertEquals(3 to 24,PanelDock.nearest(60,90,100,50).offset(5,24,8))
    }

    private fun buttons(v:View):List<Button> = when(v) {
        is Button -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap{ buttons(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun lockedPanelCannotAdvanceAndDanishBreakIsRestored(){
        val controller=Robolectric.buildService(Panel::class.java).create()
        val service=controller.get()
        ShadowSettings.setCanDrawOverlays(true)
        service.prefs().edit().putBoolean("danish",true).apply()
        val original=Run(danishWeekend,SystemClock.elapsedRealtime()-5000)
        service.save(original)
        controller.startCommand(0,1)
        val view=Panel::class.java.getDeclaredField("panel").apply{isAccessible=true}.get(service) as View
        fun button(s:String)=buttons(view).first{it.text==s}
        assertFalse(button("Fortryd").isEnabled)
        button("Lås").performClick()
        assertEquals(View.GONE,button("Afslut punkt").visibility)
        button("Afslut punkt").performClick()
        assertEquals(original,service.restore())
        button("Lås op").performClick()
        button("Afslut punkt").performClick()
        assertTrue(service.restore()!!.waiting)
        assertTrue(button("Start næste").isEnabled)
        button("Fortryd").performClick()
        assertEquals(original,service.restore())
        button("Afslut punkt").performClick()
        controller.destroy()
        assertTrue(service.restore()!!.waiting)
        service.save(null)
    }
}
