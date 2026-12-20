package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** Shared host/guest check, re-run against the target hit-test frame before DOWN. */
public final class LimbusMirrorDirectoryEvidence {
    public static final String PURPOSE = "recover_mirror_directory";
    private static final String ENTRANCE = "MainUI.MirrorDungeonEntranceScrollUIPanel";
    private static final String CHECK = "[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/";
    private static final String REVIEW = CHECK + "button_enter";
    private static final String CONFIRM = CHECK + "[Rect]CheckPopup/PanelGroup/PopupBase/Container/[Script]ReEntryPanel/[Button]ConfirmReEnter";

    static final String BACK = CHECK + "[Button]Back";
    public static final String REFRESH = "recover_mirror_browse";
    public static final String STAGE_TAB = "[Canvas]RatioMainUI/[Rect]PanelRoot/Prefab_LowerControlUIPanel(Clone)/[Rect]Pivot/[Rect]Buttons/"
            + "Prefab_LowerControlUIPanelButtonView_Legacy(Clone)/[Layout]LobbyButtons/[Script]LowerMenuButtonSlot (2)";
    private static final String BANNER_SUFFIX = "/[Button]EnterMirrorDungeon/[Rect]Items/[Button]DungeonBanner";
    private static final String LEGACY_BANNER =
            "[Canvas]RatioMainUI/[Rect]PresenterRoot/[UIPresenter]StageUIPresenter_a1c5-5_Renewal(Clone)/"
            + "[Rect]Active/[Script]PartAndChapterSelectionUIPanel/[Rect]Active/[Rect]Left/[Rect]MirrorDungeonBanner"
            + BANNER_SUFFIX;

    private LimbusMirrorDirectoryEvidence() {}

