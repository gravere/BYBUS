package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class HelmSourceTest {
    private val own=SmartPolicy(true,listOf(SmartRule(slot=3)),guardTurns=2,
        floors=mapOf(4 to SmartPolicy(true,emptyList(),guardTurns=-1)))
    private val global=SmartPolicy(true,listOf(SmartRule(slot=1)))
    private val stale=CruiseBattleOptions(smart=SmartPolicy(true,emptyList(),guardTurns=5))
    private fun imported(mode:HelmMode=HelmMode.Local, policy:SmartPolicy=own):AalcImportResult {
        val opts=CruiseBattleOptions(egoRules=listOf(CruiseEgoRule(10101,20107)),accelerateEgo=true,
            smart=policy,helmMode=mode,adjustedFrom=global.takeIf{mode==HelmMode.Tune})
        val plan=CruisePlanSettings(mirror=true,mirrorRuns=2,saveRewards=false,battleOptions=opts)
        val origin=CruiseTestTeams.imported()
        val p=AutomationProfile("id","测试",origin.kind,1,origin.data,emptyList())
        val code=CruiseShareCode.encode(CruiseConfigExport.build(p,plan,"damage",false).text)
        return AalcImport(JSONObject()).read(code.toByteArray())
    }

    @Test fun importWinsOverStalePresetAndDoesNotMergeSenderLinks() {
        val dir=Files.createTempDirectory("helm-select").toFile()
        try {
            val store=AutomationStore(dir)
            for(mode in HelmMode.entries) {
                val value=imported(mode)
                val saved=store.import(value,forceNew=true)
                val opts=HelmDefaults.forTask(saved,stale,global)
                assertEquals(own,opts.smart)
                assertTrue(opts.accelerateEgo)
                assertEquals(1,opts.egoRules.size)
                assertEquals(own,CruiseTeams.importOffer(saved,value)!!.plan.battleOptions.smart)
                assertEquals(own,CruiseTeams.effective(saved,CruisePlanSettings(battleOptions=stale)).battleOptions.smart)
                assertEquals(own,CruiseTeams.share(saved,null,CruisePlanSettings(),"winrate",global).plan.battleOptions.smart)
            }
        } finally {dir.deleteRecursively()}
    }

    @Test fun followingAndSwitchingBackArePersistentAndPerTeam() {
        val dir=Files.createTempDirectory("helm-switch").toFile()
        try {
            val store=AutomationStore(dir)
            val a=store.importDiscovered(imported()).first
            assertTrue(store.importDiscovered(imported()).second)
            val b=store.import(imported(),forceNew=true)
            val original=CruiseTeams.attachedTask(a,"winrate")!!
            val follow=HelmDefaults.chooseSource(original.plan.battleOptions,true)
            store.update(a.id,a.name,CruiseTeams.resolve(a),original.plan.copy(battleOptions=follow))
            fun reload()=AutomationStore(dir).profiles().single{it.id==a.id}
            assertEquals(global,HelmDefaults.forTask(reload(),stale,global).smart)
            assertEquals(SmartPolicy(),HelmDefaults.forTask(reload(),stale,null).smart)
            assertEquals(own,HelmDefaults.forTask(b,stale,global).smart)
            assertEquals(global,CruiseTeams.share(reload(),null,CruisePlanSettings(),"winrate",global).plan.battleOptions.smart)
            val live=CruiseTeams.attachedTask(reload(),"winrate")!!
            store.saveTask(a.id,live)
            val restored=HelmDefaults.chooseSource(CruiseTeams.teamHelm(reload())!!,false)
            store.update(a.id,a.name,CruiseTeams.resolve(reload()),live.plan.copy(battleOptions=restored))
            assertEquals(own,HelmDefaults.forTask(reload(),stale,global).smart)
            assertEquals(own,CruiseTeams.importedHelm(reload()))
            assertEquals(original.plan.battleOptions.egoRules,restored.egoRules)
        } finally {dir.deleteRecursively()}
    }

    @Test fun reusingATeamOnlyReplacesItsSourceOnAcceptanceIncludingDisabledPolicy() {
        val dir=Files.createTempDirectory("helm-reuse").toFile()
        try {
            val store=AutomationStore(dir)
            val old=store.import(imported())
            val value=imported(policy=SmartPolicy())
            val draft=CruiseTeams.importOffer(old,value)!!
            assertEquals(own,CruiseTeams.importedHelm(old))
            val accepted=store.acceptSharedTask(old,draft,value.data)
            assertEquals(SmartPolicy(),CruiseTeams.importedHelm(accepted))
            assertFalse(HelmDefaults.forTask(accepted,stale,global).smart.enabled)
        } finally {dir.deleteRecursively()}
    }

    @Test fun aGuideDoesNotPutTheLocalPolicyBackOverAnExplicitGlobalChoice() {
        for(guide in MirrorGuide.entries)for(follow in listOf(true,false)) {
            val plan=guide.task(0)
            val s=JSONObject().put("plan",plan.plan().json()).put("planStep",0)
                .put("battleOptions",CruiseBattleOptions(smart=global).json()).put("guideFollowGlobal",follow)
            MirrorGuide.update(s,100)
            val actual=SmartBattle.explicit(s)
            assertEquals(if(follow)global else guide.battle().smart,actual.smart)
            assertEquals(guide.battle().egoRules,actual.egoRules)
            assertEquals(guide.battle().accelerateEgo,actual.accelerateEgo)
            assertEquals(guide.battle(),plan.strategy.guideBattle)
        }
    }

    @Test fun standaloneUsesOnlyGlobalAndDoesNotWriteItsSwitch() {
        val off=global.copy(enabled=false)
        val standalone=HelmDefaults.standalone(off)
        assertEquals(global,standalone.smart)
        assertFalse(off.enabled)
        assertFalse(standalone.fixedGuard)
        assertTrue(standalone.egoRules.isEmpty())
        assertFalse(standalone.accelerateEgo)
        assertEquals(SmartPolicy(enabled=true),HelmDefaults.standalone(null).smart)
    }
}
