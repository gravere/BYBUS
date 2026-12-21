package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Cruise217Test {
    @Test fun wrappedShareCodePreservesBytesButMissingOrChangedBytesAreRejected() {
        val document="""{"format":"bybus-themes","version":1,"name":"烧伤","themeRules":[]}"""
        val code=CruiseShareCode.encode(document)
        val wrapped="\uFEFF```text\n"+code.chunked(23).joinToString(" \r\n\u200B")+"\n```"
        assertEquals(document,String(CruiseShareCode.decode(wrapped)!!,Charsets.UTF_8))
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.decode(code.removeRange(40,41))}
        val changed=code.replaceRange(40,41,if(code[40]=='A')"B" else "A")
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.decode(changed)}
        assertThrows(IllegalArgumentException::class.java){CruiseShareCode.decode(code+"说明")}
    }

    @Test fun explicitGiftOrderAndLevelsExcludeOtherGiftsWithoutChangingLegacyPolicy() {
        fun gift(id:Int,level:Int=0)=JSONObject().put("gift",id).put("upgrade",level).put("maximum",2)
            .put("allowed",true).put("tier",2).put("keyword","Combustion")
        val rules=CruiseShopOptions(enhance=true,enhancements=listOf(CruiseGiftEnhancement(9009,1),CruiseGiftEnhancement(9001,2)),onlySelectedEnhancements=true)
        val strategy=MirrorStrategy(system=MirrorSystem.Burn,shop=rules)
        assertEquals(9009,CruiseShopServices.enhancement(listOf(gift(9001),gift(9009),gift(9053)),strategy)?.getInt("gift"))
        assertEquals(9001,CruiseShopServices.enhancement(listOf(gift(9001),gift(9009,1),gift(9053)),strategy)?.getInt("gift"))
        assertNull(CruiseShopServices.enhancement(listOf(gift(9001,2),gift(9009,1),gift(9053)),strategy))
        assertEquals(1,rules.enhancementTarget(9009));assertEquals(0,rules.enhancementTarget(9053))
        assertNotNull(CruiseShopServices.enhancement(listOf(gift(9053)),strategy.copy(shop=CruiseShopOptions(enhance=true))))
        assertEquals(rules,CruiseShopOptions.parse(rules.json()))
    }

    @Test fun preciseRulesRoundtripAndAalcCannotSilentlyTurnThemIntoUnboundedChoices() {
        val p=AutomationProfile("test","三黎明烧伤",AalcImportKind.Team,0,CruiseTestTeams.imported().data,emptyList())
        val plan=CruisePlanSettings(mirror=true,strategy=MirrorStrategy(shop=CruiseShopOptions(enhance=true,
            enhancements=listOf(CruiseGiftEnhancement(9001,2),CruiseGiftEnhancement(9009,1)),onlySelectedEnhancements=true,
            freeRefreshOnly=true,refreshLimit=2,keywordRefreshLimit=2)))
        val file=CruiseConfigExport.build(p,plan,"winrate",false)
        assertEquals(2,JSONObject(file.text).getInt("version"))
        val restored=AalcImport(JSONObject()).read(CruiseShareCode.encode(file.text).toByteArray(),AalcImportKind.TeamCode)
        assertEquals(plan,CruisePlanSettings.parse(restored.data.getJSONObject("_bybus_plan")))
        val legacy=CruiseConfigExport.build(p,plan.copy(strategy=MirrorStrategy()),"winrate",false)
        assertEquals(1,JSONObject(legacy.text).getInt("version"))
        val aalc=CruiseConfigExport.build(p,plan,"winrate",true)
        assertTrue(aalc.text.contains("do_not_enhance: true"));assertTrue(aalc.text.contains("max_normal_refresh: 0"))
        assertTrue(aalc.text.contains("max_keyword_refresh: 0"));assertTrue(aalc.warnings.any{it.contains("仅免费刷新")})
        val mixed=plan.copy(hard=false,hardFromFloor=3,battleOptions=CruiseBattleOptions(egoRules=listOf(
            CruiseEgoRule(10212,20211,mode=CruiseEgoMode.StableOverclock,soloUnstable=true))))
        val doc=CruiseConfigExport.build(p,mixed,"winrate",false)
        assertEquals(12,JSONObject(doc.text).getInt("version"))
        val back=AalcImport(JSONObject()).read(CruiseShareCode.encode(doc.text).toByteArray(),AalcImportKind.TeamCode)
        assertEquals(mixed,CruisePlanSettings.parse(back.data.getJSONObject("_bybus_plan")))
        assertThrows(IllegalArgumentException::class.java){CruiseConfigExport.read(JSONObject(doc.text).put("version",11))}
        val controlled=plan.copy(strategy=plan.strategy.copy(fusionStars=20),
            battleOptions=CruiseBattleOptions(smart=SmartPolicy(enabled=true,guardTurns=5,guardOpeningBattle=true)))
        val latest=CruiseConfigExport.build(p,controlled,"winrate",false)
        assertEquals(17,JSONObject(latest.text).getInt("version"))
        val restored17=AalcImport(JSONObject()).read(CruiseShareCode.encode(latest.text).toByteArray(),AalcImportKind.TeamCode)
        assertEquals(controlled,CruisePlanSettings.parse(restored17.data.getJSONObject("_bybus_plan")))
        assertThrows(IllegalArgumentException::class.java){CruiseConfigExport.read(JSONObject(latest.text).put("version",16))}
        val advanced=controlled.copy(strategy=controlled.strategy.let{it.copy(
            picks=it.picks.copy(skipPackFloors=setOf(1,2,15),packBudget=60),
            shop=it.shop.copy(buyFusionMaterials=true),buy=true)})
        val doc18=CruiseConfigExport.build(p,advanced,"winrate",false).text
        assertEquals(18,JSONObject(doc18).getInt("version"))
        val restored18=AalcImport(JSONObject()).read(CruiseShareCode.encode(doc18).toByteArray(),AalcImportKind.TeamCode)
        assertEquals(advanced,CruisePlanSettings.parse(restored18.data.getJSONObject("_bybus_plan")))
        assertThrows(IllegalArgumentException::class.java){CruiseConfigExport.read(JSONObject(doc18).put("version",17))}
        assertThrows(IllegalArgumentException::class.java){CruiseConfigExport.read(JSONObject(file.text).put("version",19))}
    }

    @Test fun duplicateGiftRulesAreNotAccepted() {
        assertThrows(IllegalArgumentException::class.java){CruiseShopOptions(enhancements=listOf(CruiseGiftEnhancement(1,1),CruiseGiftEnhancement(1,2)))}
        assertThrows(IllegalArgumentException::class.java){CruiseGiftEnhancement(9001,0)}
    }
    @Test fun translatedGiftNamesUseTheExtractorsLanguagePrefixedPaths() {
        val table=JSONObject("""{"dataList":[{"id":9045,"name":"<b>炎鳞</b>"},{"id":9001,"name":"地狱蝶之梦"}]}""")
        for(path in listOf("en/EN_EGOgift_MirrorDungeon.json","jp/JP_EGOgift_MirrorDungeon.json","kr/KR_EGOgift_MirrorDungeon.json","EGOgift_MirrorDungeon.json"))
            assertEquals(mapOf(9045 to "炎鳞",9001 to "地狱蝶之梦"),CruiseGiftCatalog.translatedNames(path,table))
        assertTrue(CruiseGiftCatalog.translatedNames("en/EN_Skills.json",table).isEmpty())
        assertTrue(CruiseGiftCatalog.translatedNames("en/EN_EGOgift.png",table).isEmpty())
        assertTrue(CruiseGiftCatalog.isMirrorGiftTable("en/EN_EGOgift_MirrorDungeon_8.json"))
        assertTrue(CruiseGiftCatalog.isMirrorGiftTable("EGOgift_MirrorDungeon.json"))
        assertFalse(CruiseGiftCatalog.isMirrorGiftTable("en/EN_EGOgift_StoryDungeon.json"))
    }
}
