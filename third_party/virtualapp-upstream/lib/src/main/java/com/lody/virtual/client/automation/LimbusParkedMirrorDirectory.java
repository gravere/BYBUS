package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** BYBUS's shared, read-only guard for a user-confirmed legacy saved-run route.
 * It checks the normal frontmost game controls again at dispatch. It does not
 * certify an old account, resume a battle or re-interpret an active battle anchor. */
public final class LimbusParkedMirrorDirectory {
    public static final String KEY="parkedMirrorConsent";
    public static final String PURPOSE="recover_parked_existing";
    public static final String DIRECTORY="MainUI.MirrorDungeonEntranceScrollUIPanel";
    public static final String SAVE="Cruise.MirrorSave";
    private static final String ASK="MirrorDungeonAskPopup";
    private static final String ROOT="[Canvas]RatioMainUI/[Rect]PanelRoot/[UIPanel]MirrorDungeonEntranceScrollUIPanel(Clone)/";
    private static final String POPUP=ROOT+"[Rect]CheckPopup/PanelGroup/PopupBase/Container/[Script]ReEntryPanel/";
    public static final String REVIEW=ROOT+"button_enter";
    public static final String CONFIRM=POPUP+"[Button]ConfirmReEnter";
    private LimbusParkedMirrorDirectory(){}

