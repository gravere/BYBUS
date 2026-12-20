package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SmartRuleShareTest {
    private val custom = SmartRule(identity = 10415, move = SmartMove.Keep, specificSkill = 1041503,
        lineup = listOf(10415, 11115), atLeast = 2, from = 2, to = 7, every = 2, threat = SmartThreat.Green)
    private val tuned = standardRules.single { it.family == SmartFamily.Allies }.copy(
        offices = false, relay = false, enabled = false, threshold = 44)

    @Test fun ruleOnlyCodePreservesOrderAndTuningWithoutSwitchingAutomation() {
        val source = SmartPolicy(true, listOf(custom, tuned) + standardRules.filter { it.family != tuned.family }.reversed())
        val target = CruiseBattleOptions(firstRoundDefense = true, soloDefenseTurns = 4, requireEvade = true,
            egoRules = listOf(CruiseEgoRule(10101, 20107)), accelerateEgo = true)
        val code = SmartRuleShare.export(source)
        assertTrue(code.startsWith("BYBUS-P1:") || code.startsWith("BYBUS-P2:"))
        assertEquals(code, SmartRuleShare.export(source.copy(enabled = false)))
        val preview = SmartRuleShare.preview(code.chunked(35).joinToString("\n"), target.smart)
        assertEquals(source.copy(enabled = false), preview)
        assertEquals(SmartPolicy(), target.smart)
        val applied = target.copy(smart = preview)
        assertEquals(applied, CruiseBattleOptions.parse(applied.json()))
        assertEquals(target, applied.copy(smart = target.smart))
    }

    @Test fun defaultsEmptyAndMaximumRoundTrip() {
        for (rules in listOf(standardRules, emptyList(), List(64) { custom.copy(slot = it % 12, from = 1) })) {
            val policy = SmartPolicy(true, rules)
            assertEquals(policy, SmartRuleShare.preview(SmartRuleShare.export(policy), SmartPolicy(true)))
        }
    }

    @Test fun failClosedOnOtherFormatsMalformedAndAmbiguousRules() {
        fun code(rows: List<JSONObject>) = CruiseShareCode.encodeRules(JSONObject()
            .put("type", "bybus.helm.rules").put("rules", JSONArray(rows)).toString())
        val normal = SmartRuleShare.export(SmartPolicy())
        listOf("", "team", normal.dropLast(3), normal + "CD", "z".repeat(65537),
            CruiseShareCode.encode("{}"), CruiseShareCode.encodeRules("{}"),
            code(listOf(custom.json().put("slot", 1.4))), code(listOf(custom.json().put("from", 90))),
            code(listOf(custom.json().put("invisibleAction", true))),
            code(listOf(JSONObject().put("default", "Future"))),
            code(List(2) { JSONObject().put("default", "Allies") }), code(List(65) { custom.json() })
        ).forEach { assertTrue(runCatching { SmartRuleShare.preview(it, SmartPolicy()) }.isFailure) }
        assertTrue(runCatching { CruiseShareCode.decode(normal) }.isFailure)
    }
}
