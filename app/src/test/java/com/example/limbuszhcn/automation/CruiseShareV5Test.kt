package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.text.Normalizer
import java.util.Base64
import java.util.Random

// Generate a pre-v4 fixture in tests only. Production no longer offers legacy export.
internal fun oldOfflineFixture(code:String):String {
    val (prefix,document)=when {
        code.startsWith("BYBUS-E") -> "BYBUS-E1:" to CruiseShareCode.decodeEvents(code)
        code.startsWith("BYBUS-P") -> "BYBUS-P1:" to CruiseShareCode.decodeRules(code)
        else -> "BYBUS3:" to requireNotNull(CruiseShareCode.decode(code)).toString(Charsets.UTF_8)
    }
    val zipped=java.io.ByteArrayOutputStream()
    val deflater=java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION)
    try {
        deflater.setDictionary(CruiseBinaryDictionary.v3)
        java.util.zip.DeflaterOutputStream(zipped,deflater).use { it.write(CruiseBinaryShare.encode(document)) }
    } finally { deflater.end() }
    return prefix+Base64.getEncoder().withoutPadding().encodeToString(zipped.toByteArray())
}

class CruiseShareV5Test {
    private val document = """{"unknown":123456789012345678901,"future":1.2300,"empty":null,"a":[3,1,2],"note":"环境稳定"}"""
    private fun frame(s:String) = CruisePackedShareV5.pack(CruiseBinaryShare.encode(s))
    private fun b64(f:ByteArray) = Base64.getEncoder().withoutPadding().encodeToString(f)
    private fun same(s:String, other:String) = assertArrayEquals(CruiseBinaryShare.encode(s),CruiseBinaryShare.encode(other))

    @Test fun framedBinaryAndStructuredAreCompatibleAcrossAllTypesAndLegacyTransports() {
        val large = """{"values":["""+(1..400).joinToString(","){"""{"event":${it},"row":"词条${it}","flag":false}"""}+"""],"exact":1.2300}"""
        for (bytes in listOf(CruiseBinaryShare.encode(large), CruiseStructuredShare.encode(CruiseBinaryShare.encode(large)))) {
            val data=b64(CruisePackedShareV5.pack(bytes))
            for ((prefix,decode,legacy) in listOf(
                Triple("BYBUS5:",{s:String -> CruiseShareCode.decode(s)!!.toString(Charsets.UTF_8)},"BYBUS3:"),
                Triple("BYBUS-E3:",CruiseShareCode::decodeEvents,"BYBUS-E1:"),
                Triple("BYBUS-P3:",CruiseShareCode::decodeRules,"BYBUS-P1:"))) {
                val code=prefix+data
                val short=CruiseShareCode.forClipboard(code); val older=oldOfflineFixture(code)
                assertTrue(older.startsWith(legacy));assertTrue(older.all { it.code in 33..126 })
                assertTrue(short.length < code.length * 0.5);assertEquals(code,CruiseShortArmor.restoreIfCompact(short))
                same(large,decode(short));same(large,decode(older));same(large,decode(code))
                val wrapped=short.substringBefore(':')+":"+short.substringAfter(':').chunked(13).joinToString(" \n\u200B")
                same(large,decode("\uFEFF "+wrapped))
                for(form in Normalizer.Form.values()) assertEquals(short,Normalizer.normalize(short,form))
            }
        }
    }
    @Test fun frozenNewTransportFixtureDoesNotDependOnTheCurrentEncoder() {
        val body = "AAAWAgAVCQIGAXoIAwMBAQAGAXYFBjEuMjMwMAAeb/VL"
        val json = """{"z":[1,false,null],"v":1.2300}"""
        assertEquals(json,CruiseShareCode.decode("BYBUS5:"+body)!!.toString(Charsets.UTF_8))
        assertEquals(json,CruiseShareCode.decodeEvents("BYBUS-E3:"+body))
        assertEquals(json,CruiseShareCode.decodeRules("BYBUS-P3:"+body))
    }
    @Test fun denseThemeOnlyArtifactUsesTheActualBusinessImporterInAllThreeTextForms() {
        val st=MirrorStrategy(themeWeights=(1001..1180).associateWith { it%41-20 },
            floorThemes=linkedMapOf("hard:3" to listOf(1211,1210),"hard:1" to listOf(1100)))
        val doc=CruiseThemeExport.build("主题",st,false).text
        val first=CruiseShareCode.encode(doc)
        val parser=AalcImport(JSONObject())
        val compact=CruiseShareCode.forClipboard(first)
        assertTrue(compact.startsWith("BYBUS-S1:"))
        for(code in listOf(compact,first,oldOfflineFixture(first))) {
            val imported=parser.read(code.toByteArray(Charsets.UTF_8),AalcImportKind.ThemeWeights)
            assertEquals(AalcImportKind.ThemeWeights,imported.kind)
            val out=MirrorThemeImport.apply(MirrorStrategy(),imported.data)
            assertEquals(st.themeWeights,out.themeWeights)
            assertEquals(st.floorThemes,out.floorThemes)
        }
    }

