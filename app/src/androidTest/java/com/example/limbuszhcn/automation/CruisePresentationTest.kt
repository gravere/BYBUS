package com.example.limbuszhcn.automation

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class CruisePresentationTest {
    @get:Rule val compose=createComposeRule()
    @Test fun pausedControlsAndOverlayStayReadable() {
        check(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val prefs=CruiseSettings(context).preferences
        val backup=prefs.all
        val overlay=CruiseOverlay(context)
        fun capture(name:String) {
            val dir=File(context.getExternalFilesDir(null),"cruise183").apply{mkdirs()}
            (if(name=="paused")compose.onRoot().captureToImage().asAndroidBitmap() else instrumentation.uiAutomation.takeScreenshot()).let{bitmap->
                File(dir,"$name.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            }
        }
        try {
            var returned=false
            compose.setContent {LimbusZhCNTheme {Surface {Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.Center) {
                CruisePanel {Text("巡航已暂停",style=MaterialTheme.typography.titleMedium)
                    Text("镜牢 · 第 2 层",style=MaterialTheme.typography.bodyMedium)
                    CruiseTaskControls(true,{},{returned=true},{},gameRunning=true)}
            }}}}
            compose.waitForIdle();capture("paused")
            compose.onNodeWithText("返回游戏",useUnmergedTree=true).assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult){action->
                val layouts=mutableListOf<TextLayoutResult>();action(layouts)
                assertTrue("Text layout unavailable",layouts.isNotEmpty())
                assertTrue(layouts.joinToString{ "lines=${it.lineCount} width=${it.didOverflowWidth} height=${it.didOverflowHeight} size=${it.size}" },
                    layouts.all{it.lineCount==1&&!it.hasVisualOverflow})
            }
            compose.onNodeWithText("返回游戏").performClick();assertTrue(returned)
            capture("paused")
            val automation=instrumentation.uiAutomation
            automation.serviceInfo=automation.serviceInfo.apply {flags=flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS}
            fun find(description:String):AccessibilityNodeInfo? {
                fun walk(n:AccessibilityNodeInfo?):AccessibilityNodeInfo? {
                    if(n==null)return null
                    if(n.contentDescription?.toString()==description)return n
                    for(i in 0 until n.childCount)walk(n.getChild(i))?.let{return it}
                    return null
                }
                return automation.windows.firstNotNullOfOrNull {walk(it.root)}
            }
            prefs.edit().putBoolean("enabled",true).putBoolean("overlay_enabled",true).putBoolean("overlay_collapsed",false)
                .putString("overlay_dock","top").putFloat("overlay_opacity",.96f).commit()
            val state=JSONObject().put("id","paused-ui-fixture").put("status","paused").put("label","已暂停 · 等待继续")
            compose.runOnIdle{overlay.update(state,true)}
            compose.waitUntil(5000){find("收起巡航状态条")!=null}
            capture("overlay-horizontal")
            assertNotNull(find("继续巡航"));assertNotNull(find("结束巡航"))
            assertTrue(find("收起巡航状态条")!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            compose.waitUntil(5000){find("查看巡航任务进度")!=null};capture("overlay-collapsed")
            assertTrue(find("查看巡航任务进度")!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            compose.waitUntil(5000){find("收起巡航状态条")!=null}
            prefs.edit().putString("overlay_dock","right").commit()
            compose.runOnIdle{overlay.update(state,true)}
            compose.waitForIdle();Thread.sleep(350);capture("overlay-vertical")
            compose.runOnIdle{overlay.update(state,false)}
            compose.waitUntil(5000){find("收起巡航状态条")==null}
        } finally {
            compose.runOnIdle{overlay.close()}
            val e=prefs.edit().clear()
            backup.forEach{(k,v)->when(v){is Boolean->e.putBoolean(k,v);is String->e.putString(k,v);is Float->e.putFloat(k,v);is Int->e.putInt(k,v);is Long->e.putLong(k,v)}}
            e.commit()
        }
    }
}
