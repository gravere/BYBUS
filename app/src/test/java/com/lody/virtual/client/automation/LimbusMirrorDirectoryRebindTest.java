package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

/** Typed models and receipts moved through real PID/epoch boundaries, never Unity input. */
public final class LimbusMirrorDirectoryRebindTest {
    private static final String STAGE=LimbusMirrorDirectoryEvidence.STAGE_TAB, REFRESH=LimbusMirrorDirectoryEvidence.REFRESH;
    private static final String BANNER="[Canvas]RatioMainUI/[Rect]PresenterRoot/[UIPresenter]StageUIPresenter_a1c5-5_Renewal(Clone)/"
            +"[Rect]Active/[Script]PartAndChapterSelectionUIPanel/[Rect]Active/[Rect]Left/[Rect]MirrorDungeonBanner"
            +"/[Button]EnterMirrorDungeon/[Rect]Items/[Button]DungeonBanner";
    private static final String ROOT="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/";
    private static final String CONFIRM=ROOT+"[Rect]CheckPopup/PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter";
    private static final int STAGE_ID=-3216, BANNER_ID=-283976;

    private static final class Fixture {
        private final JSONObject task=new JSONObject(),frame=new JSONObject(),anchor=new JSONObject(),visits=new JSONObject();
        Fixture() throws Exception {
            anchor.put("pid",11).put("battle",100).put("battleActive",true).put("step",0).put("completed",0)
                    .put("mirrorRun","0:-1:1004:false:false").put("visited",visits);
            task.put("id","paused-md").put("status","recovering").put("planStep",0).put("completedInStep",0)
                    .put("plan",new JSONObject().put("steps",new JSONArray().put(new JSONObject().put("job","Mirror").put("count",1))))
                    .put("battleRejoin",anchor);
            journal(12,2337000000L,178,185);
            JSONObject stage=new JSONObject().put("type","MainUI.LowerMenuButtonSlot").put("instance",STAGE_ID)
                    .put("navigationPhase","Stage").put("navigationSelected",false);
            JSONObject lobby=new JSONObject().put("type","MainUI.LowerMenuButtonSlot").put("instance",-2996)
                    .put("navigationPhase","Lobby").put("navigationSelected",true);
            JSONObject save=new JSONObject().put("type","Cruise.MirrorSave").put("theme",0).put("floors",0)
                    .put("running",false).put("cleared",false).put("ended",false).put("dungeon",-2);
            frame.put("models",new JSONArray().put(stage).put(lobby).put(save))
                    .put("controls",new JSONArray().put(new JSONObject().put("id",STAGE_ID).put("enabled",true)
                        .put("located",true).put("centered",true).put("navigationReachable",true).put("path",new JSONArray(STAGE.split("/")))))
                    .put("navigationSchema",1).put("displayEpoch",1).put("focused",true);
            login(25,2341610504L);
        }
        void journal(int pid,long epoch,long gen,long opened)throws Exception {
            JSONObject j=new JSONObject().put("task","paused-md").put("run","0:-1:1004:false:false")
                    .put("pid",pid).put("epoch",epoch).put("display",1).put("stage",STAGE_ID).put("generation",gen);
            visits.put("refresh:"+pid+":"+STAGE,gen);
            if(opened>0) {
                visits.put("refresh:"+pid+":"+BANNER,opened);
                j.put("opened",BANNER_ID).put("openGeneration",opened);
            }
            anchor.put("directoryRefresh",j);
        }
        void login(int pid,long epoch)throws Exception {
            // Paused load waits can move resumeStartedAt past the delivered title
            // receipt. The guest input epoch and producer generation are stable.
            task.put("inputEpochStartedAt",epoch).put("loginPid",pid).put("loginAttempts",1)
                    .put("loginGeneration",150).put("loginDeliveredAt",epoch+420).put("resumeStartedAt",epoch+11_635);
            task.put("lastInput",new JSONObject().put("purpose","plan_login").put("reason","delivered")
                    .put("pid",pid).put("epoch",epoch).put("generation",150).put("at",epoch+558)
                    .put("attempted",true).put("delivered",true));
            frame.put("pid",pid).put("generation",226).put("capturedElapsed",epoch+57_183);
        }
        boolean stages(){return LimbusMirrorDirectoryEvidence.refresh(task,frame,STAGE_ID,STAGE,false);}
    }

    @Test public void observedLegacyLoginCanOnlyStartAFreshStageBrowse() throws Exception {
        Fixture f=new Fixture();
        assertTrue(f.stages());
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(f.task,f.frame,STAGE_ID,STAGE,true));
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(f.task,f.frame,BANNER_ID,BANNER,false));
        assertFalse(LimbusMirrorDirectoryEvidence.matches(f.task,f.frame,-35138,ROOT+"button_enter"));
        assertFalse(LimbusMirrorDirectoryEvidence.matches(f.task,f.frame,-35139,CONFIRM));
    }

    @Test public void wrongOrStaleCurrentTitleWitnessCannotUnlockStage() throws Exception {
        for(String field:new String[]{"attempted","delivered","reason","epoch","pid","generation","at","purpose"}) {
            Fixture f=new Fixture();f.task.getJSONObject("lastInput").remove(field);assertFalse(field,f.stages());
        }
        for(String field:new String[]{"loginPid","loginGeneration","loginDeliveredAt","loginAttempts"}) {
            Fixture f=new Fixture();f.task.remove(field);assertFalse(field,f.stages());
        }
        Fixture f=new Fixture();long at=f.task.getJSONObject("lastInput").getLong("at");
        f.frame.put("capturedElapsed",at+240_001);assertTrue(f.stages());
        f.task.put("resumeStartedAt",at+240_001);assertFalse(f.stages());
        f.frame.put("capturedElapsed",at);assertFalse(f.stages());
    }

    @Test public void unrelatedControlPendingSupplyOrLateManualInputAlwaysBlock() throws Exception {
        Fixture f=new Fixture();f.visits.put("12:"+CONFIRM,191);assertFalse(f.stages());
        f.visits.remove("12:"+CONFIRM);f.task.put("supplyState",new JSONObject());assertFalse(f.stages());
        f.task.remove("supplyState");f.frame.put("lastUserInput",new JSONObject().put("at",2341616300L));
        assertFalse(f.stages());
    }

    @Test public void laterRelaunchUsesOnlyTheNewBannerProofAndStageOnlyRelaunchIsAlsoReadOnly() throws Exception {
        Fixture f=new Fixture();long epoch=2341610504L;
        f.journal(25,epoch,231,239);
        JSONObject p=new JSONObject().put("task","paused-md").put("id","banner").put("purpose",REFRESH).put("pid",25)
                .put("generation",239).put("createdAt",epoch+58000).put("control",BANNER_ID).put("path",BANNER);
        JSONObject r=new JSONObject().put("id","banner").put("at",epoch+58120).put("attempted",true).put("delivered",true);
        LimbusMirrorDirectoryEvidence.recordBrowseReceipt(f.task,p,r);
        assertTrue(f.anchor.getJSONObject("directoryRefresh").has("bannerReceipt"));
        f.login(30,epoch+100_000L);assertTrue(f.stages());
        JSONObject j=f.anchor.getJSONObject("directoryRefresh");
        j.put("bannerReceipt","bad-record");assertFalse(f.stages());
        j.remove("bannerReceipt");assertTrue(f.stages());
        f.journal(30,epoch+100_000L,230,0);
        f.login(35,epoch+180_000L);assertTrue(f.stages());
        assertFalse(LimbusMirrorDirectoryEvidence.refresh(f.task,f.frame,STAGE_ID,STAGE,true));
    }
}
