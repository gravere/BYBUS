package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise262Test {
    @Test fun openingBuffConfirmationRemainsOwnedByItsBudgetReconciler() {
        val p=JSONObject().put("type","MainUI.TextOkUIPopup").put("confirm",1).put("cancel",2)
            .put("hasConfirmAction",true).put("confirmReachable",true).put("cancelReachable",true)
        val owner=JSONObject().put("type","MirrorDungeonStartBuffCardUIPanel").put("purchaseConfirm",1)
        assertFalse(CruisePopups.next(JSONObject(),frame(p,owner),1000).handled)
    }
    private fun frame(vararg models:JSONObject,at:Long=1000,controls:List<CruiseControl> = (1..12).map{
        CruiseControl(it,"UI/$it",emptyList(),100.0,100.0)}) =
        CruiseFrame(9,1,at,1200,800,controls,"same-ui-epoch",JSONObject().put("models",JSONArray(models.toList())))

    @Test fun largeMirrorRostersConvergeToSixForBothDailyTasksAndKeepsMirrorReserves() {
        for(size in listOf(7,12))for(kind in listOf("exp","thread","mirror"))for(missingLabel in listOf(false,true)) {
            val team=CruiseSinners.set(JSONObject().put("team_number",1),(0 until size).toList())
            val state=JSONObject().put("status","running").put("teamSnapshot",team)
            val people=(0..11).map {i->JSONObject().put("type","MainUI.FormationPersonalityUI").put("hasData",true)
                .put("identity",10101+i*100).put("selected",i<size).put("blocked",false).put("order",i+1).put("select",i+1)}
            val panel=JSONObject().put("type","MainUI.FormationUIPanel").put("maximum",if(kind=="mirror")12 else 6)
                .put("activeMaximum",if(kind=="mirror")7 else 6).put("dailyKind",kind).put("dataSelectedCount",size)
                .put("canStart",kind=="mirror")
            if(!missingLabel||kind=="mirror")panel.put("selectedCount",size)
            val f=frame(*(people+panel+JSONObject().put("type","MainUI.FormationUIDeckToggle").put("index",0).put("selected",true)).toTypedArray())
            if(kind=="mirror")assertTrue(CruiseFormation.ready(state,f,panel)) else {
                assertFalse(CruiseFormation.ready(state,f,panel))
                for(count in size downTo 7) {
                    panel.put("dataSelectedCount",count)
                    if(!missingLabel)panel.put("selectedCount",count)
                    val step=1000L+(size-count)*1000
                    assertEquals(count,CruiseFormation.select(state,f.copy(elapsed=step),panel,step)?.control?.id)
                    people[count-1].put("selected",false)
                }
                panel.put("selectedCount",6).put("dataSelectedCount",6).put("canStart",true)
                assertTrue(CruiseFormation.ready(state,f.copy(elapsed=9000),panel))
                assertEquals(size,CruiseSinners.order(team)!!.size) // Saved roster remains intact.
            }
        }
    }

    @Test fun realGiftPopupClosesOnFreshFrameEvenWhenUiEpochDoesNotChange() {
        val p=JSONObject().put("type","MainUI.EgoGiftPopup").put("instance",5).put("acquired",true)
            .put("index",0).put("name","测试饰品").put("close",3)
        val s=JSONObject().put("status","running")
        assertNull(CruiseMirrorScenes.giftNotice(s,frame(p),1000))
        assertEquals(3,CruiseMirrorScenes.giftNotice(s,frame(p,at=2500),2500)?.control?.id)
    }

    @Test fun topNetworkErrorRetriesOverUnderlyingDialogsAndStaleSpinner() {
        val p=JSONObject().put("type","MainUI.TextOkUIPopup").put("instance",4).put("confirm",1)
            .put("hasConfirmAction",true).put("confirmReachable",false).put("cancelReachable",false)
        val n=JSONObject().put("type","NetworkingUI").put("instance",9).put("errorActive",true).put("connecting",true)
            .put("retry",2).put("retryReachable",true).put("update",3).put("updateReachable",false)
        val s=JSONObject().put("status","running")
        val action=CruisePopups.next(s,frame(p,n),1000).action!!
        assertEquals(CruisePopups.RECONNECT,action.purpose);assertEquals(2,action.control.id)
        assertEquals("running",s.getString("status"))
        n.put("retryReachable",false)
        assertNull(CruisePopups.next(JSONObject(),frame(p,n),1000).action)
    }

    @Test fun topInformationClosesBeforeUnderlyingUnknownDialogAndMayCancelUnrelatedPopup() {
        val behind=JSONObject().put("type","MainUI.TextOkUIPopup").put("confirm",1).put("hasConfirmAction",true)
            .put("confirmReachable",false).put("cancelReachable",false)
        val front=JSONObject().put("type","MainUI.AlarmUIPopup").put("confirm",2).put("confirmReachable",true)
        assertEquals(2,CruisePopups.next(JSONObject(),frame(behind,front),1000).action?.control?.id)
        behind.put("cancel",3).put("cancelReachable",true)
        assertEquals(3,CruisePopups.next(JSONObject(),frame(behind),1000).action?.control?.id)
        behind.remove("cancel");behind.put("cancelReachable",false).put("confirmReachable",true)
        assertNull(CruisePopups.next(JSONObject(),frame(behind),1000).action) // Unknown confirmation isn't consent.
    }

    @Test fun recoveryUnwindsGachaDetailsDespiteAliveBottomMenuAndNoLearnedRoute() {
        val controls=listOf(CruiseControl(1,"UI/Gacha/Preview/Button_Close",emptyList(),100.0,100.0),
            CruiseControl(2,"UI/[Script]LowerMenuButtonSlot (2)",emptyList(),200.0,200.0))
        val f=frame(controls=controls)
        val s=JSONObject().put("status","running").put("plan",CruisePlanSettings(mirror=true).plan().json())
        assertTrue(CruiseResume.begin(s,f,null,1000))
        CruiseResume.next(s,f,1000)
        assertEquals(1,CruiseResume.next(s,f.copy(elapsed=2500),2500)?.control?.id)
        assertEquals("recovering",s.getString("status"))
        assertFalse(CruiseNavigation.reversible("UI/Gacha/[Button]Purchase"))
    }

    @Test fun blockedUnderlyingTaskClosesForegroundPageInsteadOfReturningSameTaskAgain() {
        val p=JSONObject().put("type","Dungeon.Mirror.MirrorDungeonUIManager").put("running",true)
        val controls=listOf(CruiseControl(1,"UI/PersonalityDetail/Button_Close",emptyList(),100.0,100.0))
        val f=frame(p,controls=controls)
        val s=JSONObject().put("status","running").put("plan",CruisePlanSettings(mirror=true).plan().json())
            .put("blockedNavigation",JSONObject().put("pid",9).put("scene",f.scene))
        CruiseResume.begin(s,f,null,1000);CruiseResume.next(s,f,1000)
        assertEquals(1,CruiseResume.next(s,f.copy(elapsed=2500),2500)?.control?.id)
    }
}
