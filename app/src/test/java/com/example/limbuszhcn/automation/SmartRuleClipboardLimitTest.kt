package com.example.limbuszhcn.automation

import java.util.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SmartRuleClipboardLimitTest {
    @Test fun boundedShortTransportSurvivesOversizeAsciiIntermediate() {
        val r = Random(2731)
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_"
        val moves = SmartMove.values().filter { it != SmartMove.Adaptive }
        fun <T> pick(items: List<T>) = items[r.nextInt(items.size)]
        fun row(): JSONObject {
            val from = 1 + r.nextInt(60)
            val to = from + r.nextInt(100 - from)
            val effect = buildString { repeat(72) { append(alphabet[r.nextInt(alphabet.length)]) } }
            return SmartRule().json().put("effect", effect).put("minStacks", r.nextInt(1000)).put("minCount", r.nextInt(1000))
                .put("venue", pick(SmartVenue.values().toList()).name).put("soloBurst", r.nextBoolean())
                .put("cover", r.nextBoolean()).put("enabled", r.nextBoolean()).put("threshold", r.nextInt(101))
                .put("limit", 1+r.nextInt(12)).put("release", r.nextBoolean()).put("threat", pick(SmartThreat.values().toList()).name)
                .put("identity", 100*(101+r.nextInt(12))+1+r.nextInt(26)).put("move", pick(moves).name)
                .put("target", pick(SmartTarget.values().toList()).name).put("from", from).put("to", to)
                .put("every", 1+r.nextInt(99)).put("slot", r.nextInt(13)).put("solo", r.nextBoolean())
                .put("minSanity", -r.nextInt(46)).put("maxSanity", r.nextInt(46)).put("hpAtMost", 1+r.nextInt(100))
                .put("color", 1+r.nextInt(7)).put("need", r.nextInt(13)).put("missing", r.nextInt(4))
                .put("encounter", pick(CruiseEgoEncounter.values().toList()).name)
        }
        fun section() = JSONObject().put("enabled", true).put("rules", JSONArray(List(64) { row() }))
        val floors = JSONArray((1..10).map { JSONObject().put("on", JSONArray(listOf(it))).put("use", section()) })
        val policy = SmartPolicy.parse(section().put("floors", floors))
        val source = SmartRuleShare.prepareClipboardSource(policy)
        assertTrue("Exercise the actual ASCII-before-choice failure", source.length > SmartRuleShare.MAX_LENGTH)
        assertThrows(IllegalArgumentException::class.java) { SmartRuleShare.export(policy) }
        assertThrows(IllegalArgumentException::class.java) { SmartRuleShare.preview(source, policy) }
        val short = CruiseShareCode.forClipboard(source)
        assertTrue(short.startsWith("BYBUS-PS1:") && short.length <= SmartRuleShare.MAX_LENGTH)
        assertEquals(source, CruiseShortArmor.restoreIfCompact(short))
        assertEquals(policy, SmartRuleShare.preview(short, policy))
        assertThrows(IllegalArgumentException::class.java) { SmartRuleShare.preview(short.dropLast(8), policy) }
    }
}
