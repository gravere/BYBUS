package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;

/** Recheck the live hand before DOWN. Pooled slots reuse the same view and path. */
public final class LimbusSmartInput {
    private LimbusSmartInput() {}
    public static final String RESTORED_ORDINARY_FENCE = "restoredOrdinaryFence";
    private static final String RESTORED_CUTOFF = "restoredOrdinaryManualAfter";

    private static long positiveLong(Object value) {
        if (!(value instanceof Integer || value instanceof Long)) return -1;
        long v = ((Number)value).longValue();
        return v > 0 ? v : -1;
    }

    /** Only a same-turn hand derived from a confirmed preview restore carries this
     * earlier cutoff. A later slot rebase may retire the caster but not the fence. */
    private static long restoredCutoff(JSONObject task, JSONObject request) {
        final String purpose = request.optString("purpose");
        if (!"start".equals(purpose) && !"select".equals(purpose) && !"battle_smart".equals(purpose)
                && !"battle_defense".equals(purpose) &&
                !(purpose.startsWith("battle_ego_") && !"battle_ego_speed".equals(purpose))) return 0;
        JSONObject hand = task == null ? null : task.optJSONObject("smartHand");
        if (hand == null || !hand.has(RESTORED_ORDINARY_FENCE)) return 0;
        int pid = request.optInt("pid"), controller = request.optInt("battleController"), round = request.optInt("battleRound");
        if (!Boolean.TRUE.equals(hand.opt(RESTORED_ORDINARY_FENCE)) || !hand.optBoolean("slotRebased")
                || pid <= 0 || controller == 0 || round <= 0
                || !(pid+"/"+controller+"/"+round).equals(hand.optString("slotScope"))) return -1;
        long value = positiveLong(hand.opt("slotManualAfter")), created = positiveLong(request.opt("createdAt"));
        return value > 0 && value <= created ? value : -1;
    }

    public static boolean attachRestoredCutoff(JSONObject task, JSONObject frame, JSONObject request) {
        long value = restoredCutoff(task, request);
        if (value == 0) return !request.has(RESTORED_CUTOFF);
        if (value < 0) return false;
        JSONObject input = frame.optJSONObject("lastUserInput");
        if (input != null && input.optLong("at") >= value) return false;
        try {
            request.put(RESTORED_CUTOFF, value);
            return true;
        } catch (org.json.JSONException ignored) {
            return false;
        }
    }

    static boolean restoredCutoffMatches(JSONObject task, JSONObject request) {
        long value = restoredCutoff(task, request);
        return value == 0 ? !request.has(RESTORED_CUTOFF)
                : value > 0 && positiveLong(request.opt(RESTORED_CUTOFF)) == value;
    }

    /** Semantic proof of an unchanged ordinary chain, including the selected
     * skill behind each pooled view. Shared by host observation and the DOWN gate. */
    /** Read a real ordinary selection, including a card wrapped outside the drawer.
     * The native fallback requires the selected view and the live action to share
     * the same UnitSin and ordinary skill. Do not infer it from a target. */
    public static int pickedOrdinarySkill(JSONObject row) {
        if(row==null||row.optBoolean("selectedDefense")||row.optBoolean("unableToAct")||row.optInt("picked")==0)
            return 0;
        int picked=row.optInt("picked"),found=0,count=0;
        JSONArray cards=row.optJSONArray("hand");
        if(cards!=null)for(int i=0;i<cards.length();i++) {
            JSONObject card=cards.optJSONObject(i);
            if(card!=null && card.optInt("id")==picked) {++count;found=card.optInt("skill");}
        }
        int model=row.opt("linkedOrdinarySkill") instanceof Number ? row.optInt("linkedOrdinarySkill") : 0;
        if(count>1 || count==1 && (found<=0 || model>0 && found!=model))return 0;
        return count==1 ? found : Math.max(0,model);
    }

    public static String ordinaryChain(JSONObject battle) {
        if (battle==null || !Boolean.FALSE.equals(battle.opt("focused")) ||
                !battle.optBoolean("defenseComplete") || !battle.optBoolean("tactics")) return null;
        JSONArray slots=battle.optJSONArray("defenseSlots");
        if (slots==null || slots.length()==0 || slots.length()>64 || slots.length()!=battle.optInt("slotCount")) return null;
        java.util.TreeMap<Integer,JSONObject> sorted=new java.util.TreeMap<>();
        for(int i=0;i<slots.length();i++) {
            JSONObject row=slots.optJSONObject(i);
            if(row==null || row.optInt("action")==0 || row.optInt("identity")<=0 || !row.has("picked") ||
                    sorted.put(row.optInt("action"),row)!=null) return null;
        }
        StringBuilder shape=new StringBuilder();
        for(JSONObject row:sorted.values()) {
            int selected=0, picked=row.optInt("picked");
            JSONObject cast=null;
            if(picked!=0 && !row.optBoolean("selectedDefense")) {
                cast=LimbusBattleSlots.selectedEgo(battle,row);
                selected=cast!=null?cast.optInt("selectedSkill"):pickedOrdinarySkill(row);
                if(selected<=0)return null;
            }
            shape.append(row.optInt("action")).append('/').append(row.optInt("identity")).append('/')
                .append(row.optInt("unit")).append('/').append(picked).append('/').append(selected).append('/')
                .append(row.optBoolean("selectedDefense")).append('/').append(row.optBoolean("equipped")).append('/')
                .append(row.optInt("defense")).append('/').append(row.has("evade")?row.optBoolean("evade"):"?").append('/')
                .append(row.optBoolean("playable")).append('/').append(row.optBoolean("unableToAct"));
            if(cast!=null)shape.append("/ego/").append(cast.optInt("selected")).append('/').append(cast.optString("mode"));
            shape.append(';');
        }
        return shape.toString();
    }

    /** A new correction request must still yield to manual input since the
     * original operation, not merely since this later request was queued. */
    static long manualCutoff(JSONObject request) {
        JSONObject input=request.optJSONObject("smartInput");
        final long queued=request.optLong("createdAt");
        Object stored=request.opt("sameMirrorManualCutoff");
        // A same-run scope can only tighten the existing cut-off, never move it
        // forward. The same check covers actual DOWN and pending UP.
        long fence=(stored instanceof Integer||stored instanceof Long)?((Number)stored).longValue():queued;
        long created=fence>0&&fence<=queued?fence:queued;
        long background=LimbusBackgroundBattleStart.cutoff(request);
        if(background>0)created=Math.min(created,background);
        long restored=positiveLong(request.opt(RESTORED_CUTOFF));
        if(restored>0)created=Math.min(created,restored);
        if(input==null||!"battle_smart".equals(request.optString("purpose")))return created;
        JSONObject proof=input.optJSONObject("ordinaryCorrection");
        JSONObject reopen=input.optJSONObject("ordinaryGuardReopen");
        JSONObject commit=input.optJSONObject("ordinaryGuardCommit");
        JSONObject relocation=input.optJSONObject("ordinaryRelocation");
        long after=input.optLong("ordinaryLinkAfter",created);
        for(JSONObject p:new JSONObject[]{proof,reopen,commit,relocation})if(p!=null)after=Math.min(after,p.optLong("after"));
        return Math.min(created,after);
    }

    private static boolean sameCorrection(JSONObject desired,JSONObject input) {
        if (!sameOrdinaryProof(desired,input,"ordinaryCorrection",true)) return false;
        JSONObject a=desired.optJSONObject("ordinaryCorrection"), b=input.optJSONObject("ordinaryCorrection");
        if (a==null || !a.has("fromSkill") && !b.has("fromSkill")) return true;
        return a.optInt("fromSkill")>0 && a.optInt("fromSkill")==b.optInt("fromSkill") &&
            a.optInt("picked")!=0 && a.optInt("picked")==b.optInt("picked") &&
            a.opt("complete") instanceof Boolean && a.opt("complete").equals(b.opt("complete"));
    }