    /** Read-only route to the directory, never a tile/Enter. An empty listing
     * can authorize a reversible view change, not prove custody of an old run. */
    public static boolean refresh(JSONObject task, JSONObject frame, int id, String path, boolean dispatch) {
        final boolean back=BACK.equals(path),tab=STAGE_TAB.equals(path);
        if(path==null || (!back && !tab && !path.endsWith(BANNER_SUFFIX)))return false;
        if(task==null || frame==null || id==0 || !"recovering".equals(task.optString("status"))
                || task.optBoolean("smartOnly") || frame.optInt("navigationSchema")!=1
                || frame.optBoolean("truncated") || frame.optBoolean("touchActive") || frame.optBoolean("displayTransition")
                || !(frame.optBoolean("focused")||frame.optBoolean("privateDisplay")))return false;
        JSONObject a=task.optJSONObject("battleRejoin"),plan=task.optJSONObject("plan");
        int step=number(task,"planStep",-1),done=number(task,"completedInStep",-1);
        JSONArray steps=plan==null?null:plan.optJSONArray("steps");
        JSONObject job=steps==null?null:steps.optJSONObject(step);
        if(job==null || !"Mirror".equals(job.optString("job")) || done<0 || done>=number(job,"count",0)
                || a==null || !a.optBoolean("battleActive") || a.optInt("battle")==0 || a.optInt("pid")<=0
                || a.optString("mirrorRun").isEmpty() || step!=number(a,"step",-1) || done!=number(a,"completed",-1)
                || task.optString("id").isEmpty())return false;
        for(String key:new String[]{"planTransaction","existingMirrorTx","mirrorRewardTx","mirrorEarlyExit","supplyState","supplyTransaction",
                "dailySkipTx","shopTransaction","observationTx","startBuffConfirm","themeRefreshTx","packObservationTx",
                "failedMirror","expectedBattleEntry","mirrorRewardReviewRestart"})if(task.has(key))return false;
        JSONObject user=frame.optJSONObject("lastUserInput"),battle=frame.optJSONObject("battle");
        if(user!=null && user.optLong("at")>Math.max(a.optLong("lastInputAt"),task.optLong("resumeTouchAt"))
                || battle!=null && (battle.optBoolean("active")||battle.optInt("egoAnimation")!=0
                ||battle.optBoolean("outroPlaying")||battle.optBoolean("outroTouch")))return false;
        JSONArray models=frame.optJSONArray("models"), cs=frame.optJSONArray("controls");
        if(models==null||cs==null)return false;
        JSONObject panel=null,global=null,stage=null,lobby=null;
        for(int i=0;i<models.length();i++) {
            JSONObject m=models.optJSONObject(i); if(m==null)continue;
            String t=m.optString("type");
            if(ENTRANCE.equals(t)){if(panel!=null)return false;panel=m;}
            else if("Cruise.MirrorSave".equals(t)){if(global!=null)return false;global=m;}
            else if("MainUI.LowerMenuButtonSlot".equals(t)){
                String phase=m.optString("navigationPhase");
                if("Stage".equals(phase)){if(stage!=null)return false;stage=m;}
                else if("Lobby".equals(phase)){if(lobby!=null)return false;lobby=m;}
            } else if(t.contains("Popup")||t.contains("PopUp")||t.contains("FormationUIPanel")||t.contains("MirrorDungeonUIManager")
                    ||protectedPanel(t)||"ChoiceEvent.ChoiceEventController".equals(t)&&m.optBoolean("active"))return false;
        }
        int pid=number(frame,"pid",0);long gen=frame.optLong("generation",-1),epoch=task.optLong("inputEpochStartedAt",-1);
        if(stage==null||pid<=0||gen<1||epoch<=0)return false;
        if(tab) {
            if(lobby==null||!Boolean.TRUE.equals(lobby.opt("navigationSelected"))||
                    !Boolean.FALSE.equals(stage.opt("navigationSelected"))||number(stage,"instance",0)!=id||
                    number(lobby,"instance",0)==0||number(lobby,"instance",0)==id)return false;
        } else if(!Boolean.TRUE.equals(stage.opt("navigationSelected")))return false;
        JSONObject j=a.optJSONObject("directoryRefresh");
        final boolean rebound=j!=null&&tab&&!dispatch&&canRebindStageTab(task,frame,a,j,pid,epoch);
        if(j!=null && !rebound && (!task.optString("id").equals(j.optString("task"))||pid!=j.optInt("pid")
                ||epoch!=j.optLong("epoch")||frame.optLong("displayEpoch",-1)!=j.optLong("display",-2)
                ||!j.optString("run").equals(a.optString("mirrorRun"))))return false;
        if(tab) {
            // Returning to the verified Stage view from Glass Window is not
            // entering a dungeon, irrespective of the currently empty save.
            if(panel!=null||!emptyListing(global)||(dispatch ?
                    j==null||id!=number(j,"stage",0)||j.has("back")||gen<j.optLong("generation")||j.has("opened") : j!=null&&!rebound))return false;
        } else if(back) {
            if(panel==null||number(panel,"instance",0)==0||!emptyListing(panel)||!emptyListing(global)||
                    panel.optInt("entryConfirm")!=0||panel.optInt("entryCancel")!=0||panel.optInt("resumeConfirm")!=0||
                    panel.optInt("resumeCancel")!=0||panel.has("existingDirectory")|| (dispatch ?
                    j==null||id!=j.optInt("back")||gen<j.optLong("generation")||j.has("opened") : j!=null))return false;
        } else {
            JSONObject last=task.optJSONObject("lastInput");
            if(j==null||global==null||(!emptyListing(global)&&!a.optString("mirrorRun").equals(run(global))&&
                    !(number(j,"stage",0)!=0&&stageNoRunPlaceholder(global)))||
                    ((number(j,"back",0)!=0)==(number(j,"stage",0)!=0))||
                    panel!=null||last==null||!REFRESH.equals(last.optString("purpose"))||
                    !Boolean.TRUE.equals(last.opt("attempted"))||!Boolean.TRUE.equals(last.opt("delivered"))||
                    last.optInt("pid")!=pid||last.optLong("epoch")!=epoch||last.optLong("generation")!=j.optLong("generation")||
                    gen<=j.optLong("generation")||frame.optLong("capturedElapsed",0)<=last.optLong("at",0)||
                    (dispatch ? id!=number(j,"opened",0) : j.has("opened")))return false;
        }
        int count=0,routes=0;
        for(int i=0;i<cs.length();i++) {
            JSONObject c=cs.optJSONObject(i); if(c==null)continue;
            String text=path(c.optJSONArray("path"));
            if(text.startsWith(CHECK+"[Rect]CheckPopup/")||!back&&text.startsWith(CHECK)||
                    tab&&text.contains("/[Rect]PopupRoot/"))return false;
            boolean route="MirrorDirectory".equals(c.optString("navigationStageRoute")); if(route)++routes;
            if(c.optInt("id")==id) {
                if(!text.equals(path)||!Boolean.TRUE.equals(c.opt("enabled"))||!Boolean.TRUE.equals(c.opt("located"))
                        ||!Boolean.TRUE.equals(c.opt("centered"))||!Boolean.TRUE.equals(c.opt("navigationReachable"))
                        ||!back&&!tab&&!route)return false;
                ++count;
            }
        }
        return count==1&&(back||(tab?routes==0:routes==1));
    }
    private static boolean canRebindStageTab(JSONObject task,JSONObject frame,JSONObject anchor,JSONObject journal,int pid,long epoch) {
        // A previous process may have opened only the Stage tab, or completed the
        // two-step *read* of the directory. An explicitly restarted session may
        // read the exact Stage tab afresh, never inherit Enter/confirm authority.
        int oldPid=number(journal,"pid",0);long oldEpoch=exactLong(journal,"epoch"),oldGen=exactLong(journal,"generation");
        JSONObject visits=anchor.optJSONObject("visited");
        final String visitPrefix="refresh:"+oldPid+":";
        if(oldPid<=0||oldPid==pid||oldEpoch<=0||epoch<=oldEpoch||oldGen<=0||
                !task.optString("id").equals(journal.optString("task"))||
                !anchor.optString("mirrorRun").equals(journal.optString("run"))||
                number(journal,"stage",0)==0||journal.has("back")||visits==null||visits.length()>8||
                exactLong(visits,visitPrefix+STAGE_TAB)!=oldGen||task.has("pending")||task.has("unconfirmedInput")||
                anchor.has("uncertain")||anchor.has("startCheck"))return false;
        final boolean stageOnly=!journal.has("opened")&&!journal.has("openGeneration");
        final int opened=number(journal,"opened",0);
        final long openGen=exactLong(journal,"openGeneration");
        if(!stageOnly&&(opened==0||opened==number(journal,"stage",0)||openGen<=oldGen))return false;
        if(stageOnly&&journal.has("bannerReceipt"))return false;
        int oldVisits=0,bannerVisits=0;
        String verifiedBannerPath=null;
        for(java.util.Iterator<String> keys=visits.keys();keys.hasNext();) {
            String key=keys.next();
            // No actual review/confirmation or other non-browse visit may have
            // happened. Entries from older browse-only attempts remain bounded.
            if(!key.startsWith("refresh:"))return false;
            int edge=key.indexOf(':',8);
            if(edge<=8||!key.substring(8,edge).matches("[1-9][0-9]{0,9}"))return false;
            String path=key.substring(edge+1);
            boolean banner=path.startsWith("[Canvas]RatioMainUI/")&&path.endsWith(BANNER_SUFFIX);
            if((!STAGE_TAB.equals(path)&&!BACK.equals(path)&&!banner)||exactLong(visits,key)<=0)return false;
            if(key.startsWith(visitPrefix)) {
                ++oldVisits;
                if(banner&&exactLong(visits,key)==openGen){++bannerVisits;verifiedBannerPath=path;}
            }
        }
        if(stageOnly)return oldVisits==1;
        if(oldVisits!=2||bannerVisits!=1)return false;
        JSONObject last=task.optJSONObject("lastInput");
        if(completedBrowseReceipt(last,oldPid,oldEpoch,openGen,epoch))return true;
        JSONObject retained=journal.optJSONObject("bannerReceipt");
        if(journal.has("bannerReceipt")) {
            // A malformed retained receipt cannot fall back to the legacy path.
            return retained!=null&&completedBrowseReceipt(retained,oldPid,oldEpoch,openGen,epoch)&&
                    number(retained,"control",0)==opened&&verifiedBannerPath.equals(retained.optString("path"))&&
                    !retained.optString("request").isEmpty();
        }
        // Old versions retained only the latest input. A successful new title
        // login can replace the old browse receipt. On a positively owned,
        // empty glass-window view, this is enough to START the read-only
        // Stage lookup over. It does NOT prove that the old banner was delivered,
        // and grants no Banner, review, Confirm, or new-run authority.
        return LEGACY_BANNER.equals(verifiedBannerPath)&&legacyBrowseOnly(visits)&&freshLoginReceipt(task,frame,last,pid,epoch);
    }

