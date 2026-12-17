package com.lody.virtual.client.automation;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Read-only poll header, never used to authorise a touch. During a burst
 * several polls can read exactly the same task. Compare fresh bytes (not
 * timestamps) and retain only the fields used by the observation worker.
 */
public final class LimbusPollTask {
    private static final String[] FIELDS = {"id","status","pending","battleOptions",
            "helmBase","mirrorGuide","rabbitLineup","egoIntent"};
    private byte[] source;
    private JSONObject header;

    public synchronized JSONObject read(byte[] bytes) throws JSONException {
        if (bytes == null) { clear(); return null; }
        if (Arrays.equals(bytes,source)) return header;
        clear();
        JSONObject full = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        JSONObject result = new JSONObject();
        for (String key : FIELDS) if (full.has(key)) result.put(key,full.get(key));
        if (bytes.length <= 64 * 1024 && LimbusCruiseLifecycle.active(result.optString("status"))) {
            source = bytes; // exclusive snapshot from AtomicFile.readFully
            header = result;
        }
        return result;
    }

    public synchronized void clear() { source = null; header = null; }
}
