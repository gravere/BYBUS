package com.example.limbuszhcn.mods

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

class ModNameTest {
    @get:Rule val tmp=TemporaryFolder()

    private fun skin(name:String,color:Int=1):ByteArray {
        val png=ModPortraitImage.png(ByteArray(32*32*4){(it+color).toByte()},0,32,32)
        val result=ByteArrayOutputStream()
        ZipOutputStream(result).use{zip->
            fun part(path:String,data:ByteArray){
                zip.putNextEntry(ZipEntry(path));zip.write(data);zip.closeEntry()
            }
            part("pack.json",JSONObject().put("schema_version",2).put("name",name)
                .put("skins",org.json.JSONArray().put("one")).toString().toByteArray())
            part("skins/one/manifest.json","""{"schema_version":2,"target":{"kind":"personality","personality_id":10110},"visual":{"illust_dir":"images"}}""".toByteArray())
            part("skins/one/images/10110_normal.png",png)
        }
        return result.toByteArray()
    }

    @Test fun fullMixedNameSurvivesImportReopenAndExport(){
        val title="静谧档案 / Archive::"+"A".repeat(82)+" → 京の庭 🌿".repeat(21)+" Ver 2"
        val folder=tmp.newFolder().toPath()
        val store=ModStore(folder)
        val p=store.import(skin(title).inputStream(),"test.zip").item
        assertEquals(title,p.name)
        assertEquals(title,ModStore(folder).list().single().name)
        val file=ModName.exportFile(p.name,p.id)
        assertFalse(file.contains('/'))
        assertTrue(file.toByteArray().size<=240)
        assertTrue(file.endsWith(".bybus-mod.zip"))
        val bytes=ByteArrayOutputStream()
        store.export(p.id,bytes)
        val next=ModStore(tmp.newFolder().toPath())
            .import(bytes.toByteArray().inputStream(),file).item
        assertEquals(title,next.name)
        assertEquals(p.id,next.id)
    }

    @Test fun reimportMayRestoreOnlyAnExactLegacyPrefixWithIdenticalContent(){
        val store=ModStore(tmp.newFolder().toPath())
        val longName="旧".repeat(120)+" — 作者修订版"
        val first=store.import(skin(longName.take(120)).inputStream(),"old.zip").item
        store.select(first.id,true)
        val unrelated=store.import(skin("来自另一份包").inputStream(),"other.zip")
        assertTrue(unrelated.duplicate)
        assertEquals(longName.take(120),store.list().single().name)
        val replacement=store.import(skin(longName).inputStream(),"same.zip")
        assertTrue(replacement.duplicate)
        val saved=store.list().single()
        assertTrue(saved.enabled)
        assertEquals(longName,saved.name)
        assertEquals(first.id,saved.id)
        assertEquals(first.assets,saved.assets)
    }

    @Test fun duplicateTitlesDoNotConfuseConflictOwners(){
        val store=ModStore(tmp.newFolder().toPath())
        val ids=(1..3).map{store.import(skin("同名",it).inputStream(),"it.zip").item.id}
        assertEquals(3,ids.distinct().size)
        ids.take(2).forEach{store.select(it,true)}
        val clashes=ModActivation(store).conflicts(store.list())
        assertTrue(clashes.isNotEmpty())
        assertTrue(clashes.all{it.ownerIds==ids.take(2).toSet()})
    }

    @Test fun UnicodeAndMaximaDoNotBreakStorage(){
        val id="1".repeat(64)
        val name="🚌".repeat(512)
        assertEquals(name,ModName.checked(name))
        assertEquals(name,ModName.withNote(name," 仅文本"))
        val suggestion=ModName.exportFile(name,id)
        assertEquals(suggestion,String(suggestion.toByteArray(),Charsets.UTF_8))
        assertTrue(suggestion.toByteArray().size<=240)
        for (bad in listOf("", " \t", "a\nb", name+"B"))
            assertTrue(runCatching{ModName.checked(bad)}.isFailure)
        assertFalse(ModName.restoresLegacyCut("旧","旧版本"))
    }
}
