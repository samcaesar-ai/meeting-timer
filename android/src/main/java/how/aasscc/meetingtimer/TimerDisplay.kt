package how.aasscc.meetingtimer

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// page() normally limits line length. Give the live display the full width when
// the countdown and controls can comfortably sit alongside one another.
internal fun MainActivity.liveColumns(body:LinearLayout,name:String,clock:TextView):LinearLayout {
    val config=resources.configuration
    val wide=config.screenWidthDp>=600 && config.screenWidthDp>config.screenHeightDp
    val title=label(name,14,muted)
    body.gravity=Gravity.CENTER_VERTICAL or Gravity.START
    if(!wide){
        val compact=config.screenHeightDp<450
        if(!compact)body.put(title)
        body.addView(clock,LinearLayout.LayoutParams(-1,dp(if(compact) 84 else 170)))
        return body
    }
    val scroll=body.parent as ScrollView
    scroll.layoutParams=scroll.layoutParams.apply {width=ViewGroup.LayoutParams.MATCH_PARENT}
    body.orientation=LinearLayout.HORIZONTAL
    val display=column()
    display.put(title)
    display.addView(clock,LinearLayout.LayoutParams(-1,dp((config.screenHeightDp/2).coerceIn(96,320))))
    val controls=column()
    body.addView(display,LinearLayout.LayoutParams(0,-2,1.1f))
    body.addView(controls,LinearLayout.LayoutParams(0,-2,1f))
    return controls
}

@Suppress("DEPRECATION")
private fun Context.motor():Vibrator?=if(Build.VERSION.SDK_INT>=31)
    getSystemService(VibratorManager::class.java)?.defaultVibrator
else getSystemService(Vibrator::class.java)

internal fun Context.vibrationSettings(b:LinearLayout){
    val available=motor()?.hasVibrator()==true
    b.put(CheckBox(this).apply {
        setTextColor(white)
        text=tr("Vibrate at the colour warning and at zero","Vibrér ved farveadvarslen og ved nul")
        minimumHeight=dp(48)
        isEnabled=available
        isChecked=available && prefs().getBoolean("vibrate",false)
        setOnCheckedChangeListener{_,on->prefs().edit().putBoolean("vibrate",on).apply()}
    })
    b.put(label(if(available)tr(
        "One short pulse at the warning, two at zero. Works with the timer on screen or floating. Device settings may silence vibrations.",
        "Ét kort signal ved advarslen og to ved nul. Virker med timeren på skærmen eller i flydende visning. Enhedens indstillinger kan slå vibrationer fra.")
        else tr("This device has no vibration motor.","Denne enhed understøtter ikke vibration."),15,muted))
}

internal fun Context.vibrationHint()=if(prefs().getBoolean("vibrate",false))
    tr("Vibration on   ·   Check Do Not Disturb","Vibration slået til   ·   Tjek Forstyr ikke")
else tr("Silent timer   ·   Check Do Not Disturb","Lydløs timer   ·   Tjek Forstyr ikke")

internal enum class Pulse { WARNING, END }

// Activity and overlay callbacks both run on the main thread. Record each event
// before vibrating, so screen changes and Undo cannot replay a previous alert.
// Talk marks are splits on a single countdown, not new countdowns.
internal fun Context.claimPulse(r:Run,left:Int,warning:Int):Pulse? {
    if(r.paused || r.waiting || !prefs().getBoolean("vibrate",false))return null
    val separate=r.plan.meeting || r.plan.conductor
    val start=if(separate)r.marks.lastOrNull()?:r.start else r.start
    val pulse=when {
        left in -1..0 -> Pulse.END
        warning>0 && left>0 && left in (warning-1)..warning &&
            r.read(start).remaining>warning -> Pulse.WARNING
        else -> return null
    }
    val key="$start/${pulse.name}"
    val seen=if(prefs().getLong("pulseRun",-1)==r.start)
        prefs().getStringSet("pulses",null).orEmpty() else emptySet()
    if(key in seen)return null
    prefs().edit().putLong("pulseRun",r.start).putStringSet("pulses",seen+key).apply()
    return pulse
}

internal fun Context.timerPulse(r:Run,left:Int,warning:Int){
    val pulse=claimPulse(r,left,warning)?:return
    // A denied or unsupported vibration must never interrupt timekeeping.
    runCatching {
        val motor=motor()?:return
        if(!motor.hasVibrator())return
        val effect=when(pulse){
            Pulse.WARNING -> VibrationEffect.createOneShot(100,VibrationEffect.DEFAULT_AMPLITUDE)
            Pulse.END -> VibrationEffect.createWaveform(longArrayOf(0,100,120,100),-1)
        }
        motor.vibrate(effect)
    }
}
