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
        emulatorOnly()
        var state by mutableStateOf(quickCruisePlan("每日"))
        compose.setContent { LimbusZhCNTheme { TaskEditorFixture(state){state=it} } }
        compose.onNodeWithText("收取奖励").performScrollTo().performClick()
        compose.onNodeWithText("游戏邮件").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("模块预算").performScrollTo().performClick()
        compose.onNodeWithText("随任务调整").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("模块使用上限").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {assertTrue(state.mail);assertFalse(state.automaticModules)}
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
        compose.waitUntil(20_000){compose.onAllNodes(hasText("本层卡包 · ",substring=true) or hasText("卡包偏好 · ",substring=true)).fetchSemanticsNodes().isNotEmpty()}
        val entries=CruiseThemeCatalog.load(InstrumentationRegistry.getInstrumentation().targetContext)
        val last=entries.lastOrNull {15 in it.hard} ?: entries.last()
        compose.onNodeWithTag("theme-grid").performScrollToNode(hasText("#${last.id}"))
        compose.onNodeWithText("#${last.id}").assertIsDisplayed().performClick()
        compose.runOnIdle{assertTrue(strategy.floorThemes[CruiseFloorThemes.key(true,15)].orEmpty().contains(last.id))}
        shot("theme-floor-fifteen")
        compose.onNodeWithText("普通").performClick()
        compose.onNodeWithText("第 15 层").assertDoesNotExist()
        compose.onNodeWithText("第 5 层").assertIsDisplayed()
    }
}

// Exercise the same rows as the app. Templates only preview, edits belong to the task page.
@Composable internal fun TaskEditorFixture(value:CruisePlanSettings,change:(CruisePlanSettings)->Unit) {
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns=androidx.compose.foundation.lazy.grid.GridCells.Fixed(1),modifier=Modifier.fillMaxSize(),
        contentPadding=androidx.compose.foundation.layout.PaddingValues(androidx.compose.ui.unit.Dp(16f))
    ){
        cruiseTaskOptions(value,true,openMirrorPage={},observations={},onChange=change)
    }
}
