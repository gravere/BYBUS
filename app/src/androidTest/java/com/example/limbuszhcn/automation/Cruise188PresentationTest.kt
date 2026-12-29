package com.example.limbuszhcn.automation

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class Cruise188PresentationTest {
    @get:Rule val compose=createComposeRule()
    private fun emulatorOnly(){check(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))}
    private fun shot(name:String) {
        compose.waitForIdle()
        val i=InstrumentationRegistry.getInstrumentation();val dir=File(i.targetContext.getExternalFilesDir(null),"cruise188").apply{mkdirs()}
        i.uiAutomation.takeScreenshot().let{image->File(dir,"$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}}
    }
    @Test fun stepsAndPausedGameActionsAreReadable() {
        emulatorOnly();var running by mutableStateOf(false);var action=false
        compose.setContent {LimbusZhCNTheme {Surface {Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            CruiseStartSteps(true,true,{},{},{})
            CruisePanel {Text("巡航已暂停");CruiseTaskControls(true,{},{action=true},{},running)}
        }}}}
        compose.onNodeWithText("启动游戏").assertIsDisplayed().performClick();assertTrue(action)
        compose.runOnIdle{running=true}
        compose.onNodeWithText("返回游戏").assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult){read->
            val layouts=mutableListOf<TextLayoutResult>();read(layouts);assertTrue(layouts.all{it.lineCount==1&&!it.didOverflowHeight})}
        shot("start-and-paused")
    }
    @Test fun quickTasksHaveEditableControlsAndPreserveTeamStrategy() {
        emulatorOnly();var saved:CruisePlanSettings?=null
        val original=CruisePlanSettings(strategy=MirrorStrategy(system=MirrorSystem.Bleed))
        compose.setContent{LimbusZhCNTheme{CruiseQuickSetup({}, {saved=it},original,null)}}
        compose.onNodeWithText("选择任务模板").assertIsDisplayed()
        compose.onNodeWithText("普通镜像迷宫").performClick()
        compose.onNodeWithText("应用到下次任务").performClick()
        compose.runOnIdle {assertTrue(requireNotNull(saved).mirror);assertFalse(saved!!.hard);assertEquals(MirrorSystem.Bleed,saved!!.strategy.system)}
        shot("quick-tasks")
    }
    @Test fun floorPickerKeepsSelectionsSeparateAndVisible() {
        emulatorOnly();var strategy by mutableStateOf(MirrorStrategy())
        compose.setContent {LimbusZhCNTheme{CruiseThemePicker(strategy,{}){strategy=it}}}
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val catalog=context.assets.open("automation/theme-catalog.json").bufferedReader().use{CruiseThemeCatalog.parse(org.json.JSONObject(it.readText()))}
        val first=catalog.first{1 in it.hard}
        compose.waitUntil(20_000){compose.onAllNodes(hasText("本层卡包 · ",substring=true)).fetchSemanticsNodes().any{!it.config.toString().contains("本层卡包 · 0")}}
        compose.onNodeWithTag("theme-grid").performScrollToNode(hasText(first.name))
        compose.onNodeWithText(first.name).performClick()
        compose.runOnIdle{assertEquals(listOf(first.id),strategy.floorThemes["hard:1"])}
        compose.onNodeWithText("第 2 层").performClick()
        compose.onNodeWithTag("theme-grid").performScrollToNode(hasText("按通用规则选包"))
        compose.onNodeWithText("按通用规则选包").assertIsDisplayed()
        compose.onNodeWithText("第 1 层").performClick()
        compose.onNodeWithTag("theme-grid").performScrollToNode(hasText("优先顺序 · 1 个"))
        compose.onNodeWithText("优先顺序 · 1 个").assertIsDisplayed()
        compose.onNodeWithTag("theme-grid").performScrollToNode(hasText(first.name))
        shot("floor-theme-picker")
    }
}
