package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CruiseCatalogSyncTest {
    private fun gift(tier:String="2",category:String="Rupture",image:String="Flower")=JSONObject()
        .put("names",org.json.JSONArray(listOf("Flower","Flower+")))
        .put("keyword",category).put("srcPath",image).put("tier",tier)
    private val old=CruiseGiftIndex.Index(listOf(CruiseGift(9011,"小花","Flower","Old","None",1,
        aliases=listOf("花"))),emptyList())
    private fun index(src:JSONObject)=CruiseGiftIndex.apply(old,CruiseGiftIndex.compact(src))

    @Test fun updateMaintainsTranslatedIdsAndSeparatesObservationsCraftingAndSpecial() {
        val doc=JSONObject().put("9011",gift()).put("9045",gift("4","Burn")).put("9799",gift("EX","Keywordless"))
        val data=index(doc)
        assertEquals(3,data.ids.size)
        val observed=data.observed.single()
        assertEquals(2,observed.tier)
        assertEquals("Flower",observed.image)
        assertEquals("小花",observed.name)
        assertEquals("Burst",observed.keyword)
        assertEquals(listOf("花"),observed.aliases)
        assertEquals(9045,CruiseGiftCatalog.targetFusionGifts(data.crafting).single().id)
        assertTrue(data.crafting.single{it.id==9799}.displayOnly)
        assertEquals(data,CruiseGiftIndex.apply(data,CruiseGiftIndex.compact(doc)))
        assertEquals(3,index(doc.put("9011",gift("3"))).observed.single().tier)
    }

    @Test fun incompleteDuplicateUnsafeOrMalformedUpdatesNeverReplaceTheGoodList() {
        listOf(JSONObject().put("9012",gift()),JSONObject().put("9011",gift()).put("09011",gift()),
            JSONObject().put("9011",gift("6")),JSONObject().put("9011",gift(image="../outside")),
            JSONObject().put("9011",gift().put("names",org.json.JSONArray()))).forEach {
            assertTrue(runCatching{index(it)}.isFailure)
        }
        assertEquals(1,old.observed.single().tier)
        val before=index(JSONObject().put("9011",gift("EX")))
        assertTrue(runCatching{CruiseGiftIndex.apply(before,CruiseGiftIndex.compact(JSONObject().put("9011",gift())))}.isFailure)
    }

    private val previous=JSONObject("""{"schema":1,"dungeon":8,"packs":{"1":[42]}}""")
    private val table=JSONObject("""{"list":[
        {"id":1,"mapGenOption":{"eventPool":[42,43],"specialEventPool":[44],"specialEventProb":0.5},
        "mapGenSequence":[{"type":"FILL_MAP_BY_THEMEFLOOR_MAPGENOPTION","numberValue":1}]},
        {"id":2,"mapGenOption":{"eventPool":[],"specialEventPool":[45],"specialEventProb":0},
        "mapGenSequence":[{"type":"FILL_MAP_BY_THEMEFLOOR_MAPGENOPTION","numberValue":1}]},
        {"id":3,"mapGenOption":{"eventPool":[],"specialEventPool":[88,77],"specialEventProb":1},
        "mapGenSequence":[{"type":"CREATE_FIXED_FLOOR","nodeList":[
        {"encounterType":3,"encounterId":88},{"encounterType":3,"encounterId":0},{"encounterType":6,"encounterId":77}]},
        {"type":"FILL_EMPTY_EVENT","numberList":[55,55,56]},{"type":"OVERRIDE_RANDOM_EVENT_BY_CURSE_EVENT","numberList":[90]}]}
    ]}""")
    @Test fun eventPoolUsesGeneratorReferencesExplicitFixedNodesAndPositiveWeights() {
        val data=CruiseEventIndex.compile(listOf(table),previous)
        val packs=CruisePackEventCatalog.parseMembership(data)
        assertEquals(listOf(42,43,44),packs[2])
        assertEquals(listOf(88,55,56,90),packs[3])
        assertEquals(mapOf(1 to setOf(44),2 to setOf(44),3 to setOf(88)),CruisePackEventCatalog.special(data,packs))
        assertEquals(packs,CruisePackEventCatalog.parseMembership(CruiseEventIndex.compile(listOf(table),data)))
    }
    @Test fun incompleteOrUnknownEventOperationsAreRejected() {
        assertTrue(runCatching { CruiseEventIndex.compile(listOf(table,table),previous) }.isFailure)
        val row=table.getJSONArray("list").getJSONObject(0)
        row.getJSONArray("mapGenSequence").getJSONObject(0).put("type","CHANGED")
        assertTrue(runCatching {CruiseEventIndex.compile(listOf(table),previous)}.isFailure)
    }
    @Test fun selectableCatalogUsesBaseGiftIdsAndIncludesEnhancedNamesForSearchOnly() {
        val base=CruiseGift(9060,"快感","Thrill","Thrill","Burst",4)
        val labels=mapOf(9060 to "快感",19060 to "快感+",29060 to "快感++",2080 to "剧情道具",9900 to "新译文")
        val rows=CruiseGiftCatalog.mergeGifts(emptyList(),listOf(base),null,labels,labels,true,false)
        assertEquals(listOf(9060),rows.map{it.id})
        for(key in listOf("快感","快感+","快感++","9060","19060","29060")) {
            assertEquals(rows,CruiseGiftCatalog.visibleGifts(rows,"",key,null))
        }
        val collision=CruiseGiftCatalog.mergeGifts(emptyList(),listOf(base),null,labels,labels+(19060 to "其它物品"),true,false)
        assertFalse(CruiseGiftCatalog.matchesFusionQuery(collision.single(),"其它物品"))
        assertFalse(CruiseGiftCatalog.matchesFusionQuery(collision.single(),"19060"))
    }
    @Test fun stagesKeepNewerBundledLinksUntilTheSourceCatchesUp() {
        fun doc(children:String)=JSONObject("""{"schema":1,"dungeon":8,"links":{"123":[$children]}}""")
        val data=doc("124,125")
        assertSame(data,CruiseEventIndex.stages(data){doc("124")})
        val added=CruiseEventIndex.stages(data){doc("124,125,126")}
        assertEquals(listOf(124,125,126),CruisePackEventCatalog.parseStageLinks(added)[123])
        assertTrue(runCatching{CruiseEventIndex.stages(data){doc("124,126")}}.isFailure)
    }
}
