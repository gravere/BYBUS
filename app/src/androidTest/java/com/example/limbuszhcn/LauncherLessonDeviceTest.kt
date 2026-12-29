package com.example.limbuszhcn

import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.selfupdate.AppUpdateState
import com.example.limbuszhcn.tracking.ProjectTrackingState
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Use the real launcher, browser of lessons, child sheet and dialog windows.
 * Start with a new installation. No game, service permissions or session required. */
class LauncherLessonDeviceTest {
    @get:Rule val ui=createComposeRule()

    @Test fun welcomeMovesAcrossTheActualTicketAndControls()=checkGroup("welcome")
    @Test fun gameAndLaunchPages()=checkGroup("首页与游戏")
    @Test fun translationAndExtensions()=checkGroup("汉化与扩展")
    @Test fun accountsAndMaintenance()=checkGroup("账号与维护")

    private fun checkGroup(group:String) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val memory=context.getSharedPreferences("home_experience",0)
        val first=memory.getBoolean("welcome",true)
        memory.edit().putBoolean("welcome",group=="welcome").commit()
        val missing=mutableListOf<String>()
        val prerequisites=mutableListOf<String>()
        try {
            ui.setContent { LimbusZhCNTheme {
                LauncherScreen(LauncherUiState(),ProjectTrackingState(),AppUpdateState(108),visible=true,
                    onCheckAppUpdate={},onDownloadAppUpdate={},onInstallAppUpdate={},onCancelAppUpdate={},onOpenAppRelease={},
                    onLaunch={error("A lesson cannot launch a game")},onRefresh={},onUpdate={},onCheckGameUpdate={},
                    onSelectGameSource={},onOpenGamePage={},onOpenInstallSource={},onImportGame={},onInstallGame={},
                    onCancelGameInstall={},onMigration={},onExport={},onSettings={},onGoogleSettings={},
                    onRefreshProject={},onSelectProjectSource={},onOpenLink={})
            }}
            ui.mainClock.advanceTimeBy(4200)
            if(group=="welcome"){
                var count=0
                ui.waitUntil(5600) { ui.onAllNodesWithText("跳过引导").fetchSemanticsNodes().isNotEmpty() }
                while(ui.onAllNodesWithText("跳过引导").fetchSemanticsNodes().isNotEmpty()){
                    ui.mainClock.advanceTimeBy(850)
                    ui.onNodeWithTag("welcome-focus").assertIsDisplayed()
                    count++
                    assertTrue(count<=20)
                    val more=ui.onAllNodesWithText("下一步").fetchSemanticsNodes().isNotEmpty()
                    ui.onNodeWithText(if(more)"下一步" else "完成").performClick()
                }
                assertTrue(count>=7)
                android.util.Log.i("BybusGuideTest","welcome count=$count")
                return
            }
            val lessons=GuideBook.search("",BuildConfig.CRUISE_AVAILABLE,BuildConfig.MODS_AVAILABLE)
                .filter {it.group==group && it.key!="home"}
            for(item in lessons) {
                val id=item.key
                val opener="manual-$id"
                ui.onNodeWithText("使用说明").performClick()
                ui.mainClock.advanceTimeBy(800)
                if(ui.onAllNodesWithTag(opener).fetchSemanticsNodes().isEmpty()){
                    ui.onNodeWithText(group).performScrollTo().performClick()
                }
                ui.onNodeWithTag(opener).performScrollTo().performClick()
                val panel=hasTestTag("tour-$id")
                ui.waitUntil(6500){ui.onAllNodes(panel).fetchSemanticsNodes().size==1}
                repeat(3){step->
                    ui.mainClock.advanceTimeBy(1150)
                    ui.waitForIdle()
                    val target=ui.onAllNodesWithTag("tour-highlight",useUnmergedTree=true)
                        .fetchSemanticsNodes().singleOrNull()
                    if(target==null || target.boundsInRoot.isEmpty)missing+="$id:$step"
                    else if(target.config.getOrElse(SemanticsProperties.StateDescription){"?"}!="当前步骤")
                        prerequisites+="$id:$step"
                    val label=if(step==2)"完成" else "下一步"
                    ui.onNode(hasText(label) and hasAnyAncestor(panel)).assertIsDisplayed().performClick()
                }
                ui.mainClock.advanceTimeBy(800)
                ui.onAllNodesWithContentDescription("关闭面板").fetchSemanticsNodes().firstOrNull()?.let {
                    ui.onAllNodesWithContentDescription("关闭面板").onFirst().performClick()
                    ui.mainClock.advanceTimeBy(900)
                }
            }
            android.util.Log.i("BybusGuideTest","$group prerequisites=$prerequisites missing=$missing")
            assertTrue("Unanchored controls: $missing. Via: $prerequisites",missing.isEmpty())
        } finally {memory.edit().putBoolean("welcome",first).commit()}
    }
}