    private static boolean sameOrdinaryProof(JSONObject desired,JSONObject input,String key,boolean delivered) {
        JSONObject a=desired.optJSONObject(key), b=input.optJSONObject(key);
        if(a==null||b==null)return !desired.has(key)&&!input.has(key);
        for(String field:new String[]{"after","capturedElapsed","generation","renderedAfter","epoch","displayFrames","width","height"})
            if(!a.has(field) || !b.has(field) || a.optLong(field)!=b.optLong(field)) return false;
        if(delivered&&(!a.has("deliveredAt")||!b.has("deliveredAt")||a.optLong("deliveredAt")!=b.optLong("deliveredAt")))return false;
        for(String field:new String[]{"action","identity","unit","skill","control"})
            if((a.has(field)||b.has(field)||!delivered)&&(!a.has(field)||!b.has(field)||a.optInt(field)!=b.optInt(field)))return false;
        return a.optString("board").equals(b.optString("board"))&&a.optBoolean("privateDisplay")==b.optBoolean("privateDisplay")&&
            a.optBoolean("fullBoard")==b.optBoolean("fullBoard")&&a.optBoolean("rebound")==b.optBoolean("rebound");
    }

    static boolean ordinaryCorrectionMatches(JSONObject frame,JSONObject input) {
        JSONObject proof=input.optJSONObject("ordinaryCorrection");
        if(proof==null) return true;
        JSONObject battle=frame.optJSONObject("battle");
        String chain=proof.optBoolean("fullBoard")?LimbusOrdinaryGuardEvidence.board(battle):ordinaryChain(battle);
        long after=proof.optLong("after"), delivered=proof.optLong("deliveredAt"), captured=proof.optLong("capturedElapsed"),
            renderedAfter=proof.optLong("renderedAfter");
        JSONObject manual=frame.optJSONObject("lastUserInput");
        // A filled gap needs a replacement of one known attack. Never apply the
        // empty-gap retry to an occupied slot or toggle an already correct card.
        boolean replace=proof.has("fromSkill");
        if(replace) {
            if (battle==null || !proof.optBoolean("fullBoard") || !proof.has("action") ||
                proof.optInt("unit")==0 || !Boolean.FALSE.equals(battle.opt("focused")) ||
                !(proof.opt("complete") instanceof Boolean) || !proof.opt("complete").equals(battle.opt("selectedAll")) ||
                proof.optInt("picked")==0 || proof.optInt("picked")!=input.optInt("picked") ||
                input.optInt("picked")==input.optInt("swapTo",input.optInt("control")) || input.optInt("skill")<=0 ||
                input.optInt("fromSkill")<=0 || input.optInt("fromSkill")==input.optInt("skill") ||
                input.optInt("fromSkill")!=proof.optInt("fromSkill") || input.optBoolean("quick") ||
                input.optInt("target")!=0 || input.optInt("slotEnd")!=0 || input.has("ordinaryGap") ||
                input.has("ordinaryRelocation") || input.has("ordinaryGuardCommit") || input.has("ordinaryGuardReopen") ||
                input.optLong("ordinaryLinkAfter")!=after || captured-renderedAfter>1600 ||
                frame.optLong("capturedElapsed")-captured>1500) return false;
            JSONObject row=unique(battle,"defenseSlots","action",proof.optInt("action"));
            if (row==null || row.optBoolean("equipped") || row.optBoolean("unableToAct") ||
                LimbusBattleSlots.selectedEgo(battle,row)!=null || pickedOrdinarySkill(row)!=input.optInt("fromSkill"))return false;
        } else if (input.optInt("picked",-1)!=0 || battle==null || !Boolean.FALSE.equals(battle.opt("selectedAll")))return false;
        if(chain==null || !chain.equals(proof.optString("board")) || after<=0 || delivered<after ||
                renderedAfter<=delivered || captured-renderedAfter<200 ||
                !"card".equals(input.optString("stage")) || frame.optBoolean("truncated") ||
                frame.optBoolean("touchActive") || frame.optBoolean("displayTransition") ||
                frame.optLong("generation")<proof.optLong("generation") || frame.optLong("capturedElapsed")<captured ||
                frame.optLong("displayEpoch",-1)!=proof.optLong("epoch",-2) ||
                frame.optInt("width")!=proof.optInt("width") || frame.optInt("height")!=proof.optInt("height") ||
                frame.optBoolean("privateDisplay")!=proof.optBoolean("privateDisplay") ||
                manual!=null && manual.optLong("at")>=after) return false;
        if(proof.has("action")&&!sameOrdinarySlot(battle,input,proof,replace?proof.optInt("picked"):0))return false;
        return !proof.optBoolean("privateDisplay") ||
            frame.optLong("displayFrames")>=proof.optLong("displayFrames") && frame.optLong("displayLastFrameElapsed")>renderedAfter;
    }

    private static boolean ordinaryRelocationMatches(JSONObject frame,JSONObject input) {
        JSONObject proof=input.optJSONObject("ordinaryRelocation");
        if(proof==null)return !input.has("ordinaryRelocation");
        JSONObject battle=frame.optJSONObject("battle"),manual=frame.optJSONObject("lastUserInput");
        String board=LimbusOrdinaryGuardEvidence.board(battle);
        long after=proof.optLong("after"), first=proof.optLong("renderedAfter"), captured=proof.optLong("capturedElapsed");
        if(board==null||!board.equals(proof.optString("board"))||!Boolean.FALSE.equals(battle.opt("selectedAll"))||
            !"card".equals(input.optString("stage"))||input.optInt("picked",-1)!=0||input.has("ordinaryCorrection")||
            input.has("ordinaryGuardCommit")||input.has("ordinaryGuardReopen")||input.optInt("slotEnd")!=0||
            after<=0||first<=after||captured-first<200||captured-first>1600||proof.optInt("unit")==0||
            frame.optBoolean("truncated")||frame.optBoolean("touchActive")||frame.optBoolean("displayTransition")||
            frame.optLong("generation")<proof.optLong("generation")||frame.optLong("capturedElapsed")<captured||
            frame.optLong("displayEpoch",-1)!=proof.optLong("epoch",-2)||frame.optInt("width")!=proof.optInt("width")||
            frame.optInt("height")!=proof.optInt("height")||frame.optBoolean("privateDisplay")!=proof.optBoolean("privateDisplay")||
            manual!=null&&manual.optLong("at")>=after||!sameOrdinarySlot(battle,input,proof,0))return false;
        return !proof.optBoolean("privateDisplay")||frame.optLong("displayFrames")>=proof.optLong("displayFrames")&&
            frame.optLong("displayLastFrameElapsed")>first;
    }

    private static boolean sameOrdinarySlot(JSONObject battle,JSONObject input,JSONObject proof,int expectedPicked) {
        final int action=proof.optInt("action"),id=proof.optInt("control"),skill=proof.optInt("skill",-1);
        if(action==0||id==0||skill<0||input.optInt("action")!=action||input.optInt("swapTo",input.optInt("control"))!=id||
            input.optInt("skill",-1)!=skill||input.optInt("identity")!=proof.optInt("identity"))return false;
        JSONObject row=unique(battle,"defenseSlots","action",action);
        if(row==null||!row.optBoolean("playable")||row.optInt("identity")!=proof.optInt("identity")||
            proof.has("unit")&&row.optInt("unit")!=proof.optInt("unit")||row.optInt("picked",-1)!=expectedPicked||row.optBoolean("selectedDefense"))return false;
        JSONArray slots=battle.optJSONArray("defenseSlots");
        int owners=0;
        for(int i=0;i<slots.length();i++) {
            JSONObject other=slots.optJSONObject(i);
            if(other==null)return false;
            if(skill==0) {if(other.optInt("defense")==id)owners++;}
            else {
                JSONArray cards=other.optJSONArray("hand");
                if(cards!=null)for(int j=0;j<cards.length();j++) {
                    JSONObject card=cards.optJSONObject(j);
                    if(card!=null&&card.optInt("id")==id)owners++;
                }
            }
        }
        if(owners!=1)return false;
        if(skill==0)return row.optBoolean("equipped")&&row.optInt("defense")==id;
        JSONObject card=unique(row,"hand","id",id);
        return card!=null&&card.optInt("skill")==skill&&(!proof.optBoolean("rebound")||unique(row,"hand","skill",skill)==card);
    }

    private static JSONObject unique(JSONObject parent, String list, String key, int id) {
        JSONArray values=parent.optJSONArray(list);
        if (values==null || id==0) return null;
        JSONObject match=null;
        for (int i=0;i<values.length();i++) {
            JSONObject value=values.optJSONObject(i);
            if (value!=null && value.optInt(key)==id) {
                if (match!=null) return null;
                match=value;
            }
        }
        return match;
    }

