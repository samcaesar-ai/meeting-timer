package how.aasscc.meetingtimer

import android.content.Context
import android.provider.Settings
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.widget.*
import android.view.*
import org.json.*

fun Context.prefs()=getSharedPreferences("timer",Context.MODE_PRIVATE)
fun Plan.encode()=JSONObject().put("name",name).put("meeting",meeting).put("conductor",conductor).put("parts",JSONArray().apply {
    parts.forEach { put(JSONArray().put(it.name).put(it.seconds)) }
})
fun decode(o:JSONObject):Plan {
    val a=o.getJSONArray("parts")
    return Plan(o.getString("name"),List(a.length()){ i->
        val p=a.getJSONArray(i)
        Part(p.getString(0),p.getInt(1))
    },o.getBoolean("meeting"),o.optBoolean("conductor",false))
}
// Devices without a readable boot count may restore only within this process.
private val processId=java.util.UUID.randomUUID().toString()
private fun Context.bootKey()=runCatching {
    Settings.Global.getInt(contentResolver,Settings.Global.BOOT_COUNT).toString()
}.getOrDefault(processId)
fun Context.save(run:Run?) {
    val s=run?.let {
        it.plan.encode().put("start",it.start).put("marks",JSONArray(it.marks))
            .put("finish",it.finish).put("budget",it.budget).put("reserve",it.reserve)
            .put("original",it.original?.encode()).put("pauses",JSONArray(it.pauses)).put("boot",bootKey()).toString()
    }
    prefs().edit().putString("active",s).apply()
}
fun Context.restore():Run? = runCatching {
    val o=JSONObject(prefs().getString("active",null)?:return null)
    if(o.getString("boot")!=bootKey()) return null
    val a=o.getJSONArray("marks")
    val pauses=o.optJSONArray("pauses")?:JSONArray()
    Run(decode(o),o.getLong("start"),List(a.length()){a.getLong(it)},
        finish=o.optInt("finish",-1),budget=o.optInt("budget",0),reserve=o.optInt("reserve",0),
        pauses=List(pauses.length()){pauses.getLong(it)},original=o.optJSONObject("original")?.let(::decode))
}.getOrNull()
val ink=Color.rgb(9,22,28)
val card=Color.rgb(25,45,54)
val mint=Color.rgb(121,233,197)
val muted=Color.rgb(171,195,202)
val white=Color.rgb(245,250,251)
fun colour(t:Int,warning:Int=30)=when { t<=0 -> Color.rgb(255,145,130); t<=warning -> Color.rgb(255,210,126); else->mint }
fun Context.dp(n:Int)=(resources.displayMetrics.density*n).toInt()
fun Context.box(col:Int)=GradientDrawable().apply { setColor(col); cornerRadius=dp(16).toFloat() }
fun Context.label(s:String,size:Int=16,col:Int=white)=TextView(this).apply {
    text=s; textSize=size.toFloat();setTextColor(col);includeFontPadding=false
    gravity=Gravity.START or Gravity.CENTER_VERTICAL;setPadding(dp(10),dp(5),dp(10),dp(5))
}
fun Context.action(s:String,primary:Boolean=false,click:()->Unit)=Button(this).apply {
    gravity=Gravity.START or Gravity.CENTER_VERTICAL; textAlignment=View.TEXT_ALIGNMENT_GRAVITY
    isAllCaps=false;text=s;textSize=16f;minWidth=0;minimumWidth=0
    background=box(if(primary) mint else card);setTextColor(if(primary) ink else white)
    setPadding(dp(10),dp(10),dp(10),dp(10)); minimumHeight=dp(52)
    setOnClickListener{click()}
}
fun LinearLayout.put(v:View) {
    addView(v,LinearLayout.LayoutParams(if(orientation==LinearLayout.HORIZONTAL) 0 else -1,-2,
        if(orientation==LinearLayout.HORIZONTAL) 1f else 0f).apply {setMargins(context.dp(3),context.dp(4),context.dp(3),context.dp(4))})
}
fun Context.column()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;gravity=Gravity.START or Gravity.TOP }
fun Context.row(vararg items:View)=LinearLayout(this).apply{ items.forEach{ put(it) } }

