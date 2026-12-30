package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import com.example.limbuszhcn.automation.DeckGroup
import com.example.limbuszhcn.automation.DeckLine
import com.example.limbuszhcn.automation.DeckRow
import com.example.limbuszhcn.automation.GameDeckActions
import com.example.limbuszhcn.ui.theme.LauncherColors as C
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.limbuszhcn.automation.CruiseIcon
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GameDriveUiTest {
    @get:Rule val ui=createComposeRule()

    @Test fun bothControlsStayReachableWhileTheOtherSideExpands() {
        var solo by mutableStateOf(false)
        var task by mutableStateOf(false)
        var helm by mutableStateOf(false)
        var scale by mutableStateOf(1f)
        var starts=0
        var changes=0
        var pauses=0
        ui.setContent {
            val dp=LocalDensity.current
            LimbusZhCNTheme {
                CompositionLocalProvider(LocalDensity provides Density(dp.density,scale)) {
                    Box(Modifier.width(268.dp)) {
                        GameDriveDeck(solo||task,solo,false,helm,true,true,
                            {changes++;helm=it;solo=it&&!task},{pauses++}) {m,compact->
                            DriveAction(m,"开始巡航",CruiseIcon.Start,true,{starts++},compact)
                        }
                    }
                }
            }
        }
        ui.onNodeWithText("开始巡航").assertIsDisplayed()
        ui.onNodeWithText("领航").assertHasNoClickAction().performTouchInput{click()}
        ui.runOnIdle{assertEquals(0,changes);assertEquals(0,starts)}
        val toggle=ui.onNodeWithTag("drive-helm")
        val height=ui.onNodeWithTag("game-drive").fetchSemanticsNode().boundsInRoot.height
        toggle.assertIsOff().performClick()
        ui.onNodeWithContentDescription("开始巡航").assertIsDisplayed().performClick()
        ui.runOnIdle{assertTrue(solo);assertEquals(1,changes);assertEquals(1,starts)}
        ui.onNodeWithText("暂停领航").assertIsDisplayed().performClick()
        ui.runOnIdle{assertEquals(1,pauses);solo=false;task=true}
        ui.onNodeWithText("暂停巡航").assertIsDisplayed()
        toggle.assertIsOn().assertIsDisplayed().performClick()
        ui.runOnIdle{assertFalse(helm);assertTrue(task);assertEquals(2,changes)}
        assertEquals(height,ui.onNodeWithTag("game-drive").fetchSemanticsNode().boundsInRoot.height,1f)
        ui.runOnIdle{scale=1.55f}
        val a=ui.onNodeWithText("暂停巡航").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val b=toggle.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val c=ui.onNodeWithTag("game-drive").fetchSemanticsNode().boundsInRoot
        assertTrue(a.right<b.left && b.right<=c.right && b.bottom<=c.bottom)
        toggle.performClick()
        ui.runOnIdle{assertTrue(task&&helm);assertEquals(3,changes)}
    }

    @Test fun tallEmbeddedRailKeepsAllDestinationsVisibleAndIndependent(){
        val opened=mutableListOf<String>()
        ui.setContent { LimbusZhCNTheme {
            Box(Modifier.width(300.dp)){
                DeckGroup {
                    GameDeckActions(true,true,true,{opened.add("task")},{opened.add("helm")},
                        {opened.add("status")},{opened.add("library")})
                }
            }
        } }
        val entries=listOf("快捷任务","领航规则","状态与收益","Mod 与音乐")
        val bounds=entries.map{ name->
            val entry=ui.onNodeWithText(name).assertIsDisplayed().assertHasClickAction()
            val rect=entry.fetchSemanticsNode().boundsInRoot
            entry.performClick()
            rect
        }
        assertTrue(bounds.zipWithNext().all{(a,b)->a.bottom<=b.top+1 && kotlin.math.abs(a.left-b.left)<=1})
        ui.runOnIdle{assertEquals(listOf("task","helm","status","library"),opened)}
    }

    @Test fun simultaneousNavigationAndCombatKeepBothCommandsOnTheSameSurface(){
        var smart by mutableStateOf(true)
        var paused by mutableStateOf(false)
        ui.setContent {
            LimbusZhCNTheme {
                Column(Modifier.width(336.dp).testTag("both").background(C.Background).padding(12.dp),
                    verticalArrangement=Arrangement.spacedBy(7.dp)){
                    androidx.compose.material3.Surface(Modifier.fillMaxWidth(),
                        shape=androidx.compose.foundation.shape.RoundedCornerShape(18.dp),color=C.Panel){
                        Box(Modifier.padding(horizontal=13.dp,vertical=8.dp)){
                            GameDriveDeck(true,false,paused,smart,true,true,{smart=it},{paused=!paused}) {_,_->
                                fail("an existing cruise already owns the session")
                            }
                        }
                    }
                    DeckGroup {
                        GameDeckActions(true,true,false,{},{},{},{})
                        DeckLine()
                        DeckRow(CruiseIcon.Pause,"息屏挂机","双击返回"){}
                    }
                    GameEndRail("sample",false,true){}
                }
            }
        }
        val switch=ui.onNodeWithTag("drive-helm")
        switch.assertIsOn()
        ui.onNodeWithText("暂停巡航").assertIsDisplayed()
        ui.onNodeWithText("关闭巡航功能").assertIsDisplayed()
        ui.onNodeWithText("结束游戏").assertHasClickAction()
        ui.onNodeWithText("结束巡航").assertHasClickAction()
        if(android.os.Build.HARDWARE in listOf("goldfish","ranchu")){
            val bitmap=ui.onNodeWithTag("both").captureToImage().asAndroidBitmap()
            val root=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
            val file=java.io.File(root.getExternalFilesDir(null),"ticket")
            file.mkdirs()
            java.io.File(file,"both.png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
        }
        switch.performClick().assertIsOff()
        ui.onNodeWithText("暂停巡航").performClick()
        ui.onNodeWithText("继续巡航").assertIsDisplayed()
        switch.performClick().assertIsOn()
        ui.onNodeWithText("继续巡航").assertIsDisplayed()
    }

    @Test fun endStaysInlineAndCannotConfirmAfterSwitchingTasks(){
        var session by mutableStateOf("one")
        val sent=mutableListOf<DriveEnd>()
        ui.setContent { LimbusZhCNTheme {
            Box(Modifier.width(262.dp)){GameEndRail(session,false,true){sent.add(it)}}
        } }
        val task=ui.onNodeWithTag("end-Task").assertHasClickAction().fetchSemanticsNode().boundsInRoot
        val game=ui.onNodeWithTag("end-Game").assertHasClickAction().fetchSemanticsNode().boundsInRoot
        val off=ui.onNodeWithTag("end-Feature").assertHasClickAction().fetchSemanticsNode().boundsInRoot
        assertEquals(task.width,game.width,1f)
        assertEquals(task.top,game.top,1f)
        assertTrue(off.top>task.bottom&&off.left<=task.left&&off.right>=game.right)
        ui.onNodeWithText("结束游戏").performClick()
        ui.onAllNodes(isDialog()).assertCountEquals(0)
        ui.onNodeWithText("暂停巡航并退出游戏？").assertIsDisplayed()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("结束巡航").performClick()
        ui.runOnIdle { session="other" }
        ui.onNodeWithText("确认结束").assertDoesNotExist()
        ui.runOnIdle { assertTrue(sent.isEmpty()) }
        ui.onNodeWithText("结束游戏").performClick()
        ui.mainClock.advanceTimeBy(700)
        ui.onNodeWithText("确认结束").assertIsEnabled().performClick()
        ui.runOnIdle { assertEquals(listOf(DriveEnd.Game),sent) }
    }
}