    private static long num(JSONObject o,String key,long missing) {
        if(o==null)return missing;
        Object n=o.opt(key);
        return n instanceof Integer||n instanceof Long?((Number)n).longValue():missing;
    }
    static JSONObject one(JSONArray models,String type) {
        if(models==null)return null;
        JSONObject found=null;
        for(int i=0;i<models.length();i++) {
            JSONObject row=models.optJSONObject(i);
            if(row!=null&&type.equals(row.optString("type"))) {
                if(found!=null)return null;
                found=row;
            }
        }
        return found;
    }
    public static String run(JSONObject o) {
        if(o==null||o.opt("running")!=Boolean.TRUE||o.opt("ended")!=Boolean.FALSE||
            o.opt("cleared")!=Boolean.FALSE||!(o.opt("hard") instanceof Boolean)||!(o.opt("infinity") instanceof Boolean))return "";
        long floor=num(o,"floor",-1),clear=num(o,"clearedFloor",-2),theme=num(o,"theme",0);
        if(floor<0||floor>14||clear< -1||clear>floor||theme<=0)return "";
        return floor+":"+clear+":"+theme+":"+o.optBoolean("hard")+":"+o.optBoolean("infinity");
    }
    private static boolean header(JSONObject o,int dungeon,String run) {
        return !run.isEmpty()&&num(o,"dungeon",0)==dungeon&&run.equals(run(o));
    }
    private static String path(JSONObject row) {
        JSONArray a=row.optJSONArray("path");if(a==null)return "";
        StringBuilder s=new StringBuilder();
        for(int i=0;i<a.length();i++) { if(i!=0)s.append('/'); s.append(a.optString(i)); }
        return s.toString();
    }
    private static boolean reach(JSONArray rows,int id,String wanted) {
        if(id==0||rows==null)return false;
        JSONObject found=null;
        int paths=0;
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.optJSONObject(i);if(row==null)return false;
            String p=path(row);
            if(wanted.equals(p))++paths;
            if(num(row,"id",0)==id) {
                if(found!=null||!wanted.equals(p))return false;
                found=row;
            }
        }
        // These two controls get positive raycast ownership in controlProof, not
        // the bottom-tab navigation tag. The actual input also needs hitTarget.
        return paths==1&&found!=null&&found.opt("enabled")==Boolean.TRUE&&found.opt("located")==Boolean.TRUE&&
            found.opt("centered")==Boolean.TRUE&&(!found.has("navigationReachable")||found.opt("navigationReachable")==Boolean.TRUE);
    }
    private static boolean foreground(JSONObject f) {
        final JSONObject b=f==null?null:f.optJSONObject("battle");
        return b!=null && front(f) && b.opt("active")==Boolean.FALSE&&num(b,"controllerId",-1)==0&&
            !b.optBoolean("outroPlaying")&&!b.optBoolean("outroTouch")&&
            num(b,"egoAnimation",0)==0;
    }
    private static boolean front(JSONObject f) {
        return f!=null&&"observing".equals(f.optString("status"))&&num(f,"navigationSchema",0)==1&&
            f.opt("touchActive")==Boolean.FALSE&&f.opt("displayTransition")==Boolean.FALSE&&
            f.opt("truncated")==Boolean.FALSE&&(f.opt("focused")==Boolean.TRUE||f.opt("privateDisplay")==Boolean.TRUE);
    }
    private static boolean blocking(String type) {
        return type.equals("LoginSceneManager")||type.contains("Popup")||type.contains("PopUp")||
            type.contains("BattleResult")||type.contains("Enkephalin")||type.contains("FloorCheckModal")||
            type.contains("MirrorDungeonFinishedPanel")||type.contains("MirrorDungeonEvent")||
            type.contains("FormationUIPanel")||type.equals("Dungeon.Mirror.MirrorDungeonUIManager")||
            type.equals("ChoiceEvent.ChoiceEventController");
    }

    /** Returns a positive owner only for the existing game's Review or its own
     * ReEntryPanel confirmation. No text guesses, new-run Enter, cancel, give-up or reward control. */
    public static JSONObject owner(JSONObject f,int dungeon,String run,boolean confirm) {
        if(!foreground(f)||run==null||run.isEmpty()||dungeon<=0)return null;
        JSONArray models=f.optJSONArray("models"),rows=f.optJSONArray("controls");
        if(models==null||rows==null)return null;
        JSONObject panel=one(models,DIRECTORY),global=one(models,SAVE),ask=one(models,ASK);
        if(invalidModels(models,confirm)||!header(panel,dungeon,run)||!header(global,dungeon,run)||
            num(panel,"cost",-1)<0||num(panel,"cost",-1)!=num(global,"cost",-2)||
            num(panel,"entryConfirm",0)!=0||num(panel,"entryCancel",0)!=0)return null;
        JSONObject dir=panel.optJSONObject("existingDirectory");
        JSONObject proof=dir==null?null:dir.optJSONObject("controlProof");
        int panelId=(int)num(panel,"instance",0),item=(int)num(dir,"item",0);
        int target=(int)num(dir,confirm?"confirm":"review",0);
        if(panelId==0||item==0||target==0||!header(dir,dungeon,run)||num(dir,"schema",0)!=1||
            num(dir,"panel",0)!=panelId||num(dir,confirm?"review":"confirm",-1)!=0||
            proof==null||!"bound".equals(proof.optString("status"))||num(proof,"button",0)!=target||
            num(proof,"invocationCount",0)!=1||proof.opt("targetMatches")!=Boolean.TRUE||
            proof.opt("declaringMatches")!=Boolean.TRUE||!reach(rows,target,confirm?CONFIRM:REVIEW))return null;
        int askId=0;
        if(confirm) {
            askId=(int)num(ask,"instance",0);
            int stop=(int)num(ask,"stop",0),cancel=(int)num(panel,"resumeCancel",0);
            if(askId==0||stop==0||cancel==0||stop==cancel||stop==target||cancel==target||
                num(panel,"resumeConfirm",0)!=target||num(ask,"resume",0)!=target||
                !"same_instance".equals(proof.optString("ownerProof"))||proof.opt("askScenario")!=Boolean.TRUE||
                proof.opt("askPanel")!=Boolean.TRUE||proof.opt("reentryEventOwner")!=Boolean.TRUE||
                !named(rows,stop,POPUP+"[Button]StopDungeon")||!named(rows,cancel,POPUP+"[Button]CancelReEnter"))return null;
        } else {
            long main=num(panel,"enter",0);
            if(ask!=null||main==0||main==target||num(proof,"main",0)!=main||
                !"same_boxed_value".equals(proof.optString("ownerProof"))||
                !"Confirm".equals(proof.optString("method"))||proof.opt("modelClassMatches")!=Boolean.TRUE||
                num(panel,"resumeConfirm",0)!=0||num(panel,"resumeCancel",0)!=0)return null;
            for(int i=0;i<rows.length();i++) {
                JSONObject row=rows.optJSONObject(i);
                if(row!=null&&path(row).startsWith(ROOT+"[Rect]CheckPopup/"))return null;
            }
        }
        try { return new JSONObject().put("panel",panelId).put("item",item).put("control",target)
            .put("ask",askId).put("cost",num(panel,"cost",-1)); }
        catch(org.json.JSONException ex) {return null;}
    }

    private static boolean invalidModels(JSONArray models,boolean confirm) {
        int ask=0;
        for(int i=0;i<models.length();i++) {
            JSONObject m=models.optJSONObject(i);if(m==null)return true;
            String type=m.optString("type");
            if(ASK.equals(type)) {if(!confirm||++ask>1)return true;}
            else if(blocking(type))return true;
        }
        return confirm&&ask!=1;
    }
    private static boolean named(JSONArray rows,int id,String value) {
        int hits=0;
        for(int i=0;i<rows.length();i++) {
            JSONObject c=rows.optJSONObject(i);
            if(num(c,"id",0)==id) {
                if(!value.equals(path(c)))return false;
                ++hits;
            }
        }
        return hits==1;
    }

    /** Snapshot-local scope pin, in both the app planner and pre-DOWN validation. */
    public static boolean sameContext(JSONObject f,JSONObject m) {
        return foreground(f)&&sameIdentity(f,m);
    }
    public static boolean sameIdentity(JSONObject f,JSONObject m) {
        if(!sameSurface(f,m))return false;
        long pid=num(f,"pid",0);
        JSONObject inv=f.optJSONObject("inventory");
        if(inv==null||inv.opt("ready")!=Boolean.TRUE||inv.opt("complete")!=Boolean.TRUE||
            !inv.optString("session").startsWith(pid+"-")||!inv.optString("session").equals(m.optString("session"))||
            num(inv,"starlight",-1)!=num(m,"stars",-2)||num(inv,"modules",-1)!=num(m,"modules",-2))return false;
        long stamp=num(inv,"sampledAt",-1),age=num(f,"capturedMs",-10001)-stamp;
        if(stamp<=0||age< -1000||age>10000)return false;
        JSONArray roster=f.optJSONArray("formations");
        if(roster==null||num(f,"formationsAt",0)<=0)return false;
        JSONObject current=null;
        for(int i=0;i<roster.length();i++) {
            JSONObject r=roster.optJSONObject(i);if(r==null)return false;
            if(r.opt("current")==Boolean.TRUE) {if(current!=null)return false;current=r;}
            if(num(r,"id",-1)==num(m,"slot",-2)&&(r.opt("current")!=Boolean.TRUE||
                !r.optString("code").equals(m.optString("slotCode"))))return false;
        }
        return num(current,"id",-1)==num(m,"slot",-2)&&!m.optString("slotCode").isEmpty()&&
            current.optString("code").equals(m.optString("slotCode"));
    }

    static boolean sameSurface(JSONObject f,JSONObject m) {
        if(!front(f)||m==null)return false;
        long pid=num(f,"pid",0),cap=num(f,"capturedElapsed",-1);
        JSONObject input=f.optJSONObject("lastUserInput");
        long manual=input==null?(f.has("lastUserInput")?-1:0):num(input,"at",-1);
        if(pid<=0||pid!=num(m,"pid",-1)||cap<=0||cap>num(m,"deadline",-1)||manual<0||manual>cap||
            manual!=num(m,"manual",-2)||num(f,"displayEpoch",-1)!=num(m,"display",-2)||
            num(f,"width",-1)!=num(m,"width",-2)||num(f,"height",-1)!=num(m,"height",-2)||
            !(f.opt("privateDisplay") instanceof Boolean)||!f.opt("privateDisplay").equals(m.opt("private")))return false;
        JSONObject bank=one(f.optJSONArray("models"),"Cruise.UserResources");
        return num(bank,"modules",-1)==num(m,"modules",-2);
    }

    static boolean armed(JSONObject task,JSONObject request,long now) {
        if(task==null||request==null||!PURPOSE.equals(request.optString("purpose")))return false;
        JSONObject m=task.optJSONObject(KEY),pending=task.optJSONObject("pending");
        JSONObject issued=m==null?null:m.optJSONObject("issued");
        String id=request.optString("id"),path=request.optString("path");
        if(m==null||issued==null||pending==null||id.isEmpty()||!id.equals(issued.optString("request"))||
            !id.equals(pending.optString("id"))||!task.optString("id").equals(request.optString("task"))||
            !"recovering".equals(task.optString("status"))||!"user_confirmed_existing".equals(m.optString("approval"))||
            !m.optString("nonce").equals(request.optString("parkedConsent"))||
            !m.optString("host").equals(task.optString("hostSession"))||
            num(m,"epoch",0)<=0||num(m,"epoch",-1)!=num(task,"inputEpochStartedAt",-2)||
            now<num(issued,"issuedAt",Long.MAX_VALUE)||now>num(m,"deadline",-1)||
            num(m,"pid",-1)!=num(request,"pid",-2)||num(m,"display",-1)!=num(request,"displayEpoch",-2)||
            num(issued,"control",0)!=num(request,"control",-1)||
            num(issued,"generation",0)!=num(request,"generation",-1)||
            num(issued,"issuedAt",0)!=num(request,"createdAt",-1)||
            !path.equals(issued.optString("path"))||request.has("dragX")||request.has("dragY")||request.has("holdMs"))return false;
        return REVIEW.equals(path)&&"review".equals(m.optString("phase"))||
            CONFIRM.equals(path)&&"confirm".equals(m.optString("phase"));
    }

    static boolean matches(JSONObject task,JSONObject f,JSONObject request,long now) {
        if(!armed(task,request,now))return false;
        int control=request.optInt("control");
        String path=request.optString("path");
        JSONObject m=task.optJSONObject(KEY);
        JSONObject issued=m==null?null:m.optJSONObject("issued");
        JSONObject scope=task.optJSONObject("sameMirrorMapScope"),cp=task.optJSONObject("checkpoint");
        if(m==null||issued==null||m.optString("nonce").isEmpty()||
            m.optString("task").isEmpty()||!m.optString("task").equals(task.optString("id"))||
            !m.optString("host").equals(task.optString("hostSession"))||
            num(m,"epoch",0)<=0||num(m,"epoch",-1)!=num(task,"inputEpochStartedAt",-2)||
            cp==null||cp.opt("battleActive")!=Boolean.FALSE||num(cp,"battle",-1)!=0||scope==null||
            num(cp,"pid",0)!=num(m,"previousPid",-1)||num(scope,"pid",-1)!=num(m,"previousPid",-2)||
            num(cp,"mirrorDungeon",0)!=num(m,"dungeon",-1)||!cp.optString("mirrorRun").equals(m.optString("run"))||
            !m.optString("profile").equals(task.optString("profileId"))||!sameContext(f,m))return false;
        for(String key:new String[]{"unconfirmedInput","battleRejoin","battleNetworkInterrupted","expectedBattleEntry",
            "planTransaction","existingMirrorTx","mirrorRewardTx","mirrorEarlyExit","supplyState","supplyTransaction",
            "dailySkipTx","shopTransaction","observationTx","startBuffConfirm","themeRefreshTx","packObservationTx","failedMirror"})
            if(task.has(key))return false;
        boolean confirm=CONFIRM.equals(path);
        if(!confirm&&!REVIEW.equals(path)||!(confirm?"confirm":"review").equals(m.optString("phase")))return false;
        if(confirm&&num(m,"reviewAt",0)<=num(m,"epoch",-1))return false;
        JSONObject owner=owner(f,(int)num(m,"dungeon",0),m.optString("run"),confirm);
        return owner!=null&&num(owner,"panel",0)==num(m,"panel",-1)&&num(owner,"item",0)==num(m,"item",-1)&&
            num(owner,"cost",-1)==num(m,"cost",-2)&&num(owner,"control",0)==control&&
            num(owner,"ask",-1)==num(issued,"ask",-2)&&num(issued,"control",0)==control&&path.equals(issued.optString("path"))&&
            num(f,"generation",0)>=num(issued,"generation",Long.MAX_VALUE)&&
            num(f,"capturedElapsed",0)>=num(issued,"capture",Long.MAX_VALUE);
    }
}
