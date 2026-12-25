package how.aasscc.meetingtimer

import java.time.LocalDate
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class FeedTest {
    private val app get()=RuntimeEnvironment.getApplication()
    private val source get()=app.assets.open("feed.json").feedText()
    @Test fun bilingual(){
        val en=parseSchedule(source,false)
        val da=parseSchedule(source,true)
        assertTrue(en.weeks.size>=26)
        assertEquals(en.weeks.keys,da.weeks.keys)
        for((day,plan) in en.weeks){
            assertEquals(plan?.parts?.map{it.seconds},da.weeks[day]?.parts?.map{it.seconds})
        }
        val one=LocalDate.parse("2026-12-14")
        assertEquals(88*60,en.weeks[one]!!.total)
        assertEquals(89*60,da.weeks[one.plusWeeks(1)]!!.total)
        assertTrue(da.weeks[one]!!.parts.any{it.name=="6 · Drøftelse"})
        val memorial=LocalDate.parse("2027-03-22")
        assertTrue(en.weeks.containsKey(memorial))
        assertNull(en.weeks[memorial])
        assertFalse(en.weeks.containsKey(LocalDate.parse("2020-01-06")))
        assertTrue(en.weeks[LocalDate.parse("2027-02-22")]!!.parts.any{it.name.startsWith("10 ·")})
    }
    @Test fun revisions(){
        val r=Feeds.current(app).revision
        val next=source.replaceFirst("\"revision\":$r","\"revision\":${r+1}")
        Feeds.accept(app,next)
        for(bad in listOf(source,"<html>",next.replaceFirst("2026-11-02","2026-11-03"),next.replaceFirst("600","0"),next.replaceFirst("600","620"))){
            assertThrows(Exception::class.java){Feeds.accept(app,bad)}
            assertEquals(r+1,Feeds.current(app).revision)
        }
    }
    @Test fun rejectOversize(){
        assertThrows(IllegalArgumentException::class.java){ByteArray(524289).inputStream().feedText()}
    }
    @Test fun liveFeed(){
        Assume.assumeTrue(System.getenv("CHECK_MEETING_FEED")=="yes")
        val signal=java.util.concurrent.CountDownLatch(1)
        var accepted=false
        Feeds.refresh(app,true){accepted=it;signal.countDown()}
        assertTrue(signal.await(20,java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(accepted)
    }
}