    /** A fresh proof of the exact, fully linked ordinary guard chain. */
    public static String guardChain(JSONObject battle) {
        if (battle == null || battle.optBoolean("focused", true) ||
                !battle.optBoolean("defenseComplete") || !battle.optBoolean("tactics") ||
                !battle.optBoolean("selectedAll") || !battle.optBoolean("endEnabled")) return null;
        JSONArray slots = battle.optJSONArray("defenseSlots");
        if (slots == null || slots.length() < 2 || slots.length() != battle.optInt("slotCount")) return null;
        StringBuilder key = new StringBuilder();
        int linked = 0;
        for (int i=0; i<slots.length(); i++) {
            JSONObject row = slots.optJSONObject(i);
            if (row == null || row.optInt("identity") <= 0 ||
                    !row.has("picked") || unique(battle, "defenseSlots", "action", row.optInt("action")) != row)
                return null;
            if (row.optBoolean("unableToAct")) {
                if (row.optBoolean("playable", true) || row.optBoolean("selectedDefense") || row.optInt("picked") != 0) return null;
                key.append('x');
            } else if (row.optBoolean("selectedDefense")) linked++;
            else return null;
            key.append(row.optInt("action")).append('/').append(row.optInt("identity")).append('/')
               .append(row.optInt("picked")).append(';');
        }
        return linked > 0 ? key.toString() : null;
    }

    /** Cards can move to the other hand view when the drawer closes.
     * The Unity view id is only a control, not proof of the selected skill. */
    public static boolean orderedSkill(JSONObject row, JSONObject order) {
        if (row==null || order==null || row.optInt("action")==0 || row.optInt("action")!=order.optInt("action") ||
                row.optInt("identity")<=0 || row.optInt("identity")!=order.optInt("identity") ||
                order.optInt("skill")<=0 || row.optBoolean("selectedDefense")) return false;
        JSONObject card=unique(row,"hand","id",row.optInt("picked"));
        return card!=null && card.optInt("skill")==order.optInt("skill");
    }

    /** Freeze only the semantic identities accepted on the source frame, not UI view ids. */
    public static JSONArray guardSnapshot(JSONObject battle) throws org.json.JSONException {
        JSONArray guards=new JSONArray();
        JSONArray slots=battle==null?null:battle.optJSONArray("defenseSlots");
        if (slots==null) return guards;
        for (int i=0;i<slots.length();i++) {
            JSONObject row=slots.optJSONObject(i);
            if (row==null || !row.optBoolean("selectedDefense")) continue;
            JSONObject guard=new JSONObject().put("action",row.optInt("action"));
            if (row.has("identity")) guard.put("identity",row.optInt("identity"));
            if (row.has("unit")) guard.put("unit",row.optInt("unit"));
            if (row.optBoolean("evade")) guard.put("evade",true);
            if (battle.optBoolean("focused")) guard.put("target",row.optInt("targetAction"));
            guards.put(guard);
        }
        return guards;
    }

    /** The controller can publish selectedAll while reverting an earlier guard to an attack. */
    public static boolean guardsMatch(JSONObject battle, JSONArray guards) {
        if (guards==null || guards.length()==0 || battle==null || !battle.optBoolean("selectedAll") ||
                !battle.optBoolean("defenseComplete") || battle.optBoolean("guardDrawing")) return false;
        JSONArray slots=battle.optJSONArray("defenseSlots");
        if (slots==null || slots.length()!=battle.optInt("slotCount") || slots.length()>64 || guards.length()>slots.length()) return false;
        java.util.HashSet<Integer> actions=new java.util.HashSet<>();
        for(int i=0; i<guards.length(); i++) {
            JSONObject guard=guards.optJSONObject(i);
            if (guard==null || guard.optInt("action")==0 || !actions.add(guard.optInt("action")) ||
                    guard.optInt("identity")==0 && guard.optInt("unit")==0) return false;
            JSONObject row=unique(battle,"defenseSlots","action",guard.optInt("action"));
            if (row==null || !row.optBoolean("selectedDefense") || row.optBoolean("unableToAct") ||
                    guard.has("identity") && guard.optInt("identity")!=row.optInt("identity") ||
                    guard.has("unit") && guard.optInt("unit")!=row.optInt("unit") ||
                    guard.optBoolean("evade") && !row.optBoolean("evade") ||
                    battle.optBoolean("focused") && (row.optInt("targetAction")==0 || guard.has("target") && guard.optInt("target")==0) ||
                    guard.optInt("target")!=0 && (!battle.optBoolean("focused") ||
                        guard.optInt("target")!=row.optInt("targetAction"))) return false;
        }
        return true;
    }

    public static boolean ordersMatch(JSONObject battle, JSONObject hand) {
        if (hand==null || hand.optInt("orders")==0) return true;
        JSONArray links=hand.optJSONArray("links");
        if (links==null || battle==null || !battle.optBoolean("selectedAll") || !battle.optBoolean("defenseComplete") ||
                battle.optBoolean("focused")!=hand.optBoolean("focused")) return false;
        int count=0;
        for(int i=0;i<links.length();i++) {
            JSONObject order=links.optJSONObject(i);
            if (order==null || !order.optBoolean("ordered")) continue;
            JSONObject row=unique(battle,"defenseSlots","action",order.optInt("action"));
            if (!orderedSkill(row,order)) return false;
            if (battle.optBoolean("focused") && order.optInt("preferred")!=0 &&
                    row.optInt("targetAction")!=order.optInt("preferred")) return false;
            count++;
        }
        return count==hand.optInt("orders");
    }

    /** Re-resolve both slots on the same frame. Never turn a missing target
     * into a drag towards a screen coordinate or attack from another hand. */
    // Both ordered skills and E.G.O already validated the requested source.
    // A pooled target view is only a lookup key, never the identity of a link.
    public static int linkAction(JSONObject battle,int control) {
        if (battle==null || control==0 || !battle.optBoolean("turnKnown") ||
                battle.optInt("round")<=0 || battle.optInt("controllerId")==0) return 0;
        JSONObject enemy=unique(battle,"defenseTargets","control",control);
        if (enemy==null) return 0;
        int id=enemy.optInt("action");
        return id!=0 && unique(battle,"defenseTargets","action",id)==enemy ? id : 0;
    }

    // An arrow is not a duel. Only the edited, non-clashing block may
    // retain an arrow to this enemy. Unknown defenses and other links own it.
    // Used both when matching a new gap and on the actual input frame.
    public static boolean uncovered(JSONObject battle, JSONObject proof) {
        if (battle==null || proof==null || !battle.optBoolean("selectedAll") ||
                !battle.optBoolean("focused") || !battle.optBoolean("defenseComplete") ||
                !battle.optBoolean("tacticsDetail") || battle.optInt("controllerId")!=proof.optInt("controller") ||
                battle.optInt("round")!=proof.optInt("round")) return false;
        JSONArray slots=battle.optJSONArray("defenseSlots");
        if (slots==null || slots.length()!=battle.optInt("slotCount") || slots.length()>24) return false;
        int target=proof.optInt("target"), changed=proof.optInt("changed");
        JSONObject owner=unique(battle,"defenseSlots","action",proof.optInt("owner"));
        JSONObject edited=unique(battle,"defenseSlots","action",changed);
        if (owner==null || edited==null || edited.optInt("unit")!=proof.optInt("changedUnit") ||
                edited.optInt("identity")!=proof.optInt("changedIdentity") ||
                owner.optInt("unit")!=proof.optInt("unit") || owner.optInt("identity")!=proof.optInt("identity")) return false;
        JSONObject enemy=unique(owner,"threats","action",target);
        if (enemy==null || enemy.optInt("actor")!=proof.optInt("actor") || enemy.optInt("skill")!=proof.optInt("skill") ||
                !Boolean.FALSE.equals(enemy.opt("clashing")) || !enemy.optBoolean("redirect") ||
                !enemy.optBoolean("duel") || !Boolean.FALSE.equals(enemy.opt("random")) ||
                !Boolean.FALSE.equals(enemy.opt("multi")) || enemy.optBoolean("area") || enemy.optInt("weight")>1) return false;
        for (int i=0;i<slots.length();i++) {
            JSONObject slot=slots.optJSONObject(i);
            if (slot==null || slot.optInt("action")==0) return false;
            boolean points=slot.optInt("targetAction")==target;
            if (points && (slot!=edited || !slot.optBoolean("selectedDefense"))) return false;
            if (slot.optBoolean("selectedDefense") && (slot==edited || slot==owner)) {
                JSONObject defense=slot.optJSONObject("guardCard");
                if (slot.optBoolean("evade") || defense==null || !"GUARD".equals(defense.optString("kind"))) return false;
            }
            if (slot.optBoolean("unableToAct")) continue;
            JSONArray threats=slot.optJSONArray("threats");
            if (threats==null || threats.length()!=slot.optInt("incoming",-1)) return false;
            for (int j=0;j<threats.length();j++) {
                JSONObject t=threats.optJSONObject(j);
                if (t==null || t.optInt("action")==target && t!=enemy) return false;
            }
        }
        return true;
    }

