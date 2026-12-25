package how.aasscc.meetingtimer

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.ProgressBar
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

class UpdateProvider:FileProvider()

private const val MAX_APK=32L*1024*1024
internal fun allowedAsset(url:URL)=url.protocol=="https" && url.userInfo==null &&
    url.port in listOf(-1,443) && url.host in setOf("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com")

internal fun copyApk(input:InputStream,file:File,size:Long,progress:(Int)->Unit){
    require(size==-1L || size in 1..MAX_APK)
    var count=0L
    var last=-1
    val buffer=ByteArray(32768)
    file.outputStream().use { out->
        while(true){
            if(Thread.currentThread().isInterrupted) throw InterruptedException()
            val n=input.read(buffer)
            if(n<0)break
            count+=n
            require(count<=MAX_APK)
            out.write(buffer,0,n)
            if(size>0){
                val percent=(100*count/size).toInt()
                if(percent!=last){progress(percent);last=percent}
            }
        }
    }
    require(count>0 && (size<0 || count==size))
}

internal fun downloadApk(channel:Channel,version:String,file:File,progress:(Int)->Unit){
    require(Regex("""[0-9]{1,5}\.[0-9]{1,5}\.[0-9]{1,5}""").matches(version))
    var url=URL(channel.url(version))
    repeat(5){
        require(allowedAsset(url))
        val conn=url.openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects=false
            conn.connectTimeout=10000
            conn.readTimeout=20000
            conn.useCaches=false
            conn.setRequestProperty("Accept-Encoding","identity")
            when(conn.responseCode){
                301,302,303,307,308 -> url=URL(url,requireNotNull(conn.getHeaderField("Location")))
                200 -> {
                    conn.inputStream.use{copyApk(it,file,conn.contentLengthLong,progress)}
                    return
                }
                else -> error("Invalid download response")
            }
        } finally {conn.disconnect()}
    }
    error("Too many redirects")
}

internal fun checkIdentity(installed:PackageInfo,candidate:PackageInfo,version:String){
    require(candidate.packageName==installed.packageName && candidate.versionName==version)
    require(candidate.longVersionCode>installed.longVersionCode)
    val current=requireNotNull(installed.signingInfo?.apkContentsSigners).toSet()
    val incoming=requireNotNull(candidate.signingInfo?.apkContentsSigners).toSet()
    require(current.isNotEmpty() && incoming==current)
}

internal fun Context.installIntent(file:File):Intent {
    val uri=FileProvider.getUriForFile(this,"$packageName.updates",file)
    return Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

private fun Context.downloadVerified(version:String,file:File,progress:(Int)->Unit){
    downloadApk(channel(),version,file,progress)
    val flags=PackageManager.GET_SIGNING_CERTIFICATES
    checkIdentity(packageManager.getPackageInfo(packageName,flags),
        requireNotNull(packageManager.getPackageArchiveInfo(file.path,flags)),version)
}

internal class UpdateInstaller(
    private val a:MainActivity,
    private val allowed:()->Boolean={a.packageManager.canRequestPackageInstalls()},
    private val transfer:(String,File,(Int)->Unit)->Unit=a.applicationContext::downloadVerified
){
    var permissionVersion:String?=null
    private var downloading:String?=null
    fun pendingVersion()=permissionVersion?:downloading
    private var dialog:AlertDialog?=null
    private var job:Thread?=null
    private var ready:File?=null
    private var foreground=false

    fun start(version:String){
        if(job!=null || dialog!=null || a.restore()!=null)return
        if(allowed()){download(version);return}
        dialog=AlertDialog.Builder(a)
            .setTitle(a.tr("Allow app updates","Tillad opdateringer"))
            .setMessage(a.tr("Allow installs from Meeting Timer in Android settings, then return here. Android will ask you to confirm the update.",
                "Tillad installationer fra Meeting Timer i Androids indstillinger og vend tilbage hertil. Android beder dig bekræfte opdateringen."))
            .setNegativeButton(a.tr("Cancel","Annuller"),null)
            .setPositiveButton(a.tr("Open settings","Åbn indstillinger")){_,_->
                permissionVersion=version
                runCatching{a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.packageName)))}
                    .onFailure{permissionVersion=null;a.toast(a.tr("Cannot open install settings","Kan ikke åbne installationsindstillingerne"))}
            }.setOnDismissListener{dialog=null}.show()
    }

    fun pause(){foreground=false}
    fun resume(){
        foreground=true
        val version=permissionVersion
        permissionVersion=null
        if(a.restore()!=null)return
        if(version!=null){
            if(allowed())download(version)
            else a.toast(a.tr("Installation permission is off. Update cancelled.","Installation er ikke tilladt. Opdatering annulleret."))
        } else prompt()
    }

    private fun prompt(){
        val file=ready?:return
        if(!foreground || a.isFinishing || a.isDestroyed || a.restore()!=null)return
        ready=null
        runCatching{a.startActivity(a.installIntent(file))}
            .onFailure{a.toast(a.tr("Could not open the Android installer.","Kunne ikke åbne Androids installationsprogram."))}
    }

    private fun download(version:String){
        val bar=ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal).apply{isIndeterminate=true}
        val window=AlertDialog.Builder(a).setTitle(a.tr("Downloading ","Henter ")+version)
            .setView(bar).setNegativeButton(a.tr("Cancel","Annuller")){_,_->close()}
            .setOnCancelListener{close()}.show()
        dialog=window
        val app=a.applicationContext
        downloading=version
        job=thread(name="apk-download"){
            var temp:File?=null
            val result=runCatching{
                val dir=File(app.cacheDir,"updates")
                check(dir.isDirectory || dir.mkdirs())
                val file=File.createTempFile("download-",".apk",dir)
                temp=file
                transfer(version,file){percent->
                    a.runOnUiThread{if(dialog===window){bar.isIndeterminate=false;bar.progress=percent}}
                }
                file
            }
            a.runOnUiThread{
                if(dialog!==window){temp?.delete();return@runOnUiThread}
                downloading=null
                job=null
                dialog=null
                window.dismiss()
                val file=result.getOrNull()
                val target=File(app.cacheDir,"updates/Meeting-Timer.apk")
                if(file==null || !file.renameTo(target)){
                    temp?.delete()
                    a.toast(a.tr("Download or verification failed. Check your connection and try again.",
                        "Filen kunne ikke hentes eller godkendes. Tjek forbindelsen og prøv igen."))
                } else {
                    ready=target
                    prompt()
                }
            }
        }
    }

    fun close(){
        downloading=null
        job?.interrupt()
        job=null
        dialog?.dismiss()
        dialog=null
    }
}