    private static boolean legacyBrowseOnly(JSONObject visits) {
        // Each earlier PID must have only the exact typed Stage route or that
        // route followed by the exact banner. This supports a second genuine
        // crash before the upgraded app could retain the banner receipt.
        for(java.util.Iterator<String> keys=visits.keys();keys.hasNext();) {
            String key=keys.next();
            int edge=key.indexOf(':',8); // Prefix and numeric PID checked above.
            String suffix=key.substring(edge+1);
            if(STAGE_TAB.equals(suffix))continue;
            if(!LEGACY_BANNER.equals(suffix))return false;
            long stage=exactLong(visits,key.substring(0,edge+1)+STAGE_TAB);
            if(stage<=0||exactLong(visits,key)<=stage)return false;
        }
        return true;
    }

    private static boolean completedBrowseReceipt(JSONObject r,int pid,long epoch,long generation,long replacementEpoch) {
        return r!=null&&REFRESH.equals(r.optString("purpose"))&&
                Boolean.TRUE.equals(r.opt("attempted"))&&Boolean.TRUE.equals(r.opt("delivered"))&&
                number(r,"pid",0)==pid&&exactLong(r,"epoch")==epoch&&exactLong(r,"generation")==generation&&
                exactLong(r,"at")>epoch&&exactLong(r,"at")<replacementEpoch;
    }

