package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** Evidence for reopening one collapsed ordinary guard drawer, not a retry by position. */
public final class LimbusOrdinaryGuardEvidence {
    private LimbusOrdinaryGuardEvidence() {}

    public static String board(JSONObject battle) {
        return boardWithoutOneTarget(battle,0);
    }

    /** Used to tell target progress from an unrelated board edit, not to permit
     * a correction or guest DOWN on a changed target. */
    public static String boardWithoutOneTarget(JSONObject battle,int without) {
        String chain=LimbusSmartInput.ordinaryChain(battle);
        JSONArray slots=battle==null?null:battle.optJSONArray("defenseSlots");
        if(chain==null || slots==null) return null;
        java.util.ArrayList<JSONObject> rows=new java.util.ArrayList<>();
        for(int i=0;i<slots.length();i++) {
            JSONObject row=slots.optJSONObject(i);
            if(row==null)return null;
            if(row.optBoolean("unableToAct")) {
                if(!Boolean.FALSE.equals(row.opt("playable"))||row.optInt("picked",-1)!=0||row.optBoolean("selectedDefense"))return null;
            } else if(!row.has("portrait") || !row.has("targetAction")) return null;
            rows.add(row);
        }
        StringBuilder key=new StringBuilder(chain);
        for(JSONObject row:rows) {
            key.append('|').append(row.optInt("action")).append('/').append(row.optBoolean("unableToAct")?"inactive":row.optInt("portrait"))
                .append('/').append(row.optInt("action")==without?0:row.optInt("targetAction"));
        }
        return key.toString();
    }

    public static String otherSlots(JSONObject battle,int action) {
        if(board(battle)==null) return null;
        try {
            JSONObject copy=new JSONObject(battle.toString());
            JSONArray slots=copy.getJSONArray("defenseSlots"), others=new JSONArray();
            boolean found=false;
            for(int i=0;i<slots.length();i++) {
                JSONObject row=slots.getJSONObject(i);
                if(row.optInt("action")==action) {if(found)return null;found=true;}
                else others.put(row);
            }
            if(!found)return null;
            if(others.length()==0)return "empty";
            copy.put("defenseSlots",others).put("slotCount",others.length());
            return board(copy);
        } catch(org.json.JSONException invalid) {return null;}
    }

    public static boolean same(JSONObject a,JSONObject b) {
        if(a==null || b==null)return a==null&&b==null;
        for(String field:new String[]{"after","deliveredAt","capturedElapsed","generation","renderedAfter",
                "epoch","displayFrames","width","height","action","identity","unit","portrait","control"})
            if(!a.has(field)||!b.has(field)||a.optLong(field)!=b.optLong(field))return false;
        return a.optString("board").equals(b.optString("board"))&&a.optBoolean("privateDisplay")==b.optBoolean("privateDisplay");
    }

    public static boolean matches(JSONObject frame,JSONObject input) {
        boolean commit=input.has("ordinaryGuardCommit");
        JSONObject proof=input.optJSONObject(commit?"ordinaryGuardCommit":"ordinaryGuardReopen");
        if(proof==null)return !input.has("ordinaryGuardCommit")&&!input.has("ordinaryGuardReopen");
        if(commit&&input.has("ordinaryGuardReopen"))return false;
        JSONObject battle=frame.optJSONObject("battle");
        String shape=board(battle);
        long after=proof.optLong("after"), delivered=proof.optLong("deliveredAt"), captured=proof.optLong("capturedElapsed"),
            rendered=proof.optLong("renderedAfter");
        if(shape==null||!shape.equals(proof.optString("board"))||after<=0||delivered<after||rendered<=delivered||captured-rendered<200||
                !(commit?"card":"open").equals(input.optString("stage"))||input.optInt("skill",-1)!=0||input.optInt("picked",-1)!=0||
                input.optInt("action")!=proof.optInt("action")||input.optInt("identity")!=proof.optInt("identity")||
                input.optInt("control")!=proof.optInt("control")||!commit&&proof.optInt("control")!=proof.optInt("portrait")||
                input.has("ordinaryCorrection")||input.optInt("slotEnd")!=0||
                !Boolean.FALSE.equals(battle.opt("selectedAll"))||frame.optBoolean("truncated")||frame.optBoolean("touchActive")||
                frame.optBoolean("displayTransition")||frame.optLong("generation")<proof.optLong("generation")||
                frame.optLong("capturedElapsed")<captured||frame.optLong("displayEpoch",-1)!=proof.optLong("epoch",-2)||
                frame.optInt("width")!=proof.optInt("width")||frame.optInt("height")!=proof.optInt("height")||
                frame.optBoolean("privateDisplay")!=proof.optBoolean("privateDisplay"))return false;
        JSONObject user=frame.optJSONObject("lastUserInput");
        if(user!=null&&user.optLong("at")>=after)return false;
        JSONArray slots=battle.optJSONArray("defenseSlots");
        int portraits=0,defenses=0;JSONObject target=null;
        for(int i=0;i<slots.length();i++) {
            JSONObject row=slots.optJSONObject(i);
            if(row.optInt("portrait")==proof.optInt("portrait"))portraits++;
            if(row.optInt("defense")==proof.optInt("control"))defenses++;
            if(row.optInt("action")==proof.optInt("action"))target=row;
        }
        if(portraits!=1||target==null||target.optInt("unit")!=proof.optInt("unit")||
                target.optInt("identity")!=proof.optInt("identity")||!target.optBoolean("playable")||
                target.optInt("picked",-1)!=0||!Boolean.valueOf(commit).equals(target.opt("equipped"))||
                (commit?defenses!=1||target.optInt("defense")!=proof.optInt("control"):target.optInt("defense")!=0)||
                target.optBoolean("selectedDefense"))return false;
        return !proof.optBoolean("privateDisplay")||frame.optLong("displayFrames")>=proof.optLong("displayFrames")&&
            frame.optLong("displayLastFrameElapsed")>rendered;
    }
}
