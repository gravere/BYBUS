package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CruisePackEventPickerCatalogTest {
    @Test fun combatChoicesCoexistWithMapChoicesAndAreSharedByEncounter() {
        val index=JSONObject(File("src/main/assets/automation/pack-battle-events.json").readText())
        val battles=CruisePackEventCatalog.parseMembership(index)
        val events=CruisePackEventCatalog.parseMembership(index.getJSONObject("encounters"))
        val factory=listOf(801201,801202,801203,801204)
        assertTrue(events.getValue(2060422).containsAll(factory))
        assertTrue(events.getValue(2068701).containsAll(factory))
        val map=mapOf(1004 to listOf(901001),1504 to emptyList(),1001 to listOf(901003))
        val merged=CruisePackEventCatalog.addBattles(map,battles)
        assertTrue(merged.getValue(1004).containsAll(factory+901001))
        assertEquals(factory,merged.getValue(1504))
        assertEquals(map[1001],merged[1001])
        assertEquals(2,CruisePackEventCatalog.sharedCounts(merged)[801201])
    }
    @Test fun allEventPacksUseTheSameNamesAndFloorMatrixAsTheRoutePicker() {
        val catalog=CruiseThemeCatalog.parse(JSONObject(File("src/main/assets/automation/theme-catalog.json").readText()))
        for(pack in catalog) {
            assertTrue(matchesThemePack(pack.id,pack,"",null,0))
            assertTrue(matchesThemePack(pack.id,pack,"  #${pack.id}",null,0))
            assertTrue(matchesThemePack(pack.id,pack,pack.name,null,0))
            assertTrue(matchesThemePack(pack.id,pack,pack.english.uppercase(),null,0))
            assertFalse(matchesThemePack(pack.id,pack,"not-a-pack-xxx",null,0))
            for(hard in listOf(true,false,null)) {
                val floors=when(hard){null->pack.normal+pack.hard;true->pack.hard;false->pack.normal}
                assertEquals(hard==null||floors.isNotEmpty(),matchesThemePack(pack.id,pack,"",hard,0))
                for(n in 1..15)assertEquals(floors.contains(n),matchesThemePack(pack.id,pack,pack.name,hard,n))
            }
        }
        assertTrue(matchesThemePack(98765,null,"#98765",null,0))
        assertFalse(matchesThemePack(98765,null,"98765",true,1))
    }

    @Test fun everySharedStageIsReachableAndItsExceptionsRoundTrip() {
        val base=File("src/main/assets/automation")
        val membership=CruisePackEventCatalog.parseMembership(JSONObject(File(base,"pack-event-catalog.json").readText()))
        val links=CruisePackEventCatalog.parseStageLinks(JSONObject(File(base,"pack-event-stages.json").readText()))
        val counts=CruisePackEventCatalog.sharedCounts(membership)
        assertEquals(110,counts.size)
        assertEquals(4145,counts.values.sum())
        for((event,n) in counts)assertEquals(n,membership.values.count{event in it})
        val ids=membership.values.flatten().toSet()+links.keys+links.values.flatten()
        val options=listOf(CruisePackEventCatalog.Option("通过"),CruisePackEventCatalog.Option("离开"))
        val rows=ids.associateWith{CruisePackEventCatalog.Event(it,"同名",options)}
        val all=membership.keys.associateWith{key->CruisePackEventCatalog.groupsForPack(key,membership,links,rows)
            .flatMap{it.stages}.map{it.event.id}.toSet()}
        val shared=CruisePackEventChoices.SHARED
        val expected=ids.filter{event->all.values.count{event in it}>1}.toSet()
        val stages=CruisePackEventCatalog.groupsForPack(shared,mapOf(shared to counts.keys.toList()),links,rows)
            .flatMap{it.stages}.map{it.event.id}.toSet()
        assertEquals(expected,stages)
        val bulk=stages.map { CruisePackEventChoice(shared,it,"通过") } +
            all.entries.take(10).map { CruisePackEventChoice(it.key,it.value.first(),"离开") }
        assertEquals(bulk,CruiseEventShare.preview(CruiseEventShare.export(bulk)))
        assertEquals(bulk,MirrorStrategy.parse(MirrorStrategy(eventChoices=bulk).json()).eventChoices)
        assertThrows(IllegalArgumentException::class.java) {
            CruisePackEventChoices.validate((1..CruisePackEventChoices.LIMIT+1).map{CruisePackEventChoice(shared,it,"选项")})
        }
    }

    @Test fun packagedPackIndexUsesExactEventIdsAndDoesNotBorrowFromAnotherPack() {
        val base = File("src/main/assets/automation")
        val packs = CruiseThemeCatalog.parse(JSONObject(File(base, "theme-catalog.json").readText()))
        val source = JSONObject(File(base, "pack-event-catalog.json").readText())
        val membership = CruisePackEventCatalog.parseMembership(source)
        assertEquals(128, membership.size)
        assertEquals(packs.map { it.id }.toSet(), membership.keys)
        assertEquals(176, membership.values.flatten().toSet().size)
        val special=CruisePackEventCatalog.special(source,membership)
        assertEquals(30,special.size)
        assertEquals(setOf(971001,971003),special[1101])
        assertFalse(971001 in membership.getValue(1402))
        assertEquals(listOf(97100301),CruisePackEventCatalog.parseStageLinks(
            JSONObject(File(base,"pack-event-stages.json").readText()))[971003])
        assertEquals(listOf(971068, 971069, 971070, 971071, 971072, 971073, 971126, 971127, 971128, 971129, 971130), membership[1130])
        for (id in 1525..1529) assertEquals(76, membership.getValue(id).size)
        assertEquals(4211,membership.values.sumOf{it.size})
        assertEquals(listOf(901001, 901003, 901009, 901014, 901034, 901103, 971055, 971088, 971085, 971086, 971087), membership[1402])
        assertEquals(listOf(901002, 901005, 901008, 901018, 901020, 901042, 971055, 971088, 971085, 971086, 971087), membership[1404])
        val flame = CruisePackEventCatalog.Event(901003, "烧伤事件", listOf(CruisePackEventCatalog.Option("选项一"), CruisePackEventCatalog.Option("选项二")))
        val blood = CruisePackEventCatalog.Event(901005, "流血事件", listOf(CruisePackEventCatalog.Option("选项甲"), CruisePackEventCatalog.Option("选项乙")))
        val localization = listOf(flame, blood).associateBy { it.id }
        assertEquals(listOf(flame), CruisePackEventCatalog.eventsForPack(1402, membership, localization))
        assertEquals(listOf(blood), CruisePackEventCatalog.eventsForPack(1404, membership, localization))
        assertEquals(listOf(971121, 971122, 971123, 971124, 971125), membership[1129])
        assertTrue(CruisePackEventCatalog.eventsForPack(99999, membership, localization).isEmpty())
        assertTrue(CruisePackEventCatalog.eventsForPack(1402, membership, emptyMap()).isEmpty())
    }

    @Test fun invalidAssociationsAreRejectedAndConfirmedEmptyPacksStayEmpty() {
        fun parse(packs: String) = CruisePackEventCatalog.parseMembership(JSONObject(
            """{"schema":1,"dungeon":8,"packs":$packs}"""
        ))
        assertEquals(mapOf(1402 to emptyList<Int>()), parse("""{"1402":[]}"""))
        assertThrows(IllegalArgumentException::class.java) { parse("""{"1402":[901003,901003]}""") }
        assertThrows(IllegalArgumentException::class.java) { parse("""{"1402":[0]}""") }
        assertThrows(IllegalArgumentException::class.java) { parse("""{"01402":[901003]}""") }
    }

    @Test fun packagedStageGraphKeepsExplicitBranchesWithTheirOriginalPackOnly() {
        val base = File("src/main/assets/automation")
        val membership = CruisePackEventCatalog.parseMembership(JSONObject(File(base, "pack-event-catalog.json").readText()))
        val links = CruisePackEventCatalog.parseStageLinks(JSONObject(File(base, "pack-event-stages.json").readText()))
        fun event(id: Int) = CruisePackEventCatalog.Event(id, "$id", listOf(
            CruisePackEventCatalog.Option("继续"), CruisePackEventCatalog.Option("停手")))
        val ids = listOf(971088, 97108801, 97108802, 971123, 97112302, 971097, 971098, 971099)
        val available = ids.associateWith(::event)
        val roulette = CruisePackEventCatalog.groupsForPack(1402, membership, links, available).single()
        assertEquals(listOf(971088, 97108801, 97108802), roulette.stages.map { it.event.id })
        assertEquals(listOf(0, 1, 2), roulette.stages.map { it.depth })
        assertTrue(roulette.isMultiStage)
        val wedge = CruisePackEventCatalog.groupsForPack(1129, membership, links, available).single()
        assertEquals(listOf(971123, 97112302), wedge.stages.map { it.event.id })
        assertTrue(wedge.isMultiStage)
        val musicPack = membership.entries.first { 971097 in it.value }.key
        val music = CruisePackEventCatalog.groupsForPack(musicPack, membership, links, available)
            .single { it.root.id == 971097 }
        assertEquals(setOf(971098, 971099), music.stages.drop(1).map { it.event.id }.toSet())
        assertTrue(music.stages.drop(1).all { it.depth == 1 })
        assertTrue(CruisePackEventCatalog.groupsForPack(99999, membership, links, available).isEmpty())
    }

    @Test fun nonChoiceConnectorDoesNotCreateAnotherRowOrIncrementChoiceDepth() {
        val membership = mapOf(1 to listOf(10))
        val links = mapOf(10 to listOf(11), 11 to listOf(12, 13), 12 to listOf(10), 13 to listOf(13))
        val two = listOf(CruisePackEventCatalog.Option("继续"), CruisePackEventCatalog.Option("离开"))
        val events = listOf(CruisePackEventCatalog.Event(10, "入口", two),
            CruisePackEventCatalog.Event(11, "判定", listOf(CruisePackEventCatalog.Option("继续"))),
            CruisePackEventCatalog.Event(12, "分支甲", two), CruisePackEventCatalog.Event(13, "分支乙", two))
            .associateBy { it.id }
        val stages = CruisePackEventCatalog.groupsForPack(1, membership, links, events).single().stages
        assertEquals(listOf(10, 12, 13), stages.map { it.event.id })
        assertEquals(listOf(0, 1, 1), stages.map { it.depth })
    }
}