    private static boolean canAssist(JSONObject frame, JSONObject b, JSONObject input, JSONObject row, JSONObject target) {
        JSONObject proof=input.optJSONObject("assist");
        int action=row.optInt("action");
        if (!b.optBoolean("selectedAll") || !b.optBoolean("tacticsDetail") ||
                row.optInt("unit")==0 || row.optInt("unit")!=input.optInt("unit") ||
                row.optInt("incoming",-1)!=0 || row.optInt("picked")!=input.optInt("control") ||
                row.optInt("targetAction")!=input.optInt("fromTarget") || !row.optBoolean("playable")) return false;
        if (input.has("assist")) {
            if (proof==null || !uncovered(b,proof) || proof.optInt("target")!=input.optInt("target") ||
                    proof.optLong("epoch")!=frame.optLong("displayEpoch",-1) || row.optInt("unit")==proof.optInt("unit")) return false;
            JSONObject touch=frame.optJSONObject("lastUserInput");
            if (touch!=null && touch.optLong("at")>=proof.optLong("since")) return false;
        }
        // Changing the source must not break a duel that was created
        // between planning and DOWN. Even an unchanged arrow can now clash.
        JSONArray slots=b.optJSONArray("defenseSlots");
        if (slots==null || slots.length()!=b.optInt("slotCount")) return false;
        int seen=0;
        for (int i=0;i<slots.length();i++) {
            JSONObject slot=slots.optJSONObject(i);
            if (slot==null || proof==null && slot.optInt("targetAction")==input.optInt("target")) return false;
            JSONArray attacks=slot.optJSONArray("threats");
            if (attacks==null) continue;
            for (int j=0;j<attacks.length();j++) {
                JSONObject attack=attacks.optJSONObject(j);
                if (attack==null || attack.optInt("action")==input.optInt("fromTarget")) return false;
                if (attack.optInt("action")!=input.optInt("target")) continue;
                if (++seen!=1 || attack.optBoolean("clashing") || !attack.optBoolean("duel") ||
                        !attack.optBoolean("redirect") || attack.optBoolean("random") || slot.optInt("unit")==row.optInt("unit") ||
                        !attack.has("speed") || row.optInt("speed")<=attack.optInt("speed")) return false;
            }
        }
        if (seen!=1) return false;
        JSONArray helpers=target.optJSONArray("helpers");
        if (helpers==null || helpers.length()>24) return false;
        for (int i=0;i<helpers.length();i++) if (helpers.optInt(i)==action) return true;
        return false;
    }

    /** Only a still-selected ordinary attack on the original enemy can be
     * replaced. The picker and all the other selected cards must be stable. */
    public static String focusedGuardBoard(JSONObject frame, int action, int target) {
        JSONObject battle=frame.optJSONObject("battle");
        if (battle==null || action==0 || target==0 || !battle.optBoolean("focused") ||
                !Boolean.FALSE.equals(battle.opt("guardDrawing")) || battle.optJSONObject("drawingFrom")!=null ||
                frame.optBoolean("truncated") || frame.optBoolean("touchActive") || frame.optBoolean("displayTransition") ||
                unique(battle,"defenseTargets","action",target)==null) return null;
        JSONObject slot=unique(battle,"defenseSlots","action",action);
        if (slot==null || !slot.optBoolean("playable") || slot.optBoolean("selectedDefense") ||
                !(slot.opt("equipped") instanceof Boolean) || slot.optBoolean("erodedThisTurn") ||
                slot.optBoolean("controlLocked") || slot.optInt("targetAction")!=target ||
                LimbusBattleSlots.selectedEgo(battle,slot,false)!=null || pickedOrdinarySkill(slot)<=0) return null;
        JSONObject attack=unique(slot,"hand","id",slot.optInt("picked"));
        if (attack==null || attack.optBoolean("allyRisk") || attack.optBoolean("support")) return null;
        return LimbusBattleSlots.selections(battle);
    }

    private static boolean sameGuardCorrection(JSONObject frame, JSONObject input) {
        if (!input.has("guardBoard")) return !input.has("guardAfter") && !input.has("guardEpoch");
        int action=input.optInt("action"),target=input.optInt("target");
        long started=input.optLong("guardAfter");
        JSONObject manual=frame.optJSONObject("lastUserInput");
        if (started<=0 || frame.optLong("capturedElapsed")<=started ||
                frame.optLong("displayEpoch",-1)!=input.optLong("guardEpoch",-2) ||
                manual!=null && manual.optLong("at")>=started ||
                !input.optString("guardBoard").equals(focusedGuardBoard(frame,action,target))) return false;
        JSONObject row=unique(frame.optJSONObject("battle"),"defenseSlots","action",action);
        if (row==null || row.optInt("unit")!=input.optInt("unit") || input.optInt("skill",-1)!=0 ||
                row.optInt("identity")!=input.optInt("identity") || row.optInt("picked")!=input.optInt("picked"))
            return false;
        if ("open".equals(input.optString("stage")))
            return input.optInt("slotEnd")==0 && !row.optBoolean("equipped") &&
                    row.optInt("portrait")==input.optInt("control");
        return "card".equals(input.optString("stage")) && input.optBoolean("guardPair") &&
                input.optInt("slotEnd")!=0 && row.optBoolean("equipped") &&
                row.optInt("defense")==input.optInt("control") && input.optInt("fromTarget")==target;
    }

