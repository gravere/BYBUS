package com.example.limbuszhcn.automation

import com.lody.virtual.client.automation.LimbusFormationOrder
import com.lody.virtual.client.automation.LimbusGestureFrames
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CruiseDeckOrderTest {
    @get:Rule val tmp=TemporaryFolder()
    private val order=listOf(2,0,3,1)
    private fun rows()=JSONArray((0..3).map{id->
        CruiseTestTeams.row(id,CruiseTestTeams.code(id+2),"样本$id").put("current",id==2)
    })
    private fun store()=AutomationStore(tmp.newFolder()).also{it.syncOrderedTeams(rows(),order,100L)}
    private fun slots(lib:AutomationStore)=lib.profiles().map{CruiseDeckOrder.slot(it)}
    private fun frame(ids:List<Int>,at:Long,selected:Int=2):CruiseFrame {
        val m=JSONArray().put(JSONObject().put("type",CruiseDeckOrder.PANEL).put("battle",false).put("formationId",selected))
            .put(JSONObject().put("type",CruiseDeckOrder.DECK).put("scroll",49).put("scrollTop",50).put("scrollBottom",590)
                .put("scrollLeft",12).put("scrollRight",155))
        val cs=ids.mapIndexed{n,id->
            val y=100+n*58.0
            m.put(JSONObject().put("type",CruiseDeckOrder.TOGGLE).put("formationId",id).put("select",100+id)
                .put("centerY",y).put("index",id).put("selected",id==selected))
            CruiseControl(100+id,"formation/row/$id",emptyList(),80.0,y)
        }
        val raw=JSONObject().put("models",m).put("formations",rows()).put("formationsAt",110)
            .put("pid",37).put("capturedElapsed",at).put("generation",at+1).put("displayEpoch",9).put("width",1280)
            .put("controls",JSONArray(cs.map{ JSONObject().put("id",it.id).put("x",it.x).put("y",it.y)
                .put("located",true).put("centered",true).put("enabled",true) }))
        return CruiseFrame(37,at+1,at,1280,720,cs,"deck",raw)
    }
    private fun prepared(lib:AutomationStore):JSONObject {
        val teams=lib.profiles()
        return JSONObject().put("status","running").put("syncOnly",true).put("startedAt",100)
            .put(CruiseDeckOrder.KEY,CruiseDeckOrder.swap(teams[1],teams[2]))
    }
    @Test fun preflightUsesProfileStoreWhileRunSnapshotUsesSeparateRuntimeDirectory() {
        val root=tmp.newFolder()
        val lib=AutomationStore(java.io.File(root,"automation"))
        lib.syncOrderedTeams(rows(),order,100)
        val request=prepared(lib).getJSONObject(CruiseDeckOrder.KEY)
        assertTrue(AutomationStore(java.io.File(root,"automation-runtime")).profiles().isEmpty())
        val actual=CruiseService.teamLibrary(root)
        CruiseDeckOrder.checkLocal(request,actual.profiles())
        assertEquals(order,slots(actual))
        val delayed=JSONObject().put("startedAt",100L).put("status","running").put("syncOnly",true)
            .put(CruiseDeckOrder.KEY,CruiseDeckOrder.read().put("rowsAt",100L))
        val screen=frame(order,12500).also{it.raw.put("models",JSONArray())}
        CruiseDeckOrder.next(delayed,screen,12500,actual)
        assertNotEquals("done",delayed.optString("status"))
        assertTrue(delayed.has(CruiseDeckOrder.KEY))
    }
    @Test fun visualOrderIsDistinctFromIdAndLinkedTasksMoveTogether() {
        val lib=store()
        assertEquals(order,slots(lib))
        val before=lib.profiles()
        val local=before[0].copy(id="local",configuration=JSONObject().put("team_code",CruiseTestTeams.code())
            .put("_gameCreatePending",true).put("use_team_code",true))
        val twin=before[1].copy(id="twin")
        val source=before+local+twin
        val moved=CruiseDeckOrder.local(source,before[1].id,before[2].id)
        assertEquals(5,CruiseDeckOrder.choices(source).size)
        assertEquals(listOf(2,3,0,0,1,null),moved.map(CruiseDeckOrder::slot))
        val request=CruiseDeckOrder.align(moved)
        assertEquals(listOf(2,3,0,1),CruiseDeckOrder.goal(request,order))
        assertThrows(IllegalArgumentException::class.java){CruiseDeckOrder.swap(local,twin)}
        assertThrows(IllegalArgumentException::class.java){CruiseDeckOrder.swap(before[1],twin)}
        assertEquals(order,slots(lib))
        assertEquals(order,CruiseDeckOrder.visual(frame(order,1000),rows()))
        val bad=frame(listOf(2,0,0,1),1000)
        assertNull(CruiseDeckOrder.visual(bad,rows()))
        val lobby=frame(order,1000)
        lobby.models(CruiseDeckOrder.PANEL).single().put("battle",true)
        assertNull(CruiseDeckOrder.visual(lobby,rows()))
    }
    @Test fun everyPairIncludingFarApartConvergesWithoutReplacingContents() {
        val base=(0..39).toList()
        for(i in base.indices)for(j in i+1 until base.size) {
            val expected=base.map{when(it){i->j;j->i;else->it}}
            val now=base.toMutableList()
            var n=0
            while(now!=expected){
                val pair=requireNotNull(CruiseDeckOrder.edge(now,expected))
                val a=now.indexOf(pair.first)
                val b=now.indexOf(pair.second)
                assertEquals(1,a-b)
                now[a]=pair.second;now[b]=pair.first
                assertTrue(++n<80)
            }
            assertNull(CruiseDeckOrder.edge(now,expected))
        }
    }
    @Test fun gameWriteRequiresIndependentReadbackAndPreservesBindings() {
        val lib=store()
        val mappings=lib.profiles().associate{it.id to it.configuration.optString("_gameCode")}
        val state=prepared(lib)
        fun tick(at:Long,ids:List<Int> = order)=CruiseDeckOrder.next(state,frame(ids,at),at,lib)
        assertNull(tick(1000))
        assertNull(tick(1400))
        val action=requireNotNull(tick(1670))
        assertEquals(CruiseDeckOrder.PURPOSE,action.purpose)
        val move=state.getJSONObject(CruiseDeckOrder.KEY).getJSONObject("move")
        val request=JSONObject().put("control",action.control.id).put("teamOrderMove",move)
        assertTrue(LimbusFormationOrder.allowed(state,frame(order,1700).raw,request,720,action.dragY))
        assertFalse(LimbusFormationOrder.allowed(state,frame(order,1700).raw,request,720,-action.dragY))
        assertFalse(LimbusFormationOrder.allowed(state,frame(order.reversed(),1700).raw,request,720,action.dragY))
        assertNull(tick(3500))
        assertNull(tick(3890))
        assertEquals(order,slots(lib))
        val changed=listOf(2,3,0,1)
        assertNull(tick(4000,changed))
        assertNull(tick(4300,changed))
        assertEquals("done",state.optString("status"))
        assertEquals(changed,slots(lib))
        assertEquals(mappings,lib.profiles().associate{it.id to it.configuration.optString("_gameCode")})
        assertEquals(order,CruiseDeckOrder.sorted(lib.profiles(),order).map(CruiseDeckOrder::slot))
    }
    @Test fun changedTeamOrUnknownGestureDoesNotAuthorizeASecondWrite() {
        for(case in listOf("edit","manual","switch","different","stale","battle")) {
            val lib=store()
            val s=prepared(lib)
            fun tick(t:Long):CruiseBattle.Action? {
                val f=frame(if(case=="different" && t>2000)order.reversed() else order,t,if(case=="switch" && t>2000)1 else 2)
                if(case=="edit")f.raw.getJSONArray("formations").getJSONObject(0).put("code",CruiseTestTeams.code(11))
                if(case=="manual" && t>2000)f.raw.put("lastUserInput",JSONObject().put("at",2000))
                if(case=="battle")f.models(CruiseDeckOrder.PANEL).single().put("battle",true)
                return CruiseDeckOrder.next(s,f,t,lib)
            }
            var sends=0
            for(t in listOf(1000L,1400L,1700L,3300L,3700L,4200L,19900L,20260L)) {
                if(s.optString("status")!="running")break
                if(tick(t)!=null)sends++
            }
            assertEquals(case,if(case=="edit"||case=="battle")0 else 1,sends)
            assertEquals(case,"ended",s.optString("status"))
            assertEquals(order,slots(lib))
        }
    }
    @Test fun longPressPacingDoesNotTurnScrollIntoReordering() {
        val drag=LimbusGestureFrames(1000,4,true,0,true)
        assertEquals(LimbusGestureFrames.WAIT,drag.nextFormationOrder(1050,5))
        assertEquals(LimbusGestureFrames.WAIT,drag.nextFormationOrder(1849,35))
        assertEquals(LimbusGestureFrames.MOVE,drag.nextFormationOrder(2150,36))
        repeat(10){assertEquals(LimbusGestureFrames.MOVE,drag.nextFormationOrder(2200L+it*50,37L+it))}
        assertEquals(1f,drag.fraction(),0f)
        assertEquals(LimbusGestureFrames.UP,drag.nextFormationOrder(2800,50))
        assertEquals(LimbusGestureFrames.CANCEL,drag.nextFormationOrder(2900,52))
        assertEquals(LimbusGestureFrames.CANCEL,LimbusGestureFrames(1000,4,true,0,true).nextFormationOrder(4100,5))
        assertEquals(LimbusGestureFrames.MOVE,LimbusGestureFrames(1000,4,true,0,true).next(1040,8))
    }
    @Test fun orderOnlyEditPersistsIntoNativeCodeAndRoundTripsWithoutGearChanges() {
        val lib=store()
        val p=lib.profiles().first()
        val draft=CruiseTeamDraft(p,CruisePlanSettings())
        val original=draft.order.value
        val after=original.reversed()
        assertTrue(original.size>1)
        draft.order.value=after
        val team=draft.savedTeam()
        val originalRoster=CruiseTeamChanges.known(draft.startingCode)!!
        val encoded=CruiseTeamChanges.known(team.getString("team_code"))!!
        assertEquals(after,encoded.active.sortedBy{it.order}.map{it.sinner-1})
        assertEquals(originalRoster.members.map{it.copy(order=0)},encoded.members.map{it.copy(order=0)})
        val result=lib.update(p.id,p.name,team,draft.plan.value,rosterBase=draft.startingCode)
        assertEquals(draft.startingCode,result.configuration.getString(CruiseTeamChanges.RESTORE))
        assertEquals(CruiseDeckOrder.slot(p),CruiseDeckOrder.slot(result))
        val match=rows()
        match.getJSONObject(2).put("code",team.getString("team_code"))
        val accepted=lib.bind(p.id,match.getJSONObject(2),draft.startingCode)
        assertFalse(accepted.configuration.has(CruiseTeamChanges.RESTORE))
        assertEquals(after,profileRoster(accepted).primary.map{it.sinner-1})
    }

    @Test fun multipleChangesCanBeSavedLocallyThenPushedInOneVisit() {
        val lib=store()
        val original=lib.profiles()
        val indices=listOf(1,0,3,2)
        val draft=indices.map{original[it].id}
        lib.saveLocalOrder(draft)
        assertEquals(draft,lib.profiles().map{it.id})
        assertEquals(listOf(0,2,1,3),slots(lib))
        val request=CruiseDeckOrder.publish(CruiseDeckOrder.choices(lib.profiles()))
        assertEquals(listOf(0,2,1,3),CruiseDeckOrder.goal(request,order))
        assertEquals(draft,CruiseDeckOrder.layout(request))
        assertFalse(java.io.File(tmp.root,"cruise.json").exists())
        assertThrows(IllegalArgumentException::class.java){lib.saveLocalOrder(draft.drop(1))}
        assertThrows(IllegalArgumentException::class.java){lib.saveLocalOrder(List(4){draft[0]})}
        assertEquals(draft,lib.profiles().map{it.id})
        lib.applyGameOrder(request,listOf(0,2,1,3))
        assertEquals(listOf(0,1,2,3),lib.profiles().map(CruiseDeckOrder::rank))
        assertThrows(IllegalArgumentException::class.java){CruiseDeckOrder.publish(lib.profiles())}
    }

    @Test fun aRealDropCrossesTheCentreAndTheOriginalDeckIsRestoredAndVerified() {
        val lib=store()
        val s=prepared(lib)
        fun tick(t:Long,ids:List<Int>,selected:Int)=CruiseDeckOrder.next(s,frame(ids,t,selected),t,lib)
        assertNull(tick(1000,order,2))
        assertNull(tick(1340,order,2))
        val move=requireNotNull(tick(1640,order,2))
        val end=move.control.y+move.dragY*720
        val third=frame(order,1640).controls[1]
        assertEquals(third.y-58*.25,end,.01)
        val changed=listOf(2,3,0,1)
        assertNull(tick(3350,changed,3))
        val restore=requireNotNull(tick(3700,changed,3))
        assertEquals("plan_team_select",restore.purpose)
        assertEquals(102,restore.control.id)
        assertEquals(order,slots(lib))
        assertNull(tick(4020,changed,2))
        assertNull(tick(4300,changed,2))
        assertEquals("done",s.getString("status"))
        assertEquals(changed,slots(lib))
    }
    @Test fun aSnapBackRestoresSelectionWithoutDraggingAgain() {
        val lib=store()
        val s=prepared(lib)
        fun tick(t:Long,selected:Int)=CruiseDeckOrder.next(s,frame(order,t,selected),t,lib)
        tick(1200,2);tick(1600,2)
        assertEquals(CruiseDeckOrder.PURPOSE,tick(1850,2)?.purpose)
        assertNull(tick(4500,3))
        assertNull(tick(7900,3))
        assertEquals("plan_team_select",tick(8180,3)?.purpose)
        tick(9300,2);tick(9670,2)
        assertEquals("ended",s.optString("status"))
        assertTrue(s.optBoolean("orderInterrupted"))
        assertEquals(order,slots(lib))
    }

    @Test fun coldLobbyMayExposeTransientStageControlsWithoutOwningTheDeck() {
        for(reading in listOf(true,false)) {
            val lib=store()
            val state=prepared(lib)
            if(reading)state.put(CruiseDeckOrder.KEY,CruiseDeckOrder.read())
            fun tick(t:Long,gate:Boolean):CruiseBattle.Action? {
                val f=frame(order,t)
                if(gate) {
                    f.models(CruiseDeckOrder.PANEL).single().put("battle",true).put("start",9871)
                    f.raw.put("battle",JSONObject().put("active",true).put("controllerId",0))
                }
                return CruiseDeckOrder.next(state,f,t,lib)
            }
            for(t in listOf(900L,1000L,5000L,9130L)){
                assertNull(tick(t,true));assertEquals("running",state.getString("status"))
                assertFalse(state.has("pending"))
            }
            assertNull(tick(9810L,false))
            assertNull(tick(10100L,false))
            if(reading)assertEquals("done",state.getString("status"))
            else assertEquals(CruiseDeckOrder.PURPOSE,tick(10400L,false)?.purpose)
        }
    }

    @Test fun realTurnNeverPermitsTeamEditing() {
        val lib=store()
        val state=prepared(lib)
        val inBattle=frame(order,5510L)
        inBattle.raw.put("battle",JSONObject().put("active",true).put("controllerId",451)
            .put("round",1).put("turnKnown",true))
        assertNull(CruiseDeckOrder.next(state,inBattle,5510L,lib))
        assertEquals("ended",state.getString("status"))
        assertFalse(state.has("pending"))
    }
}
