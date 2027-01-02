package com.example.limbuszhcn

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class HomePassTest {
    @Test fun interruptedTicketKeepsItsEdgeAndVelocityAndNeverReopensFragments(){
        for(style in listOf(BrandStyle.Dots,BrandStyle.Slash,BrandStyle.Bounce)) {
            val end=style.duration.toFloat()
            for(ratio in listOf(0f,.08f,.18f,.37f,.57f,.64f,.78f,.89f,.901f,.94f)) {
                val start=end*ratio
                val closing=requireNotNull(IntroLanding.at(style,start))
                val first=PassModel.paperFeed(start/end)
                assertEquals(start,closing.artTime(start),0f)
                assertEquals(PassModel.railReveal(start,style),closing.rail(start),.00001f)
                val dt=(end-start)/closing.duration
                assertEquals(1f/end,closing.progress(start+dt)-closing.progress(start),.00002f)
                for(body in listOf(.76f,.91f,1f)){
                    var edge=closing.edge(start,body)
                    assertEquals(first*body,edge,.00001f)
                    var ink=1f
                    var rail=closing.rail(start)
                    for(frame in 1..closing.duration){
                        val clock=start+frame*dt
                        val next=closing.edge(clock,body)
                        assertTrue(next+.00001f>=edge && next<=1f)
                        assertTrue(closing.ink(clock)<=ink+.00001f)
                        assertTrue(closing.rail(clock)+.00001f>=rail)
                        if(closing.artTime(clock)<style.dissolve+IntroLanding.WORD_WIPE_MS)
                            assertEquals(0f,closing.ink(clock)*closing.labels(clock),0f)
                        edge=next;ink=closing.ink(clock);rail=closing.rail(clock)
                    }
                    assertEquals(1f,edge,.00001f)
                    assertEquals(0f,ink,.00001f)
                    assertEquals(1f,rail,.00001f)
                    assertEquals(1f,closing.mark(end),.00001f)
                    assertEquals(1f,closing.labels(end),.00001f)
                }
            }
        }
    }

    @Test fun skipDoesNotDelayNearCompleteOrDisabledMotion(){
        assertNull(IntroLanding.at(BrandStyle.Still,0f))
        for(style in BrandStyle.entries.filterNot { it==BrandStyle.Still }){
            val end=style.duration.toFloat()
            assertEquals(240,IntroLanding.at(style,100f)?.duration)
            assertEquals(200,IntroLanding.at(style,1300f)?.duration)
            assertEquals(143,IntroLanding.at(style,end-143)?.duration)
            assertNull(IntroLanding.at(style,end-120))
            assertNull(IntroLanding.at(style,end))
        }
    }

    @Test fun splitNeedsNewBuffersEvenIfTimeAlreadyElapsed() {
        assertFalse(PassModel.splitFramesReady(1,600L))
        assertFalse(PassModel.splitFramesReady(2,120L))
        assertFalse(PassModel.splitFramesReady(15,119L))
        assertTrue(PassModel.splitFramesReady(3,120L))
        assertTrue(PassModel.splitFramesReady(8,166L))
    }

    @Test fun pendingDoesNotCutAcrossAnyIntroOrTheFirstTour() {
        for(style in BrandStyle.entries) {
            for(elapsed in 0 until style.duration)
                assertFalse(PassModel.canPresentPending(elapsed>=style.duration,false,false,false))
            assertTrue(PassModel.canPresentPending(true,false,false,false))
            assertFalse(PassModel.canPresentPending(true,true,false,false))
            assertFalse(PassModel.canPresentPending(true,false,true,false))
            assertFalse(PassModel.canPresentPending(true,false,false,true))
        }
    }

    @Test fun launchTracksRealStageAndWaitsForFrameWithoutRewindingOnSubtasks() {
        var at=0f
        for((stage,fraction) in listOf(0 to null,0 to .75f,0 to null,1 to 0f,1 to .4f,1 to .05f,2 to null)){
            val next=PassModel.progress(at,stage,fraction,false)
            assertTrue(next>=at);at=next
        }
        assertEquals(2f/3,at,.0001f)
        assertEquals(1f,PassModel.progress(at,2,null,true),0f)
        assertEquals(0f,PassModel.progress(0f,0,null,false),0f)
        assertEquals(.25f,PassModel.progress(1f,-1,.25f,false),0f)
    }

    @Test fun randomIntroAvoidsAdjacentDuplicatesAndNeverDisablesAnimation() {
        val chosen=mutableSetOf<BrandStyle>()
        val random=kotlin.random.Random(133)
        var previous:BrandStyle?=null
        repeat(120){
            val current=PassModel.nextStyle(previous,random)
            assertNotEquals(previous,current)
            chosen.add(current)
            previous=current
        }
        assertEquals(setOf(BrandStyle.Dots,BrandStyle.Slash,BrandStyle.Bounce),chosen)
    }
    @Test fun phoneAndTabletDepartOnDifferentAxes() {
        assertFalse(PassModel.tablet(599))
        assertTrue(PassModel.tablet(600))
        assertEquals(0f to 123f,PassModel.travel(false,123f))
        assertEquals(123f to 0f,PassModel.travel(true,123f))
    }
    @Test fun onlyAutomaticProbeIsSilent() {
        val probe=LauncherUiState(busy=true,taskPage="auto-check",launchStep=0)
        assertTrue(probe.busy)
        assertFalse(probe.ticketPresentation().busy)
        assertEquals(-1,probe.ticketPresentation().launchStep)
        assertTrue(probe.copy(taskPage="status").ticketPresentation().busy)
        assertTrue(probe.copy(taskPage="migration").ticketPresentation().busy)
    }

    @Test fun transitionHandsTheStageToTheGameBeforeTheControls() {
        var old=1f
        var screen=0f
        var controls=0f
        for(frame in 0..120) {
            val t=frame/120f
            val a=PassModel.paperOpacity(t)
            val b=PassModel.screenOpacity(t)
            val c=PassModel.controlOpacity(t)
            assertTrue(a<=old && b>=screen && c>=controls)
            assertTrue(a+b>.60f && b>=c)
            if(PassModel.seamProgress(t)>=.30f) {
                assertTrue("Blank transition at $t",b>.90f && c>.55f)
            }
            assertTrue(a+c>=.94f)
            old=a;screen=b;controls=c
        }
        assertEquals(0f,old,0f)
        assertEquals(1f,screen,0f)
        assertEquals(1f,controls,0f)
    }

    @Test fun capsuleOnlyFadesInAfterTheWordHasCleared() {
        for(style in BrandStyle.entries) {
            if(style==BrandStyle.Still) {
                assertEquals(1f,PassModel.railReveal(0f,style),0f)
            } else {
                assertEquals(0f,PassModel.railReveal(style.dissolve+440f,style),0f)
                assertEquals(0f,PassModel.railReveal(style.dissolve+530f,style),0f)
                assertTrue(PassModel.railReveal(style.dissolve+700f,style) in .85f..1f)
                assertEquals(1f,PassModel.railReveal(style.duration.toFloat(),style),0f)
            }
        }
    }

    @Test fun ticketSwitchRequiresAnIntentionalDownwardRelease() {
        for(density in listOf(1f,2.75f,4f)) {
            val at=PassModel.pullThreshold*density
            assertFalse(PassModel.pullReady(0f,at-.5f,at))
            assertFalse(PassModel.pullReady(0f,-2*at,at))
            assertFalse(PassModel.pullReady(-2*at,at,at))
            assertFalse(PassModel.pullReady(at,at,at))
            assertTrue(PassModel.pullReady(-at/3,at,at))
        }
    }

    @Test fun waterCrestDoesNotFlashAtTheLoopSeam() {
        for((rise,power) in listOf(.18f to 1.8f,.08f to 1.85f)) {
            assertEquals(0f,PassModel.ripple(0f,rise,power),0f)
            assertTrue(PassModel.ripple(rise,rise,power)>.6f)
            assertTrue(PassModel.ripple(.8f,rise,power)<.1f)
            assertEquals(0f,PassModel.ripple(1f,rise,power),0f)
        }
    }

    @Test fun ticketFeedsFromTheTopAndAlwaysRevealsTheControls() {
        val samples=(-1..101).map { PassModel.paperFeed(it/100f) }
        assertEquals(.04f,samples.first(),.001f)
        assertEquals(.72f,PassModel.paperFeed(.64f),.001f)
        assertTrue(samples.zipWithNext().all { (a,b)->b>=a })
        assertEquals(1f,samples.last(),.001f)
    }

    @Test fun sameDisplayedDayDoesNotMaskRevision() {
        assertEquals("12.25",PassModel.date("2026122502"))
        assertEquals(PassModel.date("2026122501"),PassModel.date("2026122502"))
        assertEquals("可更新",PassModel.sync("2026122501","2026122502",true,false,false))
        assertEquals("已同步",PassModel.sync("2026122502","2026122502",true,false,false))
        assertEquals("本地较新",PassModel.sync("2026122503","2026122502",true,false,false))
    }
    @Test fun missingSourceOrOfflineCannotClaimSync() {
        assertEquals("未启用",PassModel.sync("7","7",false,false,false))
        assertEquals("上次记录",PassModel.sync("7","7",true,false,true))
        assertEquals("校验中",PassModel.sync("7","7",true,true,false))
        assertEquals("待准备",PassModel.sync(null,"7",true,false,false))
        assertEquals("待检查",PassModel.sync("7",null,true,false,false))
        assertEquals("版本不同",PassModel.sync("custom","7",true,false,false))
        assertEquals("—",PassModel.date(""))
        assertEquals("2026023101",PassModel.date("2026023101"))
    }
    @Test fun unfinishedTranslationsNeverReadAsComplete() {
        assertEquals("99.98%",PassModel.percent(198587,198627))
        assertEquals(">99.99%",PassModel.percent(199999,200000))
        assertEquals("100%",PassModel.percent(200000,200000))
        assertEquals("—",PassModel.percent(0,0))
        assertEquals("—",PassModel.percent(null,200000))
    }
    @Test fun lastLaunchIsReadInLocalTime() {
        val zone=ZoneId.of("Asia/Shanghai")
        val today=LocalDate.of(2026,12,26)
        assertEquals("今天 00:20", PassModel.time(Instant.parse("2026-12-25T16:20:00Z").toEpochMilli(),true,zone,today))
        assertEquals("12/25 23:59",PassModel.time(Instant.parse("2026-12-25T15:59:00Z").toEpochMilli(),true,zone,today))
        assertEquals("尚未启动",PassModel.time(null,true))
    }
    @Test fun motionNeverDissolvesBeforeDisplayHold() {
        assertEquals(0, BrandStyle.Still.duration)
        assertEquals(3,BrandStyle.entries.count{it.duration>0})
        for(style in BrandStyle.entries.filter {it!=BrandStyle.Still}) {
            assertEquals(580,style.dissolve-style.enter)
            assertEquals(540,style.orbit-style.dissolve)
            assertEquals(520,style.duration-style.orbit)
        }
    }
    @Test fun inAppArtworkKeepsBrandOutsideOfCatalog() {
        val community=mapOf(Glyph.Community to CraftIcon.Letter,Glyph.Bell to CraftIcon.Bell,
            Glyph.QuietBell to CraftIcon.QuietBell,Glyph.Heart to CraftIcon.Heart,Glyph.Send to CraftIcon.Send)
        assertEquals(5,community.values.distinct().size)
        community.forEach{(glyph,art)->assertEquals(art,glyph.art())}
        assertEquals(52,CraftIcon.entries.count{it !in community.values})
        assertNull(Glyph.Mark.art())
        assertEquals(CraftIcon.Settings,Glyph.Settings.art())
        assertEquals(Tone.Amber,CraftIcon.Energy.tone)
        assertEquals(Tone.Clay,CraftIcon.Del.tone)
    }
}