    public static boolean canLink(JSONObject frame, JSONObject input) {
        if (input==null || !sameGuardCorrection(frame,input)) return false;
        JSONObject b=frame.optJSONObject("battle");
        if (b==null || input==null || !b.optBoolean("active") || !b.optBoolean("turnKnown") ||
                !b.optBoolean("tactics") || !b.optBoolean("defenseComplete") || !b.optBoolean("focused") ||
                frame.optBoolean("truncated") || frame.optBoolean("touchActive") || frame.optBoolean("displayTransition") ||
                !"card".equals(input.optString("stage")) || input.optBoolean("quick")) return false;
        boolean repair=input.optBoolean("repairLink");
        boolean vacant=input.optBoolean("vacantAttack");
        if (vacant && (!repair || input.optInt("skill")<=0 || input.optInt("unit")==0 ||
                input.optInt("picked",-1)!=0 || input.optBoolean("rearm") || input.optBoolean("guardPair")
                || b.optInt("egoAnimation")!=0 || (b.optJSONObject("ego")!=null && b.optJSONObject("ego").optBoolean("open")))) return false;
        boolean guardPair=input.optBoolean("guardPair");
        if (guardPair && (repair || input.optBoolean("rearm") || input.optInt("skill",-1)!=0)) return false;
        boolean guard=(repair || guardPair) && input.optInt("skill",-1)==0;
        if (!guard && input.optInt("skill")<=0) return false;
        int start=input.optInt("control"), end=input.optInt("slotEnd");
        JSONObject row=unique(b,"defenseSlots","action",input.optInt("action"));
        JSONObject target=unique(b,"defenseTargets","action",input.optInt("target"));
        if (start==0 || end==0 || start==end || row==null || !row.optBoolean("playable") ||
                row.optBoolean("selectedDefense") || row.optInt("identity")!=input.optInt("identity") ||
                row.optInt("picked",-1)!=input.optInt("picked",-2) ||
                target==null || unique(b,"defenseTargets","control",end)!=target) return false;
        if (input.optBoolean("focusSwap")) {
            // Replace a single ordinary card on its existing enemy action. This
            // proof is checked again on the guest's actual hit-test frame.
            if (guardPair || repair || input.optBoolean("cover") || input.has("assist") ||
                    !b.optBoolean("selectedAll") || !Boolean.FALSE.equals(b.opt("guardDrawing")) ||
                    row.optInt("unit")!=input.optInt("unit") || row.optInt("targetAction")!=input.optInt("target") ||
                    row.optInt("picked")==start || input.optInt("previousSkill")<=0 ||
                    pickedOrdinarySkill(row)!=input.optInt("previousSkill") ||
                    !input.optString("peerLinks").equals(LimbusBattleSlots.focusedPeers(b,row.optInt("action")))) return false;
            JSONObject previous=unique(row,"hand","id",row.optInt("picked"));
            if (previous==null || previous.optBoolean("allyRisk") || previous.optBoolean("support")) return false;
        }
        if ((input.optBoolean("cover") || input.has("assist")) && (guard || repair || !canAssist(frame,b,input,row,target))) return false;
        JSONObject source=unique(frame,"controls","id",start), dest=unique(frame,"controls","id",end);
        if (source==null || dest==null || !"battle_defense_target".equals(dest.optString("role"))) return false;
        if (repair) {
            if (vacant && (row.optInt("unit")!=input.optInt("unit") ||
                    !Boolean.FALSE.equals(row.opt("equipped")) || row.optBoolean("erodedThisTurn") ||
                    LimbusBattleSlots.selectedEgo(b,row)!=null)) return false;
            // Recheck at DOWN: a recovered link or an open picker owns the pointer.
            JSONArray slots=b.optJSONArray("defenseSlots");
            if (!Boolean.FALSE.equals(b.opt("guardDrawing")) || b.optBoolean("selectedAll",true) ||
                    row.optInt("targetAction",-1)!=0 || slots==null || slots.length()!=b.optInt("slotCount")) return false;
            for (int i=0; i<slots.length(); i++) {
                JSONObject other=slots.optJSONObject(i);
                if (other==null || unique(b,"defenseSlots","action",other.optInt("action"))!=other ||
                        other.optBoolean("selectedDefense") && other.optInt("targetAction")==0 ||
                        vacant && other!=row && other.optBoolean("playable") &&
                            (other.optInt("picked")==0 || other.optInt("targetAction")==0)) return false;
            }
        }
        if (guard) {
            if (!row.optBoolean("equipped") || row.optInt("defense")!=start ||
                    !"battle_defense_skill".equals(source.optString("role"))) return false;
            if (guardPair) {
                JSONArray slots=b.optJSONArray("defenseSlots");
                if (slots==null || slots.length()!=b.optInt("slotCount") || b.optBoolean("guardDrawing") ||
                        !b.has("selectedAll") || row.optInt("targetAction",-1)!=input.optInt("fromTarget",-2)) return false;
                if (input.optBoolean("vacantGuard")) {
                    if (b.optBoolean("selectedAll",true) || b.optJSONObject("drawingFrom")!=null ||
                            b.optInt("egoAnimation")!=0 || b.optJSONObject("ego")!=null && b.optJSONObject("ego").optBoolean("open") ||
                            input.optInt("unit")==0 || input.optInt("unit")!=row.optInt("unit")) return false;
                    for (int i=0;i<slots.length();i++) {
                        JSONObject other=slots.optJSONObject(i);
                        if (other==null || unique(b,"defenseSlots","action",other.optInt("action"))!=other ||
                                other!=row && !other.optBoolean("unableToAct") &&
                                (other.optInt("picked")==0 || other.optInt("targetAction")==0)) return false;
                    }
                }
                int picked=row.optInt("picked",-1);
                if (b.optBoolean("selectedAll")) {
                    // Replacing an ordinary attack is valid only if it is still the same card.
                    JSONObject card=unique(row,"hand","id",picked);
                    if (card==null || card.optInt("skill")<=0 || card.optInt("skill")!=input.optInt("fromSkill")) return false;
                } else if (!Boolean.FALSE.equals(b.opt("guardDrawing")) || picked!=0 ||
                        row.optInt("targetAction",-1)!=0 || input.optInt("fromSkill")!=0) return false;
            } else if (row.optInt("picked",-1)!=0) return false;
        } else {
            JSONObject card=unique(row,"hand","id",start);
            if (card==null || card.optInt("skill")!=input.optInt("skill") ||
                    repair && !vacant && row.optInt("picked")!=start ||
                    (vacant || input.optBoolean("focusSwap")) && (card.optBoolean("allyRisk") || card.optBoolean("support")) ||
                    !("battle_smart_skill".equals(source.optString("role")) || "battle_ego_slot".equals(source.optString("role")))) return false;
        }
        for (JSONObject slot : new JSONObject[]{source,dest}) {
            double x=slot.optDouble("x"), y=slot.optDouble("y");
            if (!slot.optBoolean("enabled") || !slot.optBoolean("located") || !slot.optBoolean("centered") ||
                    !(x>=0 && y>=0 && x<frame.optInt("width") && y<frame.optInt("height"))) return false;
        }
        return source.optDouble("x")!=dest.optDouble("x") || source.optDouble("y")!=dest.optDouble("y");
    }

    static JSONObject linkEndpoint(JSONObject frame, JSONObject request) {
        JSONObject input=request.optJSONObject("smartInput");
        if (!"battle_smart".equals(request.optString("purpose")) || !canLink(frame,input) ||
                request.optInt("control")!=input.optInt("control") || request.optInt("slotEnd")!=input.optInt("slotEnd") ||
                frame.optInt("hitTestTarget")!=input.optInt("control") || frame.optInt("hitTestEnd")!=input.optInt("slotEnd")) return null;
        JSONObject source=unique(frame,"controls","id",input.optInt("control"));
        JSONObject dest=unique(frame,"controls","id",input.optInt("slotEnd"));
        return source.optBoolean("hittable") && dest.optBoolean("hittable") ? dest : null;
    }

    /** Fixed defense is independent of the adaptive policy, but not of live slot identity. */
    static boolean matchesFixed(JSONObject task, JSONObject frame, JSONObject request, JSONObject hit) {
        JSONObject opts=task.optJSONObject("battleOptions");
        JSONObject smart=opts==null?null:opts.optJSONObject("smart");
        JSONObject desired=task.optJSONObject("defenseInput"), input=request.optJSONObject("defenseInput");
        JSONObject battle=frame.optJSONObject("battle");
        if (!"battle_defense".equals(request.optString("purpose")) || !LimbusHelmCapture.usesOrders(task) ||
                opts==null || desired==null || input==null || hit==null || battle==null ||
                !battle.optBoolean("active") || !battle.optBoolean("supported") || !battle.optBoolean("turnKnown") ||
                !battle.optBoolean("tactics") || !battle.optBoolean("defenseComplete") ||
                smart!=null && smart.optBoolean("enabled") && smart.optInt("guardTurns")!=0 ||
                !(opts.optBoolean("firstRoundDefense") && battle.optBoolean("firstRound") ||
                    opts.optInt("soloDefenseTurns")>task.optInt("soloDefenseUsed")) ||
                frame.optBoolean("truncated") || frame.optBoolean("touchActive") || frame.optBoolean("displayTransition") ||
                !request.has("battleRound") || battle.optInt("round",-1)!=request.optInt("battleRound") ||
                request.optInt("battleController")==0 || battle.optInt("controllerId")!=request.optInt("battleController") ||
                battle.optJSONObject("ego")!=null && battle.optJSONObject("ego").optBoolean("open")) return false;
        JSONArray slots=battle.optJSONArray("defenseSlots");
        if (slots==null || slots.length()!=battle.optInt("slotCount") || slots.length()==0 || slots.length()>64) return false;
        for (int i=0;i<slots.length();i++) {
            JSONObject row=slots.optJSONObject(i);
            if (row==null || unique(battle,"defenseSlots","action",row.optInt("action"))!=row) return false;
        }
        String stage=input.optString("stage"), waiting=input.optString("waiting"), role=hit.optString("role");
        if (waiting.isEmpty() || !waiting.equals(task.optString("defenseWaiting")) ||
                !waiting.equals(desired.optString("waiting")) || !stage.equals(desired.optString("stage"))) return false;
        for(String key:new String[]{"action","unit","identity","picked","fromTarget","control","target"})
            if (!desired.has(key) || !input.has(key) || desired.optInt(key)!=input.optInt(key)) return false;
        for(String key:new String[]{"equipped","selectedDefense"})
            if (!(desired.opt(key) instanceof Boolean) || !desired.opt(key).equals(input.opt(key))) return false;
        JSONObject row=unique(battle,"defenseSlots","action",input.optInt("action"));
        int id=input.optInt("control");
        if (row==null || row.optBoolean("unableToAct") || !row.optBoolean("playable") ||
                id==0 || id!=request.optInt("control") || id!=hit.optInt("id") ||
                input.optInt("unit")==0 || row.optInt("unit")!=input.optInt("unit") ||
                input.optInt("identity")<=0 || row.optInt("identity")!=input.optInt("identity") ||
                !row.has("picked") || row.optInt("picked")!=input.optInt("picked") ||
                row.optInt("targetAction")!=input.optInt("fromTarget") ||
                row.optBoolean("equipped")!=input.optBoolean("equipped") ||
                row.optBoolean("selectedDefense")!=input.optBoolean("selectedDefense")) return false;
        if (stage.equals("target")) {
            // Only finish this still-open pair. Never redirect a confirmed guard.
            JSONObject target=unique(battle,"defenseTargets","action",input.optInt("target"));
            return battle.optBoolean("focused") && !battle.optBoolean("selectedAll") &&
                row.optBoolean("equipped") && !(row.optBoolean("selectedDefense") && row.optInt("targetAction")!=0) &&
                target!=null && unique(battle,"defenseTargets","control",id)==target && role.equals("battle_defense_target");
        }
        if (row.optBoolean("selectedDefense") || input.optInt("target")!=0) return false;
        if (stage.equals("open")) return role.equals("battle_defense_portrait") &&
                id==row.optInt("portrait") && !row.optBoolean("equipped");
        return stage.equals("card") && role.equals("battle_defense_skill") &&
                id==row.optInt("defense") && row.optBoolean("equipped");
    }

