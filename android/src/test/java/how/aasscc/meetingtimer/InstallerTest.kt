package how.aasscc.meetingtimer

import android.content.Intent
import android.content.pm.*
import java.io.File
import java.net.URL
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class InstallerTest {
    private val app get()=RuntimeEnvironment.getApplication()
    private fun info(name:String="app",version:String="2.0.0",code:Long=2,key:String="aa")=PackageInfo().apply{
        packageName=name
        versionName=version
        longVersionCode=code
        signingInfo=SigningInfo().apply{
            Shadows.shadowOf(this).setSignatures(arrayOf(Signature(key)))
        }
    }

    @Test fun exactNewerSignedPackageOnly(){
        val installed=info(version="1.0.0",code=1)
        checkIdentity(installed,info(),"2.0.0")
        listOf(info(name="app.trial"),info(version="1.9.0"),info(code=1),info(code=0),
            info(key="bb"),info().apply{signingInfo=null}).forEach{bad->
            assertThrows(IllegalArgumentException::class.java){checkIdentity(installed,bad,"2.0.0")}
        }
    }

    @Test fun transferLimits(){
        val file=File(app.cacheDir,"test.apk")
        val bytes=ByteArray(60000){it.toByte()}
        val events=mutableListOf<Int>()
        copyApk(bytes.inputStream(),file,bytes.size.toLong()){events.add(it)}
        assertArrayEquals(bytes,file.readBytes())
        assertEquals(100,events.last())
        for(size in listOf(0L,60001L,Long.MAX_VALUE)){
            assertThrows(IllegalArgumentException::class.java){copyApk(bytes.inputStream(),file,size){}}
        }
        assertTrue(allowedAsset(URL("https://release-assets.githubusercontent.com/test")))
        for(url in listOf("http://github.com","https://github.com.example.org","https://github.com:8080","https://user@github.com")){
            assertFalse(allowedAsset(URL(url)))
        }
    }

    @Test fun promptWaitsForForegroundAndOpensInstaller(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity=c.get()
        val finished=java.util.concurrent.CountDownLatch(1)
        val installer=UpdateInstaller(activity,{true}){version,file,progress->
            file.writeText(version)
            progress(100)
            finished.countDown()
        }
        installer.resume()
        installer.start("1.2.3")
        installer.pause()
        assertTrue(finished.await(3,java.util.concurrent.TimeUnit.SECONDS))
        val looper=Shadows.shadowOf(android.os.Looper.getMainLooper())
        val until=System.nanoTime()+3000000000L
        while(installer.pendingVersion()!=null && System.nanoTime()<until){
            Thread.sleep(10)
            looper.idle()
        }
        assertNull(installer.pendingVersion())
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        installer.resume()
        val intent=Shadows.shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW,intent.action)
        assertEquals("application/vnd.android.package-archive",intent.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,intent.flags)
        assertEquals("content",intent.data!!.scheme)
        assertEquals(app.packageName+".updates",intent.data!!.authority)
        assertEquals("1.2.3",app.contentResolver.openInputStream(intent.data!!)!!.bufferedReader().use{it.readText()})
        assertThrows(IllegalArgumentException::class.java){app.installIntent(File(app.cacheDir,"outside.apk"))}
        installer.resume()
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        c.pause().stop().destroy()
    }

    @Test fun liveAsset(){
        Assume.assumeTrue(System.getenv("CHECK_MEETING_FEED")=="yes")
        for(channel in Channel.entries){
            val file=File(app.cacheDir,"live.apk")
            downloadApk(channel,"0.3.2",file){}
            val hash=java.security.MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                .joinToString(""){"%02x".format(it)}
            assertEquals(if(channel==Channel.PERSONAL)"96515e7bab4558ef733fc53b57bf40553776ea356996c92234d35ecae7ccb148" else "c0af9b45e0486faf715b30880da892fde4f1b07d0fcb5326368c3cfd48c1b735",hash)
        }
    }
}
