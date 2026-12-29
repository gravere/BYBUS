package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusInventoryCache
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class Cruise195Test {
    @Test fun bybusShareCodeAndPastedDocumentIncludeTaskAndThemeSettings() {
        val data=incoming().data
        val profile=AutomationProfile("share","测试队",AalcImportKind.Team,0,data,emptyList())
        val plan=CruisePlanSettings(mirror=true,floorLimit=9,existingMirror=ExistingMirrorAction.Discard,
            strategy=MirrorStrategy(observedGifts=listOf(11,12),observationBudget=160,
                floorThemes=mapOf("hard:1" to listOf(100,101),"hard:9" to listOf(909))))
        val document=CruiseConfigExport.build(profile,plan,"damage",false).text
        val importer=AalcImport(JSONObject())
        listOf(document,CruiseShareCode.encode(document)).forEach {text->
            val result=importer.read(text.toByteArray(),AalcImportKind.TeamCode)
            assertEquals(plan,CruisePlanSettings.parse(result.data.getJSONObject("_bybus_plan")))
            assertEquals("damage",result.data.getString("_bybus_policy"))
            assertTrue(CruiseTeamBinding.sameCode(code(),result.data.getString("team_code")))
        }
        assertFalse(importer.read(code().toByteArray(),AalcImportKind.TeamCode).data.has("_bybus_plan"))
    }
    @Test fun shareCodeRejectsUnsupportedAndUnboundedDocuments() {
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.decode("BYBUS2:eA==")}
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.decode("BYBUS1:broken")}
        val compressed=java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(compressed).use{it.write(ByteArray(AalcImport.MAX_BYTES+1){65})}
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.decode("BYBUS1:"+java.util.Base64.getEncoder().encodeToString(compressed.toByteArray()))}
    }
    private fun code(change:Boolean=false)=FormationCode.write(Formation("game",(1..12).map{n->
        FormationMember(n,(100+n)*100+if(change&&n==1)2 else 1,if(n<7)n else 0,List(5){0})}))
    private fun incoming(name:String="测试队")=AalcImportResult(AalcImportKind.Team,
        JSONObject().put("remark_name",name).put("team_code",code()).put("use_team_code",true)
            .put("_bybus_plan",CruisePlanSettings(mirror=true,constraints=0).json()),emptyList(),1)
    private fun store()=AutomationStore(Files.createTempDirectory("cruise-import-").toFile())
    private fun frame(vararg models:JSONObject)=CruiseFrame(7,4,3000,1200,800,
        (1..6).map{CruiseControl(it,"UI/Button$it",emptyList(),100.0+it,100.0)},"mirror",
        JSONObject().put("models",JSONArray(models.toList())))
    private fun state(mode:ExistingMirrorAction)=JSONObject().put("status","running").put("planStep",0)
        .put("plan",CruisePlanSettings(mirror=true,constraints=0,existingMirror=mode).plan().json())
    private fun run(running:Boolean=true)=JSONObject().put("type","Cruise.MirrorSave").put("running",running).put("hard",true)
    private fun inventory()=JSONObject().put("ready",true).put("complete",true).put("session","7-test").put("sampledAt",100)
        .put("identities",JSONArray().put(10101)).put("egos",JSONArray()).put("starlight",200)
        .put("observationPrices",JSONArray().put(JSONObject().put("count",1).put("cost",70))
            .put(JSONObject().put("count",2).put("cost",160)).put(JSONObject().put("count",3).put("cost",270)))

    @Test fun repeatImportReusesAndExplicitNewPreservesBoth() {
        val store=store();val a=store.import(incoming(),1)
        assertEquals(a.id,store.import(incoming("改了文件名"),2).id);assertEquals(1,store.profiles().size)
        val b=store.import(incoming(),3,forceNew=true)
        assertNotEquals(a.id,b.id);assertEquals("测试队 2",b.name);assertEquals(2,store.profiles().size)
        assertEquals(a.id,store.import(incoming(),4).id)
    }
    @Test fun semanticOrderWhitespaceAndBindingsDoNotCreateDuplicates() {
        val a=incoming();val s=store();val old=s.import(a)
        val reordered=JSONObject(a.data.toString()).put("_gameFormationId",25).put("_pendingGameNameParts",JSONArray())
        val dup=AutomationImportIdentity.duplicate(s.profiles(),a.copy(data=reordered))
        assertEquals(old.id,dup?.id)
        assertEquals(AutomationImportIdentity.fingerprint(a.kind,a.data),AutomationImportIdentity.fingerprint(a.kind,reordered))
    }
    @Test fun sameTeamDifferentSettingsOffersReuseButCanCreateVariant() {
        val s=store();val a=s.import(incoming());val other=incoming("另一个策略")
        other.data.getJSONObject("_bybus_plan").put("endFloor",10)
        assertEquals(a.id,AutomationImportIdentity.duplicate(s.profiles(),other)?.id)
        assertNotEquals(AutomationImportIdentity.fingerprint(other.kind,other.data),a.configuration.getString("_importFingerprint"))
        assertEquals(10,s.import(other,forceNew=true).configuration.getJSONObject("_bybus_plan").getInt("endFloor"))
    }
    @Test fun changedIdentityIsNotDuplicateAndExistingDataRemains() {
        val s=store();val a=s.import(incoming());val before=s.profiles().single().configuration.toString()
        val other=incoming().apply{data.put("team_code",code(true))}
        assertNull(AutomationImportIdentity.duplicate(s.profiles(),other));s.import(other)
        assertEquals(before,s.profiles().first{it.id==a.id}.configuration.toString())
    }
    @Test fun editedTeamCannotMatchItsObsoleteImportFingerprint() {
        val s=store();val p=s.import(incoming())
        val changed=JSONObject(p.configuration.toString()).put("team_code",code(true))
        s.update(p.id,p.name,changed,CruisePlanSettings(mirror=true))
        assertNull(AutomationImportIdentity.duplicate(s.profiles(),incoming()))
    }
    @Test fun multiTeamConfigurationsCompareAllTeams() {
        fun value(second:String)=AalcImportResult(AalcImportKind.Configuration,JSONObject()
            .put("teams",JSONObject().put("1",incoming().data).put("2",JSONObject().put("team_code",second)))
            .put("teams_active_queue",JSONArray().put("1")),emptyList(),2)
        val original=value(code())
        val p=AutomationProfile("config","多队配置",AalcImportKind.Configuration,0,original.data,emptyList())
        assertNull(AutomationImportIdentity.duplicate(listOf(p),value(code(true))))
        assertEquals(p.id,AutomationImportIdentity.duplicate(listOf(p),value(code()))?.id)
    }
    @Test fun gameDuplicateIsAskedBeforeReservingOrTouchingAndReuseRevalidates() {
        val p=store().import(incoming());val row=JSONObject().put("id",3).put("name","游戏队伍").put("code",code())
        val f=frame().copy(raw=JSONObject().put("formations",JSONArray().put(row)))
        val s=JSONObject().put("status","running").put("profileId",p.id)
        var reserved=false;var bound=false
        CruiseTeamTransfer.next(s,f,3000,listOf(p),{_,_,_->reserved=true},{_,_->bound=true;p})
        assertFalse(reserved);assertFalse(bound);assertEquals("paused",s.optString("status"));assertTrue(s.has("teamDuplicate"))
        // The pending question survives process recreation.
        s.put("teamDuplicate",JSONObject(s.getJSONObject("teamDuplicate").toString()))
        CruiseTeamDuplicates.choose(s,p.id,3)
        CruiseTeamTransfer.next(s,f,4000,listOf(p),{_,_,_->reserved=true},{_,r->bound=true;assertEquals(3,r.getInt("id"));p})
        assertTrue(bound);assertFalse(reserved);assertFalse(s.has("teamDuplicate"));assertFalse(s.has("teamTransfer"))
    }
    @Test fun changedGameSlotCannotBeReusedAfterUserChoosesIt() {
        val p=store().import(incoming());val rows=listOf(JSONObject().put("id",3).put("code",code()))
        val s=JSONObject().put("teamTransfer",JSONObject().put("profile",p.id));CruiseTeamDuplicates.request(s,p,rows)
        CruiseTeamDuplicates.choose(s,p.id,3)
        val f=frame().copy(raw=JSONObject().put("formations",JSONArray().put(JSONObject().put("id",3).put("code",code(true)))))
        CruiseTeamTransfer.next(s,f,4000,listOf(p),{_,_,_->fail("must not reserve")},{_,_->error("must not bind")})
        assertEquals("paused",s.optString("status"))
    }
    @Test fun explicitNewSkipsExistingTeamButOnlyReservesEmptySlot() {
        val p=store().import(incoming());val row=JSONObject().put("id",3).put("code",code())
        val s=JSONObject().put("teamTransfer",JSONObject().put("profile",p.id));CruiseTeamDuplicates.request(s,p,listOf(row))
        CruiseTeamDuplicates.choose(s,p.id,null)
        CruiseTeamTransfer.next(s,frame().copy(raw=JSONObject().put("formations",JSONArray().put(row))),4000,listOf(p),
            {_,_,_->fail("no empty slot")},{_,_->error("do not silently reuse")})
        assertEquals("paused",s.optString("status"));assertTrue(s.getString("label").contains("空编队栏"))
        assertTrue(s.getString("label").contains("新建"))
        assertFalse(s.getString("label").contains("没有匹配"))
    }
    @Test fun loginAndPartialInventoryCannotEraseCompleteCache() {
        assertTrue(LimbusInventoryCache.canSave(inventory()))
        assertFalse(LimbusInventoryCache.canSave(JSONObject().put("ready",false)))
        assertFalse(LimbusInventoryCache.canSave(inventory().put("complete",false)))
        assertFalse(LimbusInventoryCache.canSave(inventory().put("session","")))
    }
    @Test fun missingInstanceLimitDoesNotDisableAffordableChoicesButKnownLimitsStillApply() {
        val i=inventory()
        assertTrue(CruiseObservationSelection.canChoose(emptyList(),1,i,null,emptySet()))
        assertTrue(CruiseObservationSelection.canSave(listOf(1,2),i,null,emptySet()))
        assertFalse(CruiseObservationSelection.canChoose(listOf(1),2,i,1,emptySet()))
        assertFalse(CruiseObservationSelection.canChoose(listOf(1,2),3,i,null,emptySet()))
        assertFalse(CruiseObservationSelection.canSave(listOf(1),null,null,emptySet()))
        assertTrue(CruiseObservationSelection.canChoose(listOf(1),1,null,null,setOf(1)))
        assertFalse(CruiseObservationSelection.canChoose(emptyList(),1,i,3,setOf(1)))
    }
    @Test fun existingRunOptionSurvivesExportPlanAndDefaultsToContinue() {
        assertEquals(ExistingMirrorAction.Continue,CruisePlanSettings.parse(JSONObject()).existingMirror)
        ExistingMirrorAction.entries.forEach {mode->val p=CruisePlanSettings(mirror=true,existingMirror=mode)
            assertEquals(mode,CruisePlanSettings.parse(p.json()).existingMirror)
            assertEquals(mode.name,p.plan().steps.single().options.getString("existingMirror"))}
    }
    @Test fun noExistingRunIsCheckedOnceWithoutTouchingOrChangingRoundCount() {
        val s=state(ExistingMirrorAction.Discard);assertTrue(CruiseExistingMirror.pending(s))
        assertNull(CruiseExistingMirror.next(s,frame(run(false)),3000))
        assertTrue(CruiseExistingMirror.pending(s)) // Login's empty save is not entrance confirmation.
        val entrance=JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("running",false)
        assertNull(CruiseExistingMirror.next(s,frame(run(false),entrance),4000))
        assertFalse(CruiseExistingMirror.pending(s));assertEquals(0,s.optInt("planStep"));assertEquals(0,s.optInt("mirrorRoundsDone"))
        assertFalse(CruiseExistingMirror.pending(state(ExistingMirrorAction.Continue)))
    }
    @Test fun missingDataAndRestartCannotDiscardExploration() {
        val s=state(ExistingMirrorAction.Discard)
        assertNull(CruiseExistingMirror.next(s,frame(),3000));assertFalse(s.has("existingMirrorTx"))
        val f=frame(run(),JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel").put("enter",1))
        assertEquals(1,CruiseExistingMirror.next(s,f,4000)?.control?.id)
        assertNull(CruiseExistingMirror.next(s,f.copy(pid=8),5000));assertEquals("paused",s.optString("status"))
    }
    @Test fun rewardClaimUsesZeroWeeklyBonusForOldRun() {
        val s=state(ExistingMirrorAction.Claim)
        val reward=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4").put("hard",true)
            .put("selectedBonus",1).put("remainingBonus",3)
        val choice=JSONObject().put("type","MirrorDungeonRewardCheckChanceButtonUI").put("count",1)
            .put("clickable",true).put("selected",true).put("select",2)
        assertEquals(2,CruiseExistingMirror.next(s,frame(run(),reward,choice),3000)?.control?.id)
        assertEquals(0,s.optInt("planStep"));assertFalse(s.has("mirrorRewardTx"))
    }
    @Test fun oldRewardReceiptDoesNotConsumeANewTaskRound() {
        val s=state(ExistingMirrorAction.Claim)
            .put("existingMirrorTx",JSONObject().put("pid",7).put("mode","Claim").put("hard",true))
            .put("mirrorRewardTx",JSONObject().put("pid",7).put("at",1000).put("before",50).put("cost",5).put("phase","sent").put("remainingBonus",3))
        val f=frame(run(false),JSONObject().put("type","Cruise.UserResources").put("modules",45))
        CruiseExistingMirror.next(s,f,3000)
        CruiseExistingMirror.next(s,f.copy(generation=5,elapsed=7000),7000)
        assertTrue(s.optBoolean("existingMirrorChecked"));assertEquals(0,s.optInt("planStep"))
        assertEquals(0,s.optInt("mirrorRoundsDone"));assertEquals(0,s.optInt("weeklyBonusesUsed"))
        assertEquals(5,s.optInt("modulesUsed"));assertEquals(3,s.optInt("mirrorBonusRemaining"))
    }
    @Test fun discardNeverClicksRewardPurchaseAndRequiresOwnConfirmation() {
        val s=state(ExistingMirrorAction.Discard)
        val reward=JSONObject().put("type","MainUI.MirrorDungeonRewardPopup_Season4").put("instance",88)
            .put("hard",true).put("close",6).put("cancel",3).put("confirm",4)
        val resources=JSONObject().put("type","Cruise.UserResources").put("modules",50)
        val f=frame(run(),reward,resources)
        assertEquals(3,CruiseExistingMirror.next(s,f,3000)?.control?.id)
        val foreign=JSONObject().put("type","MainUI.TextOkUIPopup").put("confirmationOwner",99).put("receive",5)
        assertNull(CruiseExistingMirror.next(s,frame(run(),reward,resources,foreign),4000))
        foreign.put("confirmationOwner",88)
        assertEquals(5,CruiseExistingMirror.next(s,frame(run(),resources,foreign),5000)?.control?.id)
        assertNull(CruiseExistingMirror.next(s,frame(run(),reward,resources,foreign),6000))
        assertNull(CruiseExistingMirror.next(s,frame(run(false),resources),7000))
        assertTrue(s.optBoolean("existingMirrorChecked"));assertEquals(0,s.optInt("mirrorRoundsDone"));assertEquals(0,s.optInt("planStep"))
    }
}