    /** A regular encounter has one left-to-right chain. A button can keep its
     * object ID as its card changes from attack to defense while the row folds. */
    public static boolean firstGap(JSONObject b, int action) {
        JSONArray slots=b.optJSONArray("defenseSlots");
        if (!Boolean.FALSE.equals(b.opt("focused")) || !Boolean.FALSE.equals(b.opt("selectedAll"))
                || slots==null || slots.length()!=b.optInt("slotCount") || !b.optBoolean("defenseComplete")) return false;
        for (int i=0;i<slots.length();i++) {
            JSONObject r=slots.optJSONObject(i);
            if (r==null || !r.has("picked")) return false;
            if (r.optBoolean("unableToAct")) continue;
            if (!r.optBoolean("selectedDefense") && r.optInt("picked")==0)
                return r.optInt("action")==action && r.optBoolean("playable") && r.optInt("targetAction",-1)==0;
        }
        return false;
    }

    private static boolean sameGap(JSONObject frame, JSONObject b, JSONObject hit, JSONObject desired, JSONObject input) {
        if (!desired.has("ordinaryGap") && !input.has("ordinaryGap")) return true;
        JSONObject proof=input.optJSONObject("ordinaryGap"),saved=desired.optJSONObject("ordinaryGap");
        boolean restoring="restoreAttack".equals(input.optString("stage"));
        if (proof==null || saved==null || input.optBoolean("quick")==restoring || input.optInt("picked",-1)!=0 ||
                input.optInt("slotEnd")!=0 || input.optInt("target")!=0 || frame.optBoolean("touchActive") ||
                frame.optBoolean("displayTransition") || frame.optBoolean("truncated") ||
                !firstGap(b,input.optInt("action"))) return false;
        // The host and the guest deserialize separate copies. The same
        // number can have a different JVM type after a JSON round trip.
        for (String key:new String[]{"epoch","at","generation","first","id"})
            if (proof.isNull(key) || saved.isNull(key) || proof.optLong(key)!=saved.optLong(key)) return false;
        if (!proof.optString("board").equals(saved.optString("board")) ||
                proof.optInt("id")!=input.optInt("control") ||
                proof.optDouble("x")!=saved.optDouble("x") || proof.optDouble("y")!=saved.optDouble("y")) return false;
        long first=proof.optLong("first"),at=proof.optLong("at");
        JSONObject touch=frame.optJSONObject("lastUserInput");
        String board=LimbusOrdinaryGuardEvidence.board(b);
        double tolerance=Math.max(2.0,frame.optInt("height")/360.0);
        long captured=frame.optLong("capturedElapsed");
        return board!=null && board.equals(proof.optString("board")) && first>0 && at>first && at-first<=1500 &&
                captured>=at && captured-at<=1500 &&
                frame.optLong("generation")>=proof.optLong("generation") && frame.optLong("displayEpoch",-1)==proof.optLong("epoch",-2) &&
                (touch==null || touch.optLong("at")<first) && (!frame.optBoolean("privateDisplay") || frame.optLong("displayLastFrameElapsed")>first)
                && Math.abs(hit.optDouble("x")-proof.optDouble("x"))<=tolerance
                && Math.abs(hit.optDouble("y")-proof.optDouble("y"))<=tolerance;
    }

    // Reproject both cards at DOWN. A collapsed ordinary pair uses a shorter
    // vertical pitch than the expanded drawer. Keep X inside this one pair.
    static float[] swapEnd(JSONObject frame,JSONObject input) {
        if(input==null || input.optInt("swapTo")==0 || input.optInt("control")!=input.optInt("picked"))return null;
        JSONObject src=unique(frame,"controls","id",input.optInt("control"));
        JSONObject dest=unique(frame,"controls","id",input.optInt("swapTo"));
        int h=frame.optInt("height"),w=frame.optInt("width");
        if(h<=0||w<=0||src==null||dest==null||src==dest)return null;
        for(JSONObject c:new JSONObject[]{src,dest}) {
            String role=c.optString("role");
            if(!c.optBoolean("enabled")||!c.optBoolean("located")||!c.optBoolean("centered")||
                !("battle_smart_skill".equals(role)||"battle_ego_slot".equals(role)))return null;
        }
        double x=dest.optDouble("x"),y=dest.optDouble("y"),sy=src.optDouble("y"),dy=y-sy;
        if(!(x>0 && x<w && y>0 && y<h && sy>0 && sy<h &&
             Math.abs(src.optDouble("x")-x)<h*.11 && Math.abs(dy)>=h*.02 && Math.abs(dy)<=h*.2))return null;
        double end=sy+Math.copySign(Math.min(h*.19,Math.abs(dy)*3),dy);
        if(!(end>0 && end<h))return null;
        return new float[]{(float)x,(float)end};
    }

