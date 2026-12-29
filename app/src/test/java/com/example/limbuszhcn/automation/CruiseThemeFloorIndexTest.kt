package com.example.limbuszhcn.automation

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CruiseThemeFloorIndexTest {
    @Test fun bundledB509HasAccurateLaterFloorsAndNewPacks() {
        val data = JSONObject(File("src/main/assets/automation/theme-catalog.json").readText())
        assertEquals(2, data.getInt("schema"))
        val rows = CruiseThemeCatalog.parse(data)
        val byId = rows.associateBy(CruiseTheme::id)
        assertEquals(128, byId.size)
        assertEquals(setOf(1117,1127), rows.filter{9787 in it.giftPool}.map{it.id}.toSet())
        assertTrue(rows.none{9013 in it.giftPool})
        val restored=CruiseThemeCatalog.parse(CruiseThemeFloorIndex.serialize(rows,"c".repeat(40)))
        assertEquals(rows.associate{it.id to it.giftPool},restored.associate{it.id to it.giftPool})
        assertThrows(IllegalArgumentException::class.java) {
            CruiseThemeFloorIndex.gifts(JSONObject().put("specificEgoGiftPool",JSONArray().put(-1)))
        }
        assertTrue(CruiseThemeFloorIndex.hasAllFloors(rows))
        assertEquals(listOf(8,11,15,20,24), (1..5).map { f -> rows.count { f in it.normal } })
        assertEquals(listOf(13,16,28,45,51,51,51,51,51,51,29,29,29,29,29),
            (1..15).map { f -> rows.count { f in it.hard } })
        assertEquals((5..10).toSet(), byId.getValue(1130).hard)
        for (id in 1525..1529) {
            assertEquals((11..15).toSet(), byId.getValue(id).hard)
            assertTrue(byId.getValue(id).normal.isEmpty())
        }
        assertEquals("Difficult Customers", byId.getValue(1529).english)
        assertEquals((3..10).toSet(), byId.getValue(3001).hard)
        assertTrue(byId.getValue(1122).hard.isEmpty())
    }

    @Test fun refreshUsesOneRevisionAndAddsNewPacksWithoutBorrowingOtherFloors() {
        val base = CruiseTheme(1, "已有", "Existing", "Old_Sprite", "", emptySet(), emptySet())
        val requested = mutableListOf<String>()
        val revision = "a".repeat(40)
        val ref = JSONObject().put("object", JSONObject().put("sha", revision))
        val labels = JSONObject().put("dataList", JSONArray().put(JSONObject().put("id", 7).put("name", "New title")))
        val tables = sourceTables()
        val (fresh, returned) = CruiseThemeCatalog.refreshFromSource(listOf(base)) { address ->
            requested += address
            when {
                "api.github.com" in address -> ref
                address.endsWith("hidden.json") -> tables.first()
                address.endsWith("EN_MirrorDungeonTheme-1.json") -> labels
                else -> tables[address.substringAfterLast("-t").substringBefore(".json").toInt()]
            }
        }
        assertEquals(revision, returned)
        assertEquals(9, requested.size)
        assertTrue(requested.drop(1).all { "/$revision/data/" in it })
        assertEquals("已有", fresh.first().name)
        val new = fresh.single { it.id == 7 }
        assertEquals("New title", new.name)
        assertEquals(setOf(15), new.hard)
        assertTrue(new.normal.isEmpty())
        assertEquals(fresh, CruiseThemeCatalog.parse(CruiseThemeFloorIndex.serialize(fresh, revision)))
    }

    @Test fun partialListingsInvalidFloorsAndIdsCannotOverwriteCache() {
        val labels = JSONObject("""{"dataList":[{"id":7,"name":"New title"}]}""")
        val data = sourceTables()
        val missing = CruiseTheme(999, "Known", "Known", "Known", "", emptySet(), emptySet())
        assertThrows(IllegalArgumentException::class.java) { CruiseThemeFloorIndex.compile(data, labels, listOf(missing)) }
        assertThrows(IllegalArgumentException::class.java) {
            CruiseThemeFloorIndex.compile(data.take(6) + sourceTables(1).last(), labels, emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CruiseThemeFloorIndex.compile(data.take(6) + table(1, """[{"dungeonIdx":3}]"""), labels, emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            CruiseThemeCatalog.refreshFromSource(emptyList()) {
                JSONObject().put("object", JSONObject().put("sha", "../foreign"))
            }
        }
    }

    private fun sourceTables(lastZeroBasedFloor: Int = 14): List<JSONObject> = listOf(
        table(1, """[{"dungeonIdx":0},{"dungeonIdx":1},{"dungeonIdx":2},{"dungeonIdx":3}]"""),
        table(2, "[]"), table(3, "[]"), table(4, "[]"), table(5, "[]"), table(6, "[]"),
        table(7, """[{"dungeonIdx":3,"selectableFloors":[$lastZeroBasedFloor]}]""")
    )

    private fun table(id: Int, rules: String) = JSONObject(
        """{"list":[{"id":$id,"desc":"Pack $id","uiConfigs":{"packSpriteId":"Sprite_$id"},"exceptionConditions":$rules}]}"""
    )
}
