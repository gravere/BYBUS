package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FloorShopTest {
    private val all=MirrorStrategy(buy=true, fusion=FusionPolicy.System,shop=CruiseShopOptions(
        enhance=true,heal=true,sellSpare=true,refreshLimit=2,skillExchange=SkillExchange.TwoToThree))

    @Test fun everyActionSubsetRoundTripsAndPreviewUsesExecutionPermissions() {
        for(i in 0..127){
            val actions=ShopAction.entries.filterTo(linkedSetOf()){i and (1 shl it.ordinal)!=0}
            val picks=MirrorPicks().set(5,ShopAction.encode(actions))
            val read=MirrorPicks.parse(picks.json())
            val applied=read.restrict(all,4,false)
            val preview=read.preview(all,5,false)
            assertEquals(actions,preview.allowed)
            assertEquals(actions,ShopAction.entries.filterTo(mutableSetOf()){it.enabled(applied)})
            assertEquals(if(i==0)"跳过" else "自定义",preview.source)
            assertEquals(if(i==0)"跳过商店" else actions.joinToString(" · "){it.title},preview.summary)
            assertEquals("队伍跳过",read.preview(all,5,true).source)
            assertFalse(ShopAction.entries.any{it.enabled(read.restrict(all,4,true))})
            assertEquals("跟随",read.preview(all,4,false).source)
        }
    }

    @Test fun explicitAllFollowAndSkipAreDifferentAndCopyPreservesOtherFloors() {
        val p=MirrorPicks().set(1,MirrorPicks.ALL).set(15,MirrorPicks.FUSE).copyShop(1,setOf(2,3))
        assertEquals(mapOf(1 to 15,2 to 15,3 to 15,15 to 2),MirrorPicks.parse(p.json()).shops)
        assertEquals("自定义",p.preview(all,2,false).source)
        assertEquals("暂无可执行操作",p.preview(MirrorStrategy(),1,false).summary)
        val followed=p.follow(1).copyShop(1,setOf(2))
        assertEquals(mapOf(3 to 15,15 to 2),followed.shops)
        val skipped=followed.set(4,0).copyShop(4,setOf(5))
        assertEquals("跳过商店",skipped.preview(all,5,false).summary)
        assertEquals("跟随",skipped.preview(all,1,false).source)
        assertEquals("合成",skipped.preview(all,15,false).summary)
    }

    @Test fun oldAndNewCodesHaveDistinctCompatibleSchemas() {
        val profile=AutomationProfile("test","test",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        for(mask in (0..15)+listOf(ShopAction.encode(setOf(ShopAction.Sell)),ShopAction.encode(setOf(ShopAction.Refresh)))){
            val p=MirrorPicks().set(1,mask)
            val plan=CruisePlanSettings(mirror=true,battle=false,hard=false,strategy=all.copy(picks=p))
            val file=CruiseConfigExport.build(profile,plan,"winrate",false)
            val root=JSONObject(file.text)
            assertEquals(if(mask<=15)15 else 16,root.getInt("version"))
            val imported=AalcImport(JSONObject()).read(CruiseShareCode.encode(file.text).toByteArray(),AalcImportKind.TeamCode)
            assertEquals(p,CruisePlanSettings.parse(imported.data.getJSONObject("_bybus_plan")).strategy.picks)
            if(mask>15)assertThrows(IllegalArgumentException::class.java){CruiseConfigExport.read(root.put("version",15))}
        }
        assertEquals(setOf(ShopAction.Heal,ShopAction.Sell,ShopAction.Exchange),ShopAction.decode(8))
        assertEquals(setOf(ShopAction.Buy,ShopAction.Refresh),ShopAction.decode(1))
        for(bad in listOf("-1","18","256","1.5","4294967297"))
            assertThrows(IllegalArgumentException::class.java){MirrorPicks.parse(JSONObject().put("shops",JSONObject("{1:$bad}")))}
    }
}
