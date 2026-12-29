package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** The guest repeats these checks on the post-raycast frame immediately
 * before touch delivery. Never infer consent from a button name or text. */
public final class LimbusBoughInput {
    private LimbusBoughInput() {}
    public static final String PURPOSE="battle_bough";
    private static JSONObject unique(JSONArray rows,String key,int wanted){
        if(rows==null||rows.length()>64)return null;
        JSONObject found=null;
        for(int i=0;i<rows.length();i++){
            JSONObject r=rows.optJSONObject(i);
            if(r==null||!(r.opt(key) instanceof Number)||r.optInt(key)!=wanted)continue;
            if(found!=null)return null;
            found=r;
        }
        return found;
    }
    private static int id(JSONObject row,String name){
        if(row==null||!(row.opt(name) instanceof Number))return 0;
        return row.optInt(name);
    }
    public static boolean targeted(int key){return key==60101||key==50101;}
    public static boolean live(JSONObject ui){
        return ui!=null&&!ui.optBoolean("ambiguous")&&!ui.optBoolean("animating");
    }
    public static boolean blocked(JSONObject ui){
        return ui==null||Boolean.FALSE.equals(ui.opt("canUse"))||
            ui.optInt("remaining",-1)==0||ui.optInt("displayed",-1)==0;
    }
    public static boolean usable(JSONObject r){
        return r!=null&&Boolean.TRUE.equals(r.opt("allowed"))&&!r.optBoolean("used")&&
            !Boolean.FALSE.equals(r.opt("active"))&&
            (r.optInt("usedToday",0)==0||r.optInt("bonus",0)>0);
    }
    public static boolean listed(JSONObject ui,int key){
        if(ui==null)return false;
        JSONArray rows=ui.optJSONArray("book");
        return rows==null||usable(unique(rows,"key",key));
    }
    public static JSONObject slot(JSONObject ui,int key){
        return unique(ui.optJSONArray("slots"),"key",key);
    }
    private static boolean identity(JSONObject battle,JSONObject tx){
        JSONArray slots=battle.optJSONArray("defenseSlots");
        int unit=tx.optInt("unit"),who=tx.optInt("sinner");
        if(slots==null||slots.length()>64||unit==0||who<1||who>12)return false;
        boolean found=false;
        for(int i=0;i<slots.length();i++){
            JSONObject s=slots.optJSONObject(i);
            if(s==null||s.optInt("unit")!=unit)continue;
            if(s.optInt("identity")/100!=100+who||s.optInt("hp")<=0)return false;
            if(s.optBoolean("playable"))found=true;
        }
        return found;
    }
    // Some game builds expose the battle-unit instance here, others the
    // equipped identity. Both must map to one and the same living participant.
    public static int recipient(JSONObject battle,JSONObject tx,JSONObject popup){
        if(battle==null||tx==null||popup==null||!identity(battle,tx))return 0;
        int unit=tx.optInt("unit"),who=tx.optInt("sinner"),identity=0;
        JSONArray team=battle.optJSONArray("defenseSlots"),units=popup.optJSONArray("units");
        for(int i=0;i<team.length();i++) {
            JSONObject actor=team.optJSONObject(i);
            if(actor==null||actor.optInt("unit")!=unit)continue;
            int equipped=actor.optInt("identity");
            if(identity!=0&&equipped!=identity)return 0;
            identity=equipped;
        }
        if(identity/100!=100+who||units==null)return 0;
        // Prefer the bound instance and reject collisions rather than treating
        // a deployment index or a visual position as a character number.
        JSONObject exact=unique(units,"unit",unit);
        JSONObject equipped=unique(units,"unit",identity);
        if(exact!=null&&equipped!=null&&exact!=equipped)return 0;
        if(exact!=null)return unit;
        if(equipped==null)return 0;
        for(int i=0;i<team.length();i++){
            JSONObject actor=team.optJSONObject(i);
            if(actor!=null&&actor.optInt("unit")!=unit&&
                (actor.optInt("unit")==identity||actor.optInt("identity")==identity))return 0;
        }
        return identity;
    }
    private static boolean permitted(JSONObject opts,JSONObject tx){
        if(opts==null||!opts.optBoolean("enabled"))return false;
        JSONObject r=unique(opts.optJSONArray("boughs"),"power",tx.optInt("key"));
        return r!=null&&r.optInt("turn")==tx.optInt("round")&&r.optInt("sinner")==tx.optInt("sinner")&&
            r.optBoolean("tails")==tx.optBoolean("tails")&&r.optInt("ego")==tx.optInt("abilityEgo");
    }
    /** Returns the live button instance, or zero when evidence is insufficient. */
    public static int control(JSONObject battle,JSONObject tx,String step){
        if(battle==null||tx==null)return 0;
        JSONObject ui=battle.optJSONObject("sapling");
        if(!live(ui)||tx.optInt("round")<1||ui.optInt("turn")!=tx.optInt("round")||
            tx.optInt("controller")==0||battle.optInt("controllerId")!=tx.optInt("controller")||
            !battle.optBoolean("active")||!battle.optBoolean("turnKnown")||battle.optInt("round")!=tx.optInt("round")||
            battle.optInt("egoAnimation")!=0||battle.optBoolean("guardDrawing"))return 0;
        JSONObject ego=battle.optJSONObject("ego");
        if(ego!=null&&ego.optBoolean("open"))return 0;
        int key=tx.optInt("key");
        boolean target=targeted(key);
        if(!target&&key!=90101&&key!=80101&&key!=70101)return 0;
        boolean menu=ui.optBoolean("menu");
        JSONObject popup=ui.optJSONObject("target");
        if("open".equals(step)){
            if(menu||popup!=null||ui.optBoolean("locked")||Boolean.FALSE.equals(ui.opt("active"))||
                blocked(ui)||!listed(ui,key)||battle.optBoolean("selectedAll")||
                target&&!identity(battle,tx))return 0;
            return id(ui,"open");
        }
        if(!tx.optBoolean("opened"))return 0;
        if(popup!=null){
            if(!target||popup.optInt("key")!=key||popup.optInt("instance")==0||
                    popup.optInt("instance")!=tx.optInt("popup"))return 0;
            boolean asked=popup.optBoolean("asked");
            if("decline".equals(step))return asked&&tx.optBoolean("asked")?id(popup,"decline"):0;
            if("back".equals(step))return !asked?id(popup,"cancel"):0;
            if(blocked(ui)||!tx.optBoolean("selectedPower")||!identity(battle,tx))return 0;
            int unit=recipient(battle,tx,popup),face=tx.optBoolean("tails")?1:0;
            if(unit==0)return 0;
            JSONObject candidate=unique(popup.optJSONArray("units"),"unit",unit);
            if(candidate==null||Boolean.FALSE.equals(candidate.opt("active")))return 0;
            if("unit".equals(step))return !asked&&popup.optInt("unit")!=unit?id(candidate,"pick"):0;
            if(!popup.optBoolean("selected")||popup.optInt("unit")!=unit)return 0;
            if(key==50101){
                if(!popup.optBoolean("options"))return 0;
                JSONObject side=unique(popup.optJSONArray("faces"),"face",face);
                if(side==null||Boolean.FALSE.equals(side.opt("active")))return 0;
                if("face".equals(step))return !asked&&(!popup.optBoolean("optionSet")||popup.optInt("face",-1)!=face)?id(side,"pick"):0;
                if(!popup.optBoolean("optionSet")||popup.optInt("face",-1)!=face)return 0;
            }
            if("target".equals(step))return !asked&&!tx.optBoolean("asked")?id(popup,"confirm"):0;
            if("apply".equals(step)&&asked&&tx.optBoolean("asked")&&
                popup.optInt("ask")!=0&&popup.optInt("ask")==tx.optInt("ask"))return id(popup,"apply");
            return 0;
        }
        if(!menu||ui.optInt("owner")==0||ui.optInt("owner")!=tx.optInt("owner"))return 0;
        if("cancel".equals(step))return id(ui,"cancel");
        if(blocked(ui))return 0;
        JSONObject item=slot(ui,key);if(!usable(item))return 0;
        if("pick".equals(step)){
            if(ui.optInt("selected")==key || item.optBoolean("selected") || item.optBoolean("iconSelected"))return 0;
            int icon=id(item,"icon");
            if(icon!=0){
                JSONObject match=unique(ui.optJSONArray("slots"),"icon",icon);
                return match==item?icon:0;
            }
            return id(item,"pick");
        }
        if("confirm".equals(step)&&ui.optInt("selected")==key&&!Boolean.FALSE.equals(item.opt("selected"))&&
            (!target||identity(battle,tx)))return id(ui,"confirm");
        return 0;
    }
    public static boolean matches(JSONObject task,JSONObject frame,JSONObject request,JSONObject target){
        if(task==null||frame==null||target==null||request==null)return false;
        JSONObject tx=task.optJSONObject("boughIntent");
        if(tx==null||tx.optInt("pid")!=frame.optInt("pid")||frame.optBoolean("displayTransition")||
            frame.optBoolean("touchActive")||request.optLong("generation")!=tx.optLong("sentFrame")||
            tx.optLong("epoch",-1)!=frame.optLong("displayEpoch",-2))return false;
        JSONObject touch=frame.optJSONObject("lastUserInput");
        if(touch!=null&&touch.optLong("at")>tx.optLong("touch"))return false;
        String verb=tx.optString("sent");
        boolean closing="decline".equals(verb)||"back".equals(verb)||"cancel".equals(verb);
        JSONObject opts=task.optJSONObject("battleOptions");
        if(!closing&&(!permitted(opts==null?null:opts.optJSONObject("smart"),tx)||task.has("smartNext")))return false;
        int ctrl=control(frame.optJSONObject("battle"),tx,verb);
        return ctrl!=0&&ctrl==target.optInt("id")&&ctrl==tx.optInt("control")&&ctrl==request.optInt("control");
    }
}
