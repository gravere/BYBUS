package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Random
import java.util.zip.Adler32
import java.util.zip.Deflater

class CruiseShareV4Test {
    @get:Rule val temporary = TemporaryFolder()

    private fun packed(bytes: ByteArray, prefix: String, dictionary: ByteArray?): String {
        val out = ByteArrayOutputStream()
        val compressor = Deflater(9)
        try {
            dictionary?.let(compressor::setDictionary)
            compressor.setInput(bytes)
            compressor.finish()
            val buffer = ByteArray(8192)
            while (!compressor.finished()) {
                val n = compressor.deflate(buffer)
                check(n > 0)
                out.write(buffer, 0, n)
            }
        } finally { compressor.end() }
        return prefix + Base64.getEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    private fun old(document: String, prefix: String = "BYBUS3:") =
        packed(CruiseBinaryShare.encode(document), prefix, CruiseBinaryDictionary.v3)
    private fun compact(document: String, prefix: String = "BYBUS4:") =
        packed(CruiseBinaryShare.encode(document), prefix, CruiseShareDictionaryV4.bytes)
    private fun decoded(code: String) = CruiseShareCode.decode(code)!!.toString(Charsets.UTF_8)
    private fun sameBinary(document: String, returned: String) =
        assertArrayEquals(CruiseBinaryShare.encode(document), CruiseBinaryShare.encode(returned))
    private fun profile() = AutomationProfile("fixture", "Independent fixture", AalcImportKind.Team,
        0, CruiseTestTeams.imported().data, emptyList())

    @Test fun frozenDictionariesAndLegacyGoldensRemainReadable() {
        assertEquals(0x0fb621f8L, Adler32().apply { update(CruiseBinaryDictionary.v3) }.value)
        assertEquals(0x0d62e8f9L, Adler32().apply { update(CruiseShareDictionaryV4.bytes) }.value)
        assertEquals(18640, CruiseShareDictionaryV4.bytes.size)
        val legacy = "BYBUS3:ePkPtiH4A3qdgY09LbOipLQolY0trRREczKxMSYysjEmMbCx5helpBYBdTEzMzIzAQDqjwjt"
        assertEquals("""{"name":"fixture","future":{"a":false,"b":null},"order":[3,1,2]}""", decoded(legacy))
        assertEquals("""{"type":"bybus.pack.events","choices":[]}""", CruiseShareCode.decodeEvents(
            "BYBUS-E1:ePkPtiH442RiYympLEhlE0yqTCot1itITM7WSy1LzSspBjosIz8zObWYgwEA1kULlw"))
        val rules = "BYBUS-P1:ePkPtiH4XZBBCsIwEEVRmtiu9CS9g7jRhSDpCRJnSgJjEjIJ2ttbXHXcPubxHzPstSqNkPvjsNMHwNk2qro3yDlFxi3SG4vu6pJRn9ziGo8e6TX+/vUF94hY8Q"
        // The complete frozen standard-rule fixture is deliberately independent of encode().
        val completeRules = "BYBUS-P1:ePkPtiH4XZBBCsIwEEVRmtiu9CS9g7jRhSDpCRJnSgJjEjIJ2ttbXHXcPubxHzPstSqNkPvjsNMHwNk2qro3yDlFxi3UxjoXqkCTD0gg0D0AkBC7KVGSWg6AZYvULQJ+hHVtUY4ZpGThD/GziTG1Js3SOxMFZHF0IctekrVRFj3SG4vu6pJRn9ziGo8e6TX+/vUF94hY8Q"
        assertEquals(SmartPolicy(), SmartRuleShare.preview(completeRules, SmartPolicy()))
        assertTrue(runCatching { CruiseShareCode.decodeRules(rules) }.isFailure)
    }

    @Test fun exactValuesUnknownKeysOrderAndPresenceDoNotDependOnDefaults() {
        val document = """{"z":{"missingIsNotNull":null,"false":false,"zero":0,"empty":"","list":[],"object":{}},"plan":{"automaticModules":false,"maxModules":12,"automaticLunacy":false,"future":{"arbitrary":true}},"huge":123456789012345678901,"decimal":1.2300,"exponent":9.00e6,"negative":-9223372036854775808,"ordered":[{"b":2,"a":1},{"a":1,"b":2}],"unicode":"\u4e2d\u6587"}"""
        for (code in listOf(old(document), compact(document), CruiseShareCode.encode(document))) {
            val result = decoded(code)
            sameBinary(document, result)
            val root = CruiseJsonImport(result, preserveNumbers = true).read()
            assertEquals(listOf("z", "plan", "huge", "decimal", "exponent", "negative", "ordered", "unicode"), root.keys.toList())
            val z = root["z"] as Map<*, *>
            assertTrue(z.containsKey("missingIsNotNull"))
            assertFalse(z.containsKey("missing"))
            assertEquals("123456789012345678901", (root["huge"] as CruiseJsonNumber).text)
            assertEquals("1.2300", (root["decimal"] as CruiseJsonNumber).text)
            assertEquals("9.00e6", (root["exponent"] as CruiseJsonNumber).text)
        }
    }

    @Test fun choosesShortestWholeTokenForEveryCodeKindAndRetainsLegacyOnTies() {
        val documents = listOf("{}", """{"name":"x"}""", """{"unknown":true,"list":[false,null,{},[],0,"0"]}""",
            CruiseConfigExport.build(profile(), CruisePlanSettings(), "winrate", false).text,
            denseDocument())
        for (doc in documents) {
            for ((oldPrefix, newPrefix, emit) in listOf(
                Triple("BYBUS3:", "BYBUS4:", CruiseShareCode::encode),
                Triple("BYBUS-E1:", "BYBUS-E2:", CruiseShareCode::encodeEvents),
                Triple("BYBUS-P1:", "BYBUS-P2:", CruiseShareCode::encodeRules))) {
                val a = old(doc, oldPrefix)
                val b = compact(doc, newPrefix)
                val c = packed(CruiseStructuredShare.encode(CruiseBinaryShare.encode(doc)), newPrefix, CruiseShareDictionaryV4.bytes)
                val candidates = mutableListOf(a,b,c)
                if (candidates.minOf { it.length } >= 160) {
                    val packedPrefix = when (oldPrefix) { "BYBUS3:" -> "BYBUS5:"; "BYBUS-E1:" -> "BYBUS-E3:"; else -> "BYBUS-P3:" }
                    val binary = CruiseBinaryShare.encode(doc)
                    val layout = CruiseStructuredShare.encode(binary)
                    for (bytes in listOf(binary,layout)) {
                        if (bytes === layout && bytes.size == binary.size+3 && binary.indices.all { binary[it] == bytes[it+3] }) continue
                        candidates += packedPrefix + Base64.getEncoder().withoutPadding().encodeToString(CruisePackedShareV5.pack(bytes))
                    }
                }
                assertEquals(candidates.minBy { it.length }, emit(doc))
                assertTrue(emit(doc).all { it.code in 33..126 })
            }
        }
        assertTrue(CruiseShareCode.encode("{}").startsWith("BYBUS3:"))
    }

    @Test fun completeAndDenseProfilesRoundTripThroughImportAndPersistentStore() {
        val base = CruiseConfigExport.build(profile(), CruisePlanSettings(), "winrate", false).text
        val dense = denseDocument()
        assertTrue("dense old code must exercise the reported >5000 range", old(dense).length > 5000)
        for (document in listOf(base, dense)) {
            val shortest = CruiseShareCode.encode(document)
            println("SHARE_V4 full jsonBytes=${document.toByteArray().size} old=${old(document).length} new=${shortest.length}")
            assertTrue(shortest.length <= old(document).length)
            for (code in listOf(old(document), compact(document), shortest)) {
                sameBinary(document, decoded(code))
                val original = AalcImport(JSONObject()).read(document.toByteArray(), AalcImportKind.TeamCode)
                val imported = AalcImport(JSONObject()).read(code.toByteArray(), AalcImportKind.TeamCode)
                assertTrue(original.data.similar(imported.data))
                val store = AutomationStore(temporary.newFolder())
                val first = store.import(imported, 1L)
                assertEquals(first.id, store.import(original, 2L).id)
                assertEquals(1, store.profiles().size)
                val restored = store.profiles().single()
                val documentAgain = CruiseConfigExport.build(restored,
                    CruisePlanSettings.parse(restored.configuration.getJSONObject("_bybus_plan")),
                    restored.configuration.getString("_bybus_policy"), false).text
                val fromStore = AalcImport(JSONObject()).read(documentAgain.toByteArray(), AalcImportKind.TeamCode)
                assertTrue(imported.data.getJSONObject("_bybus_plan").similar(fromStore.data.getJSONObject("_bybus_plan")))
                assertEquals(imported.data.getString("team_code"), fromStore.data.getString("team_code"))
            }
        }
        assertTrue(CruiseShareCode.encode(base).length < old(base).length * 0.65)
        assertTrue(CruiseShareCode.encode(dense).length < old(dense).length * 0.70)
    }

    @Test fun typedImportsKeepExactOrderAndNeverChangeTheOtherKind() {
        val events = listOf(CruisePackEventChoice(-1, 7001, "First choice"),
            CruisePackEventChoice(1234, 7001, "Different choice"), CruisePackEventChoice(1235, 7002, "Last choice"))
        val eventDocument = CruiseShareCode.decodeEvents(CruiseEventShare.export(events))
        val source = SmartPolicy(true, listOf(SmartRule(identity = 10905, from = 3, to = 8),
            SmartRule(identity = 10307, move = SmartMove.Defense, slot = 2)))
        val ruleDocument = CruiseShareCode.decodeRules(SmartRuleShare.export(source))
        for (e in listOf(old(eventDocument, "BYBUS-E1:"), compact(eventDocument, "BYBUS-E2:"))) {
            assertEquals(events, CruiseEventShare.preview(e))
            assertTrue(runCatching { SmartRuleShare.preview(e, SmartPolicy()) }.isFailure)
            assertTrue(runCatching { CruiseShareCode.decode(e) }.isFailure)
        }
        for (r in listOf(old(ruleDocument, "BYBUS-P1:"), compact(ruleDocument, "BYBUS-P2:"))) {
            assertEquals(source.copy(enabled = false), SmartRuleShare.preview(r, SmartPolicy()))
            assertTrue(runCatching { CruiseEventShare.preview(r) }.isFailure)
            assertTrue(runCatching { CruiseShareCode.decode(r) }.isFailure)
        }
        val strategy = MirrorStrategy(floorThemes = linkedMapOf("hard:3" to listOf(1211, 1210), "hard:1" to listOf(1100)))
        val themeDocument = CruiseThemeExport.build("Theme fixture", strategy, false).text
        for (t in listOf(old(themeDocument), compact(themeDocument))) {
            val parsed = AalcImport(JSONObject()).read(t.toByteArray(), AalcImportKind.ThemeWeights)
            assertEquals(strategy.floorThemes, MirrorThemeImport.apply(MirrorStrategy(), parsed.data).floorThemes)
        }
    }

    @Test fun completeFencesAndWrappingBehaveTheSameForAllKinds() {
        val document = """{"name":"spaces in string stay intact","number":1.2500}"""
        for ((prefix, decode) in listOf(
            "BYBUS4:" to { s: String -> decoded(s) },
            "BYBUS-E2:" to CruiseShareCode::decodeEvents,
            "BYBUS-P2:" to CruiseShareCode::decodeRules)) {
            val code = compact(document, prefix)
            val body = code.chunked(17).joinToString(" \n\u200B\uFEFF")
            for (fence in listOf("```", "```text", "```plaintext")) {
                val formatted = "\uFEFF $fence\n\uFEFF$body\n``` "
                sameBinary(document, decode(formatted))
            }
            assertTrue(runCatching { decode("note\n$code") }.isFailure)
            assertTrue(runCatching { decode("```json\n$code\n```") }.isFailure)
            assertTrue(runCatching { decode("```text\n$code") }.isFailure)
        }
    }

    @Test fun structuredPayloadsReachOnlyTheVersionedStrictDecoder() {
        val doc = denseDocument()
        val binary = CruiseBinaryShare.encode(doc)
        val structure = CruiseStructuredShare.encode(binary)
        assertTrue(CruiseStructuredShare.isEncoded(structure))
        sameBinary(doc, decoded(packed(structure, "BYBUS4:", CruiseShareDictionaryV4.bytes)))
        sameBinary(doc, CruiseShareCode.decodeEvents(packed(structure, "BYBUS-E2:", CruiseShareDictionaryV4.bytes)))
        sameBinary(doc, CruiseShareCode.decodeRules(packed(structure, "BYBUS-P2:", CruiseShareDictionaryV4.bytes)))
        for (broken in listOf(structure.copyOf(2), structure.copyOf(structure.size - 1), structure + 0,
            structure.copyOf().apply { this[2] = 2 })) {
            assertTrue(runCatching { decoded(packed(broken, "BYBUS4:", CruiseShareDictionaryV4.bytes)) }.isFailure)
        }
        assertTrue(runCatching { decoded(packed(structure, "BYBUS3:", CruiseBinaryDictionary.v3)) }.isFailure)
    }

    @Test fun newDictionaryStillRejectsDamageWrongTypesAndUnboundedExpansion() {
        val document = """{"name":"test"}"""
        for ((prefix, decode) in listOf(
            "BYBUS4:" to { s: String -> decoded(s) },
            "BYBUS-E2:" to CruiseShareCode::decodeEvents,
            "BYBUS-P2:" to CruiseShareCode::decodeRules)) {
            val code = compact(document, prefix)
            val payload = Base64.getDecoder().decode(code.substringAfter(':'))
            payload[payload.lastIndex] = (payload.last().toInt() xor 1).toByte()
            val damaged = prefix + Base64.getEncoder().encodeToString(payload)
            for (bad in listOf(code.dropLast(5), code + "AAAA", damaged,
                packed(CruiseBinaryShare.encode(document), prefix, CruiseBinaryDictionary.v3),
                packed(CruiseBinaryShare.encode(document), prefix, null),
                packed(ByteArray(AalcImport.MAX_BYTES + 1) { 65 }, prefix, CruiseShareDictionaryV4.bytes),
                packed(byteArrayOf(9, 0, 0), prefix, CruiseShareDictionaryV4.bytes),
                packed(byteArrayOf(8, 0), prefix, CruiseShareDictionaryV4.bytes))) {
                assertTrue("accepted bad $prefix payload", runCatching { decode(bad) }.isFailure)
            }
        }
        for (prefix in listOf("BYBUS5:", "BYBUS-E3:", "BYBUS-P3:"))
            assertTrue(runCatching { CruiseShareCode.decode(prefix + "AAAA") }.isFailure)
        assertTrue(runCatching { CruiseShareCode.encode("x".repeat(AalcImport.MAX_BYTES + 1)) }.isFailure)
    }

    private fun denseDocument(): String {
        // Independent held-out combination. Not part of the dictionary's training snapshots.
        val random = Random(421591L)
        val rules = List(64) { i ->
            val color = random.nextInt(8)
            SmartRule(identity = 10101 + 100 * (i % 12), move = SmartMove.entries[i % 5],
                target = SmartTarget.entries[i % SmartTarget.entries.size], from = 1 + i % 9, to = 30 + i % 50,
                slot = i % 13, minSanity = -45 + random.nextInt(60), hpAtMost = 1 + random.nextInt(100),
                color = color, need = if (color == 0) 0 else random.nextInt(13), missing = i % 4,
                every = 1 + i % 7, threshold = random.nextInt(101), limit = 1 + i % 12,
                effect = listOf("Combustion", "Burst", "Sinking", "Charge", "Breath")[i % 5],
                minStacks = random.nextInt(150), minCount = random.nextInt(40),
                venue = SmartVenue.entries[i % SmartVenue.entries.size], threat = SmartThreat.entries[i % SmartThreat.entries.size])
        }
        val labels = listOf("Open the box", "Refuse the offer", "Take the left path", "Look for another way",
            "Help the traveler", "Break the chain", "Keep the gift", "Inspect the marks", "Wait for a reply", "Leave quietly")
        val events = List(400) { i -> CruisePackEventChoice(if (i % 4 == 0) -1 else 1001 + i % 110,
            800000 + i * 7, labels[random.nextInt(labels.size)] + " / " + (10 + random.nextInt(900)) + " cost") }
        val themes = List(180) { i -> CruiseThemeRule(CruiseThemeRules.groups[i % 4],
            "Pack preference ${1001 + i}: ${labels[random.nextInt(labels.size)]}", random.nextInt(401) - 200) }
        val strategy = MirrorStrategy(system = MirrorSystem.Bleed, systems = linkedSetOf(MirrorSystem.Bleed, MirrorSystem.Poise),
            route = CruiseRoute.Short, buy = true, reserve = 180, spendLimit = 6400,
            fusion = FusionPolicy.Fixed, maxFusions = 5, maxPurchases = 17,
            protectedGifts = (9200..9239).toSet(), preferredGifts = (9250..9269).toSet(),
            observedGifts = listOf(9201, 9213, 9227), observationBudget = 270,
            floorThemes = (1..15).associate { "hard:$it" to List(4) { j -> 1000 + it * 7 + j } },
            themeRules = themes, eventChoices = events,
            startBuffs = listOf(100, 102, 106, 109), startBuffLevels = mapOf(100 to 2, 106 to 3),
            spendStartStarlight = true, purchasePriority = (9270..9299).toList(),
            shop = CruiseShopOptions(enhance = true, maxEnhancements = 12, sellSpare = true, maxSales = 9,
                refreshLimit = 3, keywordRefreshLimit = 2, skillExchange = SkillExchange.TwoThenOne,
                skillSinnerCount = 7, maxExchanges = 8, heal = true,
                enhancements = List(22) { CruiseGiftEnhancement(9300 + it, 1 + it % 2) },
                skillPersonalities = listOf(10905, 10307)),
            fusionGoals = List(15) { CruiseFusionGoal(9400 + it, 1 + it % 5, "Laceration", 1 + it % 4) })
        val options = CruiseBattleOptions(soloDefenseTurns = 2, requireEvade = true,
            egoRules = List(12) { CruiseEgoRule(10101 + it * 100, 20101 + it * 100,
                themes = setOf(1000 + it, 1100 + it), fromTurn = 2, toTurn = 8, maxUses = 3) },
            accelerateEgo = true, smart = SmartPolicy(true, rules))
        val plan = CruisePlanSettings(daily = true, exp = 3, thread = 4, expStage = 4, threadStage = 3,
            expBatch = 2, threadBatch = 3, expSkip = 1, threadSkip = 1,
            modules = true, moduleCount = 8, mirror = true, mirrorRuns = 1, missions = true,
            pass = true, mail = true, maxModules = 54, automaticModules = false, automaticLunacy = false,
            endFloor = 15, constraints = 30, strategy = strategy, battleOptions = options)
        return CruiseConfigExport.build(profile(), plan, "damage", false).text
    }
}
