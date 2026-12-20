package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class LimbusSpiderExecutionGateTest {
    private JSONObject policy(JSONObject rule) throws Exception {
        return new JSONObject().put("enabled",true).put("rules",new JSONArray().put(rule));
    }

    @Test public void stockSpiderKeepsExistingFlagsAndRequiresIndependentDebugOptIn() throws Exception {
        JSONObject stock=policy(new JSONObject().put("default","Spider"));
        JSONObject task=new JSONObject().put("helmBase",new JSONObject());
        assertEquals(20,LimbusHelmCapture.flags(task,stock));
        assertFalse(LimbusHelmCapture.spiderExecutionQa(stock,false));
        assertTrue(LimbusHelmCapture.spiderExecutionQa(stock,true));
        assertFalse(LimbusHelmCapture.spiderVideo(stock));
        assertFalse(LimbusHelmCapture.spiderExecutionQa(stock.put("guardTurns",1),true));
    }

    @Test public void debugTraceDoesNotSelectUnconfiguredDisabledOrNonSpiderRules() throws Exception {
        assertFalse(LimbusHelmCapture.spiderExecutionQa(new JSONObject().put("enabled",true),true));
        assertFalse(LimbusHelmCapture.spiderExecutionQa(policy(new JSONObject().put("family","Solo")),true));
        assertFalse(LimbusHelmCapture.spiderExecutionQa(policy(new JSONObject().put("default","Spider")
                .put("tuning",new JSONObject().put("enabled",false))),true));
        JSONObject video=policy(new JSONObject().put("default","Spider")
                .put("tuning",new JSONObject().put("spiderVideo",true)));
        assertTrue(LimbusHelmCapture.spiderVideo(video));
        assertEquals(132,LimbusHelmCapture.flags(null,video)); // original video bit, no new diagnostic bit
        assertEquals(0,LimbusHelmCapture.flags(null,video)&LimbusHelmCapture.SPIDER_EXECUTION_TRACE);
        assertFalse(LimbusHelmCapture.spiderExecutionQa(video,false));
    }
}