    @Test fun allArmorDigitsAndTailLengthsAreCanonicalAndDoNotNormalize() {
        val alphabet=(0 until 16384).map { (0x4e00+it).toChar() }.joinToString("")
        for(form in Normalizer.Form.values()) assertEquals(alphabet,Normalizer.normalize(alphabet,form))
        val rnd=Random(41)
        for(size in 127..154) {
            val source="BYBUS5:"+b64(ByteArray(size).also { rnd.nextBytes(it) })
            val short=CruiseShortArmor.compact(source)
            assertEquals(source,CruiseShortArmor.restoreIfCompact(short))
            assertTrue(runCatching { CruiseShortArmor.restoreIfCompact(short+"!") }.isFailure)
            val mark="0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdef".indexOf(short.substringAfter(':').first())
            if(mark%14>0) {
                val broken=short.dropLast(1)+(short.last().code or 1).toChar()
                assertTrue(runCatching { CruiseShortArmor.restoreIfCompact(broken) }.isFailure)
            }
        }
    }
    @Test fun decoderRejectsTruncationExtraStreamCRCSizeAndWrongFamily() {
        val data=frame(document)
        val bad=listOf(data.copyOf(4),data.copyOf(data.size-1),data+1,data.copyOf().also { it[2]=(it[2]+1).toByte() },
            data.copyOf().also { it[2]=(it[2]-1).toByte() },data.copyOf().also { it[5]=(it[5].toInt() xor 1).toByte() },
            data.copyOf().also { it[it.lastIndex]=(it.last().toInt() xor 1).toByte() },
            data.copyOf().also { it[0]=127 },byteArrayOf(0,0,0)+data.copyOfRange(3,data.size),
            data.copyOfRange(0,data.size-4)+0+data.copyOfRange(data.size-4,data.size))
        bad.forEach { f -> assertTrue(runCatching { CruiseShareCode.decode("BYBUS5:"+b64(f)) }.isFailure) }
        val code="BYBUS-E3:"+b64(data)
        assertTrue(runCatching { CruiseShareCode.decodeRules(code) }.isFailure)
        assertTrue(runCatching { CruiseShareCode.decode(code) }.isFailure)
    }
    @Test fun malformedClipboardNeverShedsFieldsOrExportsNestedCredentials() {
        val draft=CruiseTestTeams.imported().data
        val marker="SHOULD_NOT_LEAVE_DEVICE"
        fun profile(team:JSONObject)=AutomationProfile("example","example",AalcImportKind.Team,0,team,emptyList())
        fun out(team:JSONObject,aalc:Boolean)=CruiseConfigExport.build(profile(team),CruisePlanSettings(),"winrate",aalc).text
        for(aalc in listOf(false,true)) {
            val team=JSONObject(draft.toString()).put("api_key",marker).put("_device",JSONObject().put("password",marker))
            assertFalse(out(team,aalc).contains(marker))
            val nested=JSONObject(team.toString()).put("custom_theme_pack_weight",JSONObject().put("theme_pack_list",JSONObject().put("password",1234)))
            assertTrue(runCatching { out(nested,aalc) }.isFailure)
            val cross=JSONObject(team.toString()).put("second_system_setting",JSONObject().put("api_key",marker))
            assertTrue(runCatching { out(cross,aalc) }.isFailure)
        }
    }
}