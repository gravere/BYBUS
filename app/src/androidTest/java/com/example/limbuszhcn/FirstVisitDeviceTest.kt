package com.example.limbuszhcn

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.mods.QuickModHeader
import com.example.limbuszhcn.selfupdate.AppUpdateState
import com.example.limbuszhcn.tracking.ProjectTrackingState
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.*
import org.junit.Assert.*

class FirstVisitDeviceTest {
    @get:Rule val ui=createComposeRule()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val visits get()=context.getSharedPreferences(FirstVisits.FILE,0)
    private val legacy get()=context.getSharedPreferences("home_experience",0)
    private val pinned get()=context.getSharedPreferences("launcher_pages",0)
    private var previous=emptyMap<String,Boolean>()
    private var welcome=true
    private var pages:String?=null

    @Before fun prepare(){
        previous=visits.all.mapValues{it.value==true}
        welcome=legacy.getBoolean("welcome",true)
        pages=pinned.getString("pinned",null)
        legacy.edit().putBoolean("welcome",false).commit()
        visits.edit().clear().commit()
        pinned.edit().putString("pinned","mods,translation,cruise").commit()
    }
    @After fun restore(){
        val editor=visits.edit().clear()
        previous.forEach{(key,v)->editor.putBoolean(key,v)}
        editor.commit()
        legacy.edit().putBoolean("welcome",welcome).commit()
        pinned.edit().putString("pinned",pages).commit()
    }
    private fun wait(tag:String){
        try {
            ui.waitUntil(9000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        } catch(e:androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("Missing $tag. Visits=${visits.all.keys}",e)
        }
        ui.onNodeWithTag(tag).assertIsDisplayed()
    }
    private fun visibleTab(label:String,top:Boolean){
        val candidates=ui.onAllNodesWithText(label)
        val list=candidates.fetchSemanticsNodes()
        val visible=list.indices.filter{candidates[it].isDisplayed()}
        assertTrue("Missing $label",visible.isNotEmpty())
        val chosen=if(top)visible.minBy{list[it].boundsInRoot.top} else visible.maxBy{list[it].boundsInRoot.top}
        candidates[chosen].performClick()
    }
    private fun dismiss(){
        ui.onNodeWithContentDescription("关闭新手教程").performClick()
        ui.mainClock.advanceTimeBy(350)
    }
    @Composable private fun Home(state:LauncherUiState=LauncherUiState(),ack:(LaunchProblem)->Unit={}) {
        LauncherScreen(state,ProjectTrackingState(),AppUpdateState(108),visible=true,
            onCheckAppUpdate={},onDownloadAppUpdate={},onInstallAppUpdate={},onCancelAppUpdate={},onOpenAppRelease={},
            onLaunch={error("Unexpected start")},onRefresh={},onUpdate={},onCheckGameUpdate={},
            onSelectGameSource={},onOpenGamePage={},onOpenInstallSource={},onImportGame={},onInstallGame={},
            onCancelGameInstall={},onMigration={},onExport={},onSettings={},onGoogleSettings={},
            onRefreshProject={},onSelectProjectSource={},onOpenLink={},onAcknowledgeProblem=ack)
    }
    @Test fun skippingOverLaunchLeavesTheWelcomeTourIntact(){
        ui.mainClock.autoAdvance=false
        ui.setContent { LimbusZhCNTheme(firstVisits=true) { Home() } }
        ui.mainClock.advanceTimeBy(180)
        val skip=ui.onNodeWithContentDescription("跳过开屏动画")
        skip.assertIsDisplayed()
        // Use real pointer events at the key under the intro, not its semantics click.
        ui.onNodeWithText("启动游戏").assertIsDisplayed().performTouchInput { click() }
        ui.mainClock.advanceTimeBy(96)
        skip.assertIsDisplayed()
        ui.mainClock.advanceTimeBy(220)
        skip.assertDoesNotExist()
        ui.onNodeWithText("跳过引导").assertDoesNotExist()
        ui.mainClock.advanceTimeBy(740)
        ui.onNodeWithText("跳过引导").assertIsDisplayed()
        ui.runOnIdle { assertTrue(visits.getBoolean("home",false)) }
    }

    @Test fun skippedReplayDoesNotTriggerSettingsOrReplayTheMarkTwice(){
        ui.mainClock.autoAdvance=false
        val drawer=com.example.limbuszhcn.automation.PendingCruise()
        ui.setContent {
            CompositionLocalProvider(com.example.limbuszhcn.automation.LocalPendingCruise provides drawer) {
                LimbusZhCNTheme { Home() }
            }
        }
        ui.mainClock.advanceTimeBy(210)
        val skip=ui.onNodeWithContentDescription("跳过开屏动画")
        val settings=ui.onNodeWithContentDescription("设置与工具")
        val mark=ui.onNodeWithContentDescription("BYBUS 标志")
        val first=legacy.getString("last_intro",null)
        skip.assertIsDisplayed()
        settings.performTouchInput { click() }
        ui.mainClock.advanceTimeBy(96)
        ui.runOnIdle { assertFalse(drawer.ticketReady) }
        skip.assertIsDisplayed()
        mark.performTouchInput { click() }
        ui.mainClock.advanceTimeBy(220)
        skip.assertDoesNotExist()
        ui.mainClock.advanceTimeBy(220)
        ui.runOnIdle { assertTrue(drawer.ticketReady) }
        assertEquals(first,legacy.getString("last_intro",null))
        mark.assertIsDisplayed().performTouchInput { click() }
        ui.mainClock.advanceTimeBy(160)
        ui.runOnIdle { assertFalse(drawer.ticketReady) }
        val next=legacy.getString("last_intro",null)
        assertNotEquals(first,next)
        skip.assertIsDisplayed()
        mark.performTouchInput { click() }
        ui.mainClock.advanceTimeBy(96)
        skip.assertIsDisplayed()
        ui.mainClock.advanceTimeBy(220)
        skip.assertDoesNotExist()
        assertEquals(next,legacy.getString("last_intro",null))
        mark.performTouchInput { click() }
        ui.mainClock.advanceTimeBy(280)
        skip.assertIsDisplayed()
        ui.mainClock.advanceTimeBy(3000)
        skip.assertDoesNotExist()
        ui.runOnIdle { assertTrue(drawer.ticketReady) }
        mark.assertIsDisplayed()
    }

    @Test fun failureWinsOverWelcomeAndOrdinaryFailuresDoNotPopUp(){
        val original=LaunchProblems.failed(44,1,java.io.IOException("https://example.invalid/secret"))!!
        var state by mutableStateOf(LauncherUiState(failed=true,launchProblem=original))
        var ack=0
        ui.setContent {LimbusZhCNTheme(firstVisits=true) {Home(state) {
            assertEquals(original,it);ack++;state=state.copy(launchProblem=null)
        }}}
        wait("launch-issue")
        ui.onNodeWithContentDescription("跳过开屏动画").assertDoesNotExist()
        ui.mainClock.advanceTimeBy(4500)
        ui.onNodeWithText("跳过引导").assertDoesNotExist()
        ui.onNodeWithText("secret",substring=true).assertDoesNotExist()
        ui.onNodeWithText("关闭").performClick()
        ui.waitUntil(6000){ui.onAllNodesWithText("跳过引导").fetchSemanticsNodes().size==1}
        ui.onNodeWithText("跳过引导").performClick()
        ui.runOnIdle { assertEquals(1,ack);assertTrue(visits.getBoolean("home",false))
            state=state.copy(message="Unrelated export failed",failed=true) }
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithTag("launch-issue").assertDoesNotExist()
    }
    @Test fun openingTheSamePageTwiceOnlyPresentsItOnceAndTheBookStillWorks(){
        var active by mutableStateOf(false)
        var topic by mutableStateOf("app-update")
        var owner by mutableIntStateOf(0)
        ui.setContent { LimbusZhCNTheme(firstVisits=true) {
            key(owner){
                CompositionLocalProvider(LocalVisitVisible provides active) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(22.dp)){
                        GuideButton(topic)
                        Text("Version",Modifier.height(55.dp).guideTarget("当前版本"))
                        Text("Form",Modifier.height(55.dp).guideTarget("昵称或邮箱"))
                    }
                }
            }
        }}
        ui.mainClock.advanceTimeBy(1000)
        ui.onNodeWithTag("tour-app-update").assertDoesNotExist()
        assertTrue(visits.all.isEmpty())
        ui.runOnIdle{active=true}
        wait("tour-app-update")
        wait("tour-highlight")
        dismiss()
        ui.runOnIdle{topic="portal"}
        wait("tour-portal");dismiss()
        ui.runOnIdle{owner++;topic="app-update"}
        ui.mainClock.advanceTimeBy(1200)
        ui.onNodeWithTag("tour-app-update").assertDoesNotExist()
        ui.onNodeWithTag("guide-app-update").performClick()
        wait("tour-app-update");dismiss()
        assertTrue(visits.getBoolean("page/portal",false))
        assertTrue(visits.getBoolean("page/app-update",false))
    }
    @Test fun closingTheTourReleasesTheHostForAnEditorAboveTheSamePage(){
        var nested by mutableStateOf(false)
        ui.setContent { LimbusZhCNTheme(firstVisits=true) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                GuideButton("app-update")
                Text("Version",Modifier.height(55.dp).guideTarget("当前版本"))
                if(nested) CompositionLocalProvider(LocalVisitScope provides "editor") {
                    GuideButton("portal")
                    Text("Form",Modifier.height(55.dp).guideTarget("昵称或邮箱"))
                }
            }
        }}
        wait("tour-app-update");dismiss()
        ui.runOnIdle{nested=true}
        wait("tour-portal");dismiss()
        ui.onNodeWithTag("tour-app-update").assertDoesNotExist()
        assertTrue(visits.getBoolean("editor/portal",false))
    }
    @Test fun adjacentModPanelDoesNotSpendItsGuideOrStartServices(){
        visits.edit().putBoolean("home",true).commit()
        ui.setContent { LimbusZhCNTheme(firstVisits=true){ Home() } }
        // Depending on the intro and renderer the navigation rail can already
        // have folded. Traverse the same visible control as a returning user.
        val mod=ui.onNodeWithTag("rail-mods")
        val expand=ui.onNodeWithContentDescription("展开快速页面")
        ui.waitUntil(12000) { mod.isDisplayed() || expand.isDisplayed() }
        if(expand.isDisplayed())expand.performTouchInput { click() }
        ui.waitUntil(9000) { mod.isDisplayed() && !ui.onNodeWithContentDescription("跳过开屏动画").isDisplayed() }
        assertFalse(visits.getBoolean("quick/mods",false))
        ui.onNodeWithTag("tour-mods").assertDoesNotExist()
        mod.assertIsDisplayed().performClick()
        wait("tour-mods");wait("tour-highlight");dismiss()
        ui.onNodeWithTag("quick-mod-title").assertIsDisplayed()
        visibleTab("背景音乐",false)
        wait("tour-music");dismiss()
        visibleTab("Mod",false)
        ui.mainClock.advanceTimeBy(800)
        ui.onNodeWithTag("tour-mods").assertDoesNotExist()
        assertTrue(visits.getBoolean("quick/mods",false))
        assertTrue(visits.getBoolean("quick/music",false))
    }
    @Test fun compactImportAndSwitchNeverDisplaceTheModHeading(){
        var width by mutableIntStateOf(320)
        var scale by mutableFloatStateOf(1f)
        var music by mutableStateOf(false)
        ui.setContent { LimbusZhCNTheme {
            val local=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(local.density,scale)){
                Column(Modifier.widthIn(max=width.dp).fillMaxWidth().verticalScroll(rememberScrollState())){
                    QuickModHeader(music,!music,false,true,{error("No import")}){Switch(true,{})}
                }
            }
        }}
        for(w in listOf(264,296,332,360,420))for(font in listOf(1f,1.45f,1.85f))for(song in listOf(false,true)){
            ui.runOnIdle {width=w;scale=font;music=song}
            val results=mutableListOf<TextLayoutResult>()
            val title=ui.onNodeWithTag("quick-mod-title",useUnmergedTree=true)
            title.assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(results)}
            assertTrue("No label at $w / $font",results.size==1)
            assertFalse("Overflow at $w / $font / $song",results.single().hasVisualOverflow)
            ui.onNodeWithTag(if(song)"guide-music" else "guide-mods").assertIsDisplayed()
            if(!song)ui.onNode(hasContentDescription("导入 Mod") or hasText("导入")).assertIsDisplayed()
        }
    }
    @Test fun recoveryButtonsDispatchOnlyOneRequestedAction(){
        var ticket by mutableIntStateOf(0)
        var action=""
        var dismissed=0
        ui.setContent {LimbusZhCNTheme {
            if(ticket>0)LaunchProblemDialog(LaunchProblems.failed(ticket.toLong(),2,Exception())!!,
                close={dismissed++;ticket=0},retry={action="重试启动"},repair={action="修复"},feedback={action="反馈"})
        }}
        for((i,label) in listOf("重试启动","修复","反馈","关闭").withIndex()){
            ui.runOnIdle{ticket=i+1;action=""}
            wait("launch-issue")
            ui.onNodeWithText(label).performClick()
            ui.runOnIdle{assertEquals(if(label=="关闭")"" else label,action);assertEquals(i+1,dismissed)}
        }
    }
}
