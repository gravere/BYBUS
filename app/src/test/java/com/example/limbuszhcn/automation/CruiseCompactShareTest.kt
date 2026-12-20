package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Adler32
import java.util.zip.Deflater
import java.util.zip.GZIPOutputStream

class CruiseCompactShareTest {
    private fun legacy(text:String):String {
        val out=ByteArrayOutputStream();GZIPOutputStream(out).use{it.write(text.toByteArray())}
        return "BYBUS1:"+Base64.getEncoder().encodeToString(out.toByteArray())
    }
    private fun packed(bytes:ByteArray,dictionary:ByteArray=CruiseShareDictionary.v2):String {
        val zip=Deflater(9)
        val out=ByteArrayOutputStream()
        try {
            zip.setDictionary(dictionary);zip.setInput(bytes);zip.finish();val buffer=ByteArray(8192)
            while(!zip.finished()){val n=zip.deflate(buffer);out.write(buffer,0,n)}
        } finally {zip.end()}
        return "BYBUS2:"+Base64.getEncoder().withoutPadding().encodeToString(out.toByteArray())
    }
    @Test fun frozenDictionaryIsNotCoupledToApplicationDefaults() {
        val sum=Adler32().apply{update(CruiseShareDictionary.v2)}
        assertEquals(0xcbbb85f7L,sum.value)
        val old="""{"format":"bybus-themes","version":1,"name":"烧伤","themes":{"future":{"x":false},"themeRules":[]}}"""
        assertEquals(old,CruiseShareCode.decode(legacy(old))!!.toString(Charsets.UTF_8))
        assertEquals(old,CruiseShareCode.decode(packed(old.toByteArray()))!!.toString(Charsets.UTF_8))
        assertTrue(JSONObject(old).similar(JSONObject(CruiseShareCode.decode(CruiseShareCode.encode(old))!!.toString(Charsets.UTF_8))))
    }
    @Test fun compactCodeRetainsAllFieldsAndWhitespaceInsideRemarksAndRules() {
        val profile=AutomationProfile("test"," 导入队伍 ",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        CruiseTeamLabels.set(profile.configuration,"中文 A/B \\ C \"备注\" 🚍")
        val strategy=MirrorStrategy(observedGifts=listOf(1,2),observationBudget=160,
            floorThemes=mapOf("hard:1" to listOf(100,101),"hard:15" to listOf(120)),
            themeRules=listOf(CruiseThemeRule("theme_pack_list"," A  B \\ C ",17)),manualStartBuffs=true)
        val plan=CruisePlanSettings(mirror=true,hard=true,endFloor=15,constraints=60,strategy=strategy)
        val document=CruiseConfigExport.build(profile,plan,"damage",false).text
        val code=CruiseShareCode.encode(document)
        assertTrue(code.startsWith("BYBUS3:") || code.startsWith("BYBUS4:"))
        assertTrue("Old=${legacy(document).length}, new=${code.length}",code.length<legacy(document).length*0.7)
        assertTrue(JSONObject(document).similar(JSONObject(CruiseShareCode.decode(code)!!.toString(Charsets.UTF_8))))
        for(input in listOf(code,packed(document.toByteArray()),legacy(document))) {
            val result=AalcImport(JSONObject()).read(input.toByteArray(),AalcImportKind.TeamCode)
            assertEquals(plan,CruisePlanSettings.parse(result.data.getJSONObject("_bybus_plan")))
            assertEquals(profile.remark,result.data.getString(CruiseTeamLabels.KEY))
            assertEquals("damage",result.data.getString("_bybus_policy"))
        }
    }
    @Test fun standaloneThemePickerAcceptsBothCodeGenerations() {
        val strategy=MirrorStrategy(floorThemes=mapOf("hard:5" to listOf(15,10)))
        val document=CruiseThemeExport.build("逐层卡包",strategy,false).text
        for(code in listOf(CruiseShareCode.encode(document),packed(document.toByteArray()),legacy(document))) {
            val result=AalcImport(JSONObject()).read(code.toByteArray(),AalcImportKind.ThemeWeights)
            assertEquals(AalcImportKind.ThemeWeights,result.kind)
            assertEquals(strategy.floorThemes,MirrorThemeImport.apply(MirrorStrategy(),result.data).floorThemes)
        }
    }
    @Test fun invalidDictionaryChecksumTruncationTrailingDataAndInflationLimitAreRejected() {
        val code=CruiseShareCode.encode("{\"name\":\"test\"}")
        for(bad in listOf(code.dropLast(4),code+"AAAA",packed("{}".toByteArray(),"wrong dictionary".toByteArray()),
            packed(ByteArray(AalcImport.MAX_BYTES+1){65}))) {
            assertThrows(IllegalArgumentException::class.java){CruiseShareCode.decode(bad)}
        }
        val bytes=Base64.getDecoder().decode(code.substringAfter(':'))
        bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte()
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.decode(code.substringBefore(':')+":"+Base64.getEncoder().encodeToString(bytes))}
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.decode("BYBUS9:AAAA")}
    }
}
