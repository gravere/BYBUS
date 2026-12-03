package com.lody.virtual.client.automation;

import org.json.JSONException;
import org.json.JSONObject;
import java.util.Iterator;

/** One immutable parsed native capture; each poll owns its mutable window-state envelope. */
public final class LimbusObservationPayload {
    private String source;
    private JSONObject base;
    private long received;
    private long capturedElapsed;
    public static final class Frame {
        public final JSONObject value;
        public final boolean changed;
        private Frame(JSONObject value, boolean changed) { this.value=value; this.changed=changed; }
    }
    public synchronized Frame read(String payload, long now) throws JSONException {
        return read(payload, now, now);
    }
    public synchronized Frame read(String payload, long now, long uptime) throws JSONException {
        boolean changed=base==null || !payload.equals(source);
        if(changed) {
            JSONObject parsed=new JSONObject(payload);
            base=parsed;source=payload;received=now;
            long captured=parsed.optLong("capturedMs",-1);
            long age=uptime-captured;
            capturedElapsed=captured>=0 && age>=0 && age<=now ? now-age : 0;
        }
        // Nested native data is read-only. Do not parse it again just to update focus,
        // display epoch or a manual touch, nor mutate an envelope queued for input.
        JSONObject copy=new JSONObject();
        for(Iterator<String> keys=base.keys();keys.hasNext();) {
            String key=keys.next();copy.put(key,base.get(key));
        }
        copy.put("receivedElapsed",received);
        copy.put("capturedElapsed",capturedElapsed);
        return new Frame(copy,changed);
    }
    public synchronized void clear() {source=null;base=null;received=0;capturedElapsed=0;}
}
