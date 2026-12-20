package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseOnlineShareTest {
    private val id="23AB45CD67EF"
    private val short="BB-23AB-45CD-67EF"
    private class Stub {
        var saved:JSONObject?=null
        val api=CruiseOnlineShare { route,data,limit->
            val posted=JSONObject(data)
            val result=when(route){
                "create"->{
                    assertEquals(2,posted.length())
                    saved=posted
                    JSONObject().put("kind",posted.getString("kind")).put("id","23AB45CD67EF")
                }
                "resolve"->{
                    assertEquals(1,posted.length())
                    requireNotNull(saved).put("id",posted.getString("id"))
                }
                else->error("unknown operation")
            }
            assertTrue(result.toString().length<=limit)
            result
        }
    }

    @Test fun onlyExplicitWellFormedTokensUseTheNetwork() {
        val api=CruiseOnlineShare { _,_,_->error("network on local input") }
        val team=ShortShareKind.Team
        for(text in listOf("BYBUS-S1:原样","BYBUS3:example","123456789ABC","BBAD0","https://example.org/BB-23AB-45CD-67EF"))
            assertEquals(text,api.resolve(text,team))
        for(text in listOf("BB-","BB-ABCD-1234","BB-23AB-45CD-67EO","BB-AB-CD-12-345678","BB-23AB-45CD-67EF?x"))
            assertThrows(IllegalArgumentException::class.java){api.resolve(text,team)}
        assertEquals(id,CruiseOnlineShare.id("  bb-23ab-45cd-67ef\n"))
        assertEquals(id,CruiseOnlineShare.id("BB-23AB45CD67EF"))
    }
    @Test fun teamAndThemeRoundTripThroughTheRealPreview() {
        val api=Stub().api
        val code=FormationCode.write(Formation("game",(1..12).map { n->
            FormationMember(n,(100+n)*100+1,if(n<7)n else 0,List(5){0}) }))
        val team=JSONObject().put("team_code",code).put("use_team_code",true)
        val profile=AutomationProfile("local","测试队",AalcImportKind.Team,0,team,emptyList())
        val plan=CruisePlanSettings(mirror=true,floorLimit=5,strategy=MirrorStrategy(themeWeights=mapOf(1004 to 8)))
        val importer=AalcImport(JSONObject())
        val full=CruiseConfigExport.build(profile,plan,"winrate",false).text
        assertEquals(short,api.publish(ShortShareKind.Team,CruiseShareCode.encode(full)))
        val got=api.preview(importer,short,false)
        assertEquals(plan,CruisePlanSettings.parse(got.data.getJSONObject("_bybus_plan")))
        assertTrue(CruiseTeamBinding.sameCode(code,got.data.getString("team_code")))
        val theme=CruiseThemeExport.build("主题",plan.strategy,false).text
        api.publish(ShortShareKind.Theme,CruiseShareCode.encode(theme))
        val themeResult=api.preview(importer,short,true)
        assertEquals(AalcImportKind.ThemeWeights,themeResult.kind)
        assertTrue(themeResult.data.similar(importer.read(theme.toByteArray()).data))
        assertThrows(IllegalArgumentException::class.java){api.preview(importer,short,false)}
        api.publish(ShortShareKind.Team,CruiseShareCode.encode(theme))
        assertThrows(IllegalArgumentException::class.java){api.preview(importer,short,false)}
    }
    @Test fun rulesPreserveTheRecipientsSwitchAndRejectTheWrongKind() {
        val api=Stub().api
        val policy=SmartPolicy(enabled=true,guardTurns=2,guardIdentity=10415)
        val token=api.publish(ShortShareKind.Helm,SmartRuleShare.export(policy))
        val got=SmartRuleShare.preview(api.resolve(token,ShortShareKind.Helm),policy.copy(enabled=false))
        assertFalse(got.enabled)
        assertEquals(2,got.guardTurns)
        assertThrows(IllegalArgumentException::class.java){api.resolve(short,ShortShareKind.Events)}
        val choices=listOf(CruisePackEventChoice(CruisePackEventChoices.SHARED,200010,"继续前进"))
        api.publish(ShortShareKind.Events,CruiseEventShare.export(choices))
        assertEquals(choices,CruiseEventShare.preview(api.resolve(short,ShortShareKind.Events)))
    }
    @Test fun neverFollowNestedCodesOrAcceptAChangedResponse() {
        val kind=ShortShareKind.Helm
        val valid=SmartRuleShare.export(SmartPolicy())
        for((key,text) in listOf(id to short,id to "https://example.org",id to "BYBUS-P3:"+"a".repeat(kind.limit),"ZZZZZZZZZZZZ" to valid)){
            val api=CruiseOnlineShare { _,_,_->JSONObject().put("kind","helm").put("code",text).put("id",key) }
            assertThrows(IllegalArgumentException::class.java){api.resolve(short,kind)}
        }
    }

    private class Memory:PublishedCodes {
        val values=java.util.concurrent.ConcurrentHashMap<String,String>()
        override fun get(key:String)=values[key]
        override fun save(key:String,id:String){values[key]=id}
    }

    @Test fun reuseRequiresEveryExportedFieldAndSurvivesReopenAndRevert() {
        val store=Memory()
        var calls=0
        fun client()=CruiseOnlineShare(store) { route,request,_ ->
            assertEquals("create",route)
            JSONObject().put("kind",JSONObject(request).getString("kind")).put("id",(++calls).toString().padStart(12,'0'))
        }
        fun team(reverse:Boolean=false):AutomationProfile {
            val lineup=Formation("game",(1..12).map { i ->
                FormationMember(i,(100+i)*100+1,if(i<7){if(reverse)7-i else i}else 0,List(5){0})
            })
            val team=JSONObject().put("team_code",FormationCode.write(lineup)).put("use_team_code",true)
            return AutomationProfile("same","测试队",AalcImportKind.Team,0,team,emptyList())
        }
        val plan=CruisePlanSettings(mirror=true,floorLimit=5,strategy=MirrorStrategy(themeWeights=mapOf(1004 to 8)))
        fun full(p:CruisePlanSettings=plan,profile:AutomationProfile=team(),policy:String="winrate")=
            CruiseShareCode.encode(CruiseConfigExport.build(profile,p,policy,false).text)
        fun upload(text:String)=client().publish(ShortShareKind.Team,text)
        val first=upload(full())
        assertEquals(first,upload(full()))
        assertEquals(first,upload(oldOfflineFixture(full())))
        assertEquals(1,calls)
        assertNotEquals(first,upload(full(plan.copy(mirrorRuns=2))))
        assertNotEquals(first,upload(full(profile=team(true))))
        assertNotEquals(first,upload(full(policy="damage")))
        assertNotEquals(first,upload(full(plan.copy(strategy=plan.strategy.copy(themeWeights=mapOf(1004 to 5))))))
        assertEquals(first,upload(full()))
        assertEquals(5,calls)
        assertEquals(5,store.values.size)
        assertTrue(store.values.keys.all { it.matches(Regex("team[.][A-Za-z0-9_-]{43}")) })
        assertTrue(store.values.values.all { it.length==12 })
        val offline=CruiseShareCode.forClipboard(full())
        assertTrue(offline.startsWith("BYBUS-S1:"))
        assertEquals(plan,CruisePlanSettings.parse(AalcImport(JSONObject()).read(offline.toByteArray()).data.getJSONObject("_bybus_plan")))
    }

    @Test fun independentKindsPreserveOrderingAndDoNotMemoizeFailures() {
        val store=Memory()
        var calls=0
        val api=CruiseOnlineShare(store) { _,request,_ ->
            ++calls
            val kind=JSONObject(request).getString("kind")
            when(calls) {
                1 -> throw java.io.IOException("offline")
                2 -> JSONObject().put("kind","team").put("id",id)
                3 -> JSONObject().put("kind",kind).put("id","bad")
                else -> JSONObject().put("kind",kind).put("id",calls.toString().padStart(12,'0'))
            }
        }
        val theme=CruiseShareCode.encode(CruiseThemeExport.build("权重",MirrorStrategy(themeWeights=mapOf(1004 to 2)),false).text)
        fun post()=api.publish(ShortShareKind.Theme,theme)
        repeat(3) { assertTrue(runCatching { post() }.isFailure);assertTrue(store.values.isEmpty()) }
        val saved=post()
        assertEquals(saved,post())
        assertNotEquals(saved,api.publish(ShortShareKind.Team,theme))
        assertEquals(5,calls)
        store.values.replaceAll { _,_->"corrupt" }
        assertNotEquals(saved,post())
        val event=CruiseEventShare.export(listOf(CruisePackEventChoice(CruisePackEventChoices.SHARED,200010,"继续前进")))
        assertEquals(api.publish(ShortShareKind.Events,event),api.publish(ShortShareKind.Events,event))
        val helm=SmartPolicy(enabled=true,guardTurns=2,guardIdentity=10415)
        fun rules(t:Int)=api.publish(ShortShareKind.Helm,SmartRuleShare.export(helm.copy(guardTurns=t)))
        val first=rules(2)
        assertNotEquals(first,rules(4))
        assertEquals(first,rules(2))
        assertEquals(9,calls)
    }

    @Test fun simultaneousIdenticalExportsCreateOnlyOneRemoteCode() {
        val store=Memory()
        val calls=java.util.concurrent.atomic.AtomicInteger()
        val start=java.util.concurrent.CountDownLatch(1)
        val pool=java.util.concurrent.Executors.newFixedThreadPool(6)
        val rules=SmartRuleShare.export(SmartPolicy())
        try {
            val results=(1..6).map { pool.submit<String> {
                start.await()
                CruiseOnlineShare(store) { _,_,_ ->
                    calls.incrementAndGet()
                    Thread.sleep(25)
                    JSONObject().put("kind","helm").put("id",id)
                }.publish(ShortShareKind.Helm,rules)
            } }
            start.countDown()
            for (r in results) assertEquals(short,r.get(5,java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(1,calls.get())
        } finally { pool.shutdownNow() }
    }
}