    private static boolean freshLoginReceipt(JSONObject task,JSONObject frame,JSONObject r,int pid,long epoch) {
        if(r==null||!"plan_login".equals(r.optString("purpose"))||!"delivered".equals(r.optString("reason"))||
                !Boolean.TRUE.equals(r.opt("attempted"))||!Boolean.TRUE.equals(r.opt("delivered"))||
                number(r,"pid",0)!=pid||exactLong(r,"epoch")!=epoch)return false;
        long sent=exactLong(task,"loginDeliveredAt"),at=exactLong(r,"at");
        long generation=exactLong(r,"generation"),captured=exactLong(frame,"capturedElapsed");
        int attempts=number(task,"loginAttempts",0);
        return number(task,"loginPid",0)==pid&&exactLong(task,"loginGeneration")==generation&&attempts>=1&&attempts<=3&&
                sent>=epoch&&at>=sent&&at-sent<=3000&&generation>0&&exactLong(frame,"generation")>generation&&
                // Loading/network waits can outlive the title animation. Freshness
                // is the new live Lobby capture and same input epoch, not a title TTL.
                captured>at&&captured>exactLong(task,"resumeStartedAt");
    }

    /** Keep the completed banner's own receipt before generic login/reconnect
     * navigation can replace lastInput. This journal is only read when deciding
     * whether a replacement guest may start a fresh read-only Stage lookup. */
    public static void recordBrowseReceipt(JSONObject task,JSONObject pending,JSONObject result) {
        if(!REFRESH.equals(pending.optString("purpose"))||!pending.optString("task").equals(task.optString("id"))||
                !"recovering".equals(task.optString("status"))||pending.optString("id").isEmpty()||
                !pending.optString("id").equals(result.optString("id"))||
                !Boolean.TRUE.equals(result.opt("attempted"))||!Boolean.TRUE.equals(result.opt("delivered")))return;
        JSONObject anchor=task.optJSONObject("battleRejoin"),j=anchor==null?null:anchor.optJSONObject("directoryRefresh");
        JSONObject visits=anchor==null?null:anchor.optJSONObject("visited");
        if(j==null||visits==null||!task.optString("id").equals(j.optString("task"))||
                !anchor.optString("mirrorRun").equals(j.optString("run")))return;
        final int pid=number(pending,"pid",0),control=number(pending,"control",0);
        final long epoch=exactLong(j,"epoch"),generation=exactLong(pending,"generation"),at=exactLong(result,"at");
        final String target=pending.optString("path");
        if(pid<=0||pid!=number(j,"pid",0)||epoch<=0||epoch!=exactLong(task,"inputEpochStartedAt")||
                control==0||control!=number(j,"opened",0)||generation!=exactLong(j,"openGeneration")||
                generation<=exactLong(j,"generation")||exactLong(pending,"createdAt")<epoch||
                at<exactLong(pending,"createdAt")||at<=epoch||!target.startsWith("[Canvas]RatioMainUI/")||
                !target.endsWith(BANNER_SUFFIX)||exactLong(visits,"refresh:"+pid+":"+target)!=generation)return;
        try {
            j.put("bannerReceipt",new JSONObject().put("purpose",REFRESH).put("pid",pid).put("epoch",epoch)
                    .put("generation",generation).put("control",control).put("path",target)
                    .put("request",pending.optString("id")).put("at",at).put("attempted",true).put("delivered",true));
        } catch (org.json.JSONException ignored) { /* Do not substitute lastInput for failed proof. */ }
    }

