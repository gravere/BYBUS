package com.example.limbuszhcn.automation

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Rule
import org.junit.Test
import java.io.File

class Cruise185PresentationTest {
    @get:Rule val compose=createComposeRule()
    @Test fun narrowScreenMenusAndDailyChoicesRemainReadable() {
        check(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
        var selected by mutableIntStateOf(1)
        val choices=listOf(CruiseDailyChoice(1,4,"无人哭泣",20,true,10),CruiseDailyChoice(2,11,"无人哭泣",30,true,10),CruiseDailyChoice(3,18,"无人哭泣",40,false,10))
        compose.setContent {LimbusZhCNTheme {Surface {Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Text("采光与队伍",style=MaterialTheme.typography.titleLarge)
            CruiseLibraryActions({},true,true,true,{},{},{},{},{})
            Text("今日纺锤采光",style=MaterialTheme.typography.titleSmall)
            DailyStagePicker(choices,selected,true){selected=it}
        }}}}
        fun shot(name:String) {
            compose.waitForIdle();Thread.sleep(220)
            val i=InstrumentationRegistry.getInstrumentation()
            val p=File(i.targetContext.getExternalFilesDir(null),"cruise185/$name.png");p.parentFile!!.mkdirs()
            i.uiAutomation.takeScreenshot().let{b->p.outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)}}
        }
        compose.onNodeWithText("新建队伍").assertIsDisplayed()
        compose.onNodeWithText("导入").performClick()
        compose.onNodeWithText("编队码或在线短码").assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()
        compose.onNodeWithText("管理").performClick()
        compose.onNodeWithText("备份与还原").assertIsDisplayed()
        compose.onNodeWithText("清空队伍").performScrollTo().assertIsDisplayed();shot("team-menu")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("无人哭泣 · Lv.20").performClick()
        compose.onNodeWithText("未解锁").assertIsDisplayed();shot("stage-menu")
        compose.onNodeWithText("无人哭泣 · Lv.30").performClick()
        compose.onNodeWithText("无人哭泣 · Lv.30").assertIsDisplayed();shot("selected-stage")
    }
}
