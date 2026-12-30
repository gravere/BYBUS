package com.example.limbuszhcn

import android.content.Context
import android.os.Bundle
import android.os.ResultReceiver
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.limbuszhcn.ui.theme.LimbusZhCNTheme
import com.lody.virtual.client.automation.LimbusEmbedded as Link
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LauncherRailDeviceTest {
    @get:Rule val ui=createComposeRule()
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs=context.getSharedPreferences("launcher_pages",Context.MODE_PRIVATE)
    private val previous=prefs.getString("pinned",null)
    private val memory=context.getSharedPreferences("test_ink",Context.MODE_PRIVATE)
    private lateinit var fx:HomeFx
    private fun tick(ms:Long) { ui.mainClock.advanceTimeBy(ms);ui.waitForIdle() }
    private fun rest()=ui.onNodeWithContentDescription("展开快速页面")
    // Real layout and WindowInfo focus are posted by the Android frame clock.
    // A virtual advance alone can finish before either first layout or tab snapping.
    private fun awaitRest() {
        // Large timer jumps may be processed before WindowInfo focus changes, or
        // before a tab-scroll's final placement. Give posted layouts a frame between ticks.
        val until=android.os.SystemClock.uptimeMillis()+9000
        while(android.os.SystemClock.uptimeMillis()<until) {
            tick(320)
            if(ui.onAllNodesWithContentDescription("展开快速页面").fetchSemanticsNodes().size==1) {
                tick(640)
                rest().assertIsDisplayed()
                return
            }
        }
        val manager=context.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        error("Navigation did not enter idle. intro=${fx.progress()} tour=${fx.tour} reader=${manager.isTouchExplorationEnabled}")
    }
    private fun start() {
        prefs.edit().putString("pinned","translation,coverage").commit()
        memory.edit().putBoolean("welcome",false).commit()
        fx=HomeFx(memory,{})
        ui.mainClock.autoAdvance=false
        lateinit var host:android.view.View
        ui.setContent {
            host=androidx.compose.ui.platform.LocalView.current
            LimbusZhCNTheme {
                CompositionLocalProvider(LocalHomeFx provides fx) {
                    HomeAnimations(fx,true,true)
                    Column(Modifier.fillMaxSize()) {
                        LauncherPager(rememberScrollState(),false,{},{},
                            { Box(Modifier.size(36.dp).testTag("fixed-right")) },
                            home={Box(Modifier.fillMaxSize().testTag("ticket"))},
                            pageBody={Text("page-$it")},footer={})
                    }
                }
            }
        }
        ui.waitUntil(8000) { host.hasWindowFocus() }
        tick(3200)
        ui.onNodeWithText("启动").assertIsSelected()
    }
    @After fun restore() {
        prefs.edit().putString("pinned",previous).commit()
        memory.edit().clear().commit()
    }
    @Test fun skipCompletesEachTicketClockAndNeverPersistsToANewIntro() {
        ui.mainClock.autoAdvance=false
        var style by mutableStateOf(BrandStyle.Dots)
        ui.setContent {
            key(style) {
                val current=remember{HomeFx(memory,{},restoredStyle=style).apply { first=false }}
                SideEffect { fx=current }
                HomeAnimations(current,true,true)
                Box(Modifier.fillMaxSize()) { IntroSkipTarget(current) }
            }
        }
        val target=ui.onNodeWithContentDescription("跳过开屏动画")
        for(choice in BrandStyle.entries) {
            ui.runOnIdle { style=choice }
            tick(210)
            if(choice!=BrandStyle.Still) {
                assertFalse(fx.paperAtRest)
                val initial=fx.progress()
                target.assertIsDisplayed().performTouchInput { click() }
                tick(96)
                val ending=requireNotNull(fx.landing)
                assertTrue(fx.progress()>initial && fx.progress()<1f)
                target.assertIsDisplayed().performTouchInput { click() }
                tick(64)
                assertSame(ending,fx.landing)
                tick(155)
            }
            target.assertDoesNotExist()
            ui.runOnIdle {
                assertEquals(choice,fx.style)
                assertEquals(1f,fx.progress(),0f)
                assertEquals(1f,fx.revealRail(),0f)
                assertTrue(fx.paperAtRest)
            }
            if(choice!=BrandStyle.Still) {
                ui.runOnIdle { val old=fx.replay;fx.preview();fx.skipIntro(old) }
                tick(210)
                assertFalse(fx.paperAtRest)
                target.assertIsDisplayed()
                tick(3000)
                target.assertDoesNotExist()
            }
        }
    }

    @Test fun idleReusesTheCurrentIntroAndNeverTapsThrough() {
        start()
        val first=fx.style
        val fixed=ui.onNodeWithTag("fixed-right").fetchSemanticsNode().boundsInRoot
        val ticket=ui.onNodeWithTag("ticket").fetchSemanticsNode().boundsInRoot
        awaitRest()
        ui.onNodeWithText("启动").assertDoesNotExist()
        ui.onNodeWithContentDescription("自选快速页面").assertDoesNotExist()
        assertEquals(first,fx.style)
        assertEquals(fixed,ui.onNodeWithTag("fixed-right").fetchSemanticsNode().boundsInRoot)
        assertEquals(ticket,ui.onNodeWithTag("ticket").fetchSemanticsNode().boundsInRoot)
        rest().performTouchInput {click(centerRight-androidx.compose.ui.geometry.Offset(6f,0f))}
        tick(600)
        ui.onNodeWithText("启动").assertIsSelected()
        ui.onNodeWithContentDescription("BYBUS 标志").performClick()
        tick(3200)
        val replayed=fx.style
        assertNotEquals(first,replayed)
        awaitRest()
        assertEquals(replayed,fx.style)
        assertEquals(replayed.name,memory.getString("last_intro",null))
    }
    @Test fun wakeWithBodyOrHeaderSwipeAndKeepTheGuidePinned() {
        start()
        awaitRest()
        ui.onNodeWithTag("ticket").performTouchInput {swipeLeft()}
        tick(940)
        ui.onNode(hasText("汉化源") and isSelected()).assertIsDisplayed()
        awaitRest()
        rest().performTouchInput {swipeRight()}
        tick(830)
        ui.onNodeWithText("启动").assertIsSelected()
        ui.runOnIdle { fx.tour=0 }
        tick(RailMotion.IDLE_MILLIS+1150)
        rest().assertDoesNotExist()
        ui.onNodeWithContentDescription("自选快速页面").assertIsDisplayed()
        ui.runOnIdle { fx.tour=-1 }
        awaitRest()
        rest().performClick()
        tick(610)
        ui.onNodeWithText("启动").assertIsSelected()
    }
    @Suppress("DEPRECATION")
    @Test fun returnOnlyWithALivePeerAndAnExactTicket()=runBlocking {
        var checked=0
        var finished=0L
        val receiver=object:ResultReceiver(null){
            override fun onReceiveResult(code:Int,bundle:Bundle?) {
                val id=requireNotNull(bundle).getLong(Link.TICKET)
                if(code==Link.FINISH)finished=id
                if(code==Link.CHECK) {
                    checked++
                    val parcel=android.os.Parcel.obtain()
                    val callback=try {
                        parcel.writeBundle(bundle)
                        parcel.setDataPosition(0)
                        parcel.readBundle(ResultReceiver::class.java.classLoader)!!
                            .getParcelable<ResultReceiver>(Link.REPLY)!!
                    } finally { parcel.recycle() }
                    assertEquals(ResultReceiver::class.java,callback.javaClass)
                    callback.send(if(id==77L)Link.CHECK else 0,null)
                }
            }
        }
        val data=Bundle().apply { putParcelable(Link.EXTRA,receiver) }
        assertFalse(HomeDisplay.canReopen(data))
        assertEquals(0,checked)
        data.putLong(Link.TICKET,75L)
        assertFalse(HomeDisplay.canReopen(data))
        data.putLong(Link.TICKET,77L)
        assertTrue(HomeDisplay.canReopen(data))
        HomeDisplay.release(data)
        assertEquals(77L,finished)
        assertFalse(HomeDisplay.canReopen(Bundle().apply {
            putParcelable(Link.EXTRA,object:ResultReceiver(null){})
            putLong(Link.TICKET,77L)
        }))
    }
}
