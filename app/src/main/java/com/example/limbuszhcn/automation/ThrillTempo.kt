package com.example.limbuszhcn.automation

import org.json.JSONObject

/** Only the stock Thrill guide owns this choice. A custom guard is a hard requirement. */
internal object ThrillTempo {
    const val KEY = "thrillPace"
    private val defaults = MirrorGuide.Thrill.battle()
    // Mirror variants of Fairy Lantern. Its lure heals the core on hit.
    private val healingLures = setOf(8117, 8233, 1037, 1308, 1357, 1407)
    private val healingSkills = setOf(135701, 135707, 130801, 130807)

    // Other preferences (e.g. animation speed) don't replace the guard trigger.
    private fun stockGuard(options:CruiseBattleOptions)=options.smart.let {
        it.enabled && it.guardIdentity==0 && it.guardTurns==-1 && it.guardGift==9060 &&
            it.guardFloor==0 && it.guardFirstTurn==1 && it.floors.isEmpty()
    }

    private fun eligible(s: JSONObject, b: JSONObject) =
        s.optString("mirrorGuide") == MirrorGuide.Thrill.name && !s.has("helmBase") &&
            !s.optBoolean("smartOnly") && !s.has("smartNext") && !s.has("egoIntent") &&
            b.optBoolean("focused") && b.optInt("enemyCount") == 1 &&
            b.optInt("controllerId") != 0 && defaults.smart.guardThisTurn(b) == true

    fun read(s: JSONObject, f: CruiseFrame, b: JSONObject, options: CruiseBattleOptions) {
        if (!stockGuard(options) || !eligible(s,b) || !b.optBoolean("selectedAll") ||
            s.has("smartInput") || s.has("pending")) return
        val body = b.optInt("enemyCore")
        val hp = b.optInt("enemyCoreHp")
        val max = b.optInt("enemyCoreMax")
        val round = b.optInt("round")
        val lure = b.optInt("enemyCoreType") in healingLures ||
            SmartPlanner.rows(b.optJSONArray("defenseSlots")).any { row ->
                SmartEncounter.incoming(row).any { it.optInt("skill") in healingSkills }
            }
        if (!lure && (body == 0 || hp <= 0 || hp > max)) return
        val previous = s.optJSONObject(KEY)?.takeIf {
            it.optInt("pid") == f.pid && sameEnemy(it,b) && it.optInt("round") <= round
        }
        if (previous?.optInt("round") == round) return
        // Compare with a fixed baseline across turns. Multi-part regeneration can
        // erase one large hit, so do not reset the baseline on every HP change.
        val fresh = previous == null || round - previous.optInt("round") > 2 ||
            previous.optInt("max") != max || round > previous.optInt("through",Int.MAX_VALUE)
        val record = if (fresh) JSONObject().put("pid", f.pid).put("controller",b.optInt("controllerId"))
            .put("body",body).put("wave",b.optInt("waveIndex")).put("max",max)
            .put("base",hp).put("since",round) else previous!!
        record.put("round",round)
        if (lure) {
            record.put("through",round).put("lure",true)
        } else if (!record.has("through") && round - record.optInt("since") >= 3) {
            if ((record.getInt("base").toLong() - hp) * 100 < max.toLong() * 3)
                record.put("through",round+1)
            else record.put("base",hp).put("since",round)
        }
        s.put(KEY,record)
        runCatching { com.example.limbuszhcn.PersistentDiagnosticLog.info("BybusCruise",
            "Thrill turn=$round hp=$hp max=$max lure=$lure attack=${record.has("through")}") }
    }

    private fun sameEnemy(record:JSONObject,b:JSONObject) =
        record.optInt("body") == b.optInt("enemyCore") &&
            record.optInt("wave") == b.optInt("waveIndex") &&
            record.optInt("controller") == b.optInt("controllerId")

    fun attack(s:JSONObject,b:JSONObject):Boolean {
        val record = s.optJSONObject(KEY) ?: return false
        return record.has("through") && record.optInt("round")==b.optInt("round") &&
            sameEnemy(record,b) && eligible(s,b) && b.optBoolean("selectedAll") &&
            stockGuard(CruiseBattleOptions.parse(s.optJSONObject("battleOptions") ?: return false))
    }
}