    private static long exactLong(JSONObject row,String key) {
        Object value=row.opt(key);
        return value instanceof Integer||value instanceof Long?((Number)value).longValue():-1;
    }

    private static boolean emptyListing(JSONObject o) {
        return noRunHeader(o)&&!o.has("floor")&&!o.has("clearedFloor");
    }

    private static boolean noRunHeader(JSONObject o) {
        return o!=null&&Boolean.FALSE.equals(o.opt("running"))&&Boolean.FALSE.equals(o.opt("cleared"))&&
                Boolean.FALSE.equals(o.opt("ended"))&&number(o,"theme",-1)==0&&number(o,"floors",-1)==0;
    }

    // When the verified Stage tab opens, its preview may allocate a default
    // save wrapper even though no actual dungeon is loaded. This shape is
    // accepted ONLY to browse the directory banner after that tab's receipt.
    private static boolean stageNoRunPlaceholder(JSONObject o) {
        return noRunHeader(o)&&"Cruise.MirrorSave".equals(o.optString("type"))&&number(o,"dungeon",0)==-1&&
                number(o,"floor",-1)==0&&number(o,"clearedFloor",-2)==-1&&number(o,"cost",-1)==0&&
                Boolean.FALSE.equals(o.opt("hard"))&&Boolean.FALSE.equals(o.opt("infinity"))&&
                Boolean.FALSE.equals(o.opt("canExtend"))&&Boolean.FALSE.equals(o.opt("canExtendExtreme"));
    }

