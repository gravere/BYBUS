package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseEventPersonPickTimingTest {
    private val root="[Script]UIFrontCanvas/[Script]ChoiceEventController"
    private fun frame(gen:Long, shown:Boolean=false, selected:Int=0, settle:Boolean=false, field:Boolean=true,
                      label:String="Who?", alpha:Double=if(shown)1.0 else 0.0, count:Int=2,
                      clock:Long=10_000+gen*150, owner:Int=44, best:Int=2):CruiseFrame {
        val controller=JSONObject().put("type","ChoiceEvent.ChoiceEventController").put("instance",owner)
            .put("root",JSONArray(root.split('/'))).put("active",true).put("event",1001).put("mirrorPack",1200)
            .put("eventType","COIN_EVENT").put("judgementVisible",field).put("participantsVisible",shown)
            .put("participantsAlpha",alpha).put("participantCount",count).put("selectedPeople",selected)
            .put("judgementReady",settle).put("canSelectPersonality",!settle).put("resultVisible",false)
        val models=JSONArray().put(controller)
        fun control(id:Int,path:String,role:String="")=CruiseControl(id,"$root/$path",listOf(label),20.0,30.0,role)
        val controls=mutableListOf(control(8,"active/Story","event_dialogue"),
            control(4,"active/[Script]SkipButton/[Button]ButtonPanel"))
        for(i in 1..2) {
            models.put(JSONObject().put("type","ChoiceEvent.PersonalityChoiceButton").put("select",i)
                .put("blocked",false).put("selected",i==2 && selected>0).put("success",if(i==best).85 else .4))
            controls+=control(i,"active/Participants/Portrait$i")
        }
        if(settle) {
            controls+=control(9,"active/Judge")
            models.put(JSONObject().put("type","ChoiceEvent.ChoiceConfirmButton").put("opened",true).put("confirm",9))
        }
        val raw=JSONObject().put("models",models).put("status","observing").put("pid",17).put("generation",gen)
            .put("receivedElapsed",clock).put("capturedElapsed",clock).put("focused",true)
        return CruiseFrame(17,gen,clock,1200,800,controls,"event",raw)
    }
    private fun tick(s:JSONObject,f:CruiseFrame,at:Long=f.elapsed,rules:List<CruisePackEventChoice> = emptyList())=
        CruiseMirrorScenes.event(s,f,at,rules)?.control?.id

    @Test fun changingNarrationDoesNotResetProofAndTheWholeTypedPathAdvances() {
        val s=JSONObject()
        assertNull(tick(s,frame(1,label="W",field=false)))
        assertEquals(4,tick(s,frame(2,label="Who",field=false)))
        assertNull(tick(s,frame(3,label="Who?",field=false).copy(scene="different pooled paths")))
        assertNull(tick(s,frame(4,true,label="A")))
        assertEquals(2,tick(s,frame(5,true,label="Another")))
        assertNull(tick(s,frame(6,true,label="Another label").copy(scene="changing layout")))
        assertNull(tick(s,frame(7,true,1,true,label="R")))
        assertEquals(9,tick(s,frame(8,true,1,true,label="Roll?")))
        assertNull(tick(s,frame(9,true,1,true).copy(scene="another layout")))
    }

    @Test fun changingOrFadingTypedManagerCannotClickCachedPortraits() {
        val s=JSONObject()
        assertNull(tick(s,frame(1,true,alpha=.3)))
        assertNull(tick(s,frame(2,true,alpha=.4)))
        assertNull(tick(s,frame(3,true,alpha=0.0,count=2)))
        assertNull(tick(s,frame(4,true,alpha=0.0,count=2)))
        // Completely transparent, zero in-use and no selection: only open the narrative.
        assertNull(tick(s,frame(5,true,alpha=0.0,count=0)))
        assertEquals(4,tick(s,frame(6,true,alpha=0.0,count=0)))
        val hiddenSelected=JSONObject()
        assertNull(tick(hiddenSelected,frame(7,false,1,true)))
        assertNull(tick(hiddenSelected,frame(8,false,1,true)))
    }

    @Test fun replayedStaleAndWrongOwnerFramesCannotMakeASelectablePair() {
        val s=JSONObject()
        val first=frame(1,true)
        assertNull(tick(s,first))
        assertNull(tick(s,first,first.elapsed+1600))
        val replayCapture=frame(2,true,clock=first.elapsed)
        assertNull(tick(s,replayCapture,replayCapture.elapsed+50))
        assertNull(tick(s,frame(3,true,owner=77)))
        assertNull(tick(s,frame(4,true,owner=77,best=1)))
        val last=frame(5,true,owner=77,best=1)
        assertNull(tick(s,last,last.elapsed+3000)) // not fresh even if generation increased
        assertNull(tick(s,frame(6,true,owner=77,best=1)))
        assertEquals(1,tick(s,frame(7,true,owner=77,best=1)))
    }

    @Test fun pendingTouchLossOfFocusAndUserInterventionCannotCarryAPreviousProof() {
        for(reason in listOf("pending","touchActive","displayTransition","focus","manual","staleReceipt")) {
            val s=JSONObject()
            assertNull(tick(s,frame(1,true)))
            val middle=frame(2,true)
            when(reason) {
                "pending"->s.put("pending",JSONObject())
                "focus"->middle.raw.put("focused",false)
                "manual"->middle.raw.put("lastUserInput",JSONObject().put("at",middle.elapsed))
                "staleReceipt"->s.put("lastInput",JSONObject().put("pid",17).put("epoch",0).put("delivered",true)
                    .put("generation",middle.generation).put("at",middle.elapsed))
                else->middle.raw.put(reason,true)
            }
            assertNull(reason,tick(s,middle))
            s.remove("pending");s.remove("lastInput")
            assertNull(reason,tick(s,frame(3,true)))
            assertEquals(reason,2,tick(s,frame(4,true)))
        }
    }

    @Test fun foreignTargetsAreNeverTakenForThePopupsButtons() {
        for(stage in listOf("open","select","roll")) {
            val s=JSONObject()
            for(g in 1L..3L) {
                val f=frame(g,stage!="open",if(stage=="roll")1 else 0,stage=="roll")
                val controls=f.controls.map { c->if(stage=="open"&&c.id in setOf(4,8) ||
                    stage=="select"&&c.id in 1..2 || stage=="roll"&&c.id==9)c.copy(path="Foreign/"+c.path.substringAfterLast('/')) else c }
                assertNull(stage,tick(s,f.copy(controls=controls)))
            }
        }
    }

    @Test fun tutorialRewardAndConfiguredBranchesDoNotUseThePreambleShortcut() {
        for(mode in listOf("tutorial","result","configured")) {
            val s=JSONObject()
            for(g in 1L..3L) {
                val f=frame(g,field=false)
                val models=f.raw.getJSONArray("models")
                if(mode=="tutorial")models.put(JSONObject().put("type","TutorialUIManager").put("blocksEvent",true))
                if(mode=="result")models.getJSONObject(0).put("resultVisible",true)
                val rules=if(mode=="configured")listOf(CruisePackEventChoice(1200,1001,"Configured choice")) else emptyList()
                val action=tick(s,f,rules=rules)
                // Existing branch flow may advance its own plain story before options
                // appear. It must not use the new picker path or touch a portrait.
                if(mode=="configured") {
                    assertTrue(action==null || action==4)
                    assertFalse(s.optJSONObject("planNavigation")?.has("pickerOwner")==true)
                } else assertNull(mode,action)
            }
        }
    }

    @Test fun changingBestCannotIssueASecondTapBeforeTheFirstSelectionIsObserved() {
        val s=JSONObject()
        assertNull(tick(s,frame(1,true,best=1)))
        assertEquals(1,tick(s,frame(2,true,best=1)))
        assertNull(tick(s,frame(3,true,best=2)))
        assertNull(tick(s,frame(4,true,best=2)))
        assertNull(tick(s,frame(5,true,1,true)))
        assertEquals(9,tick(s,frame(6,true,1,true)))
    }

    @Test fun anInterveningTutorialOrAmbiguousOwnerInvalidatesTheFirstCapture() {
        for(tutorial in listOf(true,false)) {
            val s=JSONObject()
            assertNull(tick(s,frame(1,true)))
            val mid=frame(2,true)
            val models=mid.raw.getJSONArray("models")
            models.put(if(tutorial)JSONObject().put("type","TutorialUIManager").put("blocksEvent",true)
                else JSONObject(models.getJSONObject(0).toString()).put("instance",55))
            assertNull(tick(s,mid))
            assertNull(tick(s,frame(3,true)))
            assertEquals(2,tick(s,frame(4,true)))
        }
    }

    @Test fun unlocatedPortraitCannotDisplaceTheVisibleBestCandidate() {
        val s=JSONObject()
        fun withoutBest(gen:Long):CruiseFrame {
            val f=frame(gen,true)
            return f.copy(controls=f.controls.filter{it.id!=2})
        }
        assertNull(tick(s,withoutBest(1)))
        assertEquals(1,tick(s,withoutBest(2)))
    }
    @Test fun missedPickerOpeningCanReobserveEarlyButNeedsTwoNewFrames() {
        for(mode in listOf("same","foreign","portrait","attempted","delivered","manual","handoff","result")) {
            val s=JSONObject()
            val open=frame(2,shown=mode=="portrait")
            assertNull(tick(s,frame(1,shown=mode=="portrait")))
            val id=if(mode=="portrait")2 else 4
            assertEquals(id,tick(s,open))
            val path=open.controls.single{it.id==id}.path
            s.put("pending",JSONObject().put("id","sent").put("purpose","plan_navigate").put("path",path)
                .put("control",id).put("pid",17).put("generation",2).put("createdAt",open.elapsed))
            val rejected=JSONObject().put("id","sent").put("reason","target_missing")
                .put("attempted",mode=="attempted").put("delivered",mode=="delivered")
            val latest=frame(3,shown=mode=="portrait",owner=if(mode=="foreign")55 else 44)
            if(mode=="manual")latest.raw.put("lastUserInput",JSONObject().put("at",latest.elapsed))
            if(mode=="handoff")latest.raw.put("displayTransition",true)
            if(mode=="result")latest.raw.getJSONArray("models").getJSONObject(0).put("resultVisible",true)
            if(mode in setOf("attempted","delivered","manual")) {
                assertFalse(mode,CruiseReceipts.retryNavigation(s,latest,rejected,latest.elapsed))
                continue
            }
            assertTrue(mode,CruiseReceipts.retryNavigation(s,latest,rejected,latest.elapsed))
            assertEquals(mode,latest.elapsed+if(mode=="same")250 else 2000,s.optLong("nextActionAt"))
            assertTrue(CruiseReceipts.settle(s,rejected))
            if(mode=="same") {
                assertNull(tick(s,frame(5)))
                assertEquals(4,tick(s,frame(6)))
            }
        }
    }

}
