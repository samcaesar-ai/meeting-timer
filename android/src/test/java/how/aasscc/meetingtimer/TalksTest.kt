package how.aasscc.meetingtimer

import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class TalkPlanTest {
    private val plan=Plan("Example",listOf(7,14,14,7,3).mapIndexed{i,n->Part("Part $i",60*n)})

    @Test fun exactLockedCopy(){
        val copy=plan.rescale(1800,setOf(4))!!
        assertEquals(listOf(270,540,540,270,180),copy.parts.map{it.seconds})
        assertEquals(2700,plan.total)
        assertNull(plan.rescale(183,setOf(4)))
        assertNull(plan.rescale(2700,plan.parts.indices.toSet()))
        assertNull(weekend.rescale(1800,emptySet()))
    }

    @Test fun rounding(){
        val uneven=Plan("Test",listOf(1,1,5,1000).map{Part("Section",it)})
        for(target in 4..200){
            val result=uneven.rescale(target,emptySet())!!
            assertEquals(target,result.total)
            assertTrue(result.parts.all{it.seconds>=1})
        }
        val tied=Plan("Three",List(3){Part("Part",10)})
        assertEquals(listOf(4,3,3),tied.rescale(10,emptySet())!!.parts.map{it.seconds})
    }

    @Test fun checkpointEntry(){
        val parts=parseSections("1:30 Intro\n2:45 Example\n4 End",true)!!
        assertEquals(listOf(90,75,75),parts.map{it.seconds})
        assertNull(parseSections("3 Intro\n3 Example",true))
        assertNull(parseSections("720 Intro\n3 End",false))
        assertNull(parseSections("5",false))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class TalksTest {
    private val first=Talk(Plan("185",listOf(Part("One",300),Part("Two",600))),"DA 2026 short")
    @Test fun transfer(){
        val bundle=talkBundle(listOf(first,first.copy(plan=first.plan.copy(name="Second"))))
        assertEquals(first,parseBundle(bundle).first())
        assertTrue(first.matches("185 da short"))
        assertFalse(first.matches("185 EN"))
        for(invalid in listOf(bundle.replace("300","0"),bundle.replace("300","1.5"),
            bundle.replace("Second","185"),bundle.replace("300","43200"),talkBundle(listOf(Talk(weekend))))){
            assertTrue(runCatching{parseBundle(invalid)}.isFailure)
        }
    }

    private fun all(v:View):List<TextView> = when(v){
        is TextView->listOf(v)
        is ViewGroup->(0 until v.childCount).flatMap{all(v.getChildAt(it))}
        else->emptyList()
    }
    @Test fun reviewBeforeSavingAndSkipExistingNames(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        val original=first.json().toString()
        a.prefs().edit().putBoolean("danish",true).putString("plan:185",original).apply()
        a.reviewImport(listOf(first.copy(catalogue="replacement"),first.copy(plan=first.plan.copy(name="186"))))
        assertFalse(a.prefs().contains("plan:186"))
        all(a.window.decorView).first{it.text.startsWith("Importér dispositioner")}.performClick()
        assertTrue(a.prefs().contains("plan:186"))
        assertEquals(original,a.prefs().getString("plan:185",null))
        c.pause().stop().destroy()
    }

    @Test fun saveVariantAndRehearse(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        fun labels()=all(a.window.decorView)
        fun tap(prefix:String){labels().first{it.text.startsWith(prefix)}.performClick()}
        val original=first.json().toString()
        a.prefs().edit().putString("plan:185",original).apply()
        tap("Talk library");tap("185");tap("Rescale a copy")
        labels().filterIsInstance<CheckBox>().last().performClick()
        tap("Review copy");tap("Save and preview")
        assertEquals(original,a.prefs().getString("plan:185",null))
        val copy=decode(org.json.JSONObject(requireNotNull(a.prefs().getString("plan:185 · 30:00",null))))
        assertEquals(1800,copy.total)
        assertEquals(600,copy.parts.last().seconds)
        a.recordRehearsal(Run(copy,0).mark(1100000),1750000)
        tap("Rehearsals")
        assertTrue(labels().any{it.text.contains("18:20 / 20:00")})
        assertTrue(labels().any{it.text.contains("10:50 / 10:00")})
        c.pause().stop().destroy()
    }
}
