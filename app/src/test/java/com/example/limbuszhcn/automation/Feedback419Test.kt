package com.example.limbuszhcn.automation

import com.example.limbuszhcn.translation.LocalTranslationArchive
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Feedback419Test {
    @Test fun manualTouchRequiresRealReceiptAndSameMirrorRun() {
        val tx=JSONObject().put("pid",25681).put("at",308452924).put("freeStage",2067809)
            .put("generation",635).put("delivered",true).put("dungeon",8)
        val last=JSONObject().put("purpose","plan_battle_entry").put("delivered",true)
            .put("at",308453109).put("pid",25681).put("generation",635)
        val previous=JSONObject().put("pid",25681).put("capturedAt",308457900).put("battleActive",false)
            .put("mirrorRun","3:2:1004:false:false")
        val state=JSONObject().put("expectedBattleEntry",tx).put("lastInput",last).put("checkpoint",previous)
            .put("plan",AutomationPlan(listOf(AutomationStep(AutomationJob.Mirror,1)),AutomationBudget(0,0)).json())
            .put("resumeTouchAt",308455600).put("touchPid",25681)
        val battle=JSONObject().put("active",true).put("controllerId",2126348).put("round",1)
            .put("liveControllers",1).put("stageType","MIRROR_DUNGEON")
        val save=JSONObject().put("type","Cruise.MirrorSave").put("dungeon",8).put("floor",3).put("clearedFloor",2)
            .put("theme",1004).put("running",true).put("hard",false).put("infinity",false).put("cleared",false).put("ended",false)
        val raw=JSONObject().put("lastUserInput",JSONObject().put("at",308455600)).put("battle",battle)
            .put("models",JSONArray().put(save))
        val f=CruiseFrame(25681,651,308469938,1600,720,emptyList(),"battle",raw)
        assertTrue(CruisePlanRunner.expectedBattleEntry(state,f))
        assertFalse(CruisePlanRunner.expectedBattleEntry(state,f.copy(pid=31)))
        assertFalse(CruisePlanRunner.expectedBattleEntry(state,f.copy(elapsed=f.elapsed+30000)))
        for((target,key,value) in listOf(Triple(save,"theme",1008),Triple(battle,"round",2),
            Triple(battle,"stageType","STORY"),Triple(state,"resumeTouchAt",0),
            Triple(last,"delivered",false),Triple(tx,"freeStage",0),Triple(previous,"battleActive",true))) {
            val old=target.get(key);target.put(key,value)
            assertFalse(key,CruisePlanRunner.expectedBattleEntry(state,f))
            target.put(key,old)
        }
        // The service observes, checks and only then enters the planner. A
        // successful pre-check must not consume its own loading-touch proof.
        state.put("status","running").put("planStep",0).put("completedInStep",0)
        raw.put("navigationSchema",1)
        battle.put("turnKnown",true)
        assertTrue(CruisePlanRunner.navigationBattleReady(state,f))
        CruiseResume.rememberCheckpoint(state,f)
        assertTrue(CruisePlanRunner.navigationBattleReady(state,f))
        CruisePlanRunner.observeCheckpoint(state,f)
        assertTrue(CruisePlanRunner.navigationBattleReady(state,f))
        assertFalse(CruisePlanRunner.navigationBattleReady(state,f.copy(pid=31)))
        CruisePlanRunner.next(state,f,f.elapsed)
        assertTrue(state.optBoolean("seenBattle"))
        assertFalse(state.has("expectedBattleEntry"))
        assertEquals(2126348,state.getJSONObject("checkpoint").getInt("battle"))
        assertTrue(CruisePlanRunner.navigationBattleReady(state,f.copy(elapsed=f.elapsed+40_000)))
        battle.put("controllerId",2126349)
        assertFalse(CruisePlanRunner.navigationBattleReady(state,f))
    }

    @Test fun samePeopleAndEgosWithDailyDeploymentCanBeOfferedForReuse() {
        val members=CruiseTeamChanges.known(CruiseTestTeams.code())!!
        val full=FormationCode.write(members.copy(members=members.members.map{it.copy(order=it.sinner)}))
        val team=JSONObject().put("team_code",full)
        val rows=listOf(CruiseTestTeams.row(6),CruiseTestTeams.row(7,CruiseTestTeams.code(2)))
        assertEquals(listOf(6),CruiseTeamDuplicates.deploymentMatches(team,rows).map{it.getInt("id")})
        assertTrue(CruiseTeamDuplicates.deploymentMatches(team,rows.drop(1)).isEmpty())
    }

    @Test fun skillExceptionsRoundTripAndRejectUnselectedPeople() {
        val rules=CruiseShopOptions(skillExchange=SkillExchange.OneToTwo,skillPersonalities=listOf(10103,10203),
            skillOverrides=mapOf(10103 to SkillExchange.TwoToThree))
        val copy=CruiseShopOptions.parse(JSONObject(rules.json().toString()))
        assertEquals(rules,copy)
        assertEquals(SkillExchange.TwoToThree,copy.exchangeFor(10103))
        assertEquals(SkillExchange.OneToTwo,copy.exchangeFor(10203))
        assertTrue(runCatching{copy.copy(skillPersonalities=emptyList())}.isFailure)
    }

    @Test fun scrollSaleOnlyInsideTypedViewport() {
        val panel=JSONObject().put("scroll",91).put("scrollLeft",100).put("scrollRight",480)
            .put("scrollTop",90).put("scrollBottom",660).put("scrollPosition",1.0)
        val c=CruiseControl(91,"Shop/Sale",emptyList(),240.0,380.0,"shop_sell_scroll")
        val item=JSONObject().put("gift",42).put("centerX",220).put("centerY",780)
        fun reveal(view:CruiseControl)=CruiseShopScroll.reveal(JSONObject().put("status","running"),
            CruiseFrame(42,10,2500,1600,720,listOf(view),"shop",JSONObject()),JSONObject(),panel,item,2600,sale=true)
        assertTrue(requireNotNull(reveal(c)?.action?.dragY)<0.0)
        assertNull(reveal(c.copy(role="shop_upgrade_scroll"))?.action)
        item.put("centerY",240)
        assertNull(reveal(c))
    }

    @Test fun translationZipIgnoresLargeUnrelatedAssetsButKeepsEntryLimits() {
        val root=Files.createTempDirectory("bybus-translation-test")
        try {
            fun extract(large:String) {
                val path=root.resolve("language.zip")
                ZipOutputStream(Files.newOutputStream(path)).use { z->
                    z.putNextEntry(ZipEntry(large));val bytes=ByteArray(65536)
                    repeat(260){z.write(bytes)};z.closeEntry()
                    z.putNextEntry(ZipEntry("release/LLC_zh-CN/JP_UI.json"))
                    z.write("""{"dataList":[{"id":1,"name":"中文文本"}]}""".toByteArray())
                    z.closeEntry()
                }
                val hash=MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)).joinToString(""){"%02x".format(it)}
                LocalTranslationArchive(root).extract(path,"local-$hash")
            }
            extract("font/assets.bundle")
            assertTrue(runCatching {extract("LLC_zh-CN/Big.json")}.exceptionOrNull()?.message?.contains("过大")==true)
            assertTrue(runCatching {extract("../bad.bin")}.isFailure)
        } finally {root.toFile().deleteRecursively()}
    }
}
