package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseEventHandoffRetryTest {
    private val root="[Script]UIFrontCanvas/[Script]ChoiceEventController"
    // Shape and IDs from retained g186: the judgement paragraph exists, the
    // participant manager stays hidden, Skip/Judge are not interactive.
    private val event=90102101
    private val pack=1003
    private val instance=1394376
    private val pid=19322
    private val beforePath="$root/active/ScenarioField"
    private val afterPath="$root/active/[Script]ChoiceSection/[Rect]PersonalityDescriptionField/[Script]BehaviorPanel"
    private val afterInput=10_600L

    private fun frame(g:Long,at:Long,seen:Boolean=true,chars:String="new text",
                      swapped:Boolean=false,shown:Boolean=false,bad:String=""):CruiseFrame {
        val current=JSONObject().put("type","ChoiceEvent.ChoiceEventController")
            .put("instance",if(swapped)instance+1 else instance).put("root",JSONArray(root.split('/')))
            .put("event",event).put("mirrorPack",pack).put("active",true).put("eventType","COIN_EVENT")
            .put("participantsVisible",shown).put("participantsAlpha",if(shown)1.0 else 1.0)
            .put("participantCount",12).put("selectedPeople",0).put("canSelectPersonality",true)
            .put("judgementVisible",true).put("judgementReady",false).put("resultVisible",bad=="result")
        val models=JSONArray()
        val cs=mutableListOf<CruiseControl>()
        if(seen) {
            models.put(current)
            models.put(JSONObject().put("type","ChoiceEvent.ChoiceSectionUI")
                .put("judgement",JSONObject().put("visible",true).put("blocked",false).put("textVisible",true).put("text",chars)))
            models.put(JSONObject().put("type","ChoiceEvent.ChoiceConfirmButton")
                .put("opened",true).put("confirm",1391270))
            if(shown) for(i in 1..2) {
                models.put(JSONObject().put("type","ChoiceEvent.PersonalityChoiceButton").put("select",i)
                    .put("blocked",false).put("selected",false).put("success",if(i==2).94 else .22))
                cs+=CruiseControl(i,"$root/active/Participants/$i",emptyList(),20.0+i,30.0)
            } else cs+=CruiseControl(if(g<=183)1386714 else 1401338,if(g<=183)beforePath else afterPath,
                listOf(chars),600.0,420.0,"event_dialogue")
        }
        when(bad) {
            "tutorial" -> models.put(JSONObject().put("type","TutorialUIManager").put("blocksEvent",true))
            "reward" -> models.put(JSONObject().put("type","MirrorDungeonBattleRewardPopup"))
            "entry" -> models.put(JSONObject().put("type","MainUI.MirrorDungeonEntranceScrollUIPanel"))
            "dual" -> models.put(JSONObject(current.toString()).put("instance",instance+9))
        }
        val raw=JSONObject().put("status","observing").put("pid",pid).put("generation",g)
            .put("capturedElapsed",at).put("receivedElapsed",at).put("displayEpoch",if(bad=="epoch")2 else 1)
            .put("models",models).put("focused",true)
        if(bad=="manual")raw.put("lastUserInput",JSONObject().put("at",at))
        if(bad=="stale")raw.put("capturedElapsed",afterInput-1)
        return CruiseFrame(pid,g,at,3096,2064,cs,"scene-$g",raw)
    }

    private fun pending():Pair<JSONObject,JSONObject> {
        val s=JSONObject().put("status","running").put("inputEpochStartedAt",5_000L)
        assertNull(CruiseMirrorScenes.event(s,frame(182,10_100,chars="A"),10_100))
        val old=frame(183,10_300,chars="AB")
        val action=CruiseMirrorScenes.event(s,old,10_300)
        assertEquals(1386714,action?.control?.id)
        val p=JSONObject().put("id","preamble-before-down").put("pid",pid).put("displayEpoch",1)
            .put("createdAt",10_310L).put("generation",183).put("purpose",action!!.purpose)
            .put("path",action.control.path).put("control",action.control.id)
        s.put("pending",p)
        return s to p
    }

    private fun receipt(s:JSONObject,p:JSONObject,seen:Boolean=false,attempted:Boolean=false):Boolean {
        val r=JSONObject().put("id",p.getString("id")).put("reason","target_missing")
            .put("attempted",attempted).put("delivered",false).put("at",afterInput)
        s.put("lastInput",JSONObject(r.toString()).put("pid",pid).put("purpose",p.getString("purpose"))
            .put("generation",p.getInt("generation")).put("epoch",5_000L))
        val accepted=CruiseReceipts.retryNavigation(s,frame(184,afterInput,seen=seen),r,afterInput)
        assertTrue(CruiseReceipts.settle(s,r))
        return accepted
    }

    @Test fun sameOwnerAtReceiptStillUsesExisting250msPathAndMustNotReplayOldControl() {
        val (s,p)=pending()
        assertTrue(receipt(s,p,seen=true))
        assertEquals(afterInput+250,s.getLong("nextActionAt"))
        assertNull(CruiseMirrorScenes.event(s,frame(185,10_950,chars="J"),10_950))
        assertEquals(1401338,CruiseMirrorScenes.event(s,frame(186,11_450,chars="Judgement"),11_450)?.control?.id)
    }

    @Test fun sameOwnerReturningAfterMissingReceiptFrameReopensObservationEarlyAndStillNeedsTwoFrames() {
        val (s,p)=pending()
        assertTrue(receipt(s,p))
        assertEquals(afterInput+2_000,s.getLong("nextActionAt"))
        val after=frame(186,11_450,chars="Jud")
        assertTrue(CruiseEventHandoffRetry.reobserve(s,after,after.elapsed))
        assertEquals(11_450,s.getLong("nextActionAt"))
        assertNull(CruiseMirrorScenes.event(s,after,after.elapsed))
        assertNull(CruiseMirrorScenes.event(s,after,11_500))
        assertEquals(1401338,CruiseMirrorScenes.event(s,frame(187,11_950,chars="Judgement"),11_950)?.control?.id)
        assertNull(CruiseMirrorScenes.event(s,frame(188,12_450,shown=true),12_450))
        assertEquals(2,CruiseMirrorScenes.event(s,frame(189,12_950,shown=true),12_950)?.control?.id)
    }

    @Test fun negativeSurfacesAndDifferentOwnerNeverShortenTheGenericWait() {
        for(bad in listOf("tutorial","reward","entry","result","manual","epoch","stale","dual","wrongOwner","vanished")) {
            val (s,p)=pending()
            assertTrue(bad,receipt(s,p))
            val f=frame(186,11_450,seen=bad!="vanished",swapped=bad=="wrongOwner",bad=bad)
            assertFalse(bad,CruiseEventHandoffRetry.reobserve(s,f,f.elapsed))
            assertEquals(bad,afterInput+2_000,s.getLong("nextActionAt"))
            assertFalse(bad,s.has("pending"))
        }
    }

    @Test fun attemptedOrConflictingReceiptAndReplacedCooldownAreNeverRearmed() {
        val (s,p)=pending()
        assertFalse(receipt(s,p,attempted=true))
        assertFalse(CruiseEventHandoffRetry.reobserve(s,frame(186,11_450),11_450))
        for(kind in listOf("receipt","generation","clock","rewardTx")) {
            val (state,old)=pending()
            assertTrue(receipt(state,old))
            val last=state.getJSONObject("lastInput")
            when(kind) {
                "receipt" -> last.put("delivered",true)
                "generation" -> last.put("generation",190)
                "clock" -> state.put("nextActionAt",15_000L)
                "rewardTx" -> state.put("mirrorRewardTx",JSONObject())
            }
            assertFalse(kind,CruiseEventHandoffRetry.reobserve(state,frame(186,11_450),11_450))
        }
    }
}
