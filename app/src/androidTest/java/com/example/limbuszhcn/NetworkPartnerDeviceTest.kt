package com.example.limbuszhcn

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.selfupdate.AppUpdateState
import com.example.limbuszhcn.tracking.*
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.net.UnknownHostException

/** In-memory state and link recorder. There is no browser launch, game, update,
 * account write or provider request during these tests. */
class NetworkPartnerDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val prefs get()=instrumentation.targetContext.getSharedPreferences("home_experience",0)
    private var previous:Boolean? = null
    private val clicks=mutableListOf<String>()
    private var resets=0
    private var games=0

    @Before fun noAutoTour() {
        previous = if (prefs.contains("welcome")) prefs.getBoolean("welcome",true) else null
        prefs.edit().putBoolean("welcome",false).commit()
    }
    @After fun restore() {
        val edit=prefs.edit()
        previous?.let {edit.putBoolean("welcome",it)} ?: edit.remove("welcome")
        edit.commit()
    }

    private fun launch(state:LauncherUiState = LauncherUiState(),night:Boolean=false,scale:Float=1f){
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)){
                LimbusZhCNTheme(darkTheme=night) {
                    LauncherScreen(state,ProjectTrackingState(),AppUpdateState(453),visible=true,
                        onCheckAppUpdate={},onDownloadAppUpdate={},onInstallAppUpdate={},onCancelAppUpdate={},onOpenAppRelease={},
                        onLaunch={games++},onRefresh={},onUpdate={},onCheckGameUpdate={},
                        onSelectGameSource={},onOpenGamePage={},onOpenInstallSource={},onImportGame={},onInstallGame={},
                        onCancelGameInstall={},onMigration={},onExport={},onSettings={},onGoogleSettings={},
                        onRefreshProject={},onSelectProjectSource={},onOpenLink={clicks.add(it)},onAcknowledgeProblem={resets++})
                }
            }
        }
        settle(4600)
    }
    private fun settle(ms:Long=1160L) {ui.mainClock.advanceTimeBy(ms);ui.waitForIdle()}
    private fun badge()=ui.onNodeWithTag("partner-badge")
    private fun capture(name:String) {
        settle(1600)
        val image=ui.onRoot().captureToImage().asAndroidBitmap()
        val screen=InstrumentationRegistry.getArguments().getString("screen","phone")
        val dir=File(instrumentation.targetContext.getExternalFilesDir(null),"partner-review").apply{mkdirs()}
        File(dir,"$screen-$name.png").outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    private fun openDetails(child:Boolean=false) {
        badge().performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp).performTouchInput {click()}
        settle()
        ui.onNodeWithTag("partner-page").assertIsDisplayed()
        if(child)ui.onNodeWithContentDescription("返回上一页").assertIsDisplayed()
    }

    private fun checkLockup(horizontal:Boolean) {
        val axis=if(horizontal)"partner-horizontal" else "partner-vertical"
        ui.onNodeWithTag(axis,true).assertIsDisplayed()
        val word=ui.onNodeWithTag("partner-word",true).fetchSemanticsNode().boundsInRoot
        val emblem=ui.onNodeWithTag("partner-logo",true).fetchSemanticsNode().boundsInRoot
        val caption=ui.onNodeWithTag("partner-caption",true).fetchSemanticsNode().boundsInRoot
        assertTrue(caption.height>0 && emblem.height>0)
        if(horizontal){
            assertTrue("tablet caption is centered below its icon", kotlin.math.abs(emblem.center.x-caption.center.x)<2f)
            assertTrue(caption.top>=emblem.bottom-1)
            assertTrue(word.right<minOf(emblem.left,caption.left))
            assertTrue(word.center.y in emblem.top..caption.bottom)
        } else {
            assertTrue(word.bottom<minOf(emblem.top,caption.top))
            assertTrue("phone caption sits to the right",emblem.right<caption.left)
            assertTrue(kotlin.math.abs(emblem.center.y-caption.center.y)<2f)
            assertTrue(kotlin.math.abs(word.center.x-(emblem.left+caption.right)/2)<2f)
            val rail=ui.onNodeWithTag(axis,true).fetchSemanticsNode().boundsInRoot
            assertTrue("phone layout saves a full text row",rail.height<=emblem.height*2.85f)
        }
    }

    @Test fun partnerLayoutTracksTheWindowAndKeepsCaptionAttached() {
        var tablet by mutableStateOf(false)
        ui.setContent {
            val conf=androidx.compose.ui.platform.LocalConfiguration.current
            val simulated=android.content.res.Configuration(conf).apply {smallestScreenWidthDp=if(tablet)826 else 390}
            val density=LocalDensity.current
            CompositionLocalProvider(
                androidx.compose.ui.platform.LocalConfiguration provides simulated,
                LocalDensity provides Density(if(tablet)density.density*.62f else density.density,1f)
            ) {
                LimbusZhCNTheme(false) {
                    Box(Modifier.width(if(tablet)512.dp else 288.dp)){PartnerPage{}}
                }
            }
        }
        settle(2200)
        checkLockup(false)
        ui.onNodeWithText("合作推广").assertDoesNotExist()
        ui.onNodeWithText("外星仔是一款免费",substring=true).assertIsDisplayed()
        ui.runOnIdle {tablet=true}
        settle(1600)
        checkLockup(true)
        ui.runOnIdle {tablet=false}
        settle(1600)
        checkLockup(false)
    }

    @Test fun ticketTitleAndPartnerAreSeparate() {
        launch()
        capture("ticket")
        assertTrue(clicks.isEmpty())
        val word=ui.onNodeWithContentDescription("BYBUS")
        val a=word.fetchSemanticsNode().boundsInRoot
        val b=badge().fetchSemanticsNode().boundsInRoot
        assertTrue(a.right<=b.left+1f)
        word.performTouchInput {click()}
        settle()
        ui.onNodeWithTag("partner-page").assertDoesNotExist()
        openDetails()
        capture("detail")
        assertTrue(clicks.isEmpty())
        ui.onNodeWithTag("partner-site").performScrollTo().performClick()
        ui.runOnIdle {assertEquals(listOf("https://www.et001.com/"),clicks)}
        ui.onNodeWithContentDescription("关闭面板").performClick()
        settle()
        badge().assertIsDisplayed()
        assertEquals(0,games)
    }

    @Test fun manualAndUpdateReturnToTheSamePlace() {
        launch()
        ui.onNodeWithText("使用说明").performClick()
        settle()
        ui.onNodeWithTag("partner-tip-Manual").assertExists()
        capture("manual")
        openDetails(true)
        ui.onNodeWithContentDescription("返回上一页").performClick()
        settle()
        ui.onNodeWithTag("partner-tip-Manual").assertExists()
        ui.onNodeWithContentDescription("关闭面板").performClick()
        settle()
        ui.onNodeWithContentDescription("设置与工具").performClick()
        settle()
        ui.onNodeWithText("维护与关于").performScrollTo().performClick()
        settle()
        ui.onNodeWithText("应用更新").performScrollTo().performClick()
        settle()
        capture("app-update")
        ui.onNodeWithTag("partner-tip-Download").assertExists()
        openDetails(true)
        ui.onNodeWithContentDescription("返回上一页").performClick()
        settle()
        ui.onNodeWithContentDescription("检查应用更新").assertIsDisplayed()
        assertTrue(clicks.isEmpty())
    }

    @Test fun networkHelpNeverDismissesTheFailureOrRetries() {
        launch(LauncherUiState(launchProblem=LaunchProblems.failed(457,2,UnknownHostException("private"))))
        ui.onNodeWithTag("launch-issue").assertIsDisplayed()
        ui.onNodeWithTag("partner-tip-Connection").performScrollTo().performClick()
        settle()
        ui.onNodeWithTag("partner-page").assertIsDisplayed()
        ui.onNodeWithContentDescription("关闭面板").performClick()
        settle()
        ui.onNodeWithTag("launch-issue").assertIsDisplayed()
        assertEquals(0,resets);assertEquals(0,games);assertTrue(clicks.isEmpty())
    }

    @Test fun titleInDarkAndLargerText() {
        launch(night=true,scale=1.35f)
        capture("night")
        openDetails()
        capture("night-detail")
        ui.onNodeWithTag("partner-site").performScrollTo().assertIsDisplayed()
        assertTrue(clicks.isEmpty())
    }

    @Test fun gameAndProjectUseOnlyApplicableHints() {
        var mode by mutableIntStateOf(0)
        var opened=0
        ui.setContent {
            LimbusZhCNTheme(false) {Surface(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalPartnerPage provides {opened++}) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val layout=LauncherLayout.calculate(maxWidth.value,maxHeight.value,LocalDensity.current.fontScale)
                        val page=when(mode){0->"updates";1,2->"project";else->"app-update"}
                        LauncherDetailSurface(layout,page,{}) { showing ->
                            when(showing) {
                                "updates" -> GameUpdatesPane(LauncherUiState(),{},{},{},{},{},{},{})
                                "project" -> ProjectDetails(ProjectTrackingState(github=GitHubTrackerState(
                                    issue=if(mode==1)ProjectIssue.Network else ProjectIssue.RateLimited)),{},{},{})
                                else -> AppUpdatesPane(AppUpdateState(453,networkFailed=true,
                                    connectionIssue=mode==3,error="本次检查未完成"),{},{})
                            }
                        }
                    }
                }
            }}
        }
        settle()
        ui.onNodeWithTag("partner-tip-Download").performScrollTo().performClick()
        capture("game-update")
        ui.runOnIdle{mode=1}
        settle()
        ui.onNodeWithTag("partner-tip-Connection").performScrollTo().performClick()
        ui.runOnIdle{mode=2}
        settle()
        ui.onNodeWithTag("partner-tip-Connection").assertDoesNotExist()
        ui.runOnIdle{mode=3}
        settle()
        ui.onNodeWithTag("partner-tip-Connection").performScrollTo().performClick()
        ui.runOnIdle{mode=4}
        settle()
        ui.onNodeWithTag("partner-tip-Connection").assertDoesNotExist()
        ui.onNodeWithTag("partner-tip-Download").assertDoesNotExist()
        assertEquals(3,opened)
    }
}
