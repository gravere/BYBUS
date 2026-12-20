package com.example.limbuszhcn.automation

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import org.json.JSONObject

/** Local black window. Never changes system brightness, locks the device or asks for admin access. */
internal object CruiseShade {
    var visible=false
        private set
    fun active(state:JSONObject?)=state?.optString("status") in setOf("waiting","running","recovering")
    private var owner:CruiseShadeActivity?=null
    fun show(a:CruiseShadeActivity){owner=a;visible=true}
    fun hide(a:CruiseShadeActivity){if(owner===a){owner=null;visible=false}}
    fun check(state:JSONObject?) {if(!active(state))owner?.finish()}
    fun stop(){owner?.finish()}
}

@Suppress("DEPRECATION")
class CruiseShadeActivity:Activity() {
    private lateinit var shade:TextView
    private var lastTap=0L
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        if(!CruiseShade.active(CruiseService.snapshot(this))){finish();return}
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor=Color.BLACK
        window.navigationBarColor=Color.BLACK
        shade=TextView(this).apply {
            gravity=Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            setTextColor(0xffb4d5c9.toInt())
            textSize=17f
            text="巡航已转入后台\n双击屏幕返回"
            contentDescription="双击返回巡航"
            setOnClickListener { finish() }
            setOnTouchListener { v,e ->
                if(e.actionMasked==MotionEvent.ACTION_UP) {
                    val time=SystemClock.uptimeMillis()
                    if(lastTap>0 && time-lastTap in 40L..500L) v.performClick() else lastTap=time
                }
                true
            }
        }
        setContentView(shade)
        shade.postDelayed({
            if(!isFinishing&&!isDestroyed) {
                shade.text=""
                window.attributes=window.attributes.apply {
                    screenBrightness=WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
                }
            }
        },2000)
    }
    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(hasFocus)window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }
    override fun onStart(){
        super.onStart()
        if(!isFinishing && CruiseShade.active(CruiseService.snapshot(this))) CruiseShade.show(this) else finish()
    }
    override fun onStop(){ CruiseShade.hide(this);super.onStop() }
    override fun onUserLeaveHint(){super.onUserLeaveHint();finish()}
    override fun onDestroy(){CruiseShade.hide(this);super.onDestroy()}
}
