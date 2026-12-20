package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** Pre-DOWN and UP fences for the explicitly selected legacy trial. No
 * general popup, spend, collect, discard, menu, or second battle action. */
public final class LimbusConsentedMirrorTrial {
    private static final String MAP="Dungeon.Mirror.MirrorDungeonUIManager";
    private static final String NODE="Dungeon.Mirror.Map.UI.MirrorDungeonNodeUI";
    private static final String FORM="MainUI.FormationUIPanel";
    private static final String PERSON="MainUI.FormationPersonalityUI";
    private LimbusConsentedMirrorTrial(){}

    private static JSONObject trial(JSONObject task) {
        JSONObject scope=task==null?null:task.optJSONObject("sameMirrorMapScope");
        return scope==null?null:scope.optJSONObject("consentedTrial");
    }
    static boolean required(JSONObject task,JSONObject q) {return trial(task)!=null || q.has("parkedTrial");}

    /** Include covered and disabled rows: an already open detail is never
     * evidence that our selected node opened a new one. */
    public static boolean stagePresent(JSONObject f) {
        JSONArray rows=f==null?null:f.optJSONArray("controls");
        if(rows==null)return true;
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.optJSONObject(i);if(row==null)return true;
            JSONArray path=row.optJSONArray("path");
            if(path!=null&&path.length()>=2&&"[Script]UIFrontCanvas".equals(path.optString(0))&&
                "[UIPanel]StageInfoUI".equals(path.optString(1)))return true;
        }
        return false;
    }

    /** The bus can already be on the unfinished encounter after a restart.
     * A visited flag alone never authorizes entering a previously cleared room.
     * Use the same frontier test in planning and on the live touch frame. */
    public static JSONObject ordinaryNode(JSONObject frame) {
        JSONArray models=frame.optJSONArray("models");
        if(models==null||stagePresent(frame))return null;
        JSONObject map=LimbusParkedMirrorDirectory.one(models,MAP);
        int floor=map==null?-1:map.optInt("floor",-1);
        if(floor<0)return null;
        JSONObject battle=null;
        int available=0;
        java.util.HashMap<Integer,JSONObject> nodes=new java.util.HashMap<>();
        for(int i=0;i<models.length();i++) {
            JSONObject n=models.optJSONObject(i);
            if(n==null)return null;
            if(!NODE.equals(n.optString("type")))continue;
            int id=n.optInt("node",-1);
            if(id<0 || nodes.put(id,n)!=null || nodes.size()>64 ||
                    n.optInt("nodeFloor",-1)!=floor || !(n.opt("visited") instanceof Boolean) ||
                    !(n.opt("interactable") instanceof Boolean))return null;
            if(!n.optBoolean("interactable"))continue;
            available++;
            if(n.opt("shown")!=Boolean.TRUE || n.opt("next")!=Boolean.TRUE ||
                    !"BATTLE".equals(n.optString("encounterName")))continue;
            if(battle!=null || n.optInt("enter")==0)return null;
            battle=n;
        }
        if(battle==null||!battle.optBoolean("visited"))return battle;
        if(available!=1||battle.optInt("encounter",-1)!=1)return null;
        // Require exactly one visited path from START to this sector, with
        // no other visited room at this depth or beyond it.
        int frontier=battle.optInt("sector",-1);
        if(frontier<1||frontier>=nodes.size())return null;
        JSONObject[] history=new JSONObject[frontier+1];
        for(JSONObject n:nodes.values()){
            if(!n.optBoolean("visited"))continue;
            int sector=n.optInt("sector",-1);
            if(sector<0||sector>frontier||history[sector]!=null)return null;
            history[sector]=n;
        }
        if(history[0]==null||!"START".equals(history[0].optString("encounterName")))return null;
        for(int i=0;i<=frontier;i++) {
            JSONObject n=history[i];
            if(n==null)return null;
            JSONArray edges=n.optJSONArray("routeNext");
            if(edges==null||edges.length()==0||edges.length()>16)return null;
            boolean connected=i==frontier;
            for(int j=0;j<edges.length();j++){
                JSONObject next=nodes.get(edges.optInt(j,-1));
                if(next==null||next.optInt("sector",-1)!=i+1)return null;
                if(i<frontier&&next==history[i+1])connected=true;
            }
            if(!connected)return null;
        }
        return battle;
    }

    static boolean armed(JSONObject task,JSONObject q,long now) {
        JSONObject t=trial(task);
        JSONObject p=t==null?null:t.optJSONObject("issued");
        JSONObject pending=task==null?null:task.optJSONObject("pending");
        if(t==null||p==null||pending==null||q.optString("id").isEmpty()||
            !"running".equals(task.optString("status"))||now<p.optLong("at",Long.MAX_VALUE)||now>=t.optLong("deadline",0)||
            !q.optString("id").equals(p.optString("id"))||!q.optString("id").equals(pending.optString("id"))||
            !q.optString("task").equals(task.optString("id"))||!q.optString("parkedTrial").equals(t.optString("nonce"))||
            !q.optString("parkedTrialType").equals(p.optString("kind"))||!q.optString("purpose").equals(p.optString("purpose"))||
            q.optInt("pid",0)!=t.optInt("pid",-1)||q.optLong("displayEpoch",-1)!=t.optLong("display",-2)||
            q.optLong("createdAt",0)!=p.optLong("at",-1)||q.optLong("generation",0)!=p.optLong("generation",-1)||
            q.optInt("control",0)!=p.optInt("control",-1)||!q.optString("path").equals(p.optString("path"))||
            q.has("holdMs")||q.has("dragX")||q.has("dragY"))return false;
        for(String key:new String[]{"planTransaction","existingMirrorTx","mirrorRewardTx","mirrorEarlyExit",
            "supplyState","supplyTransaction","dailySkipTx","shopTransaction","observationTx","startBuffConfirm",
            "themeRefreshTx","packObservationTx"})if(task.has(key))return false;
        switch(q.optString("parkedTrialType")) {
            case "node":return "map".equals(t.optString("phase"))&&"plan_navigate".equals(q.optString("purpose"));
            case "stage":return "stage".equals(t.optString("phase"))&&"plan_navigate".equals(q.optString("purpose"));
            case "entry":return "formation".equals(t.optString("phase"))&&"plan_battle_entry".equals(q.optString("purpose"));
            case "select":return "battle".equals(t.optString("phase"))&&"select".equals(q.optString("purpose"));
            case "defense":return "battle".equals(t.optString("phase"))&&"battle_defense".equals(q.optString("purpose"));
            case "smart":return "battle".equals(t.optString("phase"))&&"battle_smart".equals(q.optString("purpose"))&&!task.has("egoIntent");
            case "start":return "battle".equals(t.optString("phase"))&&"start".equals(q.optString("purpose"));
            default:return false;
        }
    }

    public static boolean matches(JSONObject task,JSONObject frame,JSONObject q,JSONObject target,long now) {
        if(!armed(task,q,now))return false;
        JSONObject t=trial(task);
        if(!LimbusParkedMirrorDirectory.sameIdentity(frame,t)&&!deferredBattle(frame,t,now))return false;
        // Motion-free stock page only. Refuse to click through a reward, shop,
        // account overlay, hidden offer, exit or any other unowned popup.
        JSONArray models=frame.optJSONArray("models");
        if(models==null)return false;
        for(int i=0;i<models.length();i++) {
            JSONObject m=models.optJSONObject(i);if(m==null)return false;
            String name=m.optString("type");
            if(name.contains("Popup")||name.contains("PopUp")||name.contains("Shop")||name.contains("Enkephalin")||
                name.contains("FloorCheckModal")||name.contains("BattleResult")||name.contains("MirrorDungeonFinishedPanel")||
                name.contains("MirrorDungeonEntranceScrollUIPanel")||name.contains("ChoiceEventController")||
                name.contains("MirrorDungeonSelectTheme")||name.equals("LoginSceneManager"))return false;
        }
        JSONObject save=LimbusParkedMirrorDirectory.one(models,LimbusParkedMirrorDirectory.SAVE);
        if(save==null||!LimbusParkedMirrorDirectory.run(save).equals(t.optString("run"))||
            save.optInt("dungeon",0)!=t.optInt("dungeon",-1)||save.optLong("cost",-1)!=t.optLong("cost",-2))return false;
        JSONObject battle=frame.optJSONObject("battle");if(battle==null)return false;
        int id=q.optInt("control");
        String path=q.optString("path"),owner=q.optString("parkedTrialType");
        if("node".equals(owner)) {
            if(stagePresent(frame)||battle.opt("active")!=Boolean.FALSE||LimbusParkedMirrorDirectory.one(models,MAP)==null||
                !path.startsWith("Map Canvas/MirrorDungeonFloorUI_ScrollRect/")||!path.contains("/MirrorDungeonNodeUI"))return false;
            JSONObject n=ordinaryNode(frame);
            JSONObject issued=t.optJSONObject("issued");
            return n!=null && issued!=null && n.optInt("enter")==id &&
                n.optInt("node",-1)==issued.optInt("node",-2) &&
                n.optInt("nodeFloor",-1)==issued.optInt("nodeFloor",-2) &&
                n.opt("visited").equals(issued.opt("visited"));
        }
        if("stage".equals(owner)) {
            if(t.optString("nodeReceipt").isEmpty()||battle.opt("active")!=Boolean.FALSE||
                LimbusParkedMirrorDirectory.one(models,MAP)==null||LimbusParkedMirrorDirectory.one(models,FORM)!=null||
                !path.startsWith("[Script]UIFrontCanvas/[UIPanel]StageInfoUI/")||!path.endsWith("/[Button]EnterButton"))return false;
            int node=0;
            for(int i=0;i<models.length();i++) {
                JSONObject m=models.optJSONObject(i);
                if(NODE.equals(m.optString("type"))&&m.optInt("node",-1)==t.optInt("node",-2)&&
                    m.optInt("nodeFloor",-1)==t.optInt("nodeFloor",-2)&&m.opt("shown")==Boolean.TRUE&&
                    "BATTLE".equals(m.optString("encounterName")))++node;
            }
            int enters=0;
            JSONArray controls=frame.optJSONArray("controls");
            if(controls==null)return false;
            for(int i=0;i<controls.length();i++) {
                JSONObject c=controls.optJSONObject(i);
                if(c==null)return false;
                JSONArray a=c.optJSONArray("path");
                if(a!=null&&a.length()>=3&&"[Script]UIFrontCanvas".equals(a.optString(0))&&
                    "[UIPanel]StageInfoUI".equals(a.optString(1))&&"[Button]EnterButton".equals(a.optString(a.length()-1)))
                    ++enters;
            }
            return node==1&&enters==1;
        }
        if("entry".equals(owner)) {
            JSONObject m=LimbusParkedMirrorDirectory.one(models,FORM);
            if(t.optString("stageReceipt").isEmpty()||battle.opt("active")!=Boolean.FALSE||m==null||m.opt("battle")!=Boolean.TRUE||m.opt("mirrorFormation")!=Boolean.TRUE||
                m.opt("showDeck")!=Boolean.FALSE||m.opt("ordinaryNode")!=Boolean.TRUE||m.has("dailyKind")||
                !(m.opt("cost") instanceof Number)||m.optDouble("cost")!=0.0||m.optInt("stage",0)<=0)return false;
            JSONObject issued=t.optJSONObject("issued");
            JSONArray expected=issued==null?null:issued.optJSONArray("fighters");
            if(expected==null||expected.length()<1||expected.length()>12)return false;
            int all=0,n=0;
            boolean[] seen=new boolean[expected.length()];
            for(int i=0;i<models.length();i++) {
                JSONObject p=models.optJSONObject(i);
                if(!PERSON.equals(p.optString("type"))||p.opt("hasData")!=Boolean.TRUE)continue;
                ++all;
                if(!(p.opt("selected") instanceof Boolean)||!(p.opt("blocked") instanceof Boolean))return false;
                if(p.opt("selected")==Boolean.TRUE) {
                    int rank=p.optInt("order",0)-1;
                    if(rank<0||rank>=seen.length||seen[rank]||p.opt("blocked")!=Boolean.FALSE||
                        p.optInt("identity",0)!=expected.optInt(rank,-1))return false;
                    seen[rank]=true;++n;
                }
            }
            return all==12&&n==seen.length&&m.optInt("start",0)==id&&LimbusMirrorSavedBattleEntry.matches(task,frame,q);
        }
        if(battle.opt("active")!=Boolean.TRUE||battle.opt("turnKnown")!=Boolean.TRUE||battle.optInt("round",-1)!=1||
            battle.optInt("controllerId",0)!=t.optInt("controller",-1)||q.optInt("battleController",0)!=t.optInt("controller",-1)||
            q.optInt("battleRound",-1)!=1||battle.optInt("egoAnimation",0)!=0||
            (battle.optJSONObject("ego")!=null&&battle.optJSONObject("ego").optBoolean("open")))return false;
        if("start".equals(owner))return "battle_start".equals(target.optString("role"))&&
            battle.opt("selectedAll")==Boolean.TRUE&&battle.opt("endEnabled")==Boolean.TRUE;
        if("select".equals(owner))return "battle_winrate".equals(target.optString("role"))||
            "battle_damage".equals(target.optString("role"));
        return path.startsWith("[Script]BattleUIRoot/")&&("defense".equals(owner)||"smart".equals(owner));
    }

    /** Helm publishes a known inventory/formation omission for at most 12s
     * after a complete sample. Only a previously scoped active controller may
     * use this, and only for the restricted ordinary battle inputs. */
    public static boolean deferredBattle(JSONObject f,JSONObject t,long now) {
        if(!LimbusParkedMirrorDirectory.sameSurface(f,t)||f.opt("battleRosterDeferred")!=Boolean.TRUE||
            f.opt("inventory")!=JSONObject.NULL||f.opt("formations")!=JSONObject.NULL||
            f.optLong("formationsAt",-1)!=0||t.optString("entryReceipt").isEmpty()||
            (!"battle".equals(t.optString("phase"))&&!"advancement".equals(t.optString("phase"))))return false;
        JSONObject b=f.optJSONObject("battle");
        long seen=t.optLong("battleIdentityAt",-1),cap=f.optLong("capturedElapsed",-1);
        return b!=null&&b.opt("active")==Boolean.TRUE&&b.optInt("controllerId",0)>0&&
            b.optInt("controllerId",0)==t.optInt("identityController",-1)&&seen>0&&cap>=seen&&
            now>=cap&&now-seen<=13_500;
    }
}
