
package com.lody.virtual.client.automation;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class LimbusSpiderAimTest {
    @Test public void targetMustRemainOnTheSamePapaActorInThisExactBattle() throws Exception {
        JSONObject papa = new JSONObject().put("action", 84).put("enemyUnit", 8128)
                .put("enemyActor", 414).put("hp", 100).put("control", 750);
        JSONObject chick = new JSONObject().put("action", 85).put("enemyUnit", 8127)
                .put("enemyActor", 415).put("hp", 100).put("control", 751);
        JSONObject run = new JSONObject().put("dungeon", 8).put("floor", 1)
                .put("theme", 1101).put("stage", 2061826).put("hard", false);
        JSONObject battle = new JSONObject().put("spiderEncounterKnown", true).put("focused", true)
                .put("controllerId", 12).put("round", 3).put("spiderRun", run)
                .put("defenseTargets", new JSONArray().put(papa).put(chick));
        JSONObject proof = new JSONObject().put("phase", "Papa").put("bossActor", 414).put("bossUnit", 8128)
                .put("controller", 12).put("round", 3)
                .put("steps", new JSONArray().put(new JSONObject().put("action", 10).put("target", 84)));
        JSONObject requested = new JSONObject().put("action", 10).put("target", 84);
        assertTrue(LimbusSpiderProof.matchesAim(battle, proof, requested));
        assertFalse(LimbusSpiderProof.matchesAim(battle, proof, requested.put("target", 85)));
        requested.put("target", 84);
        assertFalse(LimbusSpiderProof.matchesAim(battle, proof, requested.put("action", 11)));
        requested.put("action", 10);
        assertFalse(LimbusSpiderProof.matchesAim(battle.put("round", 4), proof, requested));
        battle.put("round", 3);
        assertFalse(LimbusSpiderProof.matchesAim(battle, proof, requested.put("target", 85)));
        requested.put("target", 84);
        papa.put("enemyActor", 415);
        assertFalse(LimbusSpiderProof.matchesAim(battle, proof, requested));
        papa.put("enemyActor", 414).put("hp", 0);
        assertFalse(LimbusSpiderProof.matchesAim(battle, proof, requested));
        papa.put("hp", 100);
        run.put("stage", 2063331);
        assertFalse(LimbusSpiderProof.matchesAim(battle, proof, requested));
    }
}
