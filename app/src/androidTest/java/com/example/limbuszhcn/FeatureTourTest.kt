package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.limbuszhcn.automation.CruiseHeader
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import androidx.test.platform.app.InstrumentationRegistry
import android.view.accessibility.AccessibilityNodeInfo
import android.graphics.Rect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.junit.Rule
import org.junit.Test

class FeatureTourTest {
    @get:Rule val ui=createComposeRule()
    private fun tap(text:String)=ui.onNodeWithText(text).assertIsDisplayed().performClick()

    @Test fun manualCanReplayOneGuideWithoutStartingTheGlobalTour() {
        var url=""
        ui.setContent {
            LimbusZhCNTheme {
                Column(Modifier.widthIn(max=350.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    UseManual { url=it }
                }
            }
        }
        ui.onNodeWithText("www.bybus.org").performScrollTo().performClick()
        assertEquals("https://www.bybus.org",url)
        ui.onNode(hasSetTextAction()).performScrollTo().performTextInput("缺三技能")
        ui.onNodeWithText("新建与修改规则").performScrollTo().performClick()
        ui.onNodeWithTag("tour-rule").assertIsDisplayed()
        tap("下一步")
        ui.onNodeWithText("所有槽都缺",substring=true).assertExists()
        tap("上一步");tap("下一步");tap("下一步");tap("完成")
        ui.onNodeWithTag("tour-rule").assertDoesNotExist()
        ui.onNodeWithText("新建与修改规则").assertExists()
    }

    @Test fun allToolSheetsHaveTheCorrectHelpEvenInNarrowWindows() {
        val pages=listOf("maintenance","accounts","game-accounts","mods","tools","status","error","project","coverage",
            "updates","app-update","translation","ai-translation","ai-entries","ai-base-update","clear-data",
            "repair","resource-preparation","google","desktop-icon","game-orientation","portal","feedback","about")
        var page by mutableStateOf(pages.first())
        ui.setContent {
            LimbusZhCNTheme {
                val density=LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density,1.35f)) {
                    Box(Modifier.widthIn(max=320.dp).fillMaxSize()) {
                        LauncherDetailSurface(LauncherLayout.calculate(320f,620f,1.35f),page,{},{}) {
                            Text("内容",fontSize=16.sp)
                        }
                    }
                }
            }
        }
        for(id in pages) {
            ui.runOnIdle{page=id}
            ui.onNodeWithTag("guide-$id").assertIsDisplayed()
            ui.onNodeWithContentDescription("关闭面板").assertIsDisplayed()
        }
        ui.onNodeWithTag("guide-about").performClick()
        ui.onNodeWithTag("tour-about").assertIsDisplayed()
        ui.onNodeWithContentDescription("关闭新手教程").performClick()
        ui.onNodeWithTag("guide-about").assertIsDisplayed()
    }

    @Test fun aLateResultReplacesTheEntryHighlightAndDetachingItRestoresTheEntry() {
        var ready by mutableStateOf(false)
        ui.setContent { LimbusZhCNTheme {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
                GuideButton("app-update")
                Text("检查",Modifier.height(44.dp).guideTarget("检查应用更新"))
                if(ready)Text("版本信息",Modifier.height(60.dp).guideTarget("当前版本"))
            }
        }}
        ui.onNodeWithTag("guide-app-update").performClick()
        fun check(expected:String) {
            val found=hasTestTag("tour-highlight") and SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.StateDescription,expected)
            ui.waitUntil(4500){ui.onAllNodes(found).fetchSemanticsNodes().size==1}
            ui.onNode(found).assertIsDisplayed()
        }
        check("前置入口")
        // Also cover arrivals after the bounded initial reveal sequence.
        ui.mainClock.advanceTimeBy(1800)
        android.os.SystemClock.sleep(850)
        ui.runOnIdle{ready=true}
        check("当前步骤")
        ui.runOnIdle{ready=false}
        check("前置入口")
    }

    @Test fun aDistantStepScrollsToTheFieldAndCanReturnToTheFirstStep() {
        val scroll=androidx.compose.foundation.ScrollState(0)
        ui.setContent { LimbusZhCNTheme {
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(scroll).padding(20.dp)){
                GuideButton("portal")
                Text("邮箱",Modifier.height(62.dp).guideTarget("邮箱"))
                Spacer(Modifier.height(1800.dp))
                Text("注册",Modifier.height(62.dp).guideTarget("注册"))
            }
        }}
        ui.onNodeWithTag("guide-portal").performClick()
        ui.mainClock.advanceTimeBy(1500)
        ui.onNodeWithTag("tour-highlight").assertIsDisplayed()
        tap("下一步")
        ui.mainClock.advanceTimeBy(1800)
        ui.onNodeWithTag("tour-highlight").assertIsDisplayed()
        ui.runOnIdle{assertTrue(scroll.value>0)}
        tap("上一步")
        ui.mainClock.advanceTimeBy(1800)
        ui.onNodeWithTag("tour-highlight").assertIsDisplayed()
        ui.runOnIdle{assertTrue(scroll.value<scroll.maxValue/2)}
    }

    @Test fun curtainFollowsRealControlsAndNeverExecutesTheHighlightedAction() {
        var clicked=0
        ui.setContent {LimbusZhCNTheme {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(14.dp)) {
                GuideButton("app-update")
                Spacer(Modifier.height(16.dp))
                androidx.compose.material3.Button({clicked++},Modifier.fillMaxWidth().guideTarget("当前版本").semantics{contentDescription="验收焦点"}){
                    Text("版本详情")
                }
            }
        }}
        // A non-floating activity and a dialog can have different window
        // origins. Compare public accessibility screen rectangles, in pixels.
        val automation=InstrumentationRegistry.getInstrumentation().uiAutomation
        fun find(node:AccessibilityNodeInfo?,desc:String):Rect? {
            if(node==null)return null
            if(node.contentDescription?.toString()==desc)return Rect().apply{node.getBoundsInScreen(this)}
            for(i in 0 until node.childCount)find(node.getChild(i),desc)?.let{return it}
            return null
        }
        fun screen(desc:String):Rect {
            var result:Rect?=null
            ui.waitUntil(4500){
                result=find(automation.rootInActiveWindow,desc)
                result!=null
            }
            return requireNotNull(result)
        }
        val real=screen("验收焦点")
        ui.onNodeWithTag("guide-app-update").performClick()
        ui.waitUntil(4000){ui.onAllNodesWithTag("tour-highlight").fetchSemanticsNodes().size==1}
        ui.mainClock.advanceTimeBy(650)
        ui.waitForIdle()
        val focus=screen("高亮控件")
        val dir=java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),"ticket").apply{mkdirs()}
        android.os.SystemClock.sleep(550)
        automation.takeScreenshot()?.let{b->
            java.io.File(dir,"spotlight.png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
            b.recycle()
        }
        assertEquals("screen $real $focus",real.exactCenterX(),focus.exactCenterX(),2f)
        assertEquals("screen $real $focus",real.exactCenterY(),focus.exactCenterY(),2f)
        ui.onNodeWithTag("tour-highlight").performClick()
        // This fixture deliberately has no Download action. The real version
        // panel remains highlighted instead of a made-up button.
        ui.waitUntil(5000){ui.onAllNodesWithText("有可用版本时，这里会出现下载按钮。").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("guide-example").assertDoesNotExist()
        ui.onNodeWithTag("tour-highlight").assertIsDisplayed()
        ui.onNodeWithText("上一步").performClick()
        ui.onNodeWithContentDescription("关闭新手教程").performClick()
        assertEquals(0,clicked)
    }

    @Test fun everyEntryCanOpenAndDismissWithoutInvokingItsOwnPageAction() {
        assertEquals(GuideBook.entries.map{it.key}.toSet(),GuideDestinations.keys)
        GuideBook.entries.forEach { assertEquals(it.steps.size,GuideDestinations.steps(it.key).size) }
        var current by mutableStateOf(GuideBook.entries.first())
        var starts=0
        ui.setContent {
            LimbusZhCNTheme {
                val d=LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(d.density,1.3f)) {
                    Column(Modifier.widthIn(max=295.dp).fillMaxHeight()) {
                        CruiseHeader(current.title,{starts++},current.key) {
                            androidx.compose.material3.TextButton({starts++}){Text("保存")}
                        }
                    }
                }
            }
        }
        for(item in GuideBook.entries) {
            ui.runOnIdle{current=item}
            ui.onNodeWithText("保存").assertIsDisplayed()
            ui.onNodeWithTag("guide-${item.key}").performClick()
            ui.onNodeWithTag("tour-${item.key}").assertIsDisplayed()
            ui.onNodeWithText(item.steps.first()).assertExists()
            ui.onNodeWithContentDescription("关闭新手教程").performClick()
            ui.onNodeWithTag("tour-${item.key}").assertDoesNotExist()
        }
        assertEquals(0,starts)
    }
}
