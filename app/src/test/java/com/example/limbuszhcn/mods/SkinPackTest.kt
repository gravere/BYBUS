package com.example.limbuszhcn.mods

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class SkinPackTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun skin(dir:String="images"):ByteArray {
        val png=ModPortraitImage.png(ByteArray(32*32*4) { (it/128).toByte() },0,32,32)
        val buf=ByteArrayOutputStream()
        ZipOutputStream(buf).use { zip ->
            fun part(name:String,data:ByteArray) { zip.putNextEntry(ZipEntry(name));zip.write(data);zip.closeEntry() }
            part("pack.json","""{"schema_version":2,"skins":["one"]}""".toByteArray())
            part("skins/one/manifest.json","""{"schema_version":2,"target":{"kind":"personality","personality_id":10110},"visual":{"illust_dir":"$dir","sd_frames_dir":"sd"},"locale":{"exclusive_dir":"texts","shared_optional_dir":"optional"}}""".toByteArray())
            part("skins/one/images/10110_normal.png",png)
            part("skins/one/images/10111_normal.png",png)
            part("skins/one/sd/idle.png",png)
            part("skins/one/texts/personalityList/example.json","""{"10110":{"id":"10110","name":"new"},"10111":{"id":"10111","name":"wrong"}}""".toByteArray())
            part("skins/one/optional/bufList/example.json","""{"Buff":{"id":"Buff","name":"optional"}}""".toByteArray())
            part("skins/one/private_server/main.dll",byteArrayOf(1))
        }
        return buf.toByteArray()
    }
    @Test fun onlyBindsOneIdleLayerAndKeepsFrameOnFailure() {
        assertEquals("test_idle" to "idle.png",SkinIdle.target(listOf("test_idle"),null,listOf("hit.png","idle.png")))
        assertEquals("base" to "Default.png",SkinIdle.target(listOf("base"),JSONObject().put("base","sd"),listOf("Default.png")))
        assertNull(SkinIdle.target(listOf("old_idle","new_idle"),null,listOf("idle.png")))
        assertNull(SkinIdle.target(listOf("base_idle"),JSONObject().put("base_idle","illust"),listOf("idle.png")))
        assertNull(SkinIdle.target(listOf("test_idle"),null,listOf("hit.png")))
        val dir=tmp.newFolder().toPath()
        val row=JSONObject().put("kind","FRAME").put("target","10110/idle.png").put("file","frame.png")
        val list=org.json.JSONArray().put(row)
        assertEquals(4,SkinRuntime(dir,list).request("skin-frame","10110/idle")!!.split('|').size)
        val sheet=dir.resolve("idle-0.png")
        Files.write(sheet,ModPortraitImage.png(ByteArray(32*32*4),0,32,32))
        row.put("sheet","idle-0.png").put("cycle",2800).put("sheetSha",ModStore.digest(sheet))
        SkinIdle.verify(dir,row)
        val wire=SkinRuntime(dir,list).request("skin-frame","10110/idle")!!.split('|')
        assertEquals(listOf(sheet.toString(),"2800"),wire.drop(4))
        row.put("target","10110/hit.png")
        assertThrows(IllegalArgumentException::class.java){SkinIdle.verify(dir,row)}
        row.put("target","10110/idle.png").put("sheet","../idle-0.png")
        assertThrows(IllegalArgumentException::class.java){SkinIdle.verify(dir,row)}
    }

    @Test fun onlyDeclaredResourcesAndBoundIds() {
        val store=ModStore(tmp.newFolder().toPath())
        val p=store.import(skin().inputStream(),"sample.zip").item
        assertEquals(5,p.assets.size)
        val activation=ModActivation(store)
        store.select(p.id,true)
        val first=activation.prepare(emptyMap(),"509").generation
        val r=ModRuntime.open(store.root)!!
        val file=r.portrait("10110_normal",32,32,true)!!
        assertArrayEquals(ByteArray(32*32*4) { (it/128).toByte() }, File(file).readBytes())
        assertNull(r.portrait("10111_normal",32,32,true))
        assertNotNull(r.skins.request("skin-frame","10110/idle"))
        assertNull(r.skins.request("skin-frame","10111/idle"))
        val base="""{"dataList":[{"id":10110,"name":"old"},{"id":10111,"name":"other"}]}"""
        val text=r.translate("Localize/en/EN_Personalities.json",base)!!
        assertTrue(text.contains("new")&&text.contains("other")&&!text.contains("wrong"))
        val buff="""{"dataList":[{"id":"Buff","name":"base"}]}"""
        assertNull(r.translate("Localize/jp/JP_Bufs.json",buff))
        store.share(p.id,true)
        assertNotEquals(first,activation.prepare(emptyMap(),"509").generation)
        assertTrue(ModRuntime.open(store.root)!!.translate("Localize/jp/JP_Bufs.json",buff)!!.contains("optional"))
        val zip=ByteArrayOutputStream()
        store.export(p.id,zip)
        assertTrue(store.import(ByteArrayInputStream(zip.toByteArray()),"export.zip").duplicate)
        store.disableAll()
        activation.prepare(emptyMap(),"509")
        assertNull(ModRuntime.open(store.root))
    }
    @Test fun rejectsManifestTraversal() {
        val store=ModStore(tmp.newFolder().toPath())
        assertThrows(IllegalArgumentException::class.java){store.import(skin("../images").inputStream(),"sample.zip")}
        assertTrue(store.list().isEmpty())
    }
    @Test fun locallySuppliedSkins() {
        val root=System.getenv("BYBUS_SKIN_PACKS")?.let(::File)
        Assume.assumeTrue(root!=null)
        val files=root!!.listFiles()!!.filter { it.name.startsWith("Limbus-")&&it.extension=="zip" }
        assertTrue(files.isNotEmpty())
        val errors=mutableListOf<String>()
        for(f in files) {
            val dir=tmp.newFolder()
            try {
                val store=ModStore(dir.toPath())
                val p=store.import(f.inputStream(),f.name).item
                store.select(p.id,true)
                ModActivation(store).prepare(emptyMap(),"509")
                val r=ModRuntime.open(store.root)!!
                val portraits=p.assets.filter { it.kind==ModStore.Kind.PORTRAIT }
                assertTrue(portraits.size>=4)
                for(img in portraits) {
                    val (w,h)=SkinPixels.size(store.assetPath(p,img),true)
                    assertNotNull(r.portrait(img.target,w,h,true))
                }
                assertNotNull(r.skins.request("skin-units",""))
                for(sp in p.assets.filter { it.kind==ModStore.Kind.SPINE && it.target.endsWith(".json") }) {
                    val atlas=p.assets.single {it.target==sp.target.removeSuffix(".json")+".atlas"}
                    val pose=runCatching{SpinePose(ModStore.readObject(store.assetPath(p,sp)),String(Files.readAllBytes(store.assetPath(p,atlas))))}.getOrNull()
                    if(pose!=null) {
                        val before=pose.draws.map{it.xy.clone()}
                        pose.seek(pose.duration*.38f)
                        assertTrue(pose.draws.all { d->d.xy.all(Float::isFinite) })
                        println("animated "+sp.target+" "+before.indices.any{!before[it].contentEquals(pose.draws[it].xy)})
                    } else println("atlas-only "+sp.target)
                }
                if(p.assets.any { it.kind==ModStore.Kind.VOICE })assertNotNull(r.skins.request("skin-voices","0"))
                println("${f.name.take(12)} ${p.summary}")
            } catch(e:Throwable) { errors.add(f.name.take(12)+" "+e.toString()+" "+e.stackTrace.first()) }
            finally { dir.deleteRecursively() }
        }
        assertEquals(emptyList<String>(),errors)
    }
}
