package how.aasscc.meetingtimer

import org.junit.Test
import org.junit.Assert.*

class ClockTest {
    private val talk=Run(Plan("Practice",listOf(Part("Intro",240),Part("First",480),Part("Second",1080))),1000)
    @Test fun lateMark(){
        val marked=talk.mark(281000)
        val t=marked.read(281000)
        assertEquals("25:20",t.digits)
        assertTrue(t.cue.contains("07:20"))
        assertTrue(t.detail.contains("00:40 late"))
    }
    @Test fun noTapNeeded(){
        assertEquals(talk.read(721000).cue,talk.mark(281000).read(721000).cue)
        assertEquals("Final section",talk.read(721000).cue)
    }
    @Test fun boundary(){
        assertEquals("00:01",talk.read(1800999).digits)
        assertEquals("00:00",talk.read(1801000).digits)
        assertEquals("+00:01",talk.read(1802000).digits)
    }
    @Test fun format(){
        assertEquals(90,duration("1:30"))
        assertEquals(600,duration("10"))
        listOf("0","-1","1:99","720:01","9999999","").forEach{assertNull(duration(it))}
        assertEquals("105:00",time(6300))
    }
    @Test fun twoWeeks(){
        val a=programme(false);val b=programme(true)
        assertEquals(88*60,a.total);assertEquals(89*60,b.total)
        fun afterSix(p:Plan)=p.parts[p.parts.indexOfFirst{it.name.startsWith("6 ·")}+1].name
        assertEquals("Ready",afterSix(a))
        assertTrue(afterSix(b).startsWith("Counsel"))
    }
    @Test fun meeting(){
        val a=Run(weekend,0)
        assertEquals("30:00",a.read(0).digits)
        assertTrue(a.beforeBreak)
        val b=a.mark(1802000)
        assertTrue(b.waiting)
        assertEquals(b.read(1802000),b.read(2002000))
        assertEquals("60:00",b.read(2002000).digits)
        val study=b.mark(2002000)
        assertEquals("59:59",study.read(2003000).digits)
        assertEquals(1803,study.activeSeconds(2003000))
    }
    @Test fun midweekBreak(){
        for(p in listOf(programme(false),programme(true))){
            assertEquals("Opening comments",p.parts.first().name)
            assertEquals("Concluding comments",p.parts.last().name)
            assertFalse(p.parts.any{it.name.contains("song",true)})
            val index=p.parts.indexOfFirst{it.seconds==0}
            assertTrue(p.parts[index+1].name.startsWith("7 ·"))
        }
    }
    @Test fun undo(){
        val b=talk.mark(60000)
        assertEquals(b,b.mark(60001))
        assertEquals(talk,b.copy(marks=b.marks.dropLast(1)))
        assertEquals(2,b.mark(100000).mark(110000).marks.size)
    }
}
