package com.lody.virtual.client.automation;

import org.json.JSONObject;

/** Only the observer that could have consumed a request may certify it never reached DOWN. */
public final class LimbusInputCancellation {
    private LimbusInputCancellation() {}

    public static boolean unconsumed(JSONObject task, JSONObject command, String consumedId,
                                     int pid, long observerStarted, long now) {
        if (task == null || command == null || !command.optBoolean("cancelled")) return false;
        JSONObject pending = task.optJSONObject("pending");
        if (pending == null) return false;
        String id = command.optString("id");
        String owner = task.optString("id");
        long created = pending.optLong("createdAt", -1);
        return !id.isEmpty() && !id.equals(consumedId) && id.equals(pending.optString("id")) &&
            !owner.isEmpty() && owner.equals(pending.optString("task")) &&
            pid > 0 && pending.optInt("pid") == pid && created >= observerStarted && created <= now;
    }
}