    /** A paired drag may stop at the game's target picker. A later enemy tap
     * has to belong to that same skill, not just the same screen position. */
    public static boolean openPair(JSONObject frame,JSONObject proof,int destination) {
        if(frame==null||proof==null||destination==0||frame.optBoolean("touchActive")||
            frame.optBoolean("truncated")||frame.optBoolean("displayTransition")||
            proof.optLong("epoch",-1)!=frame.optLong("displayEpoch",-2)||
            proof.optInt("pid")<=0||proof.optInt("pid")!=frame.optInt("pid"))return false;
        JSONObject battle=frame.optJSONObject("battle"),user=frame.optJSONObject("lastUserInput");
        if(battle==null||!battle.optBoolean("active")||!battle.optBoolean("turnKnown")||
            battle.optInt("controllerId")==0||proof.optInt("controller")!=battle.optInt("controllerId")||
            proof.optInt("round")<=0||proof.optInt("round")!=battle.optInt("round")||
            !battle.optBoolean("focused")||!battle.optBoolean("tactics")||!battle.optBoolean("defenseComplete")||
            !battle.optBoolean("guardDrawing")||battle.optBoolean("selectedAll",true)||
            battle.optInt("egoAnimation")!=0||battle.optJSONObject("ego")!=null&&battle.optJSONObject("ego").optBoolean("open")||
            proof.optLong("created")<=0||user!=null&&user.optLong("at")>=proof.optLong("created")||
            proof.optLong("at")<proof.optLong("created")||frame.optLong("capturedElapsed")<=proof.optLong("at")||
            frame.optLong("generation")<=proof.optLong("generation"))return false;
        int action=proof.optInt("action"), unit=proof.optInt("unit"), skill=proof.optInt("skill");
        int control=proof.optInt("source"), target=proof.optInt("target");
        if(action==0||unit==0||control==0||skill<=0||target==0||control==destination)return false;
        JSONObject row=unique(battle,"defenseSlots","action",action);
        if(row==null||!row.optBoolean("playable")||row.optBoolean("selectedDefense")||
            row.optInt("identity")!=proof.optInt("identity")||row.optInt("unit")!=unit||
            row.optInt("targetAction",-1)!=0||row.optInt("picked",-1)!=0&&row.optInt("picked")!=control)return false;
        JSONObject card=unique(row,"hand","id",control);
        if(card==null||card.optInt("skill")!=skill||card.optBoolean("allyRisk")||card.optBoolean("support"))return false;
        JSONObject line=battle.optJSONObject("drawingFrom");
        if(line!=null){
            if(line.optInt("control")!=control||line.optInt("action")!=action||
                line.optInt("unit")!=unit||line.optInt("identity")!=proof.optInt("identity")||
                line.optInt("skill")!=skill)return false;
        } else if(battle.has("drawingFrom") || row.optBoolean("equipped") ||
                !proof.optBoolean("previouslyLinked") && !proof.optBoolean("reopenedVacancy") &&
                !proof.optBoolean("focusSwap"))return false;
        if(proof.optBoolean("focusSwap") && !proof.optString("peerLinks")
                .equals(LimbusBattleSlots.focusedPeers(battle,action)))return false;
        if(proof.optBoolean("reopenedVacancy") && (!Boolean.FALSE.equals(row.opt("equipped")) ||
                row.optBoolean("erodedThisTurn") || row.optBoolean("unableToAct") ||
                LimbusBattleSlots.selectedEgo(battle,row)!=null))return false;
        JSONArray slots=battle.optJSONArray("defenseSlots");
        if(slots==null||slots.length()!=battle.optInt("slotCount")||slots.length()>64)return false;
        for(int i=0;i<slots.length();i++){
            JSONObject peer=slots.optJSONObject(i);
            if(peer==null)return false;
            if(peer==row||!peer.optBoolean("playable")||peer.optBoolean("unableToAct"))continue;
            if(peer.optInt("picked")==0||peer.optInt("targetAction")==0)return false;
        }
        JSONObject enemy=unique(battle,"defenseTargets","action",target);
        return enemy!=null&&enemy.optInt("control")==destination&&
            unique(battle,"defenseTargets","control",destination)==enemy;
    }

    /** A missing native line is only recoverable after our delivered gesture
     * opened a single empty attack. The owner, destination and all other
     * selections must still match. Called at planning AND on the DOWN frame. */
    public static String pickerWitness(JSONObject frame, JSONObject proof, int destination) {
        if (proof==null || !(proof.optBoolean("reopenedVacancy") || proof.optBoolean("focusSwap")) ||
                !openPair(frame,proof,destination)) return null;
        JSONObject board=frame.optJSONObject("battle");
        JSONObject row=unique(board,"defenseSlots","action",proof.optInt("action"));
        if (row==null || row.optInt("picked",-1)!=0 || row.optInt("targetAction",-1)!=0) return null;
        String peers=LimbusBattleSlots.focusedPeers(board,proof.optInt("action"));
        return peers==null ? null : destination+"|"+peers;
    }

