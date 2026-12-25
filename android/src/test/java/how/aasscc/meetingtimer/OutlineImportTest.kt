package how.aasscc.meetingtimer

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

class HeadingTest {
    @Test fun english(){
        val result=extractOutline("""
            No. 185 Example
            1. Opening (5 min.)
            Example paragraph without timings
            MAIN POINTS (20 minutes)
            Conclusion: 5 mins
            Total (30 min.)
        """.trimIndent())
        assertEquals("185",result.number)
        assertEquals(listOf(Part("1. Opening",300),Part("MAIN POINTS",1200),Part("Conclusion",300)),result.parts)
        assertEquals(1,result.skipped)
    }
    @Test fun danish(){
        val result=extractOutline("Nr. 70 Eksempel\nINDLEDNING (3\u00a0min.)\n2. Hovedpunkter (22 minutter)\nAFSLUTNING (5 MIN.)\nI ALT (30 min)")
        assertEquals("70",result.number)
        assertEquals(listOf(180,1320,300),result.parts.map{it.seconds})
        assertEquals(1,result.skipped)
    }
    @Test fun uncertainTimesAreNotImported(){
        val result=extractOutline("""
            1. Opening (3–5 min.)
            Example with two timings (2 min.) and (3 min.)
            Heading (5.5 min.)
            Pause (0 min.)
            A paragraph that mentions 4 minutes of reading.
            Read 12:30
            (3 min.)
            Notes without timings
        """.trimIndent())
        assertTrue(result.parts.isEmpty())
        assertEquals(6,result.skipped)
        assertTrue(runCatching{extractOutline("Intro (1 min.)\n".repeat(101))}.isFailure)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class OutlineImportTest {
    @Test fun extractSyntheticPdf(){
        val context:Context=RuntimeEnvironment.getApplication()
        PDFBoxResourceLoader.init(context)
        val bytes=ByteArrayOutputStream()
        PDDocument().use{ document->
            val page=PDPage()
            document.addPage(page)
            PDPageContentStream(document,page).use{ output->
                output.beginText()
                output.setFont(PDType1Font.HELVETICA,12f)
                output.newLineAtOffset(36f,720f)
                output.showText("SAMPLE HEADING (5 min.)")
                output.newLineAtOffset(0f,-24f)
                output.showText("Body text must be discarded.")
                output.endText()
            }
            document.save(bytes)
        }
        assertEquals(OutlineDraft(null,listOf(Part("SAMPLE HEADING",300)),0),context.outlineFromBytes(bytes.toByteArray()))
    }
    @Test fun rejectUnreadable(){
        val context:Context=RuntimeEnvironment.getApplication()
        assertTrue(runCatching{context.outlineFromBytes("%PDF-broken".toByteArray())}.isFailure)
        assertTrue(runCatching{context.outlineFromBytes(byteArrayOf(-1,-1))}.isFailure)
    }
    private fun texts(v:View):List<TextView> = when(v){
        is TextView->listOf(v)
        is ViewGroup->(0 until v.childCount).flatMap{texts(v.getChildAt(it))}
        else->emptyList()
    }
    @Test fun editAndApproveBeforeSaving(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        val draft=a.outlineFromBytes("Nr. 125\nIntro (3 min.)\nPrivate body".toByteArray())
        a.reviewOutlines(listOf(OutlineResult("first.txt",draft),OutlineResult("locked.pdf",null,"Cannot read file")))
        fun labels()=texts(a.window.decorView)
        assertTrue(labels().any{it.text=="Cannot read file"})
        assertTrue(labels().none{it.text.contains("Private body")})
        labels().filterIsInstance<EditText>().last().setText("5 Opening")
        labels().first{it.text=="Preview plans"}.performClick()
        assertFalse(a.prefs().contains("plan:125"))
        labels().first{it.text.startsWith("Import plans")}.performClick()
        val saved=requireNotNull(a.prefs().getString("plan:125",null))
        assertFalse(saved.contains("Private body"))
        assertEquals(listOf(Part("Opening",300)),decode(org.json.JSONObject(saved)).parts)
        c.pause().stop().destroy()
    }
}