    public static boolean matches(JSONObject task, JSONObject frame, int control, String path) {
        if (task==null || frame==null || !task.optString("status").equals("recovering") ||
            task.optBoolean("smartOnly") || frame.optInt("navigationSchema")!=1 || control==0 ||
            frame.optBoolean("truncated") || frame.optBoolean("touchActive") ||
            frame.optBoolean("displayTransition") || !(frame.optBoolean("focused") ||
            frame.optBoolean("privateDisplay"))) return false;
        boolean review=REVIEW.equals(path), confirm=CONFIRM.equals(path);
        if (!review && !confirm) return false;
        for (String key : new String[]{"planTransaction","existingMirrorTx","mirrorRewardTx",
                "mirrorEarlyExit","supplyState","supplyTransaction","dailySkipTx","shopTransaction","observationTx",
                "startBuffConfirm","themeRefreshTx","packObservationTx","failedMirror","expectedBattleEntry"}) {
            if (task.has(key)) return false;
        }
        JSONObject anchor=task.optJSONObject("battleRejoin");
        if (anchor==null || anchor.optInt("pid")<=0 || anchor.optInt("battle")==0 ||
            !anchor.optBoolean("battleActive") || anchor.optInt("step",-1)!=task.optInt("planStep",0) ||
            anchor.optInt("completed",-1)!=task.optInt("completedInStep",0)) return false;
        JSONObject input=frame.optJSONObject("lastUserInput");
        if (input!=null && input.optLong("at")>Math.max(anchor.optLong("lastInputAt"),task.optLong("resumeTouchAt"))) return false;
        JSONObject battle=frame.optJSONObject("battle");
        if (battle!=null && (battle.optBoolean("active") || battle.optInt("egoAnimation")!=0 ||
                battle.optBoolean("outroPlaying") || battle.optBoolean("outroTouch"))) return false;
        JSONArray models=frame.optJSONArray("models"),controls=frame.optJSONArray("controls");
        if(models==null||controls==null)return false;
        JSONObject entrance=null,global=null,ask=null;
        for(int i=0;i<models.length();i++) {
            JSONObject model=models.optJSONObject(i);
            if(model==null)continue;
            String type=model.optString("type");
            if(ENTRANCE.equals(type)) {
                if(entrance!=null)return false;
                entrance=model;
            } else if("Cruise.MirrorSave".equals(type)){
                if(global!=null)return false;
                global=model;
            } else if("MirrorDungeonAskPopup".equals(type)){
                if(review||ask!=null)return false;
                ask=model;
            } else if(protectedPanel(type)||"ChoiceEvent.ChoiceEventController".equals(type)&&
                model.optBoolean("active"))return false;
        }
        if(entrance==null || entrance.optInt("instance")==0 || entrance.optInt("entryConfirm")!=0 ||
            entrance.optInt("entryCancel")!=0) return false;
        JSONObject proof=entrance.optJSONObject("existingDirectory");
        if(proof==null||number(proof,"schema",0)!=1||number(proof,"panel",0)!=entrance.optInt("instance")||
            number(proof,"item",0)==0||number(proof,"dungeon",0)<=0)return false;
        String signature=run(proof);
        if(signature==null||!signature.equals(anchor.optString("mirrorRun")))return false;
        JSONObject journal=anchor.optJSONObject("directoryRefresh");
        if(journal!=null) {
            int pid=frame.optInt("pid");long epoch=task.optLong("inputEpochStartedAt",-1);
            JSONObject last=task.optJSONObject("lastInput"),visits=anchor.optJSONObject("visited");
            long previous=review?journal.optLong("openGeneration",-1):
                    visits==null?-1:visits.optLong(pid+":"+REVIEW,-1);
            if(!task.optString("id").equals(journal.optString("task")) || !signature.equals(journal.optString("run"))
                    ||pid<=0||pid!=journal.optInt("pid")||epoch<=0||epoch!=journal.optLong("epoch")
                    ||frame.optLong("displayEpoch",-1)!=journal.optLong("display",-2)||number(journal,"opened",0)==0
                    ||previous<=journal.optLong("generation",0)||frame.optLong("generation")<=previous
                    ||last==null||!(review?REFRESH:PURPOSE).equals(last.optString("purpose"))
                    ||!Boolean.TRUE.equals(last.opt("attempted"))||!Boolean.TRUE.equals(last.opt("delivered"))
                    ||last.optInt("pid")!=pid||last.optLong("epoch")!=epoch||last.optLong("generation")!=previous
                    ||frame.optLong("capturedElapsed")<=last.optLong("at",0)
                    ||review&&!signature.equals(run(global)))return false;
        }
        int dungeon=proof.optInt("dungeon"),originalDungeon=anchor.optInt("mirrorDungeon");
        if(originalDungeon>0&&dungeon!=originalDungeon ||
            conflict(entrance,dungeon,signature) || conflict(global,dungeon,signature)) return false;
        if(review) {
            // The generic Enter may also open a new run. A conflicting/empty
            // presentation save is not authority to run even a bound callback.
            if(!signature.equals(run(entrance))||global!=null&&!signature.equals(run(global)))return false;
            if(number(proof,"review",0)!=control || number(proof,"confirm",Integer.MIN_VALUE)!=0 ||
                entrance.optInt("resumeConfirm")!=0 || entrance.optInt("resumeCancel")!=0)return false;
        } else if(number(proof,"confirm",0)!=control || number(proof,"review",Integer.MIN_VALUE)!=0 ||
            entrance.optInt("resumeConfirm")!=control || ask!=null && ask.optInt("resume")!=control) return false;
        int matches=0;
        for(int i=0;i<controls.length();i++) {
            JSONObject c=controls.optJSONObject(i);
            if(c==null)continue;
            String observed=path(c.optJSONArray("path"));
            if(review&&observed.startsWith(CHECK+"[Rect]CheckPopup/"))return false;
            if(c.optInt("id")==control) {
                if(!path.equals(observed)||!Boolean.TRUE.equals(c.opt("enabled"))||
                    !Boolean.TRUE.equals(c.opt("located"))||!Boolean.TRUE.equals(c.opt("centered"))||
                    c.has("navigationReachable")&&!Boolean.TRUE.equals(c.opt("navigationReachable")))return false;
                ++matches;
            }
        }
        return matches==1;
    }
    private static boolean protectedPanel(String type) {
        return "LoginSceneManager".equals(type)||type.contains("RewardPopup")||
            type.contains("MirrorDungeonFinishedPanel")||type.contains("MirrorDungeonExitPopup")||
            type.contains("MirrorDungeonProgressPopup")||type.contains("FloorCheckModal")||
            type.contains("BattleResultUIPanel")||type.contains("AskAfterDefeatBattlePopup")||
            type.contains("ElementListUIPopup")||type.contains("TextOkUIPopup")||
            type.contains("Enkephalin")||type.contains("MirrorDungeonEvent");
    }
    private static boolean conflict(JSONObject save,int dungeon,String signature) {
        if(save==null||!Boolean.TRUE.equals(save.opt("running")))return false;
        return !signature.equals(run(save))||save.optInt("dungeon")>0&&save.optInt("dungeon")!=dungeon;
    }
    private static String run(JSONObject save) {
        if(save==null||!Boolean.TRUE.equals(save.opt("running"))||!Boolean.FALSE.equals(save.opt("ended"))||
            !Boolean.FALSE.equals(save.opt("cleared"))||!(save.opt("hard") instanceof Boolean)||
            !(save.opt("infinity") instanceof Boolean))return null;
        int floor=number(save,"floor",-1),cleared=number(save,"clearedFloor",-2),theme=number(save,"theme",0);
        if(floor<0||floor>14||cleared< -1||cleared>floor||theme<=0)return null;
        return floor+":"+cleared+":"+theme+":"+save.optBoolean("hard")+":"+save.optBoolean("infinity");
    }
    private static int number(JSONObject o,String key,int fallback) {
        Object value=o.opt(key);
        if(!(value instanceof Number))return fallback;
        Number n=(Number)value;
        int i=n.intValue();
        return n.doubleValue()==i?i:fallback;
    }
    private static String path(JSONArray segments) {
        if(segments==null)return "";
        StringBuilder s=new StringBuilder();
        for(int i=0;i<segments.length();i++) {
            if(i>0)s.append('/');
            s.append(segments.optString(i));
        }
        return s.toString();
    }
}
