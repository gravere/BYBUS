package com.example.limbuszhcn.automation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class HelmStudioDeviceTest {
    @get:Rule val ui=createComposeRule()
    private var options by mutableStateOf(CruiseBattleOptions(smart=SmartPolicy(enabled=true)))
    private var egoOpened=false
    private fun show() {
        ui.setContent {
            LimbusZhCNTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(15.dp)) {
                    HelmStudio(options,listOf(FormationMember(3,10315,1,listOf(20301,0,0,0,0))),
                        editable=true,global=true,ego={egoOpened=true}){ options=it }
                }
            }
        }
    }
    private fun press(title:String) {
        val node=ui.onNodeWithText(title)
        if(!node.isDisplayed())node.performScrollTo()
        node.assertIsDisplayed().performClick()
        ui.waitForIdle()
    }
    private fun shot(name:String) {
        val dir=java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),"ticket")
        dir.mkdirs()
        val bitmap=ui.onRoot().captureToImage().asAndroidBitmap()
        java.io.File(dir,name+".png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
    }
    @Test fun aLiveStageAndAPreviewAreDifferentAndNeverChangeRules(){
        var observed by mutableStateOf<SmartVenue?>(SmartVenue.Mapping)
        ui.setContent { LimbusZhCNTheme {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(15.dp)){
                HelmStudio(options,emptyList(),false,true,ego={},detected=observed){error("read only")}
            }
        }}
        ui.onNodeWithText("全局领航 · 当前映射战斗").assertExists()
        ui.onNodeWithText("映射战斗").assertExists()
        press("镜牢")
        ui.onNodeWithText("镜像迷宫").assertExists()
        ui.onNodeWithText("全局领航 · 当前映射战斗").assertExists()
        ui.runOnIdle {observed=SmartVenue.Railway}
        ui.onNodeWithText("折射轨道").assertExists()
        ui.runOnIdle {observed=null}
        ui.onNodeWithText("通用打法").assertExists()
    }

    @Test fun conflictsMustBeRepairedExplicitly(){
        var draft by mutableStateOf(SmartRule(venue=SmartVenue.Story,from=2,to=4,threat=SmartThreat.Red))
        val initial=draft
        ui.setContent {LimbusZhCNTheme {
            SmartRuleEditor(draft,emptyList(),options,SmartSkillBook.current,SmartVenue.Mapping){draft=it}
        }}
        ui.runOnIdle {assertEquals(initial,draft)}
        ui.onNodeWithText("改为适用当前场景").performScrollTo().performClick()
        ui.runOnIdle {assertEquals(initial.copy(venue=SmartVenue.Any),draft)}
        ui.onNodeWithText("改为适用当前场景").assertDoesNotExist()
    }

    @Test fun aSceneIsNotSavedByBrowsingAndFloorToolsOnlyAppearForMirror() {
        show()
        val before=options
        ui.onNodeWithText("导入规则").assertDoesNotExist()
        ui.onNodeWithText("分层").assertDoesNotExist()
        shot("general")
        for(label in listOf("镜牢","采光","主线","轨道","映射","活动")) {
            press(label)
            ui.runOnIdle {assertEquals(before,options)}
        }
        press("镜牢")
        ui.onNodeWithText("分层").assertExists()
        shot("mirror")
        press("守备")
        press("回合守备")
        press("完成")
        ui.runOnIdle {
            assertEquals(2,options.smart.scenes.getValue(SmartVenue.Mirror).guardTurns)
            assertEquals(0,options.smart.guardTurns)
        }
        press("映射")
        press("进阶")
        ui.onNodeWithText("识别映射战斗机制").performScrollTo().assertExists()
        press("收起")
        press("E.G.O")
        ui.runOnIdle {assertTrue(egoOpened)}
        press("镜牢")
        press("恢复跟随")
        ui.onAllNodesWithText("恢复跟随").onLast().performClick()
        ui.runOnIdle {assertEquals(before,options)}
    }
}
