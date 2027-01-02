package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** Verify the two live deck toggles again on the game side, just before DOWN. */
public final class LimbusFormationOrder {
    private LimbusFormationOrder() {}

    private static JSONObject token(JSONArray controls, int id) {
        JSONObject found=null;
        if (controls == null || id==0) return null;
        for (int n=0;n<controls.length();n++) {
            JSONObject c=controls.optJSONObject(n);
            if (c==null || c.optInt("id")!=id) continue;
            if (found!=null || !c.optBoolean("enabled") || !c.optBoolean("located") || !c.optBoolean("centered")) return null;
            found=c;
        }
        return found;
    }

    public static boolean allowed(JSONObject task,JSONObject frame,JSONObject request,int height,double drag){
        if(task==null||frame==null||request==null||height<=0||!Double.isFinite(drag)||Math.abs(drag)<.015||
                Math.abs(drag)>.34||request.has("dragX")||request.has("holdMs")||request.has("slotEnd")||
                !task.optBoolean("syncOnly")||task.has("plan")||frame.optBoolean("truncated")||
                frame.optBoolean("displayTransition")||frame.optBoolean("touchActive"))return false;
        final JSONObject tx=task.optJSONObject("teamOrder");
        final JSONObject move=request.optJSONObject("teamOrderMove");
        final JSONObject issued=tx==null?null:tx.optJSONObject("move");
        if (tx==null || (!"swap".equals(tx.optString("mode")) && !"align".equals(tx.optString("mode"))) ||
                issued==null || move==null || tx.optInt("pid",-1)!=frame.optInt("pid") ||
                move.optLong("epoch",-1)!=frame.optLong("displayEpoch",-2))return false;
        for(String key:new String[]{"source","destination","origin","target","epoch"})
            if(!issued.has(key)||!move.has(key)||issued.optLong(key)!=move.optLong(key))return false;
        final int from=move.optInt("source",-1),to=move.optInt("destination",-1);
        final int a=move.optInt("origin"),b=move.optInt("target");
        if(from==to||from<0||to<0||from>=40||to>=40||a==b||a!=request.optInt("control"))return false;
        JSONArray models=frame.optJSONArray("models"), controls=frame.optJSONArray("controls");
        JSONObject deck=null,formation=null;
        final JSONObject source=token(controls,a),dest=token(controls,b);
        if(source==null||dest==null||models==null)return false;
        double y=source.optDouble("y"), end=dest.optDouble("y");
        double x=source.optDouble("x"), dx=dest.optDouble("x");
        double drop=y+drag*height;
        if(!Double.isFinite(x+dx+y+end+drop)||Math.abs(drop-(end+(end-y)*.25))>1.75||
                (drop-end)*(end-y)<=0 || Math.abs(drop-end)>=Math.abs(end-y)*.42||
                Math.abs(x-dx)>Math.max(4,frame.optInt("width")*.035))return false;
        int origins=0,targets=0;
        for(int i=0;i<models.length();i++) {
            JSONObject row=models.optJSONObject(i);
            if(row==null)continue;
            String type=row.optString("type");
            if("MainUI.FormationUIPanel".equals(type)){
                if(formation!=null||row.optBoolean("battle",true)||row.has("start"))return false;
                formation=row;
            }else if("MainUI.FormationUIDeckPanel".equals(type)){
                if(deck!=null)return false;
                deck=row;
            }else if("MainUI.FormationUIDeckToggle".equals(type)){
                double center=row.optDouble("centerY");
                if(!Double.isFinite(center))return false;
                if(row.optInt("select")==a && row.optInt("formationId",-1)==from && Math.abs(center-y)<=3)origins++;
                else if(row.optInt("select")==b && row.optInt("formationId",-1)==to && Math.abs(center-end)<=3)targets++;
                else if(center>=Math.min(y,end)-1 && center<=Math.max(y,end)+1)return false;
            }else if(type.endsWith("FormationDeckCodeUIPopup")||type.endsWith("FormationNameSettingsPopup"))return false;
        }
        return formation!=null && deck!=null && origins==1 && targets==1 &&
                x>deck.optDouble("scrollLeft")+2 && x<deck.optDouble("scrollRight")-2 &&
                dx>deck.optDouble("scrollLeft")+2 && dx<deck.optDouble("scrollRight")-2 &&
                Math.min(y,drop)>deck.optDouble("scrollTop")+2 && Math.max(y,drop)<deck.optDouble("scrollBottom")-2;
    }
}
