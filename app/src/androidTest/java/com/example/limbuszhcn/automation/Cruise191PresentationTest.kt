package com.example.limbuszhcn.automation

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class Cruise191PresentationTest {
    @get:Rule val compose=createComposeRule()
    private fun emulatorOnly()=check(android.os.Build.HARDWARE in setOf("ranchu","goldfish"))
    private fun shot(name:String) {
        val i=InstrumentationRegistry.getInstrumentation()
        val dir=File(i.targetContext.getExternalFilesDir(null),"cruise191").apply{mkdirs()}
        val image=i.uiAutomation.takeScreenshot()
        File(dir,"$name.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    @Test fun quickTaskLastRowFitsAndCanBeChanged() {
        emulatorOnly();var saved:CruisePlanSettings?=null
        compose.setContent {LimbusZhCNTheme {CruiseQuickSetup({}, {saved=it})}}
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("游戏邮件"))
        compose.onNodeWithText("游戏邮件").assertIsDisplayed()
        val label=compose.onNodeWithText("游戏邮件").fetchSemanticsNode().boundsInRoot
        val toggle=compose.onAllNodes(isToggleable()).fetchSemanticsNodes().single {
            kotlin.math.abs(it.boundsInRoot.center.y-label.center.y)<2f
        }
        compose.onNode(SemanticsMatcher("same row switch"){it.id==toggle.id}).performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("模块预算随任务调整"))
        compose.onNodeWithText("模块预算随任务调整").assertIsDisplayed()
        val budget=compose.onNodeWithText("模块预算随任务调整").fetchSemanticsNode().boundsInRoot
        val budgetSwitch=compose.onAllNodes(isToggleable()).fetchSemanticsNodes().single {
            kotlin.math.abs(it.boundsInRoot.center.y-budget.center.y)<2f
        }
        compose.onNode(SemanticsMatcher("last card switch"){it.id==budgetSwitch.id}).performClick()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("本次模块使用上限"))
        compose.onNodeWithText("本次模块使用上限").assertIsDisplayed()
        compose.onNodeWithText("保存").performClick()
        compose.runOnIdle{assertTrue(requireNotNull(saved).mail);assertFalse(requireNotNull(saved).automaticModules)}
        shot("quick-task-bottom")
    }
    @Test fun fullScreenDialogIsNotLargerThanItsVisibleWindow() {
        emulatorOnly();var view:View?=null
        compose.setContent {LimbusZhCNTheme {CruiseFullScreenDialog({}) {
            view=LocalView.current;Box(Modifier.fillMaxSize())
        }}}
        compose.waitForIdle()
        compose.runOnIdle {
            val root=requireNotNull(view).rootView
            val visible=Rect();assertTrue(root.getGlobalVisibleRect(visible))
            val screen=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            val location=IntArray(2);root.getLocationOnScreen(location)
            assertTrue("Measured dialog bottom ${location[1]+root.height}, display ${screen.height}",location[1]+root.height<=screen.height+1)
            assertTrue("Window clipped measured content",visible.height()>=root.height-1)
        }
    }
    @Test fun hardFloorFifteenAndNormalClampAreIndependent() {
        emulatorOnly();var strategy by mutableStateOf(MirrorStrategy())
        compose.setContent {LimbusZhCNTheme {CruiseThemePicker(strategy,{}){strategy=it}}}
        compose.onNode(hasScrollToIndexAction() and !hasTestTag("theme-grid")).performScrollToIndex(14)
        compose.onNodeWithText("第 15 层").performClick()
        compose.waitUntil(20_000){compose.onAllNodes(hasText("卡包偏好 · ",substring=true)).fetchSemanticsNodes().isNotEmpty()}
        val last=CruiseThemeCatalog.load(InstrumentationRegistry.getInstrumentation().targetContext).last()
        compose.onNodeWithTag("theme-grid").performScrollToNode(hasText("#${last.id}"))
        compose.onNodeWithText("#${last.id}").assertIsDisplayed().performClick()
        compose.runOnIdle{assertTrue(strategy.floorThemes[CruiseFloorThemes.key(true,15)].orEmpty().contains(last.id))}
        shot("theme-floor-fifteen")
        compose.onNodeWithText("普通").performClick()
        compose.onNodeWithText("第 15 层").assertDoesNotExist()
        compose.onNodeWithText("第 5 层").assertIsDisplayed()
    }
}
