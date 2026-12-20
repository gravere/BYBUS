package com.lody.virtual.client.automation;

import org.json.JSONException;
import org.json.JSONObject;

/** One Start may use a newly observed background hand. No receipt grants a retry. */
public final class LimbusBackgroundBattleStart {
    public static final String HOLD="backgroundHiddenBar", PROOF="startProof", ISSUED="startIssued";
    private static final String CAPTURED="backgroundStartCapturedAt";
    private static final long MAX_AGE=2_500L;

    private LimbusBackgroundBattleStart() {}

    private static JSONObject held(JSONObject task) {
        JSONObject response=task==null ? null : task.optJSONObject("battleResponse");
        if (response==null || !"selecting".equals(task.optString("battlePhase")) ||
                !Boolean.FALSE.equals(response.opt("start"))) return null;
        JSONObject witness=response.optJSONObject(HOLD);
        return witness!=null && witness.optBoolean("confirmed") &&
                witness.optLong("phase")==task.optLong("phaseSince") ? witness : null;
    }

    public static boolean required(JSONObject task, JSONObject request) {
        return request!=null && (request.has(CAPTURED) ||
                "start".equals(request.optString("purpose")) && held(task)!=null);
    }

    /** The ordinary gesture veto applies from readback, including its queued gap. */
    static long cutoff(JSONObject request) {
        if (request==null || !"start".equals(request.optString("purpose"))) return 0;
        long at=request.optLong(CAPTURED,-1), enqueued=request.optLong("createdAt");
        return at>0 && at<=enqueued && enqueued-at<=MAX_AGE ? at : 0;
    }

    private static boolean inScope(JSONObject proof, JSONObject frame, JSONObject request, long now) {
        if (proof==null || frame==null || request==null || !"start".equals(request.optString("purpose")) ||
                request.optBoolean("guardStartRetry") || request.optString("id").isEmpty() ||
                !"observing".equals(frame.optString("status")) ||
                frame.optBoolean("truncated") || frame.optBoolean("displayTransition") || frame.optBoolean("touchActive"))
            return false;
        final long at=proof.optLong("at"), seen=frame.optLong("capturedElapsed", -1);
        final long expires=proof.optLong("until"), created=request.optLong("createdAt");
        final long generation=proof.optLong("generation");
        if (at<=0 || seen<at || seen>now || created<at || created>now ||
                now>expires || expires-at>MAX_AGE || generation<=0 ||
                request.optLong("generation")!=generation || frame.optLong("generation")<generation ||
                frame.optInt("pid")!=proof.optInt("pid") || proof.optInt("pid")<=0 ||
                request.optInt("pid")!=proof.optInt("pid") || proof.optLong("epoch")<=0 ||
                frame.optLong("displayEpoch")!=proof.optLong("epoch") ||
                request.optLong("displayEpoch")!=proof.optLong("epoch") ||
                frame.optBoolean("privateDisplay")!=proof.optBoolean("private") ||
                (!frame.optBoolean("privateDisplay")&&!frame.optBoolean("focused")) ||
                proof.optInt("control")==0 || request.optInt("control")!=proof.optInt("control") ||
                proof.optString("path").isEmpty() || !request.optString("path").equals(proof.optString("path")))
            return false;
        final JSONObject b=frame.optJSONObject("battle");
        final String selected=proof.optString("selections");
        return b!=null && b.optBoolean("supported") && b.optBoolean("endEnabled") &&
                proof.optInt("controller")!=0 && proof.optInt("controller")==request.optInt("battleController") &&
                proof.optInt("controller")==b.optInt("controllerId") &&
                proof.optInt("round",-1)>=1 && proof.optInt("round")==request.optInt("battleRound",-1) &&
                proof.optInt("round")==b.optInt("round",-1) &&
                proof.optInt("wave",-2)==b.optInt("waveIndex",-1) &&
                (!request.has("battleWave") || request.optInt("battleWave",-2)==proof.optInt("wave",-1)) &&
                !selected.isEmpty() && selected.length()<=8192 && selected.equals(LimbusBattleSlots.selections(b));
    }

    /** Called on the same proven host frame, before publishing any request. */
    public static boolean amend(JSONObject task, JSONObject frame, JSONObject request, long now) {
        if (!required(task,request)) return true;
        JSONObject witness=held(task);
        JSONObject proof=witness==null ? null : witness.optJSONObject(PROOF);
        if (witness==null || witness.has(ISSUED) || task.has("pending") ||
                !"running".equals(task.optString("status")) || !inScope(proof,frame,request,now) ||
                frame.optLong("capturedElapsed")!=proof.optLong("at") ||
                frame.optLong("generation")!=proof.optLong("generation")) return false;
        JSONObject touch=frame.optJSONObject("lastUserInput");
        if (proof.optLong("manual",-1)!=(touch==null?0:touch.optLong("at"))) return false;
        try {
            request.put(CAPTURED,proof.optLong("at")).put("slotSelections",proof.optString("selections"));
            witness.put(ISSUED,request.optString("id"));
            return true;
        } catch (JSONException invalidJson) {
            // The caller will not publish this request without a complete proof.
            witness.remove(ISSUED);
            return false;
        }
    }

    /** Recheck exact live card/target identities and manual precedence before DOWN. */
    public static boolean matches(JSONObject task, JSONObject frame, JSONObject request, long now, long manualAt) {
        JSONObject witness=held(task);
        JSONObject proof=witness==null ? null : witness.optJSONObject(PROOF);
        if (proof==null || !inScope(proof,frame,request,now)) return false;
        String id=request.optString("id");
        JSONObject pending=task.optJSONObject("pending");
        long cut=cutoff(request);
        long drawn=frame.optLong("displayLastFrameElapsed",-1);
        if(frame.optLong("capturedElapsed")<request.optLong("createdAt") ||
                (proof.optBoolean("private") && (frame.optLong("displayFrames")<=proof.optLong("frames") ||
                    drawn<=proof.optLong("rendered") || now<drawn || now-drawn>MAX_AGE))) return false;
        return pending!=null && id.equals(pending.optString("id")) && id.equals(witness.optString(ISSUED)) &&
                "running".equals(task.optString("status")) &&
                cut==proof.optLong("at") && manualAt==proof.optLong("manual",-1) && manualAt>=0 && manualAt<cut &&
                request.optString("slotSelections").equals(proof.optString("selections"));
    }
}
