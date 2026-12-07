package com.example.limbuszhcn.automation

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CruisePackEventPickerCatalogTest {
    @Test fun packagedPackIndexUsesExactEventIdsAndDoesNotBorrowFromAnotherPack() {
        val base = File("src/main/assets/automation")
        val packs = CruiseThemeCatalog.parse(JSONObject(File(base, "theme-catalog.json").readText()))
        val source = JSONObject(File(base, "pack-event-catalog.json").readText())
        val membership = CruisePackEventCatalog.parseMembership(source)
        assertEquals(122, membership.size)
        assertEquals(packs.map { it.id }.toSet(), membership.keys)
        assertEquals(119, membership.values.flatten().toSet().size)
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
}
