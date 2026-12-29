package com.example.limbuszhcn.automation

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Offset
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

class CruiseShelfDeviceTest {
    @get:Rule val compose=createComposeRule()
    private fun sample()=JSONObject().put("schema",1).put("status","paused").put("id","shelf-qa")
        .put("label","第 1 层 · 编队准备").put("mirrorFloor",0).put("mirrorFloors",5)
        .put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1)),AutomationBudget(0,0)).json())
    private fun transientTestDevice()=check(Build.HARDWARE in listOf("ranchu","goldfish"))
    private fun shot(file:String) {
        compose.waitForIdle()
        val i=InstrumentationRegistry.getInstrumentation()
        val dest=File(i.targetContext.getExternalFilesDir(null),"ticket").apply{mkdirs()}
        i.waitForIdleSync()
        android.os.SystemClock.sleep(650)
        i.uiAutomation.takeScreenshot()?.let{b->
            File(dest,file+".png").outputStream().use{b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
            b.recycle()
        }
    }
    @Test fun currentTaskActionsMatchWidthAndNeverClipAtLargeFonts() {
        transientTestDevice()
        var clicked=""
        val sample=sample()
        compose.setContent {LimbusZhCNTheme {Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(14.dp).verticalScroll(rememberScrollState())) {
                CruiseTicketCard(sample,true,false,{clicked="pause"},{clicked="game"},{clicked="end"},
                    {clicked="review"},{},{clicked="edit"})
            }
        }}}
        compose.onNodeWithText("继续巡航").assertExists()
        compose.mainClock.advanceTimeBy(300)
        shot("task")
        val bounds=listOf("继续巡航","返回游戏","结束巡航").map{title->
            val node=compose.onNodeWithText(title)
            node.performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(title,useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                val result=mutableListOf<TextLayoutResult>()
                it(result)
                assertTrue(result.isNotEmpty())
                assertTrue("$title: "+result.map{r->"${r.size} lines=${r.lineCount} w=${r.didOverflowWidth} h=${r.didOverflowHeight} actual=${r.multiParagraph.width} available=${r.layoutInput.constraints.maxWidth}"},result.none{r->r.hasVisualOverflow})
            }
            node.fetchSemanticsNode().boundsInRoot
        }
        assertTrue(bounds.maxOf{it.width}-bounds.minOf{it.width}<=2f)
        assertTrue(bounds.maxOf{it.height}-bounds.minOf{it.height}<=2f)
        assertEquals("",clicked)
        compose.onNodeWithText("返回游戏").performClick()
        assertEquals("game",clicked)
        compose.onNodeWithText("结束巡航").performClick()
        assertEquals("end",clicked)
        compose.onNodeWithText("调整饰品观测").performScrollTo().performClick()
        assertEquals("edit",clicked)
    }
    @Test fun dragAndFoldingOnlyRepositionAnExplicitDecision() {
        transientTestDevice()
        var action=""
        var left=false
        val run=sample()
        val items=listOf(CruiseShelf.Item("p",run),CruiseShelf.Item("s",change=CruiseTeamChangePrompt("2",false,"第二队",JSONObject())))
        compose.setContent { LimbusZhCNTheme { Surface(Modifier.fillMaxSize().testTag("window")) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth(.55f).fillMaxHeight(.4f).testTag("embedded-pane"))
                DeferredRail(items,false,false,.48f,save={l,_->left=l}) {action=it.key}
            }
        } } }
        val window=compose.onNodeWithTag("window").fetchSemanticsNode().boundsInRoot
        val rail=compose.onNodeWithTag("cruise-shelf-root").fetchSemanticsNode().boundsInRoot
        assertEquals(window,rail)
        val edge=compose.onNodeWithTag("cruise-shelf")
        edge.assertIsDisplayed()
        compose.onNodeWithContentDescription("待处理 2 项").assertIsDisplayed()
        val x=edge.fetchSemanticsNode().boundsInRoot.center.x
        edge.performTouchInput {swipe(center,Offset(center.x-x*.8f,center.y+20),420)}
        compose.waitForIdle()
        assertTrue(left)
        assertTrue(edge.fetchSemanticsNode().boundsInRoot.center.x<x/2)
        shot("folded")
        edge.performClick()
        compose.onNodeWithTag("cruise-drawer").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(550)
        shot("expanded")
        compose.onNodeWithContentDescription("收起待办").performClick()
        compose.onNodeWithTag("cruise-drawer").assertDoesNotExist()
        assertEquals("",action)
        edge.performClick()
        compose.onNodeWithText("核对编队").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("s",action)
    }
    @Test fun countIsInsideTheTicketOnEitherSideAtLargeFontScales() {
        transientTestDevice()
        var count by mutableIntStateOf(1)
        var left by mutableStateOf(false)
        var font by mutableFloatStateOf(1.55f)
        compose.setContent {
            LimbusZhCNTheme {
                val density=androidx.compose.ui.platform.LocalDensity.current
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density,font)) {
                    Surface(Modifier.fillMaxSize()){
                        val rows=List(count){CruiseShelf.Item("row-$it",change=CruiseTeamChangePrompt("$it",false,"待核对",JSONObject()))}
                        DeferredRail(rows,false,left,.34f,save={_,_->}){error("no action")}
                    }
                }
            }
        }
        val badge=compose.onNodeWithTag("shelf-count",useUnmergedTree=true)
        val number=compose.onNodeWithTag("shelf-numeral",useUnmergedTree=true)
        badge.assertDoesNotExist()
        for(side in listOf(false,true))for(n in listOf(3,10,99,121)){
            compose.runOnIdle{left=side;count=n;font=if(side)1.55f else 1.3f}
            compose.mainClock.advanceTimeBy(1350)
            compose.waitForIdle()
            val outer=compose.onNodeWithTag("shelf-ink",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
            val box=badge.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val text=number.assertIsDisplayed().assertTextEquals(n.toString()).fetchSemanticsNode().boundsInRoot
            assertTrue("$outer $box",box.left>outer.left&&box.top>outer.top&&box.right<outer.right&&box.bottom<outer.bottom)
            assertTrue("$box $text",text.left>=box.left+1&&text.right<=box.right-1 && text.top>=box.top+1 && text.bottom<=box.bottom-1)
            assertEquals(box.center.x,text.center.x,1f)
            assertEquals(box.center.y,text.center.y,1f)
            if(n==10)shot(if(side)"leftCount" else "rightCount")
        }
    }

    @Test fun realReminderCanBeDeferredAcrossPagesAndClearsOnEnd() {
        transientTestDevice()
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val store=AutomationStore(File(app.filesDir,"automation-runtime"))
        val old=store.read("cruise.json")
        val prefs=CruiseSettings(app).preferences
        val enabled=prefs.getBoolean("enabled",false)
        val saved=prefs.getString(CruiseShelf.PREF,null)
        val task=sample()
        try{
            prefs.edit().putBoolean("enabled",true).remove(CruiseShelf.PREF).commit()
            store.write("cruise.json",task)
            var page by mutableIntStateOf(0)
            compose.setContent {LimbusZhCNTheme {Box(Modifier.fillMaxSize()){
                if(page!=1)CruiseHomeReminder(task,page,null,true,true)
                if(page==1)CruiseFullScreenDialog({page=0}){Text("第二页")}
                CruiseShelfHost()
            }}}
            compose.onNodeWithText("稍后").performClick()
            fun present()=compose.onAllNodesWithTag("cruise-shelf").fetchSemanticsNodes().isNotEmpty()
            compose.waitUntil(4000){present()}
            assertEquals("paused",store.read("cruise.json")?.optString("status"))
            compose.runOnIdle{page=1}
            compose.onNodeWithText("第二页").assertExists()
            compose.waitUntil(4000){compose.onAllNodesWithTag("cruise-shelf").fetchSemanticsNodes().size==2}
            compose.runOnIdle{page=2}
            compose.onNodeWithText("稍后").assertDoesNotExist()
            compose.onNodeWithTag("cruise-shelf").performClick()
            compose.onNodeWithText("继续巡航").assertIsDisplayed()
            assertEquals("paused",store.read("cruise.json")?.optString("status"))
            store.write("cruise.json",JSONObject(task.toString()).put("status","ended"))
            compose.waitUntil(5500){CruiseShelf.read(prefs).isEmpty()&&
                compose.onAllNodesWithTag("cruise-shelf-root").fetchSemanticsNodes().isEmpty()}
            compose.onNodeWithTag("cruise-drawer").assertDoesNotExist()
            assertTrue(CruiseShelf.read(prefs).isEmpty())
        }finally{
            prefs.edit().putBoolean("enabled",enabled).putString(CruiseShelf.PREF,saved).commit()
            if(old==null)File(app.filesDir,"automation-runtime/cruise.json").delete() else store.write("cruise.json",old)
        }
    }
}