    static boolean matches(JSONObject task, JSONObject frame, JSONObject request, JSONObject hit) {
        JSONObject opts=task.optJSONObject("battleOptions");
        JSONObject smart=opts==null?null:opts.optJSONObject("smart");
        JSONObject desired=task.optJSONObject("smartInput"), input=request.optJSONObject("smartInput");
        JSONObject battle=frame.optJSONObject("battle");
        if (smart==null || !smart.optBoolean("enabled") || desired==null || input==null ||
            battle==null || !battle.optBoolean("active") || !battle.optBoolean("supported") ||
            !battle.optBoolean("turnKnown") || !battle.optBoolean("tactics") || !battle.optBoolean("defenseComplete") ||
            !request.has("battleRound") || battle.optInt("round",-1)!=request.optInt("battleRound") ||
            request.optInt("battleController")==0 || battle.optInt("controllerId")!=request.optInt("battleController") ||
            battle.optJSONObject("ego")!=null && battle.optJSONObject("ego").optBoolean("open")) return false;
        String stage=input.optString("stage"), role=hit.optString("role");
        if (!stage.equals(desired.optString("stage")) || desired.optBoolean("quick")!=input.optBoolean("quick")) return false;
        JSONObject manual=frame.optJSONObject("lastUserInput");
        if (desired.has("ordinaryLinkAfter")!=input.has("ordinaryLinkAfter")||input.has("ordinaryLinkAfter")&&
                (input.optLong("ordinaryLinkAfter")<=0||input.optLong("ordinaryLinkAfter")!=desired.optLong("ordinaryLinkAfter")||
                    input.optLong("ordinaryLinkAfter")>request.optLong("createdAt")||
                    manual!=null&&manual.optLong("at")>=input.optLong("ordinaryLinkAfter")))return false;
        if (!sameCorrection(desired,input) || !ordinaryCorrectionMatches(frame,input)) return false;
        if (desired.has("guardBoard")!=input.has("guardBoard") || input.has("guardBoard") &&
                (!desired.optString("guardBoard").equals(input.optString("guardBoard")) ||
                desired.optInt("unit")!=input.optInt("unit") || desired.optLong("guardEpoch",-1)!=input.optLong("guardEpoch",-2) ||
                desired.optLong("guardAfter")!=input.optLong("guardAfter") ||
                input.optLong("guardAfter")>request.optLong("createdAt") || !sameGuardCorrection(frame,input))) return false;
        if (desired.has("swapTo") || input.has("swapTo")) {
            JSONObject proof=input.optJSONObject("ordinaryCorrection");
            if(proof==null || !proof.has("fromSkill") || !proof.optBoolean("complete") ||
                desired.optInt("swapTo")!=input.optInt("swapTo") || !battle.optBoolean("selectedAll") ||
                request.optInt("control")!=input.optInt("control") || input.optInt("swapTo")==input.optInt("picked") ||
                swapEnd(frame,input)==null) return false;
        }
        if(!sameOrdinaryProof(desired,input,"ordinaryRelocation",false)||!ordinaryRelocationMatches(frame,input))return false;
        if(!LimbusOrdinaryGuardEvidence.same(desired.optJSONObject("ordinaryGuardReopen"),input.optJSONObject("ordinaryGuardReopen"))||
                !LimbusOrdinaryGuardEvidence.same(desired.optJSONObject("ordinaryGuardCommit"),input.optJSONObject("ordinaryGuardCommit"))||
                !LimbusOrdinaryGuardEvidence.matches(frame,input))return false;
        if (desired.optBoolean("cover")!=input.optBoolean("cover") || input.optBoolean("cover") &&
                (input.optInt("slotEnd")==0 || desired.optInt("unit")!=input.optInt("unit") ||
                 desired.optInt("fromTarget")!=input.optInt("fromTarget"))) return false;
        if (desired.has("assist") || input.has("assist")) {
            JSONObject a=desired.optJSONObject("assist"), b=input.optJSONObject("assist");
            if (a==null || b==null || !input.optBoolean("cover")) return false;
            for (String key : new String[]{"owner","unit","identity","target","actor","skill","changed",
                    "changedUnit","changedIdentity","round","controller","epoch","since"})
                if (!a.has(key) || !b.has(key) || a.optLong(key)!=b.optLong(key)) return false;
        }
        if (desired.optBoolean("focusSwap")!=input.optBoolean("focusSwap") ||
                input.optBoolean("focusSwap") && (input.optInt("slotEnd")==0 ||
                    input.optInt("unit")!=desired.optInt("unit") ||
                    input.optInt("previousSkill")!=desired.optInt("previousSkill") ||
                    !input.optString("peerLinks").equals(desired.optString("peerLinks")))) return false;
        if (desired.optBoolean("rearm")!=input.optBoolean("rearm") ||
                desired.optBoolean("repairLink")!=input.optBoolean("repairLink") ||
                desired.optBoolean("vacantAttack")!=input.optBoolean("vacantAttack") ||
                input.optBoolean("vacantAttack") && desired.optInt("unit")!=input.optInt("unit") ||
                desired.optBoolean("guardPair")!=input.optBoolean("guardPair") ||
                desired.optBoolean("vacantGuard")!=input.optBoolean("vacantGuard") ||
                input.optBoolean("vacantGuard") && (!input.optBoolean("guardPair") || desired.optInt("unit")!=input.optInt("unit")) ||
                (input.optBoolean("repairLink") || input.optBoolean("guardPair")) && input.optInt("slotEnd")==0 ||
                input.optBoolean("guardPair") && (desired.optInt("fromTarget")!=input.optInt("fromTarget") ||
                        desired.optInt("fromSkill")!=input.optInt("fromSkill"))) return false;
        if (desired.optInt("sourceControl")!=input.optInt("sourceControl") ||
                desired.optInt("slotEnd")!=input.optInt("slotEnd") || request.optInt("slotEnd")!=input.optInt("slotEnd") ||
                input.optInt("slotEnd")!=0 && !canLink(frame,input)) return false;
        if (!sameGap(frame,battle,hit,desired,input)) return false;
        if (input.optBoolean("quick") && (!stage.equals("card") || !battle.has("focused") ||
            battle.optBoolean("focused"))) return false;
        if (input.optBoolean("quick") && (battle.optBoolean("selectedAll")
                ? input.optInt("picked")==0
                : !battle.has("selectedAll") || input.optInt("picked")!=0 || (input.optInt("skill",-1)!=0 && !input.has("ordinaryGap")))) return false;
        for(String key:new String[]{"action","identity","picked","skill","control","target"})
            if (!desired.has(key) || !input.has(key) || input.optInt(key)!=desired.optInt(key)) return false;
        int id=input.optInt("control");
        JSONObject row=unique(battle,"defenseSlots","action",input.optInt("action"));
        if (id==0 || id!=hit.optInt("id") || row==null || !row.optBoolean("playable") ||
            input.optInt("identity")<=0 || input.optInt("identity")!=row.optInt("identity")) return false;
        if (!input.optBoolean("guardPair") && (desired.has("fromSkill") || input.has("fromSkill"))) {
            int sourceSkill=input.optInt("fromSkill");
            JSONObject source=unique(row,"hand","id",row.optInt("picked"));
            // Rebinding a pooled view can change its skill without changing its id.
            if (!stage.equals("card") || !battle.has("focused") || battle.optBoolean("focused") ||
                    !battle.optBoolean("selectedAll") && !input.has("ordinaryCorrection") || input.optInt("skill")<=0 || sourceSkill<=0 ||
                    !desired.has("fromSkill") || desired.optInt("fromSkill")!=sourceSkill ||
                    source==null || source.optInt("skill")!=sourceSkill) return false;
        }
        if(desired.optBoolean("pairPicker")!=input.optBoolean("pairPicker"))return false;
        if(input.optBoolean("pairPicker")){
            JSONObject hand=task.optJSONObject("smartHand");
            JSONObject proof=hand==null?null:hand.optJSONObject("openPair");
            if(proof==null||!"target".equals(stage)||!role.equals("battle_defense_target")||
                input.optInt("sourceControl")!=desired.optInt("sourceControl")||
                input.optInt("sourceControl")!=proof.optInt("source")||proof.optInt("action")!=input.optInt("action")||
                input.optInt("skill")!=proof.optInt("skill")||input.optInt("target")!=proof.optInt("target")||
                input.optInt("unit")!=desired.optInt("unit")||input.optInt("unit")!=proof.optInt("unit")||
                !openPair(frame,proof,id))return false;
            if (proof.has("targetDelivered")) {
                long sent=proof.optLong("targetDelivered");
                if (proof.optInt("attempts")!=2 || sent<=0 || frame.optLong("capturedElapsed")<=sent ||
                        frame.optLong("generation")<=proof.optLong("targetGeneration") ||
                        frame.optLong("capturedElapsed")-sent>3500) return false;
                if (input.optBoolean("witnessRetry")!=desired.optBoolean("witnessRetry") ||
                        (!battle.has("drawingFrom") || input.optBoolean("witnessRetry")) &&
                            (!input.optBoolean("witnessRetry") || !proof.optString("pickerWitness")
                                .equals(pickerWitness(frame,proof,id)))) return false;
            } else if(input.optBoolean("witnessRetry"))return false;
        }
        if (desired.optBoolean("vacantPicker")!=input.optBoolean("vacantPicker")) return false;
        if (input.optBoolean("vacantPicker") && (!stage.equals("target") ||
                input.optInt("sourceControl")==0 || input.optInt("unit")==0 ||
                input.optInt("unit")!=desired.optInt("unit") || row.optInt("unit")!=input.optInt("unit") ||
                !Boolean.TRUE.equals(battle.opt("guardDrawing")) || frame.optBoolean("displayTransition") ||
                frame.optBoolean("truncated") || row.optBoolean("equipped")))return false;
        if (stage.equals("target")) {
            // A late target tap must not redirect a newly confirmed defense.
            if (input.optInt("skill")==0 && (!row.optBoolean("equipped") ||
                row.optInt("targetAction")!=0 && row.optBoolean("selectedDefense"))) return false;
            if(input.optInt("sourceControl")!=0) {
                JSONObject source=unique(row,"hand","id",input.optInt("sourceControl"));
                if(input.optInt("skill")<=0 || source==null || source.optInt("skill")!=input.optInt("skill") ||
                        row.optBoolean("selectedDefense") || !row.has("picked") || row.optInt("picked")!=input.optInt("picked") ||
                        row.optInt("targetAction")!=0 || frame.optBoolean("touchActive")) return false;
            }
            JSONObject target=unique(battle,"defenseTargets","action",input.optInt("target"));
            return target!=null && target.optInt("control")==id && role.equals("battle_defense_target") &&
                battle.optBoolean("focused") && !battle.optBoolean("selectedAll");
        }
        if (!row.has("picked") || row.optInt("picked")!=input.optInt("picked") || row.optBoolean("selectedDefense")) return false;
        if (stage.equals("restoreAttack")) {
            int old=input.optInt("restoreCard");
            return old!=0 && old==desired.optInt("restoreCard") && input.has("ordinaryGap") && input.optInt("skill")>0 &&
                    role.equals("battle_defense_portrait") && id==row.optInt("portrait") && row.optBoolean("equipped") &&
                    old==row.optInt("defense") && unique(row,"hand","id",old)==null;
        }
        if (stage.equals("open")) return input.optInt("skill")==0 && role.equals("battle_defense_portrait")
            && id==row.optInt("portrait") && !row.optBoolean("equipped");
        if (!stage.equals("card")) return false;
        if (input.optBoolean("rearm")) {
            JSONArray slots=battle.optJSONArray("defenseSlots");
            if (input.optInt("skill",-1)!=0 || !battle.optBoolean("focused") ||
                    battle.optBoolean("selectedAll",true) || !Boolean.FALSE.equals(battle.opt("guardDrawing")) ||
                    row.optInt("picked",-1)!=0 || row.optInt("targetAction",-1)!=0 ||
                    frame.optBoolean("touchActive") || slots==null || slots.length()!=battle.optInt("slotCount") ||
                    unique(battle,"defenseTargets","action",input.optInt("target"))==null) return false;
            for(int i=0;i<slots.length();i++) {
                JSONObject other=slots.optJSONObject(i);
                if (other==null || unique(battle,"defenseSlots","action",other.optInt("action"))!=other ||
                        other!=row && other.optBoolean("playable",true) &&
                        !other.optBoolean("selectedDefense") && other.optInt("picked")==0) return false;
            }
        }
        if (input.optInt("skill")==0) return role.equals("battle_defense_skill") &&
            id==row.optInt("defense") && row.optBoolean("equipped");
        JSONObject card=unique(row,"hand","id",input.optInt("swapTo",id));
        return card!=null && (role.equals("battle_smart_skill") || role.equals("battle_ego_slot"))
            && card.optInt("skill")==input.optInt("skill");
    }
}
