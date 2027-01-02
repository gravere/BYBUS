package com.example.limbuszhcn.automation

import com.example.limbuszhcn.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseCommunityShareTest {
    @Test fun onlinePublicationPreservesEffectiveTacticsAndFormationWithoutLocalSecrets() {
        val conf=CruiseTestTeams.imported().data.put(CruiseTeamLabels.KEY,"仅本地")
            .put("_gameSlot",17).put("remark_name","私人名称").put("mailPassword","not-for-share")
        val profile=AutomationProfile("private-slot","配队样本",AalcImportKind.Team,1,conf,emptyList())
        val plan=CruisePlanSettings(mirror=true,hard=false,hardFromFloor=3,
            strategy=MirrorStrategy(system=MirrorSystem.Poise,buy=true),
            battleOptions=CruiseBattleOptions(helmMode=HelmMode.Follow))
        val global=SmartPolicy(guardTurns=2)
        val selected=CruiseTeams.share(profile,profile.id,plan,"damage",global,true)
        val draft=CommunityTeamDraft.from(profile,selected)
        assertEquals("配队样本",draft.name)
        assertEquals(12,draft.portraits.size)
        assertFalse(draft.document.contains("仅本地")||draft.document.contains("私人名称"))
        assertFalse(draft.document.contains("not-for-share")||draft.document.contains("_gameSlot"))
        assertEquals("仅本地",profile.remark)
        val memo=mutableMapOf<String,String>()
        val cache=object:PublishedCodes {
            override fun get(key:String)=memo[key]
            override fun save(key:String,id:String){memo[key]=id}
        }
        var count=0
        val online=CruiseOnlineShare(cache){path,body,_->
            assertEquals("create",path)
            count++
            val wire=JSONObject(body)
            assertEquals("team",wire.getString("kind"))
            val parsed=JSONObject(String(requireNotNull(CruiseShareCode.decode(wire.getString("code"))),Charsets.UTF_8))
            assertEquals(CruiseTestTeams.code(),parsed.getJSONObject("team").getString("team_code"))
            val restored=CruisePlanSettings.parse(parsed.getJSONObject("plan"))
            assertEquals(3,restored.hardFromFloor)
            assertEquals(HelmMode.Local,restored.battleOptions.helmMode)
            assertEquals(2,restored.battleOptions.smart.guardTurns)
            assertTrue(restored.strategy.buy)
            assertEquals("damage",parsed.getString("policy"))
            JSONObject().put("kind","team").put("id","23AB45CD67EF")
        }
        val raw=CruiseShareCode.encode(draft.document)
        val code=online.publish(ShortShareKind.Team,raw)
        assertEquals(code,online.publish(ShortShareKind.Team,raw))
        assertEquals(1,count)
        val payload=draft.body(code,"  新手编队  ","")
        assertEquals("新手编队",payload.getString("title"))
        assertEquals(12,payload.getJSONArray("portraitIds").length())
        assertTrue(payload.getString("floorTag").contains("3 层转困难"))
        assertEquals("呼吸",payload.getString("archetype"))
        assertFalse(payload.toString().contains("private-slot"))
        val api=CommunityApi{path,body,_->
            assertEquals("posts?receipt=1",path)
            assertEquals(code,body!!.getString("code"))
            PortalResponse(JSONObject().put("postId","p_1").put("existing",true))
        }
        val result=api.publish("fixture",payload)
        assertTrue(result.existing)
        assertTrue(communityWebLink(result.url))
        assertTrue(runCatching{draft.body(code," ","")}.isFailure)
    }
}
