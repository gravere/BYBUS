package com.example.limbuszhcn

import android.graphics.Bitmap
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion=31)
class IdleLightDeviceTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var root:View
    private fun surface(v:View):SurfaceView? {
        if(v is SurfaceView && v.isShown && v.holder.surface.isValid)return v
        if(v is ViewGroup)for(i in 0 until v.childCount)surface(v.getChildAt(i))?.let{return it}
        return null
    }
    private fun awaitLayer(live:Boolean) {
        ui.mainClock.advanceTimeBy(1700L)
        ui.waitUntil(9_000L){ui.runOnUiThread{(surface(root)!=null)==live}}
    }
    private fun shot():Bitmap=checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
    private fun channelMax(a:Int,b:Int)=maxOf(kotlin.math.abs((a and 255)-(b and 255)),
        kotlin.math.abs((a shr 8 and 255)-(b shr 8 and 255)),kotlin.math.abs((a shr 16 and 255)-(b shr 16 and 255)))

    @Test fun onlyTheHaloMovesAndTheRealButtonKeepsTouchAndLifecycle() {
        var warm by mutableStateOf(false)
        var busy by mutableStateOf(false)
        var visible by mutableStateOf(true)
        var taps=0
        val backing=Color(0xfff9faf7)
        ui.setContent {LimbusZhCNTheme {
            root=LocalView.current.rootView
            Box(Modifier.fillMaxSize().background(backing).safeDrawingPadding(),contentAlignment=Alignment.Center){
                CompositionLocalProvider(LocalTicketPaper provides if(warm)backing else Color.Unspecified,
                    LocalVisitVisible provides visible){
                    LaunchButton(if(busy)LaunchAction.Starting else LaunchAction.Launch,enabled=true,
                        step=if(busy)2 else -1,animated=true,onClick={taps++})
                }
            }
        }}
        awaitLayer(false)
        val before=shot()
        ui.runOnIdle{warm=true}
        awaitLayer(true)
        val pos=IntArray(2)
        val size=ui.runOnUiThread {
            val view=checkNotNull(surface(root))
            assertFalse(view.isClickable)
            view.getLocationOnScreen(pos)
            view.width to view.height
        }
        val first=shot()
        // Real SurfaceFlinger frames run outside the Compose test clock.
        val started=android.os.SystemClock.uptimeMillis()
        ui.waitUntil(3_000L){android.os.SystemClock.uptimeMillis()-started>430}
        val after=shot()
        var ink=0
        var changed=0
        var flash=0
        val w=size.first
        val h=size.second
        for(y in 0 until h step 2)for(x in 0 until w step 2){
            val ox=pos[0]+x
            val oy=pos[1]+y
            val p=before.getPixel(ox,oy)
            val q=first.getPixel(ox,oy)
            val r=after.getPixel(ox,oy)
            if(x in w/3..2*w/3 && y in h/3..2*h/3){
                if((p and 255)<150)ink++
                if(channelMax(p,q)>18 || channelMax(p,r)>18)flash++
            }
            if(channelMax(p,q)>65 || channelMax(p,r)>65)flash++
            if(channelMax(q,r)>0)changed++
        }
        before.recycle();first.recycle();after.recycle()
        android.util.Log.i("BybusGuideTest","light size=$w x $h ink=$ink changed=$changed flash=$flash")
        assertTrue("Missing launch label",ink>12)
        assertTrue("Idle light is not animating",changed>4)
        assertTrue("Static pixels changed",flash<8)
        ui.onNodeWithText("启动游戏").performTouchInput {click()}
        ui.runOnIdle{assertEquals(1,taps);busy=true}
        awaitLayer(false)
        ui.onNodeWithContentDescription("启动进度").assertIsDisplayed()
        ui.runOnIdle{busy=false;visible=false}
        awaitLayer(false)
        ui.runOnIdle{visible=true}
        awaitLayer(true)
        ui.runOnIdle{warm=false}
        awaitLayer(false)
    }
}
