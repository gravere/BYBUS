package com.example.limbuszhcn

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.automation.*
import com.example.limbuszhcn.selfupdate.AppUpdateState
import com.example.limbuszhcn.tracking.ProjectTrackingState
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Isolated paper -> review -> cancel. Never use a user's profile or start a service. */
class TicketReviewDeviceTest {
    @get:Rule val ui=createComposeRule()
    private lateinit var root:View
    private fun lit(v:View):Boolean {
        if(v is SurfaceView && v.isShown && v.holder.surface.isValid)return true
        if(v is ViewGroup)for(i in 0 until v.childCount)if(lit(v.getChildAt(i)))return true
        return false
    }

    @Test fun reviewNeverKeepsASeparatePaperSurfaceAndCancelNeverStartsTheGame(){
        assumeTrue(Build.HARDWARE in setOf("ranchu","goldfish"))
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=Files.createTempDirectory(app.cacheDir.toPath(),"paper-review-").toFile()
        val prefs=ConcurrentHashMap.newKeySet<String>()
        val starts=AtomicInteger()
        val config=CruisePlanSettings(mirror=true,battle=false,saveRewards=true)
        val roster=FormationCode.write(Formation("bitset-553",(1..12).map {
            FormationMember(it,10001+100*it,if(it<=6)it else 0,listOf(20001+it*100,0,0,0,0))
        }))
        val store=AutomationStore(File(dir,"automation"))
        val team=store.createTeam(JSONObject().put("team_code",roster).put("use_team_code",true)
            .put(CruiseTeamLabels.KEY,"纸条验收队"),config)
        var mount by mutableStateOf(true)
        fun wrapped(base:Context)=object:ContextWrapper(base) {
            override fun getApplicationContext():Context=this
            override fun getFilesDir():File=dir
            override fun getSharedPreferences(name:String,mode:Int)=app.getSharedPreferences(
                (dir.name+"-"+name).also{prefs.add(it)},mode)
            override fun startForegroundService(service:android.content.Intent):android.content.ComponentName? {
                starts.incrementAndGet()
                error("Unexpected start")
            }
        }
        val host=wrapped(app)
        try {
            host.getSharedPreferences("cruise",0).edit().putBoolean("enabled",true)
                .putBoolean("risk_acknowledged",true).commit()
            host.getSharedPreferences("home_experience",0).edit().putBoolean("welcome",false).commit()
            host.getSharedPreferences("launcher_pages",0).edit().putString("pinned","translation").commit()
            FirstVisits(host).mark(FirstVisits.HOME)
            FirstVisits(host).mark("page/dialog/start")
            CruisePresetSelection.saveDraft(host,CruisePresetSelection.Draft(team.id,"damage",config))
            val original=CruisePresetSelection.load(host)
            ui.setContent {
                if(mount) {
                    val ctx=LocalContext.current
                    root=LocalView.current.rootView
                    CompositionLocalProvider(LocalContext provides remember(ctx){wrapped(ctx)}) {
                        LimbusZhCNTheme(firstVisits=true) {
                            LauncherScreen(LauncherUiState(),ProjectTrackingState(),AppUpdateState(108),visible=true,
                                onCheckAppUpdate={},onDownloadAppUpdate={},onInstallAppUpdate={},onCancelAppUpdate={},onOpenAppRelease={},
                                onLaunch={starts.incrementAndGet()},onRefresh={},onUpdate={},onCheckGameUpdate={},
                                onSelectGameSource={},onOpenGamePage={},onInstallGame={},onImportGame={},onOpenInstallSource={},
                                onCancelGameInstall={},onMigration={},onExport={},onSettings={},onGoogleSettings={},
                                onRefreshProject={},onSelectProjectSource={},onOpenLink={})
                        }
                    }
                }
            }
            ui.mainClock.advanceTimeBy(6100)
            ui.onNodeWithContentDescription("巡航启动").performScrollTo().performClick()
            ui.onNodeWithContentDescription("巡航启动").assertIsOn()
            repeat(2){pass->
                ui.onNodeWithText("启动游戏").performScrollTo()
                ui.mainClock.advanceTimeBy(1700)
                ui.onNodeWithText("启动游戏").performTouchInput{ click() }
                ui.waitUntil(10_000){ui.onAllNodesWithText("确认开始").fetchSemanticsNodes().size==1}
                ui.mainClock.advanceTimeBy(2600)
                ui.onNodeWithText("取消").assertIsDisplayed()
                val blocked=ui.runOnUiThread{lit(root)}
                android.util.Log.i("BybusGuideTest","paper pass=$pass holdsSurface=$blocked")
                assertFalse("Ticket under review acquired a surface without focus",blocked)
                ui.onNodeWithText("取消").performClick()
                ui.mainClock.advanceTimeBy(900)
                ui.onNodeWithText("启动游戏").assertIsEnabled()
                ui.onNodeWithContentDescription("巡航启动").assertIsOn()
                assertEquals(0,starts.get())
                assertEquals(original,CruisePresetSelection.load(host))
                assertNull(AutomationStore(File(dir,"automation-runtime")).read("cruise.json"))
            }
        } finally {
            ui.runOnIdle{mount=false}
            ui.waitForIdle()
            prefs.forEach{app.deleteSharedPreferences(it)}
            dir.deleteRecursively()
        }
    }
}
