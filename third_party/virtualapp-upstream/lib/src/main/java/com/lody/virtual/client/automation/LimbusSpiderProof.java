package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashSet;

/** The same final-board proof is checked by the host and just before guest Start. */
public final class LimbusSpiderProof {
    private LimbusSpiderProof() {}

    public static boolean targetMatches(JSONObject battle, JSONObject proof, int target) {
        if (battle==null || proof==null || target==0 || proof.optInt("bossActor")==0 ||
                proof.optInt("bossUnit")!=8128 || !battle.optBoolean("focused")) return false;
        JSONObject row=unique(battle.optJSONArray("defenseTargets"),"action",target);
        return row!=null && row.optInt("enemyActor")==proof.optInt("bossActor") &&
                row.optInt("enemyUnit")==proof.optInt("bossUnit") && row.optInt("hp")>0 && row.optInt("control")!=0;
    }

    /** A selected view may wrap the committed skill without retaining the hand id. */
    public static boolean skillMatches(JSONObject proof, JSONObject row, JSONObject order) {
        if(proof==null||row==null||order==null||row.optBoolean("selectedDefense")||
                row.optInt("action")!=order.optInt("action")||row.optInt("identity")!=10415||
                order.optInt("identity")!=10415)return false;
        JSONObject step=unique(proof.optJSONArray("steps"),"action",row.optInt("action"));
        return step!=null && !step.optBoolean("guard") && step.optInt("unit")==row.optInt("unit") &&
                step.optInt("skill")==order.optInt("skill") && step.optInt("skill")/100==10415 &&
                LimbusSmartInput.pickedOrdinarySkill(row)==step.optInt("skill");
    }

    static boolean matchesAim(JSONObject battle, JSONObject proof, JSONObject order) {
        if(proof==null || !"Papa".equals(proof.optString("phase")) ||
                order==null || order.optInt("target")==0) return true;
        if(battle==null || !Boolean.TRUE.equals(battle.opt("spiderEncounterKnown")) ||
                battle.optInt("controllerId")!=proof.optInt("controller") ||
                battle.optInt("round")!=proof.optInt("round"))return false;
        JSONObject run=battle.optJSONObject("spiderRun");
        if(run==null || run.optInt("dungeon")!=8 || !Boolean.FALSE.equals(run.opt("hard")) ||
                run.optInt("floor")!=1 || run.optInt("theme")!=1101 || run.optInt("stage")!=2061826)return false;
        JSONObject step=unique(proof.optJSONArray("steps"),"action",order.optInt("action"));
        return step!=null && step.optInt("target")==order.optInt("target") &&
                targetMatches(battle,proof,order.optInt("target"));
    }

    public static boolean matches(JSONObject battle, JSONObject proof) {
        if(battle==null || proof==null || !battle.optBoolean("active") || !battle.optBoolean("turnKnown") ||
                !battle.optBoolean("tactics") || !battle.optBoolean("defenseComplete") ||
                !battle.optBoolean("selectedAll") || !battle.optBoolean("endEnabled") ||
                battle.optBoolean("guardDrawing") || !Boolean.TRUE.equals(battle.opt("spiderEncounterKnown")) ||
                !Boolean.valueOf(proof.optBoolean("focused")).equals(battle.opt("focused")) ||
                !"MIRROR_DUNGEON".equals(battle.optString("stageType")) ||
                proof.optInt("controller")==0 || proof.optInt("controller")!=battle.optInt("controllerId") ||
                proof.optInt("round")<=0 || proof.optInt("round")!=battle.optInt("round")) return false;
        JSONObject run=battle.optJSONObject("spiderRun"), saved=proof.optJSONObject("run");
        if(run==null || saved==null || run.optInt("dungeon")!=8 || !Boolean.FALSE.equals(run.opt("hard"))) return false;
        for(String key:new String[]{"dungeon","floor","theme","stage"})
            if(!run.has(key)||!saved.has(key)||run.optInt(key)!=saved.optInt(key))return false;
        String phase=proof.optString("phase");
        boolean boss="Papa".equals(phase);
        boolean dashboard="DashboardTwo".equals(phase)||"DashboardOne".equals(phase);
        if(!boss&&!dashboard&&!"Sacrifice".equals(phase))return false;
        if(boss && (run.optInt("floor")!=1 || run.optInt("theme")!=1101 || run.optInt("stage")!=2061826 ||
                !battle.optBoolean("focused")))return false;
        if(dashboard && (run.optInt("floor")!=1 || run.optInt("theme")!=1101 || run.optInt("stage")<2061801 ||
                run.optInt("stage")>2061815 || battle.optBoolean("focused")))return false;
        JSONArray slots=battle.optJSONArray("defenseSlots"), steps=proof.optJSONArray("steps");
        if(slots==null || steps==null || slots.length()<1 || slots.length()>64 || slots.length()!=battle.optInt("slotCount") ||
                slots.length()!=proof.optInt("size") || steps.length()<1 || steps.length()>slots.length() ||
                ((boss||dashboard)&&steps.length()!=slots.length()))return false;
        HashSet<Integer> actions=new HashSet<>();
        int third=0,guarded=0;
        for(int i=0;i<steps.length();i++) {
            JSONObject step=steps.optJSONObject(i);
            if(step==null || step.optInt("action")==0 || !actions.add(step.optInt("action")) ||
                    step.optInt("unit")==0 || step.optInt("identity")!=10415)return false;
            JSONObject row=unique(slots,"action",step.optInt("action"));
            if(row==null || row.optInt("unit")!=step.optInt("unit") || row.optInt("identity")!=10415 ||
                    row.optBoolean("unableToAct"))return false;
            if(step.optBoolean("guard")) {
                if(boss || !row.optBoolean("selectedDefense") || !row.optBoolean("evade") ||
                        row.optInt("selectedDefenseSkill")!=1041504 ||
                        (battle.optBoolean("focused")&&row.optInt("targetAction")==0))return false;
                guarded++;
            } else {
                if("Sacrifice".equals(phase) || !skillMatches(proof,row,step))return false;
                JSONObject card=unique(row.optJSONArray("hand"),"id",row.optInt("picked"));
                int tier=step.optInt("tier");
                if(tier<1 || tier>3 || (card!=null&&card.optInt("tier")!=tier))return false;
                if(tier==3)third++;
                if(boss && (step.optInt("target")!=row.optInt("targetAction") ||
                        !targetMatches(battle,proof,step.optInt("target"))))return false;
            }
        }
        if("DashboardTwo".equals(phase))return third==2 && guarded==steps.length()-2;
        if("DashboardOne".equals(phase))return third==1 && guarded==0;
        return true;
    }

    private static JSONObject unique(JSONArray rows, String field, int id) {
        if(rows==null || rows.length()>128 || id==0)return null;
        JSONObject result=null;
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.optJSONObject(i);
            if(row==null || row.optInt(field)!=id)continue;
            if(result!=null)return null;
            result=row;
        }
        return result;
    }
}
